/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.runtime.AbortKind;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import de.splatgames.aether.nodes.runtime.capability.GuestRandom;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.NestingLimitExceeded;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.KeyWrites;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.host.XiniCapabilities;
import de.splatgames.aether.xini.runtime.internal.CallerInterrupt;
import de.splatgames.aether.xini.runtime.internal.SharedEvaluator;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Executes the scripts of one load inside the calling process.
 *
 * <p>The targets of a request run one after the other, each with the full limits of the request. A target that fails
 * takes nothing away from the next one. All targets are looked up and compiled before the first one runs, on the
 * calling thread and outside the limits. A look-up that fails, also by an error or by using up the stack of the
 * thread, fails its own target only.
 *
 * <p>Two requests with the same content give equal outcomes, apart from the elapsed time, as long as neither a deadline
 * nor a cancellation intervenes. The first counted limit a script reaches is the one that is reported.
 *
 * <p>The outcome of a secret script or function is marked as secret, and its failure carries neither a message with
 * values nor a cause. A target whose script was not looked up, or whose look-up failed, counts as secret, because
 * nobody can say that it is not. {@link ScriptFailure#causeType()} still names the class of the exception.
 *
 * <h2>Host functions and capabilities</h2>
 * An executor created with a {@link ScriptPolicy} gives every script run the host functions, clock, random source and
 * environment variables of the policy; the other factories grant nothing. Whatever a host function throws ends the
 * script with {@code XINI3018}, which names the class of the exception and, unless the target is secret, keeps the
 * exception as {@link ScriptFailure#cause()}; an {@link Error} of a host function ends it with {@code XINI3026}, and an
 * {@link OutOfMemoryError} reaches the caller. A run that calls a function or capability the executor does not hold
 * ends with {@code XINI3026}. A host function that blocks is woken by the deadline and by cancellation like the script
 * itself, through an interrupt of its thread; one that ignores the interrupt ends with {@code XINI3023}.
 *
 * <h2>Key writes</h2>
 * A call of a {@code mut fn} runs only when the policy grants every key that the function, or a {@code mut fn} it
 * calls, can write, as {@link ScriptProgram#writeTargets(XiniPath)} reports them. Otherwise the call ends before any of
 * it runs with {@code XINI3021} of kind {@link ScriptFailure.Kind#WRITE_NOT_GRANTED}, which names the first key not
 * granted, or the function when it names none; an executor without a policy grants no write. The number of arguments
 * and their types are checked first and throw as for every call.
 *
 * <h2>Time</h2>
 * A deadline bounds the run of one target. Waiting for an evaluation thread is bounded by the same duration once more,
 * so that a script never loses time to others. A target that gets no thread in time ends with
 * {@code XINI3015}. A script that does not react to its stop ends with {@code XINI3023} after the grace of the
 * evaluator, and its thread is given up.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=executeScript :
 * try (InProcessExecutor executor = InProcessExecutor.create(program)) {
 *     final ExecutionRequest request = ExecutionRequest.evaluate(key)
 *             .withLimits(ScriptLimits.strict());
 *     return executor.execute(request).single();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are thread-safe. {@link #close()} may be called while others execute.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScriptProgram
 */
@ApiStatus.Experimental
public final class InProcessExecutor implements ScriptExecutor {

    /**
     * Number of steps after which a running script looks for a stop.
     */
    private static final int CHECK_WINDOW = 1_024;

    /**
     * Evaluator on the calling thread, without limits, for what the program does outside a script.
     */
    @NotNull
    private static final Evaluator OUTSIDE = Evaluator.builder()
            .callerThread()
            .limits(ExecutionLimits.UNLIMITED)
            .build();

    /**
     * Scripts of the load.
     */
    @NotNull
    private final ScriptProgram program;

    /**
     * Evaluator that runs the scripts and belongs to somebody else.
     */
    @NotNull
    private final Evaluator evaluator;

    /**
     * Stop of everything that runs, requested when the executor closes.
     */
    @NotNull
    private final CancellationSource closing;

    /**
     * Capabilities every script run holds: host functions, clock, random source and environment.
     */
    @NotNull
    private final CapabilitySet capabilities;

    /**
     * Creates an executor for a load without errors.
     *
     * @param program scripts of the load
     * @param evaluator evaluator that runs them
     * @param capabilities capabilities of every script run
     */
    private InProcessExecutor(@NotNull final ScriptProgram program, @NotNull final Evaluator evaluator,
                              @NotNull final CapabilitySet capabilities) {
        this.program = program;
        this.evaluator = evaluator;
        this.closing = CancellationSource.create();
        this.capabilities = capabilities;
    }

    /**
     * Creates an executor whose scripts run on the evaluation threads all such executors of the process share.
     *
     * <p>The threads are daemon threads. Their stack holds the deepest nesting a script may reach.
     *
     * @param program scripts of the load
     * @return a new executor
     * @throws NullPointerException if {@code program} is {@code null}
     * @throws IllegalArgumentException if the load has errors
     */
    @NotNull
    @Contract("_ -> new")
    public static InProcessExecutor create(@NotNull final ScriptProgram program) {
        requireRunnable(program);
        return new InProcessExecutor(program, SharedEvaluator.get(), CapabilitySet.none());
    }

    /**
     * Creates an executor whose scripts run on an evaluator of the host.
     *
     * <p>The request alone decides about the limits, whatever the evaluator is configured with. The evaluator stays
     * with the host, which closes it after the executor. An evaluation stack of 64 MiB holds the deepest nesting a
     * script may reach; on a smaller one such a script ends with {@code XINI3017} earlier.
     *
     * @param program scripts of the load
     * @param evaluator evaluator that stays open as long as the executor is used
     * @return a new executor
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the load has errors
     */
    @NotNull
    @Contract("_, _ -> new")
    public static InProcessExecutor create(@NotNull final ScriptProgram program, @NotNull final Evaluator evaluator) {
        requireRunnable(program);
        return new InProcessExecutor(program, Objects.requireNonNull(evaluator, "evaluator"), CapabilitySet.none());
    }

    /**
     * Creates an executor whose scripts hold what a policy grants.
     *
     * <p>Every script run holds the host functions, the clock, the random source and the environment variables of the
     * policy, and nothing else; looking up, opening and translating hold nothing. The random source starts at the seed
     * of the policy once for this executor, and all its runs draw from it. The scripts run on the evaluation threads
     * all executors of the process share, like those of {@link #create(ScriptProgram)}, or on the calling thread, like
     * those of {@link #callerThread(ScriptProgram)}, when the policy asks for that.
     *
     * <p>The policy does not decide here whether scripts run at all: its ceiling is for the load, which compiles no
     * script that the file and the host have not both allowed.
     *
     * @param program scripts of the load
     * @param policy grants of the host
     * @return a new executor
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the load has errors
     */
    @NotNull
    @Contract("_, _ -> new")
    public static InProcessExecutor create(@NotNull final ScriptProgram program, @NotNull final ScriptPolicy policy) {
        requireRunnable(program);
        final CapabilitySet capabilities = XiniCapabilities.forLoad(Objects.requireNonNull(policy, "policy"));
        if (policy.isCallerThread()) {
            Warmup.run();
            return new InProcessExecutor(program, Evaluator.builder().callerThread().build(), capabilities);
        }
        return new InProcessExecutor(program, SharedEvaluator.get(), capabilities);
    }

    /**
     * Creates an executor whose scripts run on an evaluator of the host and hold what a policy grants.
     *
     * <p>The grants are those of {@link #create(ScriptProgram, ScriptPolicy)}, the evaluator is used as by
     * {@link #create(ScriptProgram, Evaluator)}; {@link ScriptPolicy#isCallerThread()} has no effect, because the
     * evaluator decides where scripts run.
     *
     * @param program scripts of the load
     * @param evaluator evaluator that stays open as long as the executor is used
     * @param policy grants of the host
     * @return a new executor
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the load has errors
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static InProcessExecutor create(@NotNull final ScriptProgram program, @NotNull final Evaluator evaluator,
                                           @NotNull final ScriptPolicy policy) {
        requireRunnable(program);
        return new InProcessExecutor(program, Objects.requireNonNull(evaluator, "evaluator"),
                XiniCapabilities.forLoad(Objects.requireNonNull(policy, "policy")));
    }

    /**
     * Creates an executor whose scripts run on the calling thread.
     *
     * <p>This is for files the host trusts, and for threads with ample stack. Nobody watches the script: it notices a
     * deadline, a cancellation and the closing of the executor only when it is charged for work, and code that blocks
     * without a charge is not woken. A script that uses up the stack of the thread ends with {@code XINI3017}. The
     * classes of this library are initialised beforehand, because one that runs out of stack while it is initialised
     * stays unusable for the whole process; for classes of the Java platform this cannot be promised.
     *
     * @param program scripts of the load
     * @return a new executor
     * @throws NullPointerException if {@code program} is {@code null}
     * @throws IllegalArgumentException if the load has errors
     */
    @NotNull
    @Contract("_ -> new")
    public static InProcessExecutor callerThread(@NotNull final ScriptProgram program) {
        requireRunnable(program);
        Warmup.run();
        return new InProcessExecutor(program, Evaluator.builder().callerThread().build(), CapabilitySet.none());
    }

    /**
     * Requires a load that may run.
     *
     * @param program scripts of the load
     * @throws NullPointerException if {@code program} is {@code null}
     * @throws IllegalArgumentException if the load has errors
     */
    private static void requireRunnable(@NotNull final ScriptProgram program) {
        if (Objects.requireNonNull(program, "program").hasErrors()) {
            throw new IllegalArgumentException("a load with errors runs no script");
        }
    }

    /**
     * Executes a request and waits for the outcomes of all its targets.
     *
     * <p>After a cancellation, an interrupt or the closing of the executor, the running target and all further ones end
     * with {@code XINI3016}. A result that was complete before the stop arrived is kept.
     *
     * @param request validated work, limits, overlay and cancellation
     * @return one outcome per target in the order of the request
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws IllegalArgumentException if a target is unknown, or a call has the wrong number of arguments or an
     *         argument that does not fit its parameter
     * @throws IllegalStateException if the executor, or the evaluator of the host, has been closed; any exception of
     *         the cancellation of the request reaches the caller unchanged as well
     * @throws VirtualMachineError if the process has no memory left or the virtual machine fails; a script that uses up
     *         its stack does not cause it
     */
    @NotNull
    @Blocking
    @Override
    public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
        Objects.requireNonNull(request, "request");
        if (this.closing.isCancelled()) {
            throw new IllegalStateException("the executor is closed");
        }
        final CallerInterrupt interrupt = new CallerInterrupt();
        final Cancellation stop = Cancellation.anyOf(request.cancellation(), this.closing.token());
        try {
            final List<Target> targets = new ArrayList<>(request.targets().size());
            for (final XiniPath path : request.targets()) {
                targets.add(interrupt.observe() || stop.isCancelled()
                        ? Target.failed(path, true, Failures.cancelled(path))
                        : this.lookUp(request, path));
            }
            final List<ScriptOutcome> outcomes = new ArrayList<>(targets.size());
            boolean first = true;
            for (final Target target : targets) {
                if (target.work() == null) {
                    outcomes.add(ended(target, Objects.requireNonNull(target.failure(), "failure")));
                } else if (interrupt.observe() || stop.isCancelled()) {
                    outcomes.add(ended(target, Failures.cancelled(target.path())));
                } else {
                    outcomes.add(this.run(request, target, target.work(), stop, first));
                    first = false;
                }
            }
            return ExecutionResponse.of(outcomes);
        } finally {
            // An interrupt that arrived during the last run is still to be remembered.
            interrupt.observe();
            interrupt.restore();
        }
    }

    /**
     * Reports that the reads are complete: every evaluation goes through the program of the configuration.
     *
     * @return {@code true}
     */
    @Override
    public boolean reportsReads() {
        return true;
    }

    /**
     * Stops everything that runs and refuses further requests.
     *
     * <p>The method returns at once. Running requests end shortly afterwards with {@code XINI3016}. The evaluator stays
     * open, because it belongs to the process or to the host.
     */
    @Override
    public void close() {
        this.closing.cancel();
    }

    /**
     * Finds and compiles the script of a target.
     *
     * @param request request of the target
     * @param path path of the target
     * @return the target, ready to run or already failed
     * @throws IllegalArgumentException if the target is unknown, the number of arguments is wrong or an argument does
     *         not fit its parameter
     */
    @NotNull
    private Target lookUp(@NotNull final ExecutionRequest request, @NotNull final XiniPath path) {
        // Until the program has answered, nobody knows whether the target is secret, so it counts as secret.
        final AtomicBoolean secret = new AtomicBoolean(true);
        final AtomicInteger parameters = new AtomicInteger();
        final AtomicReference<CompiledFunction> called = new AtomicReference<>();
        final AtomicReference<ScriptFailure> notGranted = new AtomicReference<>();
        final EvaluationResult<Target> answer = outside(() -> {
            if (request.kind() == ExecutionRequest.Kind.CALL) {
                secret.set(this.program.isSecretFunction(path));
                final boolean changing = this.program.isVolatileFunction(path);
                final CompiledFunction function = this.program.function(path);
                if (function == null) {
                    return null;
                }
                parameters.set(function.signature().parameters().size());
                called.set(function);
                if (function.signature().isMutating()) {
                    notGranted.set(this.refusedWrite(path));
                }
                return Target.of(path, secret.get(), changing, function, request.arguments());
            }
            final CompiledScript script = request.kind() == ExecutionRequest.Kind.CHECK
                    ? this.program.check(path) : this.program.computed(path);
            return script == null ? null : Target.of(path, script);
        });
        if (!(answer instanceof final EvaluationResult.Completed<Target> completed)) {
            return Target.failed(path, secret.get(), failure(path, answer));
        }
        final Target found = completed.value();
        if (found == null) {
            throw new IllegalArgumentException("no " + switch (request.kind()) {
                case EVALUATE -> "computed key";
                case CHECK -> "check";
                case CALL -> "function";
            } + " has the path " + path);
        }
        if (parameters.get() != request.arguments().size()) {
            throw new IllegalArgumentException("the function " + path + " takes " + parameters + " arguments, not "
                    + request.arguments().size());
        }
        final CompiledFunction function = called.get();
        if (function != null) {
            // checked here, on the calling thread, so that a call that does not fit throws before anything runs
            final List<XiniValue> adapted = CallArguments.adapt(path, function.signature().parameterTypes(),
                    request.arguments());
            // the layouts of structs and enums are read from the program, which answers outside a script
            final AtomicReference<IllegalArgumentException> misfit = new AtomicReference<>();
            outside(() -> {
                try {
                    function.check(adapted);
                } catch (final IllegalArgumentException refused) {
                    misfit.set(refused);
                }
                return Boolean.TRUE;
            });
            if (misfit.get() != null) {
                throw misfit.get();
            }
            if (notGranted.get() != null) {
                return Target.failed(path, found.isSecret(), notGranted.get());
            }
            return Target.of(path, found.isSecret(), found.isVolatile(), function, adapted);
        }
        return found;
    }

    /**
     * Refuses a call of a mutating function when the run may not write every key the function can write.
     *
     * <p>Called outside a script, because the program answers there. The grant is the {@link KeyWrites} capability of
     * the run; without it nothing may be written.
     *
     * @param function path of the mutating function
     * @return the failure naming the first key that is not granted, or the function when it names no key; {@code null}
     *         when every key is granted
     */
    @Nullable
    private ScriptFailure refusedWrite(@NotNull final XiniPath function) {
        final KeyWrites writes = this.capabilities.has(KeyWrites.class) ? this.capabilities.require(KeyWrites.class)
                : null;
        final Set<XiniPath> targets = this.program.writeTargets(function);
        if (writes == null && targets.isEmpty()) {
            return Failures.writeNotGranted(function);
        }
        for (final XiniPath key : targets) {
            if (writes == null || !writes.covers(key)) {
                return Failures.writeNotGranted(key);
            }
        }
        return null;
    }

    /**
     * Runs one target.
     *
     * @param request request of the target
     * @param target target to run
     * @param work its script
     * @param stop cancellation by the caller or by closing
     * @param first whether no target of the request has run yet
     * @return its outcome
     * @throws IllegalStateException if the evaluator is closed and nothing of the request has run yet
     */
    @NotNull
    private ScriptOutcome run(@NotNull final ExecutionRequest request, @NotNull final Target target,
                              @NotNull final Work work, @NotNull final Cancellation stop, final boolean first) {
        final EvaluationResult<RunEnvironment> opened = outside(
                () -> Objects.requireNonNull(this.program.open(request), "environment"));
        if (!(opened instanceof final EvaluationResult.Completed<RunEnvironment> completed)) {
            return ended(target, failure(target.path(), opened));
        }
        final RunEnvironment environment = Objects.requireNonNull(completed.value(), "environment");
        final ScriptLimits limits = request.limits();
        final Handover handover = new Handover(limits.deadline());
        final EvaluationResult<Ended> result;
        final RunRandom random = this.capabilities.has(GuestRandom.class)
                ? new RunRandom(this.capabilities.require(GuestRandom.class)) : null;
        try {
            result = this.evaluator.run(context -> handover.begin() ? work.end(context, environment) : Ended.nothing(),
                    Evaluator.Overrides.defaults()
                            .withLimits(limitsOf(limits))
                            .withCapabilities(this.capabilitiesOf(random))
                            .withCancellation(Cancellation.anyOf(List.of(stop, handover))));
        } catch (final IllegalStateException failure) {
            // Exceptions of the script are results. This one comes from a closed evaluator or from the cancellation of
            // the caller, whose exceptions are none of ours.
            if (first || !this.isEvaluatorClosed()) {
                throw failure;
            }
            return ended(target, Failures.cancelled(target.path()));
        } finally {
            if (random != null) {
                random.close();
            }
        }
        if (handover.giveUp()) {
            return ended(target, neverRan(target.path(), limits.deadline(), handover, result));
        }
        final EvaluationResult<ScriptOutcome> translated = outside(() -> outcome(target, result, environment));
        return translated instanceof final EvaluationResult.Completed<ScriptOutcome> finished
                ? Objects.requireNonNull(finished.value(), "outcome")
                : ended(target, failure(target.path(), translated));
    }

    /**
     * Returns the capabilities of one run: those of the executor, with the random source replaced by the view of the
     * run.
     *
     * @param random the view of the run, or {@code null} when no random source is granted
     * @return the capabilities of the run
     */
    @NotNull
    private CapabilitySet capabilitiesOf(@Nullable final RunRandom random) {
        return random == null ? this.capabilities
                : this.capabilities.toBuilder().grant(GuestRandom.class, random).build();
    }

    /**
     * Asks the evaluator whether it still accepts work.
     *
     * <p>It says so only by refusing a run. The run offered here is cancelled from the start, so it does not wait for
     * a busy thread.
     *
     * @return {@code true} if the evaluator is closed
     */
    private boolean isEvaluatorClosed() {
        try {
            final EvaluationResult<Boolean> _ = this.evaluator.run(_ -> true,
                    Evaluator.Overrides.defaults().withCancellation(() -> true));
            return false;
        } catch (final IllegalStateException _) {
            return true;
        }
    }

    /**
     * Does work of the program that belongs to no script, on the calling thread and without limits.
     *
     * <p>The evaluator is the one place that tells a used up stack, which ends the work, from a virtual machine that
     * has failed, whose error passes unchanged.
     *
     * @param <R> type of the result
     * @param work work to do
     * @return the result or the reason why there is none
     */
    @NotNull
    private static <R> EvaluationResult<R> outside(@NotNull final Supplier<R> work) {
        return OUTSIDE.run(_ -> work.get());
    }

    /**
     * Describes why work outside a script has no result.
     *
     * @param path path of the target
     * @param result result without a value
     * @return the failure
     * @throws IllegalArgumentException if the result has a value, or if its thread did not answer
     */
    @NotNull
    private static ScriptFailure failure(@NotNull final XiniPath path, @NotNull final EvaluationResult<?> result) {
        return switch (result) {
            case EvaluationResult.Aborted<?> aborted -> Failures.abort(path, aborted.abort());
            case EvaluationResult.Failed<?> failed when failed.failure() instanceof CancelledException ->
                    Failures.cancelled(path);
            case EvaluationResult.Failed<?> failed -> Failures.internal(path, failed.failure());
            case EvaluationResult.Unresponsive<?> _, EvaluationResult.Completed<?> _ ->
                    throw new IllegalArgumentException("not a failure: " + result.getClass().getName());
        };
    }

    /**
     * Translates the limits of a request.
     *
     * @param limits limits of the request
     * @return limits of the evaluator, without any output
     */
    @NotNull
    private static ExecutionLimits limitsOf(@NotNull final ScriptLimits limits) {
        return ExecutionLimits.RESTRICTIVE
                .withMaxSteps(limits.maxSteps())
                .withMaxCallDepth(limits.maxCallDepth())
                .withMaxAllocationUnits(limits.maxAllocationUnits())
                .withMaxOutputChars(0L)
                .withDeadline(limits.deadline())
                .withCheckWindow(CHECK_WINDOW);
    }

    /**
     * Describes why a script that was handed over has not begun.
     *
     * @param path path of the target
     * @param deadline deadline of the request
     * @param handover ended hand-over
     * @param result result of the evaluator
     * @return the failure
     */
    @NotNull
    private static ScriptFailure neverRan(@NotNull final XiniPath path, @NotNull final Duration deadline,
                                          @NotNull final Handover handover,
                                          @NotNull final EvaluationResult<Ended> result) {
        if (handover.isOverdue()) {
            return Failures.neverBegun(path, deadline);
        }
        return switch (result) {
            case EvaluationResult.Aborted<Ended> aborted -> Failures.abort(path, aborted.abort());
            case EvaluationResult.Unresponsive<Ended> lost when lost.reason() == AbortKind.DEADLINE ->
                    Failures.overdue(path, deadline);
            case EvaluationResult.Failed<Ended> failed -> Failures.internal(path, failed.failure());
            case EvaluationResult.Unresponsive<Ended> _, EvaluationResult.Completed<Ended> _ ->
                    Failures.cancelled(path);
        };
    }

    /**
     * Translates the result of a script that has run.
     *
     * <p>A run that completed, was aborted or failed has ended on its thread, so the environment commits what it
     * learned before the outcome is built. The thread of an unresponsive run may still be writing; its environment is
     * neither settled nor asked for its reads. The writes of a call are attached only to a value or nothing that
     * completed; every other end leaves none.
     *
     * @param target target that ran
     * @param result result of the evaluator
     * @param environment environment of the run
     * @return the outcome
     */
    @NotNull
    private static ScriptOutcome outcome(@NotNull final Target target, @NotNull final EvaluationResult<Ended> result,
                                         @NotNull final RunEnvironment environment) {
        final XiniPath path = target.path();
        if (result instanceof final EvaluationResult.Unresponsive<Ended> lost) {
            return ended(target, Failures.unresponsive(path, lost.grace()));
        }
        environment.settle();
        final ScriptOutcome outcome = switch (result) {
            case EvaluationResult.Completed<Ended> completed -> outcome(path,
                    Objects.requireNonNull(completed.value(), "value"), ScriptStats.from(completed.stats()));
            case EvaluationResult.Aborted<Ended> aborted -> ScriptOutcome.trapped(
                    Failures.abort(path, aborted.abort()), ScriptStats.from(aborted.stats()));
            case EvaluationResult.Failed<Ended> failed -> ScriptOutcome.trapped(
                    Failures.internal(path, failed.failure()), ScriptStats.from(failed.stats()));
            case EvaluationResult.Unresponsive<Ended> _ -> throw new AssertionError("handled above");
        };
        // Writes leave only with a value or nothing: a trap, an error, an abort or a failure discards them all.
        final boolean kept = result instanceof EvaluationResult.Completed<Ended>
                && (outcome instanceof ScriptOutcome.Value || outcome instanceof ScriptOutcome.Nothing);
        return finished(target, kept ? outcome.withWrites(environment.writes()) : outcome, environment.reads(),
                environment.isVolatile(), environment.isSecret());
    }

    /**
     * Translates the end of a script that was not stopped from outside.
     *
     * @param path path of the target
     * @param end how the script ended
     * @param stats counters of the run
     * @return the outcome without reads and marks
     */
    @NotNull
    private static ScriptOutcome outcome(@NotNull final XiniPath path, @NotNull final Ended end,
                                         @NotNull final ScriptStats stats) {
        if (end.trap() != null) {
            return ScriptOutcome.trapped(Failures.trap(end.trap(), path), stats);
        }
        if (end.nesting() != null) {
            return ScriptOutcome.trapped(Failures.nesting(path, end.nesting()), stats);
        }
        if (end.error() != null) {
            return ScriptOutcome.returnedError(end.error(), stats);
        }
        return end.value() == null ? ScriptOutcome.nothing(stats) : ScriptOutcome.value(end.value(), stats);
    }

    /**
     * Finishes the outcome of a target without a usable run.
     *
     * @param target target
     * @param failure its failure
     * @return the outcome
     */
    @NotNull
    private static ScriptOutcome ended(@NotNull final Target target, @NotNull final ScriptFailure failure) {
        return finished(target, ScriptOutcome.trapped(failure, ScriptStats.none()), List.of(), false, false);
    }

    /**
     * Marks an outcome with what is known about its script and masks a failure that may show a secret.
     *
     * <p>Every outcome that leaves the executor passes here.
     *
     * @param target target
     * @param outcome outcome to finish
     * @param reads paths the run has read, with repeats
     * @param volatileRead whether the run read a volatile value
     * @param secretRead whether the run read a secret value
     * @return the outcome the caller gets
     */
    @NotNull
    private static ScriptOutcome finished(@NotNull final Target target, @NotNull final ScriptOutcome outcome,
                                          @NotNull final List<XiniPath> reads, final boolean volatileRead,
                                          final boolean secretRead) {
        final boolean secret = target.isSecret() || secretRead;
        final ScriptOutcome masked = secret && outcome instanceof final ScriptOutcome.Trapped trapped
                ? ScriptOutcome.trapped(trapped.failure().redacted(), trapped.stats()) : outcome;
        // A loop that reads one key again and again has read one key.
        return masked.withReads(new LinkedHashSet<>(reads))
                .withSecret(secret).withVolatile(target.isVolatile() || volatileRead);
    }

    /**
     * Script of one target, reduced to a run inside an evaluation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Work {

        /**
         * Runs the script to its result.
         *
         * @param context execution context of the evaluation
         * @param environment environment of the run
         * @return the result
         * @throws XiniTrap if the script traps
         * @throws NestingLimitExceeded if its calls nest too deeply
         */
        @NotNull
        Ended perform(@NotNull final ExecutionContext context, @NotNull final RunEnvironment environment);

        /**
         * Runs the script and catches the two exceptions that belong to the language.
         *
         * @param context execution context of the evaluation
         * @param environment environment of the run
         * @return the result or the caught exception
         */
        @NotNull
        default Ended end(@NotNull final ExecutionContext context, @NotNull final RunEnvironment environment) {
            try {
                return this.perform(context, environment);
            } catch (final XiniTrap trap) {
                return new Ended(null, null, trap, null);
            } catch (final NestingLimitExceeded stop) {
                return new Ended(null, null, null, stop);
            }
        }
    }

    /**
     * How a script ended by itself; without any component it has no value.
     *
     * @param value value of the script
     * @param error error a function returned
     * @param trap trap that ended the script
     * @param nesting stop of calls that nest too deeply
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Ended(@Nullable XiniValue value, @Nullable XiniValue error, @Nullable XiniTrap trap,
                         @Nullable NestingLimitExceeded nesting) {

        /**
         * Returns the end of a script without a value.
         *
         * @return an end without any component
         */
        @NotNull
        private static Ended nothing() {
            return new Ended(null, null, null, null);
        }

        /**
         * Translates the result of a function.
         *
         * @param outcome result of the call
         * @return the end of the script
         */
        @NotNull
        private static Ended of(@NotNull final CallOutcome outcome) {
            return switch (outcome) {
                case CallOutcome.Value result -> new Ended(result.value(), null, null, null);
                case CallOutcome.Nothing _ -> nothing();
                case CallOutcome.ErrorValue failed -> new Ended(null, failed.error(), null, null);
            };
        }
    }

    /**
     * Target of a request after the look-up, with either its script or a failure.
     *
     * @param path path of the target
     * @param isSecret whether its outcome is secret
     * @param isVolatile whether its outcome may change between runs
     * @param work script to run, or {@code null} if the look-up failed
     * @param failure failure of the look-up, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Target(@NotNull XiniPath path, boolean isSecret, boolean isVolatile, @Nullable Work work,
                          @Nullable ScriptFailure failure) {

        /**
         * Returns the target of a key or check.
         *
         * @param path path of the target
         * @param script its script
         * @return a target to run
         */
        @NotNull
        private static Target of(@NotNull final XiniPath path, @NotNull final CompiledScript script) {
            return new Target(path, script.isSecret(), script.isVolatile(), (context, environment) -> new Ended(
                    script.evaluate(context, environment), null, null, null), null);
        }

        /**
         * Returns the target of a call.
         *
         * @param path path of the target
         * @param secret whether the results of the function are secret
         * @param changing whether the function is volatile, as the program says
         * @param function the function
         * @param arguments arguments of the call, adapted to the parameters
         * @return a target to run
         */
        @NotNull
        private static Target of(@NotNull final XiniPath path, final boolean secret, final boolean changing,
                                 @NotNull final CompiledFunction function, @NotNull final List<XiniValue> arguments) {
            return new Target(path, secret, changing, (context, environment) -> Ended.of(
                    function.call(context, environment, arguments)), null);
        }

        /**
         * Returns a target that does not run.
         *
         * @param path path of the target
         * @param secret whether the target is secret, or nobody can say that it is not
         * @param failure the failure
         * @return a failed target
         */
        @NotNull
        private static Target failed(@NotNull final XiniPath path, final boolean secret,
                                     @NotNull final ScriptFailure failure) {
            return new Target(path, secret, false, null, failure);
        }
    }
}
