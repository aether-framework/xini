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
package de.splatgames.aether.xini.isolation;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.host.XiniHostOptions;
import de.splatgames.aether.xini.host.XiniHostSource;
import de.splatgames.aether.xini.isolation.diagnostic.XiniIsolationCodes;
import de.splatgames.aether.xini.isolation.internal.CapturingFactory;
import de.splatgames.aether.xini.isolation.internal.GuestDiagnostics;
import de.splatgames.aether.xini.isolation.internal.MemoryResolver;
import de.splatgames.aether.xini.isolation.internal.OutcomeMapping;
import de.splatgames.aether.xini.isolation.wire.QuantityCatalog;
import de.splatgames.aether.xini.isolation.wire.WireExtra;
import de.splatgames.aether.xini.isolation.wire.WireFile;
import de.splatgames.aether.xini.isolation.wire.WireOutcome;
import de.splatgames.aether.xini.isolation.wire.WireValue;
import de.splatgames.aether.xini.isolation.wire.WorkerRequest;
import de.splatgames.aether.xini.isolation.wire.WorkerResponse;
import de.splatgames.aether.xini.isolation.wire.XiniWire;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.ImageFile;
import de.splatgames.aether.xini.runtime.eval.StateImage;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.TreeSet;

/**
 * Runs the scripts of a XINI configuration in a worker process, with the grants of the policy this task owns.
 *
 * <p>A host sends the files of its configuration state, the effective script mode of every file and one request; the
 * task loads those files through the facade under the identities the host loaded them with, checks that every file
 * runs with the mode the host sent, answers the request with an in-process executor and returns the outcomes. A
 * worker that could not reproduce the host's load - a file missing, a load error, another file set - fails the run
 * with {@code XINI6006}; a file whose mode the worker cannot apply fails it with {@code XINI6008}. The task never
 * reaches a file system or the network through a load: only the received files resolve. The files come in the
 * order the host's load finished them, so the root is the last. The host's load settings - profile, level, limits
 * and preprocessor symbols - come with the request and are applied to the worker's load; a setting that still
 * differs afterwards fails the run with {@code XINI6006}, and its note names the setting. The live changes
 * of the host - changed values and removed keys - come with the request as well and are part of the worker's
 * configuration from its start: scripts see one state, and the script of a changed or removed key never runs. The
 * checks of the files do not run in the worker's load; the host asks for each one it wants.
 *
 * <h2>Policy</h2>
 * A policy holds Java objects and does not travel, so the task owns it. The public constructor grants what
 * {@code ScriptPolicy.allow().build()} grants: scripts run, no host function, no clock, no randomness, no variable and
 * no write. A subclass passes its own policy - its host functions and grants - to the protected constructor; its class
 * is the task class the host names, and it needs a public no-argument constructor of its own.
 *
 * <h2>Time</h2>
 * The deadline of the request's limits bounds each evaluation, measured from its start, and ends it with the code it
 * has in process. Loading the files takes nothing from it. The whole run, load included, is bounded by the wall time
 * of the isolation, and the host ends a worker that exceeds it.
 *
 * <h2>Extra answers</h2>
 * After the request, the task evaluates in one more round the computed keys that a memoisable outcome read and that
 * the request did not ask for, and the keys those read in turn, and returns their values beside the outcomes. A host
 * may keep them for the state it asked about, so that a later read of such a key needs no round trip. A key whose
 * evaluation fails or runs out of its budget is left out, and so are all further ones once their paths and values
 * reach {@value #MAX_EXTRA_WEIGHT} characters, so that the round never makes the answer too large to send. The round
 * uses at most half of the time the run has left after the request was answered.
 *
 * <h2>Reads</h2>
 * An answer reports the paths the script of its own key read, not those behind the computed keys it read. A host uses
 * them to find the keys of the round above, never to decide what a later change reaches.
 *
 * <h2>Diagnostics</h2>
 * A trapped outcome carries the index of its diagnostic in the run's diagnostics. Its labels point into the sources
 * the host sent; a secret outcome carries its redacted failure.
 *
 * <h2>Thread safety</h2>
 * Stateless apart from the policy; nothing is kept between runs. The process framework calls {@link #run} on one
 * thread at a time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public class XiniWorkerTask implements IsolatedTask<WorkerRequest, WorkerResponse> {

    /**
     * The least wall time that must be left for the round that adds the values the answers read.
     */
    private static final Duration MIN_EXTRAS = Duration.ofMillis(50);

    /**
     * The part of the time left after the request is answered that the round of extra values may use. The rest is for
     * a key that does not react to its stop at once and for sending the answer, so the round never costs the answer.
     */
    private static final int EXTRAS_SHARE = 2;

    /**
     * Parts of a run's time, all but one of which several targets of one request may use; the last one is for the
     * answer.
     */
    private static final int TARGETS_PARTS = 4;

    /**
     * The most characters the extra values and the paths they read may take together, far below what one message holds.
     */
    private static final int MAX_EXTRA_WEIGHT = 4_194_304;

    /**
     * Policy every run of this task grants.
     */
    @NotNull
    private final ScriptPolicy policy;

    /**
     * The most computed keys a run evaluates beside the request.
     */
    private final int maxExtras;

    /**
     * Creates a task that runs scripts and grants nothing else.
     */
    public XiniWorkerTask() {
        this(ScriptPolicy.allow().build());
    }

    /**
     * Creates a task with the policy of a subclass.
     *
     * @param policy the policy every run grants
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    protected XiniWorkerTask(@NotNull final ScriptPolicy policy) {
        this(policy, ExecutionRequest.MAX_TARGETS);
    }

    /**
     * Creates a task with a policy and its own bound on the keys evaluated beside a request.
     *
     * @param policy the policy every run grants
     * @param maxExtras the most computed keys a run evaluates beside the request
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    XiniWorkerTask(@NotNull final ScriptPolicy policy, final int maxExtras) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.maxExtras = maxExtras;
    }

    /**
     * Returns the policy every run grants.
     *
     * @return the policy
     */
    @NotNull
    public final ScriptPolicy policy() {
        return this.policy;
    }

    /**
     * Returns the request codec of the protocol.
     *
     * @return {@link XiniWire#REQUEST}
     */
    @NotNull
    @Override
    public final JsonCodec<WorkerRequest> inputCodec() {
        return XiniWire.REQUEST;
    }

    /**
     * Returns the response codec of the protocol.
     *
     * @return {@link XiniWire#RESPONSE}
     */
    @NotNull
    @Override
    public final JsonCodec<WorkerResponse> outputCodec() {
        return XiniWire.RESPONSE;
    }

    /**
     * Loads the received files and answers the request.
     *
     * <p>A subclass may override it, for example to log. The host checks every answer against its own state,
     * so an override cannot place a value in the host's configuration that the state does not admit.
     *
     * @param request the request and the files of the host's state
     * @param context the run's sources, cancellation and diagnostics
     * @return one outcome per target in request order, and the extra answers
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public WorkerResponse run(@NotNull final WorkerRequest request, @NotNull final TaskContext context) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(context, "context");
        final long begun = System.nanoTime();
        final List<WireFile> files = request.files();
        if (files.isEmpty()) {
            return reject(context, XiniIsolationCodes.ANSWER_REJECTED);
        }
        final Map<ResourceId, SourceText> texts = new LinkedHashMap<>();
        final Map<ResourceId, SourceUnit> sent = new HashMap<>();
        for (final WireFile file : files) {
            final SourceUnit unit;
            try {
                unit = context.source(file.key());
            } catch (final IllegalArgumentException missing) {
                return reject(context, XiniIsolationCodes.ANSWER_REJECTED);
            }
            texts.put(file.resource(), unit.text());
            sent.put(file.resource(), unit);
        }
        final CapturingFactory capture = new CapturingFactory();
        try {
            return this.answer(request, context, files, sent, new MemoryResolver(texts), capture, begun);
        } finally {
            capture.close();
        }
    }

    /**
     * Loads the files, checks them against the request and answers it.
     *
     * @param request the request
     * @param context the run's context
     * @param files the files of the request in the order the load finished them, the root last
     * @param sent task sources by host identity
     * @param resolver resolver over the received texts
     * @param capture factory that keeps the load's executor
     * @param begun {@link System#nanoTime()} at the start of the run
     * @return the response
     */
    @NotNull
    private WorkerResponse answer(@NotNull final WorkerRequest request, @NotNull final TaskContext context,
                                  @NotNull final List<WireFile> files, @NotNull final Map<ResourceId, SourceUnit> sent,
                                  @NotNull final MemoryResolver resolver, @NotNull final CapturingFactory capture,
                                  final long begun) {
        final XiniLoader loader;
        try {
            loader = Xini.loader()
                    .scripts(this.policy)
                    .executor(capture)
                    .host(XiniHostOptions.none().cancelWhen(context.cancellation()::isCancelled)
                            .settings(request.settings())
                            .live(types -> request.resolveChanges(QuantityCatalog.of(types), context.cancellation()),
                                    request.removed()))
                    .build();
        } catch (final IllegalArgumentException | IllegalStateException unusable) {
            return reject(context, XiniIsolationCodes.ANSWER_REJECTED, "the host's load settings cannot be applied");
        }
        final XiniLoadResult loaded;
        try {
            loaded = loader.tryLoad(XiniHostSource.of(resolver, files.getLast().resource().canonical()));
        } catch (final JsonDecodeException | IllegalArgumentException malformed) {
            return reject(context, XiniIsolationCodes.ANSWER_REJECTED, "the host's live changes cannot be applied");
        }
        final ExecutorSetup setup = capture.setup();
        final ScriptExecutor executor = capture.executor();
        final XiniConfig config = loaded.configOrNull();
        if (config == null || setup == null || executor == null) {
            return reject(context, XiniIsolationCodes.ANSWER_REJECTED);
        }
        final StateImage image = setup.program().image();
        if (image == null || image.files().size() != files.size()) {
            return reject(context, XiniIsolationCodes.ANSWER_REJECTED);
        }
        final String differing = differing(request.settings(), image.settings());
        if (differing != null) {
            return reject(context, XiniIsolationCodes.ANSWER_REJECTED,
                    "the worker's load setting '" + differing + "' differs from the host's");
        }
        final Map<SourceId, SourceUnit> relocation = new HashMap<>();
        for (int index = 0; index < files.size(); index++) {
            final ImageFile own = image.files().get(index);
            final WireFile file = files.get(index);
            if (!own.resource().equals(file.resource())) {
                return reject(context, XiniIsolationCodes.ANSWER_REJECTED);
            }
            if (own.mode() != file.mode()) {
                return reject(context, XiniIsolationCodes.MODES_NOT_APPLICABLE);
            }
            relocation.put(own.unit().id(), Objects.requireNonNull(sent.get(file.resource()), "sent"));
        }
        final QuantityCatalog catalog = QuantityCatalog.of(image.quantityTypes());
        final ExecutionRequest execution;
        try {
            execution = request.toExecutionRequest(catalog, context.cancellation());
        } catch (final JsonDecodeException malformed) {
            return reject(context, XiniIsolationCodes.ANSWER_REJECTED);
        }
        final ExecutionResponse response = each(executor, execution, begun
                        + context.deadline().dividedBy(TARGETS_PARTS).multipliedBy(TARGETS_PARTS - 1L).toNanos(),
                target -> OutcomeMapping.isSecret(setup.program(), execution.kind(), target));
        final Map<XiniPath, ScriptOutcome> evaluated = this.evaluateReads(execution, response, image, executor,
                context.deadline().minusNanos(System.nanoTime() - begun).dividedBy(EXTRAS_SHARE));
        final List<WireExtra> extras = new ArrayList<>(evaluated.size());
        final List<WireOutcome> outcomes = new ArrayList<>(response.outcomes().size());
        try {
            for (final ScriptOutcome outcome : response.outcomes()) {
                outcomes.add(encode(outcome, catalog, context, relocation));
            }
        } catch (final IllegalArgumentException unencodable) {
            return reject(context, XiniIsolationCodes.ANSWER_REJECTED);
        }
        long weight = 0;
        for (final Map.Entry<XiniPath, ScriptOutcome> entry : evaluated.entrySet()) {
            final WireExtra extra = extra(entry.getKey(), entry.getValue(), catalog);
            if (extra != null) {
                weight += weight(extra);
                if (weight > MAX_EXTRA_WEIGHT) {
                    break;
                }
                extras.add(extra);
            }
        }
        return WorkerResponse.of(outcomes, extras);
    }

    /**
     * Executes a request one target at a time.
     *
     * <p>The executor of a load answers one target per request, as the host's reads ask; a request of the host that
     * carries several targets, and the extras the worker adds, are split here and answered in their order. Each part
     * keeps the request's limits, overlay and cancellation. A request with several targets ends before its run does, so
     * that the finished answers reach the host: no target gets more time than is left, and a target whose turn does
     * not come fails with {@code XINI3015}.
     *
     * @param executor the load's executor
     * @param execution the request
     * @param end {@link System#nanoTime()} at which the last of several targets ends
     * @param secret whether a target's script is secret
     * @return one outcome per target, in request order
     * @throws IllegalStateException for several targets of a call, which a request cannot have
     */
    @NotNull
    static ExecutionResponse each(@NotNull final ScriptExecutor executor, @NotNull final ExecutionRequest execution,
                                  final long end, @NotNull final Predicate<? super XiniPath> secret) {
        if (execution.targets().size() == 1) {
            return executor.execute(execution);
        }
        // Splitting keeps only the kind, limits, overlay and cancellation; a call also has arguments.
        if (execution.kind() == ExecutionRequest.Kind.CALL) {
            throw new IllegalStateException("a call has one target");
        }
        final List<ScriptOutcome> outcomes = new ArrayList<>(execution.targets().size());
        final ScriptLimits limits = execution.limits();
        for (final XiniPath target : execution.targets()) {
            final Duration left = Duration.ofNanos(end - System.nanoTime());
            if (!left.isPositive()) {
                outcomes.add(ScriptOutcome.trapped(ScriptFailure.of(XiniRuntimeCodes.DEADLINE,
                        Diagnostic.builder(XiniRuntimeCodes.DEADLINE,
                                Message.text(XiniRuntimeCodes.DEADLINE.summary())).build()), ScriptStats.none())
                        .withSecret(secret.test(target)));
                continue;
            }
            final ExecutionRequest single = execution.kind() == ExecutionRequest.Kind.CHECK
                    ? ExecutionRequest.check(List.of(target))
                    : ExecutionRequest.evaluate(target);
            outcomes.add(executor.execute(single.withLimits(left.compareTo(limits.deadline()) < 0
                            ? limits.withDeadline(left) : limits).withOverlay(execution.overlay())
                    .withCancellation(execution.cancellation())).single());
        }
        return ExecutionResponse.of(outcomes);
    }

    /**
     * Encodes one outcome; a trapped one reports its diagnostic first.
     *
     * @param outcome the outcome
     * @param catalog quantity declarations of the load
     * @param context the run's context
     * @param relocation task sources by source of the worker's load
     * @return the wire outcome
     * @throws IllegalArgumentException if the outcome cannot cross the boundary
     */
    @NotNull
    private static WireOutcome encode(@NotNull final ScriptOutcome outcome, @NotNull final QuantityCatalog catalog,
                                      @NotNull final TaskContext context,
                                      @NotNull final Map<SourceId, SourceUnit> relocation) {
        if (!(outcome instanceof final ScriptOutcome.Trapped trapped)) {
            return WireOutcome.of(outcome, catalog, -1);
        }
        final ScriptFailure failure = outcome.isSecret() ? trapped.failure().redacted() : trapped.failure();
        final Diagnostic moved = GuestDiagnostics.relocate(failure.diagnostic(), relocation);
        context.diagnostics().emit(moved);
        return WireOutcome.of(outcome, catalog, context.diagnostics().snapshot().all().indexOf(moved));
    }

    /**
     * Evaluates the computed keys that memoisable outcomes read and the request did not ask for, and the keys those
     * read in turn, until none is left or a bound stops the round.
     *
     * <p>The round stops at {@code maxExtras} keys, when less than {@link #MIN_EXTRAS} of its time is left, on a
     * cancellation and when a key's evaluation throws; the time left is measured again before every key. A key of a
     * file whose scripts do not run is no computed key of the executor and has no script to evaluate; it is left out
     * and the round goes on.
     *
     * @param execution the answered request
     * @param response its response
     * @param image the state of the worker's load
     * @param executor the load's executor
     * @param remaining time the round may use; it does not start when that is spent and gives no key more than is left
     * @return the outcome of every key the round evaluated, in evaluation order
     */
    @NotNull
    private Map<XiniPath, ScriptOutcome> evaluateReads(@NotNull final ExecutionRequest execution,
                                                       @NotNull final ExecutionResponse response,
                                                       @NotNull final StateImage image,
                                                       @NotNull final ScriptExecutor executor,
                                                       @NotNull final Duration remaining) {
        final long end = System.nanoTime() + remaining.toNanos();
        final Set<XiniPath> seen = new HashSet<>(execution.targets());
        final Deque<XiniPath> queue = new ArrayDeque<>();
        for (final ScriptOutcome outcome : response.outcomes()) {
            enqueue(outcome, image, seen, queue);
        }
        final Map<XiniPath, ScriptOutcome> evaluated = new LinkedHashMap<>();
        while (!queue.isEmpty() && evaluated.size() < this.maxExtras) {
            final Duration left = Duration.ofNanos(end - System.nanoTime());
            if (execution.cancellation().isCancelled() || left.compareTo(MIN_EXTRAS) < 0) {
                break;
            }
            final XiniPath key = queue.poll();
            final Duration budget = left.compareTo(execution.limits().deadline()) < 0 ? left
                    : execution.limits().deadline();
            final ScriptOutcome outcome;
            try {
                outcome = executor.execute(ExecutionRequest.evaluate(key)
                        .withLimits(execution.limits().withDeadline(budget))
                        .withOverlay(execution.overlay())
                        .withCancellation(execution.cancellation())).single();
            } catch (final IllegalArgumentException notRunnable) {
                // a key of a file whose scripts do not run has no script to evaluate; the host answers it
                continue;
            } catch (final RuntimeException failed) {
                // what was answered stays answered
                break;
            }
            evaluated.put(key, outcome);
            enqueue(outcome, image, seen, queue);
        }
        return evaluated;
    }

    /**
     * Queues the computed keys a memoisable outcome read and that were not queued or asked before.
     *
     * @param outcome the outcome
     * @param image the state of the worker's load
     * @param seen the keys asked or queued so far
     * @param queue receives the keys to evaluate
     */
    private static void enqueue(@NotNull final ScriptOutcome outcome, @NotNull final StateImage image,
                                @NotNull final Set<XiniPath> seen, @NotNull final Deque<XiniPath> queue) {
        if (!outcome.isMemoisable()) {
            return;
        }
        for (final XiniPath read : outcome.reads()) {
            if (image.computedKeys().contains(read) && seen.add(read)) {
                queue.add(read);
            }
        }
    }

    /**
     * Keeps one extra answer when it is a memoisable value or nothing that can cross the boundary.
     *
     * @param key the evaluated key
     * @param outcome its outcome
     * @param catalog quantity declarations of the load
     * @return the extra answer, or {@code null} to leave the key out
     */
    @Nullable
    private static WireExtra extra(@NotNull final XiniPath key, @NotNull final ScriptOutcome outcome,
                                   @NotNull final QuantityCatalog catalog) {
        final boolean answered = outcome instanceof ScriptOutcome.Value || outcome instanceof ScriptOutcome.Nothing;
        if (!answered || !outcome.isMemoisable() || !outcome.writes().isEmpty()) {
            return null;
        }
        try {
            return new WireExtra(key, WireOutcome.of(outcome, catalog, -1));
        } catch (final IllegalArgumentException unencodable) {
            return null;
        }
    }

    /**
     * Estimates how much an extra answer adds to the response.
     *
     * @param extra the extra answer
     * @return the characters of its value and of the paths it read
     */
    private static long weight(@NotNull final WireExtra extra) {
        final WireValue value = extra.outcome().value();
        long weight = value == null ? 0 : Json.write(XiniWire.VALUE.encode(value)).length();
        for (final XiniPath read : extra.outcome().reads()) {
            weight += read.toString().length();
        }
        return weight;
    }

    /**
     * Names the first setting whose value differs between the host's load and the worker's.
     *
     * <p>A host that sent no settings asks for none to be checked.
     *
     * @param host settings the host sent
     * @param own settings of the worker's load
     * @return the first differing name in name order, or {@code null} if all agree
     */
    @Nullable
    private static String differing(@NotNull final Map<String, String> host, @NotNull final Map<String, String> own) {
        if (host.isEmpty()) {
            return null;
        }
        final Set<String> names = new TreeSet<>(host.keySet());
        names.addAll(own.keySet());
        for (final String name : names) {
            if (!Objects.equals(host.get(name), own.get(name))) {
                return name;
            }
        }
        return null;
    }

    /**
     * Fails the run with one coded diagnostic.
     *
     * @param context the run's context
     * @param code the code
     * @return never returns normally
     */
    @NotNull
    private static WorkerResponse reject(@NotNull final TaskContext context, @NotNull final XiniIsolationCodes code) {
        context.diagnostics().emit(Diagnostic.builder(code, code.message()).build());
        return context.fail();
    }

    /**
     * Fails the run with one coded diagnostic and a note that says why.
     *
     * @param context the run's context
     * @param code the code
     * @param note the reason, naming no value
     * @return never returns normally
     */
    @NotNull
    private static WorkerResponse reject(@NotNull final TaskContext context, @NotNull final XiniIsolationCodes code,
                                         @NotNull final String note) {
        context.diagnostics().emit(Diagnostic.builder(code, code.message()).note(note).build());
        return context.fail();
    }
}
