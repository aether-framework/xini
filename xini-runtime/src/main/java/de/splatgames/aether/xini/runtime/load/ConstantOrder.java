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

package de.splatgames.aether.xini.runtime.load;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.nodes.runtime.CallDepthExceeded;
import de.splatgames.aether.nodes.runtime.DeadlineExceeded;
import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.EvaluationCancelled;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.GuestStackTrace;
import de.splatgames.aether.nodes.runtime.OutputLimitExceeded;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.nodes.runtime.ThunkCycleDetected;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.secret.MessageMasking;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.backend.ActiveLevels;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.runtime.compile.ClosureBackend;
import de.splatgames.aether.xini.runtime.compile.CompiledConstant;
import de.splatgames.aether.xini.runtime.diagnostic.NestingLimitExceeded;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.script.check.TypeChecker;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Evaluates the constants of a load in the order of their dependencies.
 *
 * <p>The constants are taken in file order from the analysed files of the load. Each one is compiled by a backend of
 * its own and evaluated on the evaluator of the load, within its limits. A constant that names another constant that
 * has no value yet, directly or through a function, stops its compilation with {@link QuerySource.Pending}; the named
 * constant is evaluated first and the asker compiled again. Every constant is pushed at most once, so a load of
 * {@code n} constants takes at most {@code 2n} compilations. The backend is thrown away after every attempt, because a
 * compilation that stops halfway may leave functions half linked.
 *
 * <p>A constant that traps or exceeds a limit is reported with {@code XINI3024}, its trap and its calls. A constant
 * that names a failed one is not evaluated; it is reported with {@code XINI3024} and a note that names the failed
 * constant. A cycle, which the checker reports, leaves its constants without a value. Both make the load fail. Every
 * constant has a budget of its own, so the order of the constants never decides whether one of them exceeds a limit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConstantOrder {

    /**
     * Number of steps after which a running constant looks for a stop.
     */
    private static final int CHECK_WINDOW = 1_024;

    /**
     * The load.
     */
    @NotNull
    private final LoadKey load;

    /**
     * The source that keeps the carriers, bound for the preparation by the caller.
     */
    @NotNull
    private final QuerySource source;

    /**
     * The evaluator that runs the constants.
     */
    @NotNull
    private final Evaluator evaluator;

    /**
     * Limits of every constant.
     */
    @NotNull
    private final ScriptLimits limits;

    /**
     * Failures reported so far.
     */
    @NotNull
    private final List<Diagnostic> failures = new ArrayList<>();

    /**
     * Constants that have no value and will get none.
     */
    @NotNull
    private final Set<XiniSymbol.Item> failed = new HashSet<>();

    /**
     * Steps used by all constants so far.
     */
    private long steps;

    /**
     * Creates the order of one preparation.
     *
     * @param load the load
     * @param source the source, bound for the preparation
     * @param evaluator the evaluator that runs the constants
     * @param limits limits of every constant
     */
    private ConstantOrder(@NotNull final LoadKey load, @NotNull final QuerySource source,
                          @NotNull final Evaluator evaluator, @NotNull final ScriptLimits limits) {
        this.load = load;
        this.source = source;
        this.evaluator = evaluator;
        this.limits = limits;
    }

    /**
     * Evaluates every constant of a load whose script check found no error.
     *
     * @param queries evaluator of the load, called outside every provider
     * @param load the load
     * @param source the source, bound for the preparation; it keeps every carrier
     * @param evaluator the evaluator that runs the constants
     * @param limits limits of every constant
     * @return what the preparation found
     */
    @NotNull
    static Outcome evaluate(@NotNull final QueryEvaluator queries, @NotNull final LoadKey load,
                            @NotNull final QuerySource source, @NotNull final Evaluator evaluator,
                            @NotNull final ScriptLimits limits) {
        final ConstantOrder order = new ConstantOrder(load, source, evaluator, limits);
        for (final XiniSymbol.Item constant : constants(queries, load)) {
            order.settle(queries, constant);
        }
        return new Outcome(List.copyOf(order.failures), !order.failed.isEmpty(), order.steps);
    }

    /**
     * Lists the accepted constants of the analysed files of a load.
     *
     * @param queries evaluator of the load
     * @param load the load
     * @return the constants in file order
     */
    @NotNull
    private static List<XiniSymbol.Item> constants(@NotNull final QueryEvaluator queries,
                                                   @NotNull final LoadKey load) {
        final List<XiniSymbol.Item> constants = new ArrayList<>();
        for (final ResourceId file : queries.get(XiniScriptQueries.SCOPES, load).analysedFiles()) {
            final ScriptItems items = queries.get(XiniScriptQueries.SCRIPT_ITEMS, new FileKey(load, file));
            for (final ScriptItems.Declaration declaration : items.declarations()) {
                if (declaration.isAccepted() && declaration.symbol().kind() == ItemKind.CONST) {
                    constants.add(declaration.symbol());
                }
            }
        }
        return constants;
    }

    /**
     * Evaluates one constant and, first, every constant it needs.
     *
     * @param queries evaluator of the load
     * @param first the constant
     */
    private void settle(@NotNull final QueryEvaluator queries, @NotNull final XiniSymbol.Item first) {
        if (this.source.isKept(first) || this.failed.contains(first)) {
            return;
        }
        final Deque<XiniSymbol.Item> stack = new ArrayDeque<>();
        final Set<XiniSymbol.Item> active = new HashSet<>();
        stack.push(first);
        active.add(first);
        while (!stack.isEmpty()) {
            final XiniSymbol.Item constant = stack.peek();
            final XiniSymbol.Item needed = this.attempt(queries, constant);
            if (needed == null) {
                stack.pop();
                active.remove(constant);
            } else if (this.failed.contains(needed) || active.contains(needed)) {
                // a cycle was reported by the checker; a constant that needs a failed one is reported with a note
                if (this.failed.contains(needed)) {
                    this.failDependent(queries, constant, needed);
                } else {
                    this.failed.add(constant);
                }
                stack.pop();
                active.remove(constant);
            } else {
                stack.push(needed);
                active.add(needed);
            }
        }
    }

    /**
     * Compiles and evaluates one constant.
     *
     * @param queries evaluator of the load
     * @param constant the constant
     * @return the constant it needs first, or {@code null} once it has a value or has failed
     */
    @Nullable
    private XiniSymbol.Item attempt(@NotNull final QueryEvaluator queries, @NotNull final XiniSymbol.Item constant) {
        final CheckedBody initializer = queries.get(XiniScriptQueries.CONSTANT_BODY,
                new ItemRef(new FileKey(this.load, constant.file()), constant.name().text()));
        final CompiledConstant compiled;
        try {
            compiled = ClosureBackend.create(this.source).compileConstant(initializer);
        } catch (final QuerySource.Pending pending) {
            return pending.constant();
        }
        final ConstantEnvironment environment = new ConstantEnvironment(this.limits.maxLength());
        final EvaluationResult<Object> result = this.evaluator.run(context -> run(compiled, context, environment),
                Evaluator.Overrides.defaults().withLimits(limitsOf(this.limits)));
        switch (result) {
            case final EvaluationResult.Completed<Object> completed -> {
                this.steps += completed.stats().steps();
                final Object value = completed.value();
                if (value instanceof final Stop stop) {
                    this.fail(constant, mark(queries, constant, initializer), stop.text(), stop.stack());
                } else if (value != null) {
                    this.source.keep(constant, value);
                } else {
                    this.fail(constant, mark(queries, constant, initializer), "the initializer has no value", null);
                }
            }
            case final EvaluationResult.Aborted<Object> aborted -> {
                this.steps += aborted.stats().steps();
                this.fail(constant, mark(queries, constant, initializer), describe(aborted.abort()),
                        aborted.abort().guestStackTrace());
            }
            case final EvaluationResult.Failed<Object> failure -> {
                this.steps += failure.stats().steps();
                this.fail(constant, mark(queries, constant, initializer),
                        "internal error " + failure.failure().getClass().getSimpleName(), null);
            }
            case final EvaluationResult.Unresponsive<Object> _ ->
                    this.fail(constant, mark(queries, constant, initializer),
                            describe(XiniRuntimeCodes.DEADLINE), null);
        }
        return null;
    }

    /**
     * Evaluates a compiled constant and turns a trap into a value, so the evaluator reports only its own stops.
     *
     * @param compiled the constant
     * @param context the context of the run
     * @param environment the environment of the run
     * @return the carrier, or a {@link Stop}
     */
    @NotNull
    private static Object run(@NotNull final CompiledConstant compiled, @NotNull final ExecutionContext context,
                              @NotNull final ConstantEnvironment environment) {
        try {
            return compiled.evaluate(context, environment);
        } catch (final XiniTrap trap) {
            return new Stop(trap.code().spec().id() + ' ' + trap.trapMessage().toPlainString(), trap.guestStack());
        } catch (final NestingLimitExceeded stop) {
            return new Stop(describe(XiniRuntimeCodes.NATIVE_STACK_EXHAUSTED), stop.guestStack());
        }
    }

    /**
     * Records a constant that cannot be evaluated because a constant it needs has failed.
     *
     * @param queries evaluator of the load
     * @param constant the constant
     * @param needed the failed constant it needs
     */
    private void failDependent(@NotNull final QueryEvaluator queries, @NotNull final XiniSymbol.Item constant,
                               @NotNull final XiniSymbol.Item needed) {
        final CheckedBody initializer = queries.get(XiniScriptQueries.CONSTANT_BODY,
                new ItemRef(new FileKey(this.load, constant.file()), constant.name().text()));
        this.failed.add(constant);
        this.failures.add(Diagnostic.builder(XiniRuntimeCodes.CONSTANT_FAILED,
                        XiniRuntimeCodes.CONSTANT_FAILED.message(Arg.code("name", constant.name().text()),
                                Arg.text("trap", "it needs the constant `" + needed.name().text() + "`, which failed")))
                .primary(mark(queries, constant, initializer), null)
                .note("the constant `" + needed.name().text() + "` has no value, so nothing that needs it has one")
                .build());
    }

    /**
     * Places the report about a failed constant: on the initializer, or on the name of the constant where the
     * initializer is written over several lines.
     *
     * @param queries evaluator of the load
     * @param constant the constant
     * @param initializer checked initializer of the constant
     * @return the span to mark
     * @since 0.2.0
     */
    @NotNull
    private Span mark(@NotNull final QueryEvaluator queries, @NotNull final XiniSymbol.Item constant,
                      @NotNull final CheckedBody initializer) {
        final Span span = initializer.body().span();
        final FileKey file = new FileKey(this.load, constant.file());
        final String text = queries.get(XiniModelQueries.DOCUMENT, file).text();
        final String written = text.substring(span.start(), span.end());
        if (!TypeChecker.spansLines(written)
                || queries.get(MessageMasking.MARKS_KEEP_STARTS, this.load)) {
            return span;
        }
        return queries.get(XiniScriptQueries.SCRIPT_ITEMS, file)
                .declarations().stream()
                .filter(declaration -> declaration.symbol().equals(constant))
                .map(ScriptItems.Declaration::nameSpan)
                .findFirst()
                .orElse(span);
    }

    /**
     * Records a failed constant.
     *
     * @param constant the constant
     * @param initializer span of its initializer
     * @param trap description of the trap or stop
     * @param stack the calls active when it stopped, or {@code null} if none are known
     */
    private void fail(@NotNull final XiniSymbol.Item constant, @NotNull final Span initializer,
                      @NotNull final String trap, @Nullable final GuestStackTrace stack) {
        this.failed.add(constant);
        Diagnostic.Builder builder = Diagnostic.builder(XiniRuntimeCodes.CONSTANT_FAILED,
                XiniRuntimeCodes.CONSTANT_FAILED.message(Arg.code("name", constant.name().text()),
                        Arg.text("trap", trap))).primary(initializer, null);
        if (stack != null) {
            for (final TraceFrame frame : stack.toTraceFrames()) {
                builder = builder.trace(frame);
            }
        }
        this.failures.add(builder.build());
    }

    /**
     * Describes a stop of the evaluator by the code a key would trap with.
     *
     * @param abort the stop
     * @return the code and its summary
     */
    @NotNull
    private static String describe(@NotNull final EvaluationAbort abort) {
        return describe(switch (abort) {
            case final StepLimitExceeded _ -> XiniRuntimeCodes.STEP_LIMIT;
            case final CallDepthExceeded depth when depth.nativeStack() -> XiniRuntimeCodes.NATIVE_STACK_EXHAUSTED;
            case final CallDepthExceeded _ -> XiniRuntimeCodes.CALL_DEPTH_LIMIT;
            case final AllocationLimitExceeded _ -> XiniRuntimeCodes.ALLOCATION_LIMIT;
            case final OutputLimitExceeded _ -> XiniRuntimeCodes.OUTPUT_LIMIT;
            case final DeadlineExceeded _ -> XiniRuntimeCodes.DEADLINE;
            case final EvaluationCancelled _ -> XiniRuntimeCodes.CANCELLED;
            case final ThunkCycleDetected _ -> XiniRuntimeCodes.INTERNAL_FAILURE;
        });
    }

    /**
     * Describes a code by its id and summary.
     *
     * @param code the code
     * @return the description
     */
    @NotNull
    private static String describe(@NotNull final XiniRuntimeCodes code) {
        return code.spec().id() + ' ' + code.spec().summary();
    }

    /**
     * Converts the limits of a script into the limits of the evaluator, without any output.
     *
     * @param limits limits of a constant
     * @return limits of the evaluator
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
     * What a preparation found.
     *
     * @param failures {@code XINI3024} for every constant that could not be evaluated
     * @param blocked whether any constant has no value, reported or not
     * @param steps steps used by all constants
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Outcome(@NotNull @Unmodifiable List<Diagnostic> failures, boolean blocked,
                   @Range(from = 0, to = Long.MAX_VALUE) long steps) {
    }

    /**
     * A trap of a constant, carried out of the evaluator as its value.
     *
     * @param text code and message of the trap
     * @param stack the calls active when it was raised
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Stop(@NotNull String text, @NotNull GuestStackTrace stack) {
    }

    /**
     * Environment of a constant: it reads no key, so every read is a defect of the checker.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ConstantEnvironment implements ScriptEnvironment {

        /**
         * Levels of this evaluation.
         */
        @NotNull
        private final ActiveLevels levels = new ActiveLevels();

        /**
         * Longest text or collection the constant may build.
         */
        private final int maxLength;

        /**
         * Creates the environment of one evaluation.
         *
         * @param maxLength longest text or collection
         */
        ConstantEnvironment(final int maxLength) {
            this.maxLength = maxLength;
        }

        /**
         * Refuses a read, which no checked constant makes.
         *
         * @param context active context
         * @param path the path
         * @param definingFile the file, or {@code null}
         * @return never
         * @throws IllegalStateException always
         */
        @Nullable
        @Override
        public XiniValue read(@NotNull final ExecutionContext context, @NotNull final XiniPath path,
                              @Nullable final ResourceId definingFile) {
            throw new IllegalStateException("a constant reads no key");
        }

        /**
         * Returns the levels of this evaluation.
         *
         * @return the counter
         */
        @NotNull
        @Override
        public ActiveLevels levels() {
            return this.levels;
        }

        /**
         * Returns the longest text or collection the constant may build.
         *
         * @return the length
         */
        @Override
        public int maxLength() {
            return this.maxLength;
        }
    }
}
