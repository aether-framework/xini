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
package de.splatgames.aether.xini.isolation.internal;

import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.xini.isolation.diagnostic.XiniIsolationCodes;
import de.splatgames.aether.xini.isolation.wire.QuantityCatalog;
import de.splatgames.aether.xini.isolation.wire.WireFile;
import de.splatgames.aether.xini.isolation.wire.WorkerRequest;
import de.splatgames.aether.xini.isolation.wire.WorkerResponse;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.ImageFile;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.eval.StateImage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Answers the requests of one load in a worker process.
 *
 * <p>Every request ships the image of the program's current state: its files, its live changes, its quantity types and
 * its load settings. The worker makes the live changes part of the state it loads; the overlay of a request, the
 * writes of a script that still runs, travels on its own. The answer is checked against the host's state before any
 * outcome is returned; a run that gives no answer becomes one trapped outcome per target through {@link
 * OutcomeMapping}. A program without an image answers every target with {@code XINI6007}.
 *
 * <p>The executor keeps the answers of one image: computed values the worker sent beside a request, and memoisable
 * answers of requests without an overlay of their own. An evaluation whose targets are all kept answers without a
 * round trip; a new image replaces what was kept. Nothing is carried from one image to the next: the executor does not
 * {@linkplain #reportsReads() report its reads}, so the configuration evaluates again and runs every check after a
 * change. A kept answer is given to a later request whatever limits that request carries, as a computed value kept in
 * process is. A request for a key that is not kept costs one worker task, which loads and compiles the files again, so
 * reading many computed keys one by one grows faster than their number. A round that also evaluates the other keys
 * runs inside the first request, which therefore returns up to one wall time later than its own answer.
 *
 * <h2>Thread safety</h2>
 * Thread-safe. Requests run side by side; the kept answers are guarded by the executor's lock, which is never held
 * while a request waits for its worker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IsolatedExecutor implements ScriptExecutor {

    /**
     * Stands for a run that failed without a result: a closed or saturated pool.
     */
    @NotNull
    private static final IsolationResult<WorkerResponse> ENDED =
            new IsolationResult.WorkerFailed<>(WorkerFailure.EXITED, "", "");

    /**
     * The part of the wall time one key may take in a round that evaluates keys nobody asked for.
     */
    private static final int BONUS_SHARE = 8;

    /**
     * Sends one prepared request to a worker.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Port {

        /**
         * Submits one request.
         *
         * @param request the request
         * @param options its options, sources included
         * @param sources the map that owns the sources
         * @param cancellation the caller's cancellation
         * @return the pending result
         * @throws IllegalStateException if the pool is closed
         * @throws IllegalArgumentException if the request cannot be sent
         */
        @NotNull
        CompletableFuture<IsolationResult<WorkerResponse>> submit(@NotNull final WorkerRequest request,
                                                                  @NotNull final TaskOptions options,
                                                                  @NotNull final SourceMap sources,
                                                                  @NotNull final Cancellation cancellation);
    }

    /**
     * The program whose state this executor answers for.
     */
    @NotNull
    private final ScriptProgram program;

    /**
     * Where requests go.
     */
    @NotNull
    private final Port port;

    /**
     * The wall time one worker run may take.
     */
    @NotNull
    private final Duration wallTime;

    /**
     * How long a caller waits for a run, start included.
     */
    @NotNull
    private final Duration bound;

    /**
     * Whether the first evaluation of an image evaluates every computed key.
     */
    private final boolean evaluateAll;

    /**
     * The image whose answers are kept, or {@code null} before the first request.
     */
    @Nullable
    private StateImage kept;

    /**
     * The kept answers of {@link #kept}.
     */
    @NotNull
    private Map<XiniPath, ScriptOutcome> answers = new HashMap<>();

    /**
     * Whether every computed key of {@link #kept} was sent once.
     */
    private boolean sentAll;

    /**
     * Creates an executor.
     *
     * @param program the program whose state it answers for
     * @param port where requests go
     * @param wallTime the wall time one worker run may take
     * @param bound how long a caller waits for a run, start included
     * @param evaluateAll whether the first evaluation of an image evaluates every computed key
     * @throws NullPointerException if an argument is {@code null}
     */
    public IsolatedExecutor(@NotNull final ScriptProgram program, @NotNull final Port port,
                            @NotNull final Duration wallTime, @NotNull final Duration bound,
                            final boolean evaluateAll) {
        this.program = Objects.requireNonNull(program, "program");
        this.port = Objects.requireNonNull(port, "port");
        this.wallTime = Objects.requireNonNull(wallTime, "wallTime");
        this.bound = Objects.requireNonNull(bound, "bound");
        this.evaluateAll = evaluateAll;
    }

    /**
     * Answers one request in a worker.
     *
     * @param request the request
     * @return one outcome per target, in request order
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Override
    public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
        Objects.requireNonNull(request, "request");
        final StateImage image = this.program.image();
        if (image == null) {
            return ExecutionResponse.of(this.marked(request,
                    OutcomeMapping.worker(request, XiniIsolationCodes.STATE_NOT_SHIPPABLE, null)));
        }
        final boolean keepable = request.kind() == ExecutionRequest.Kind.EVALUATE && request.overlay().isEmpty();
        final boolean bonus;
        synchronized (this) {
            if (!isKept(this.kept, image)) {
                this.kept = image;
                this.answers = new HashMap<>();
                this.sentAll = false;
            }
            if (keepable) {
                final List<ScriptOutcome> known = new ArrayList<>(request.targets().size());
                for (final XiniPath target : request.targets()) {
                    final ScriptOutcome outcome = this.answers.get(target);
                    if (outcome == null) {
                        break;
                    }
                    known.add(outcome);
                }
                if (known.size() == request.targets().size()) {
                    return ExecutionResponse.of(known);
                }
            }
            bonus = keepable && this.evaluateAll && !this.sentAll;
            if (bonus) {
                this.sentAll = true;
            }
        }
        // A request holds at most MAX_TARGETS targets, so it goes to the worker as it is: kind, arguments and overlay.
        final ResponseValidator.Answer answer = this.send(request, image, this.wallTime, this.bound);
        final List<ScriptOutcome> outcomes = this.marked(request, answer.outcomes());
        if (keepable) {
            this.keep(image, request.targets(), new ResponseValidator.Answer(outcomes, answer.extras()));
        }
        if (bonus) {
            this.evaluateRest(request, image);
        }
        return ExecutionResponse.of(outcomes);
    }

    /**
     * Marks the outcomes of secret targets, also those the host made itself for a run that gave no answer.
     *
     * @param request the request
     * @param outcomes one outcome per target
     * @return the outcomes, those of secret targets marked secret
     * @since 0.2.0
     */
    @NotNull
    private List<ScriptOutcome> marked(@NotNull final ExecutionRequest request,
                                       @NotNull final List<ScriptOutcome> outcomes) {
        final List<ScriptOutcome> marked = new ArrayList<>(outcomes.size());
        for (int index = 0; index < outcomes.size(); index++) {
            final ScriptOutcome outcome = outcomes.get(index);
            marked.add(OutcomeMapping.isSecret(this.program, request.kind(), request.targets().get(index))
                    ? outcome.withSecret(true) : outcome);
        }
        return marked;
    }

    /**
     * Evaluates the other computed keys of an image after the caller's own targets were answered.
     *
     * <p>The caller's answer never depends on this round: it ran before, in rounds of its own. The keys go to the
     * worker in rounds with a short deadline per key, and all rounds together take one wall time at most. A round ends
     * before its time does and answers what it finished, which is kept; a key that is slow, fails or was not reached
     * only stays out of the kept answers, and a later request for it runs on its own. The caller waits for the rounds:
     * the configuration evaluates nothing else meanwhile. A caller that cancelled gets no
     * further round. A computed key of a file whose scripts do not run has no script and is not asked for: asking would
     * fail the round of its chunk.
     *
     * @param request the caller's request, whose limits and cancellation the rounds share
     * @param image the image the caller's request ran against
     */
    private void evaluateRest(@NotNull final ExecutionRequest request, @NotNull final StateImage image) {
        final Set<XiniPath> rest = new LinkedHashSet<>(image.computedKeys());
        rest.removeAll(request.targets());
        rest.removeIf(key -> this.program.computed(key) == null);
        final List<XiniPath> keys = List.copyOf(rest);
        final ScriptLimits limits = request.limits();
        final Duration quick = this.wallTime.dividedBy(BONUS_SHARE);
        final Duration deadline = quick.isPositive() && quick.compareTo(limits.deadline()) < 0 ? quick
                : limits.deadline();
        final long begun = System.nanoTime();
        for (int from = 0; from < keys.size() && !request.cancellation().isCancelled();
             from += ExecutionRequest.MAX_TARGETS) {
            final Duration left = this.wallTime.minusNanos(System.nanoTime() - begun);
            if (from > 0 && left.compareTo(quick) < 0) {
                return;
            }
            final List<XiniPath> chunk = keys.subList(from, Math.min(keys.size(), from + ExecutionRequest.MAX_TARGETS));
            final ExecutionRequest part = ExecutionRequest.evaluate(chunk)
                    .withLimits(limits.withDeadline(deadline)).withCancellation(request.cancellation());
            this.keep(image, chunk, this.send(part, image, left, left));
        }
    }

    /**
     * Reports that the reads of an answer are not complete.
     *
     * <p>An answer names what the script of its own key read, as the worker reports it. The computed keys behind it
     * were evaluated in the worker and have no cell in the host, so what they read stays unknown there.
     *
     * @return {@code false}
     */
    @Override
    public boolean reportsReads() {
        return false;
    }

    /**
     * Returns the longest time one request with one target takes: the start of a worker, its run, and the rounds that
     * evaluate every key.
     *
     * @return the bound of a caller's wait, with one wall time more if this executor evaluates every key
     */
    @NotNull
    @Override
    public Duration requestBoundOrNull() {
        return this.evaluateAll ? this.bound.plus(this.wallTime) : this.bound;
    }

    /**
     * Does nothing: the pool belongs to the factory, and its owner closes it.
     */
    @Override
    public void close() {
        // The executors of one factory share its pool; closing one must not end the others.
    }

    /**
     * Names the executor without naming a path or a value.
     *
     * @return for example {@code IsolatedExecutor[evaluateAll=false]}
     */
    @NotNull
    @Override
    public String toString() {
        return "IsolatedExecutor[evaluateAll=" + this.evaluateAll + ']';
    }

    /**
     * Tells whether an image is the one whose answers are kept; images compare by identity.
     *
     * @param kept the kept image, or {@code null}
     * @param image the image of the state
     * @return whether both are the same instance
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean isKept(@Nullable final StateImage kept, @NotNull final StateImage image) {
        return kept == image;
    }

    /**
     * Tells whether an answer may be kept for later requests of the same image.
     *
     * <p>A value, an absent value and a returned error are facts of the state. A trap is not kept: it may come from the
     * worker, the clock or the budget of one run, and a later request for the key runs again.
     *
     * @param outcome the outcome
     * @return whether it is a memoisable value, nothing or returned error
     */
    private static boolean isKeepable(@NotNull final ScriptOutcome outcome) {
        return outcome.isMemoisable() && !(outcome instanceof ScriptOutcome.Trapped);
    }

    /**
     * Tells whether a result stands for a run that failed without one.
     *
     * @param result the result, or {@code null}
     * @return whether it is {@link #ENDED}
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean isEnded(@Nullable final IsolationResult<WorkerResponse> result) {
        return result == ENDED;
    }

    /**
     * Keeps the memoisable answers of one round and its extra values, if the image is still the kept one.
     *
     * @param image the image the round answered for
     * @param targets the round's targets
     * @param answer the round's answer
     */
    private synchronized void keep(@NotNull final StateImage image, @NotNull final List<XiniPath> targets,
                                   @NotNull final ResponseValidator.Answer answer) {
        if (!isKept(this.kept, image)) {
            return;
        }
        for (int index = 0; index < targets.size(); index++) {
            final ScriptOutcome outcome = answer.outcomes().get(index);
            if (isKeepable(outcome)) {
                this.answers.put(targets.get(index), outcome);
            }
        }
        for (final Map.Entry<XiniPath, ScriptOutcome> extra : answer.extras().entrySet()) {
            if (isKeepable(extra.getValue())) {
                this.answers.putIfAbsent(extra.getKey(), extra.getValue());
            }
        }
    }

    /**
     * Sends one request and checks its answer.
     *
     * @param request the request, at most {@link ExecutionRequest#MAX_TARGETS} targets
     * @param image the image of the state
     * @param time the wall time of the run
     * @param wait how long to wait for the run
     * @return the checked answer, or the mapped failure of every target
     */
    @NotNull
    private ResponseValidator.Answer send(@NotNull final ExecutionRequest request, @NotNull final StateImage image,
                                          @NotNull final Duration time, @NotNull final Duration wait) {
        final List<ImageFile> files = image.files();
        if (files.isEmpty()) {
            return failed(request, XiniIsolationCodes.STATE_NOT_SHIPPABLE);
        }
        final SourceMap sources = files.getFirst().unit().map();
        final List<WireFile> wireFiles = new ArrayList<>(files.size());
        TaskOptions options = TaskOptions.defaults();
        for (int index = 0; index < files.size(); index++) {
            final ImageFile file = files.get(index);
            if (file.unit().map() != sources) {
                return failed(request, XiniIsolationCodes.STATE_NOT_SHIPPABLE);
            }
            final String key = "f" + index;
            wireFiles.add(new WireFile(key, file.resource(), file.mode()));
            options = options.withSource(key, file.unit());
        }
        final QuantityCatalog catalog;
        final WorkerRequest sent;
        try {
            catalog = QuantityCatalog.of(image.quantityTypes());
            sent = WorkerRequest.of(request, wireFiles, catalog).withSettings(image.settings())
                    .withChanges(image.changes(), catalog).withRemoved(image.removed());
        } catch (final IllegalArgumentException notShippable) {
            return failed(request, XiniIsolationCodes.STATE_NOT_SHIPPABLE);
        }
        final CompletableFuture<IsolationResult<WorkerResponse>> pending;
        try (CancellationSource abandon = CancellationSource.linkedTo(request.cancellation())) {
            try {
                pending = this.port.submit(sent, options(options, request.limits(), time), sources,
                        abandon.token());
            } catch (final IllegalArgumentException notShippable) {
                return failed(request, XiniIsolationCodes.STATE_NOT_SHIPPABLE);
            } catch (final IllegalStateException | RejectedExecutionException refused) {
                return failed(request, XiniIsolationCodes.WORKER_ENDED);
            }
            return this.finish(request, image, sent, catalog, pending, abandon, wait);
        }
    }

    /**
     * Waits for one submitted run and checks its answer.
     *
     * @param request the request
     * @param image the image of the state
     * @param sent the request as it went to the worker
     * @param catalog the quantity catalog of the state
     * @param pending the pending result
     * @param abandon cancelled when the caller stops waiting, so the worker's run ends as well
     * @param wait how long to wait for the run
     * @return the checked answer, or the mapped failure of every target
     */
    @NotNull
    private ResponseValidator.Answer finish(@NotNull final ExecutionRequest request, @NotNull final StateImage image,
                                            @NotNull final WorkerRequest sent, @NotNull final QuantityCatalog catalog,
                                            @NotNull final CompletableFuture<IsolationResult<WorkerResponse>> pending,
                                            @NotNull final CancellationSource abandon, @NotNull final Duration wait) {
        final IsolationResult<WorkerResponse> result = await(pending, abandon, wait);
        if (isEnded(result)) {
            return failed(request, XiniIsolationCodes.WORKER_ENDED);
        }
        if (result == null) {
            return new ResponseValidator.Answer(OutcomeMapping.limit(request, HardLimit.WALL_TIME,
                    "no answer arrived within " + wait), Map.of());
        }
        if (!(result instanceof final IsolationResult.Completed<WorkerResponse> completed)) {
            return new ResponseValidator.Answer(OutcomeMapping.unanswered(result, request), Map.of());
        }
        final ResponseValidator.Answer answer = ResponseValidator.validate(request, sent, completed.value(),
                completed.diagnostics().all(), catalog, this.program, image);
        return answer == null ? failed(request, XiniIsolationCodes.ANSWER_REJECTED) : answer;
    }

    /**
     * Completes the options of one run: bound, budget and codes.
     *
     * <p>The bound of the run is the wall time less the margin that stops the worker, never the deadline of the
     * scripts. The run also decodes the request and loads the files, which takes as long as the files and the machine
     * ask for; the worker's executor measures the scripts' deadline from the start of each evaluation.
     *
     * @param options the options with the sources
     * @param limits the request's limits
     * @param time the wall time of the run
     * @return the options
     */
    @NotNull
    private static TaskOptions options(@NotNull final TaskOptions options, @NotNull final ScriptLimits limits,
                                       @NotNull final Duration time) {
        final Duration ceiling = time.minus(IsolationProtocol.DEADLINE_MARGIN);
        return options.withDeadline(ceiling.isPositive() ? ceiling : time)
                .withBudget(IsolationBudget.defaults()
                        .withSteps(limits.maxSteps())
                        .withCallDepth(limits.maxCallDepth())
                        .withAllocationUnits(limits.maxAllocationUnits())
                        .withOutputChars(limits.maxLength()))
                .withCodes(HostCodes.registry());
    }

    /**
     * Waits for the result of one run within the bound.
     *
     * @param pending the pending result
     * @param abandon cancelled when the wait ends without a result, which tells the worker to stop
     * @param wait how long to wait
     * @return the result, {@link #ENDED} if the run failed without a result, or {@code null} if none arrived within
     *         the bound
     */
    @Nullable
    private static IsolationResult<WorkerResponse> await(
            @NotNull final CompletableFuture<IsolationResult<WorkerResponse>> pending,
            @NotNull final CancellationSource abandon, @NotNull final Duration wait) {
        try {
            return pending.get(wait.toMillis(), TimeUnit.MILLISECONDS);
        } catch (final TimeoutException late) {
            abandon.cancel();
            pending.cancel(true);
            return null;
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            abandon.cancel();
            pending.cancel(true);
            return new IsolationResult.Cancelled<>();
        } catch (final ExecutionException | CancellationException failed) {
            // A closed or saturated pool fails the future; its message names nothing a host needs.
            return ENDED;
        }
    }

    /**
     * Answers every target with one failure of the worker.
     *
     * @param request the request
     * @param code the code
     * @return the answer
     */
    @NotNull
    private static ResponseValidator.Answer failed(@NotNull final ExecutionRequest request,
                                                   @NotNull final XiniIsolationCodes code) {
        return new ResponseValidator.Answer(OutcomeMapping.worker(request, code, null), Map.of());
    }
}
