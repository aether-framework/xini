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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.internal.CallerInterrupt;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Memo cells of the computed keys of one published state of a configuration.
 *
 * <p>A computed key is evaluated the first time it is read, by the host or by another script, and never before. Its
 * value, or its deterministic failure, is kept in a {@link ComputedCell} together with the paths its evaluation read,
 * and every later read is answered from the cell without running anything. A change of the configuration publishes a
 * new state: {@link #derive(ConfigurationView, Collection)} keeps the cells that no changed path reaches, directly or
 * through other cells, and drops the others, which the next read evaluates again. {@link #renew(ConfigurationView)}
 * keeps none, for an executor whose reads are not complete.
 *
 * <h2>Usage</h2>
 * The program's {@link ScriptProgram#open(ExecutionRequest)} delegates to
 * {@link #open(ScriptProgram, ExecutionRequest)}, and every request goes through
 * {@link #run(ScriptExecutor, ExecutionRequest)}:
 *
 * <pre>{@code
 * ComputedCells cells = ComputedCells.create(view);
 * ExecutionResponse first = cells.run(executor, ExecutionRequest.evaluate(XiniPath.parse("pool.free")));
 * ComputedCells next = cells.derive(nextView, List.of(XiniPath.parse("pool.current")));
 * }</pre>
 *
 * <h2>What is kept</h2>
 * <ul>
 *   <li>A value, or the absence of an optional value.</li>
 *   <li>A value trap, in the cell that raised it and in every cell it passed on its way out, each with its own reads
 *       and a key chain that starts with its own key; {@code XINI3018} counts as a value trap.</li>
 *   <li>A completed value is kept and served to any later request without charge, whatever limits that request
 *       carries.</li>
 * </ul>
 * Never kept: a limit trap (steps, call depth, allocation, output), because whether it occurs depends on the limits of
 * the request, and so neither in the cell of the host request nor in any cell of its chain; a deadline, a
 * cancellation, an exhausted native stack ({@code XINI3017}), an unresponsive evaluation, an internal failure
 * ({@code XINI3026}), a volatile result and a result of a request with an overlay. The cells that completed before a
 * limit was met are kept. A nested read of a cell that holds the failure of a host request evaluates the key again,
 * under the budget of the reader.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use. {@link #settled(XiniPath)} never blocks. Evaluations of a configuration, of this state and
 * of every state derived from it, take one evaluation lock in turn; the calling thread holds it while the executor runs
 * the target, and the results of nested reads are committed on that thread after the run ended. A wait for the lock
 * ends with the request's deadline ({@code XINI3015}), or under an executor with a
 * {@linkplain ScriptExecutor#requestBoundOrNull() bound of its own} with that bound ({@code XINI3027}), or with its
 * cancellation ({@code XINI3016}); none is kept. A run of an old state commits into the old state only.
 *
 * <h2>Memory</h2>
 * Cells are never evicted: a state holds at most one cell per definition of a computed key, each value bounded by the
 * allocation limit and each read set by the paths of the load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigurationView
 * @see EvaluationLog
 */
@ApiStatus.Experimental
public final class ComputedCells {

    /**
     * Longest single wait for the evaluation lock before the cancellation is looked at again.
     */
    private static final long LOCK_POLL_NANOS = TimeUnit.MILLISECONDS.toNanos(10L);

    /**
     * Data of this state.
     */
    @NotNull
    private final ConfigurationView view;

    /**
     * Evaluation lock of the configuration, shared by every derived state.
     */
    @NotNull
    private final ReentrantLock lock;

    /**
     * Counters of the configuration, shared by every derived state.
     */
    @NotNull
    private final EvaluationLog log;

    /**
     * Settled cells of this state.
     */
    @NotNull
    private final ConcurrentHashMap<CellKey, ComputedCell> cells;

    /**
     * The program that last opened an environment of this state, which knows the secrecy of a script.
     */
    @Nullable
    private volatile ScriptProgram program;

    /**
     * Creates a state.
     *
     * @param view data of the state
     * @param lock evaluation lock of the configuration
     * @param log counters of the configuration
     * @param cells settled cells, owned by the new state
     */
    private ComputedCells(@NotNull final ConfigurationView view, @NotNull final ReentrantLock lock,
                          @NotNull final EvaluationLog log,
                          @NotNull final ConcurrentHashMap<CellKey, ComputedCell> cells) {
        this.view = view;
        this.lock = lock;
        this.log = log;
        this.cells = cells;
    }

    /**
     * Creates the empty cells of the first state of a configuration.
     *
     * <p>Two configurations created this way share nothing.
     *
     * @param view data of the state
     * @return cells with no settled entry, a new lock and a new log
     * @throws NullPointerException if {@code view} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static ComputedCells create(@NotNull final ConfigurationView view) {
        return new ComputedCells(Objects.requireNonNull(view, "view"), new ReentrantLock(), new EvaluationLog(),
                new ConcurrentHashMap<>());
    }

    /**
     * Reports whether the winning definition of a key has a settled cell.
     *
     * <p>The cells themselves are not a view for callers: a secret cell holds the real value.
     *
     * @param key path of a key
     * @return {@code true} if the key is computed and settled in this state
     * @throws NullPointerException if {@code key} is {@code null}
     */
    public boolean isSettled(@NotNull final XiniPath key) {
        return this.settled(key) != null;
    }

    /**
     * Returns the settled cell of the winning definition of a key.
     *
     * @param key path of a key
     * @return the cell, or {@code null} if the key is not computed or not settled in this state
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Nullable
    ComputedCell settled(@NotNull final XiniPath key) {
        final ConfigurationView.Entry entry = this.view.entry(Objects.requireNonNull(key, "key"));
        return entry == null || !entry.isComputed() ? null : this.cells.get(new CellKey(key, entry.file()));
    }

    /**
     * Runs a request against this state.
     *
     * <p>A computed key of an {@code EVALUATE} request that is settled is answered from its cell without calling the
     * executor; the outcome has the cell's reads and secrecy, no counters, and a secret failure stays masked. Every
     * other target takes the evaluation lock, looks again, and is executed alone; a memoisable outcome of an
     * {@code EVALUATE} target is kept. Checks and calls go through here too, so their nested reads are committed under
     * the lock. A request with an overlay runs each target under the overlay and neither reads nor keeps a cell; an
     * overlay value whose type differs from the data it replaces is rejected before anything runs.
     *
     * @param executor executor whose program opens its environments with {@link #open(ScriptProgram, ExecutionRequest)}
     * @param request request to run
     * @return one outcome per target, in the order of the request
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the calling thread is running an evaluation of this configuration already
     * @throws IllegalArgumentException if the executor rejects the request, or an overlay value has another type than
     *         the data it replaces
     */
    @NotNull
    @Blocking
    public ExecutionResponse run(@NotNull final ScriptExecutor executor, @NotNull final ExecutionRequest request) {
        Objects.requireNonNull(executor, "executor");
        Objects.requireNonNull(request, "request");
        if (this.lock.isHeldByCurrentThread()) {
            throw new IllegalStateException("an evaluation of this configuration is already running on this thread");
        }
        if (!request.overlay().isEmpty()) {
            this.checkOverlay(request);
            final List<ScriptOutcome> overlaid = new ArrayList<>(request.targets().size());
            for (final XiniPath target : request.targets()) {
                overlaid.add(executor.execute(alone(request, target)).single());
            }
            return ExecutionResponse.of(overlaid);
        }
        final List<ScriptOutcome> outcomes = new ArrayList<>(request.targets().size());
        for (final XiniPath target : request.targets()) {
            outcomes.add(this.run(executor, request, target));
        }
        return ExecutionResponse.of(outcomes);
    }

    /**
     * Rejects an overlay that replaces a data key by a value of another type, before anything is evaluated.
     *
     * @param request request with an overlay
     * @throws IllegalArgumentException naming the key and the type its data have
     */
    private void checkOverlay(@NotNull final ExecutionRequest request) {
        for (final Map.Entry<XiniPath, XiniValue> replaced : request.overlay().entrySet()) {
            final ConfigurationView.Entry entry = this.view.entry(replaced.getKey());
            final XiniValue given = replaced.getValue();
            if (entry == null || entry.isComputed() || entry.payload() == null
                    || given.kind() == XiniValueKind.SCRIPT) {
                continue;
            }
            final XiniValue declared = entry.payload();
            final boolean sameKind = given.kind() == declared.kind();
            final boolean sameType = given.isAdaptable() || declared.isAdaptable()
                    || given.type().equals(declared.type());
            if (!sameKind || !sameType) {
                throw new IllegalArgumentException("overlay value of `" + replaced.getKey() + "` must be of type "
                        + declared.type().name() + ", not " + given.type().name());
            }
        }
    }

    /**
     * Opens the environment of one target of a request.
     *
     * <p>{@link ScriptProgram#open(ExecutionRequest)} of the program that belongs to this state delegates here. The
     * environment settles nested results only if the calling thread holds the evaluation lock, as it does under
     * {@link #run(ScriptExecutor, ExecutionRequest)}.
     *
     * @param program program whose scripts the environment evaluates for nested reads
     * @param request request with exactly one target
     * @return a new environment
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the request has more than one target
     */
    @NotNull
    public RunEnvironment open(@NotNull final ScriptProgram program, @NotNull final ExecutionRequest request) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(request, "request");
        if (request.targets().size() != 1) {
            throw new IllegalArgumentException("the cells open one environment per target, run requests through"
                    + " ComputedCells.run");
        }
        this.program = program;
        return new CellEnvironment(this, program, request, this.lock.isHeldByCurrentThread());
    }

    /**
     * Derives the cells of the next state of the configuration.
     *
     * <p>A cell is dropped if its own path changed or it read a changed path, and then, transitively, every cell that
     * read a dropped cell's path; these are the cells {@link #readersOf} names. The other cells are carried over. The
     * lock and the log are shared with this state; the cells are not, so a run of this state that commits later never
     * reaches the new state. Nothing runs.
     *
     * @param next data of the next state
     * @param changed paths of changed keys and of sections whose members changed
     * @return the cells of the next state
     * @throws NullPointerException if an argument is {@code null} or {@code changed} holds {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public ComputedCells derive(@NotNull final ConfigurationView next, @NotNull final Collection<XiniPath> changed) {
        Objects.requireNonNull(next, "next");
        final Map<CellKey, ComputedCell> old = new HashMap<>(this.cells);
        old.keySet().removeAll(reach(old, changed));
        return new ComputedCells(next, this.lock, this.log, new ConcurrentHashMap<>(old));
    }

    /**
     * Derives the cells of a state whose files were saved: the same values, read from other files.
     *
     * <p>Every cell stays, except those that listed a section whose keys or sections now come in another order, and the
     * cells that read those. A key that was added live is listed behind the keys of the files; once saved, it is listed
     * where it stands in its file. Nothing runs.
     *
     * @param next data of the saved files
     * @return the cells of the next state
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ComputedCells carry(@NotNull final ConfigurationView next) {
        Objects.requireNonNull(next, "next");
        final Set<XiniPath> read = new HashSet<>();
        for (final ComputedCell cell : this.cells.values()) {
            read.addAll(cell.reads());
        }
        read.removeIf(path -> this.view.keys(path).equals(next.keys(path))
                && this.view.sections(path).equals(next.sections(path)));
        return this.derive(next, read);
    }

    /**
     * Derives the cells of the next state without any settled cell.
     *
     * <p>This is the step for an executor that does not report every read
     * ({@link ScriptExecutor#reportsReads()}): what its evaluations depend on is not known, so nothing is carried over.
     * The lock and the log are shared with this state. Nothing runs.
     *
     * @param next data of the next state
     * @return the cells of the next state, none settled
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ComputedCells renew(@NotNull final ConfigurationView next) {
        return new ComputedCells(Objects.requireNonNull(next, "next"), this.lock, this.log, new ConcurrentHashMap<>());
    }

    /**
     * Names the settled cells that a change of some paths reaches.
     *
     * <p>A cell is reached if its own path is among {@code changed} or it read such a path, and then, transitively, if
     * it read the path of a reached cell. These are exactly the cells {@link #derive} drops for the same paths. A cell
     * that is not settled records no reads and is never named. Nothing runs and nothing is dropped.
     *
     * @param changed paths of changed keys and of sections whose members changed
     * @return the paths of the reached cells, without order
     * @throws NullPointerException if {@code changed} is {@code null} or holds {@code null}
     */
    @NotNull
    public @Unmodifiable Set<XiniPath> readersOf(@NotNull final Collection<XiniPath> changed) {
        final Set<XiniPath> readers = new HashSet<>();
        for (final CellKey key : reach(this.cells, changed)) {
            readers.add(key.path());
        }
        return Set.copyOf(readers);
    }

    /**
     * Returns the settled cells that a change of some paths reaches.
     *
     * <p>A cell is reached if its own path is one of {@code changed} or it read one of them, and then, transitively, if
     * it read the path of a reached cell. {@link #derive(ConfigurationView, Collection)} drops exactly these cells.
     *
     * @param changed changed paths
     * @return the keys of the reached cells
     * @throws NullPointerException if {@code changed} or one of its paths is {@code null}
     */
    @NotNull
    Set<CellKey> dependants(@NotNull final Collection<XiniPath> changed) {
        return this.dependants(changed, Map.of());
    }

    /**
     * Returns the cells that a change of some paths reaches, among the settled cells and the pending results of a run.
     *
     * <p>A pending result replaces the settled cell of the same key, as it does for the run's own reads.
     *
     * @param changed changed paths
     * @param pending results a run keeps but has not settled yet
     * @return the keys of the reached cells
     * @throws NullPointerException if an argument or one of the changed paths is {@code null}
     */
    @NotNull
    Set<CellKey> dependants(@NotNull final Collection<XiniPath> changed,
                            @NotNull final Map<CellKey, ComputedCell> pending) {
        final Map<CellKey, ComputedCell> all = new HashMap<>(this.cells);
        all.putAll(pending);
        return reach(all, changed);
    }

    /**
     * Walks the reverse index of some cells from changed paths: the one walk behind
     * {@link #derive(ConfigurationView, Collection)} and {@link #dependants(Collection, Map)}.
     *
     * @param cells cells by key
     * @param changed changed paths
     * @return the keys of the cells whose path changed or that read a reached path, transitively
     * @throws NullPointerException if {@code changed} or one of its paths is {@code null}
     */
    @NotNull
    private static Set<CellKey> reach(@NotNull final Map<CellKey, ComputedCell> cells,
                                      @NotNull final Collection<XiniPath> changed) {
        final Map<XiniPath, List<CellKey>> readers = new HashMap<>();
        for (final Map.Entry<CellKey, ComputedCell> entry : cells.entrySet()) {
            readers.computeIfAbsent(entry.getKey().path(), _ -> new ArrayList<>()).add(entry.getKey());
            for (final XiniPath read : entry.getValue().reads()) {
                readers.computeIfAbsent(read, _ -> new ArrayList<>()).add(entry.getKey());
            }
        }
        final Deque<XiniPath> work = new ArrayDeque<>();
        for (final XiniPath path : changed) {
            work.add(Objects.requireNonNull(path, "changed path"));
        }
        final Set<XiniPath> seen = new HashSet<>();
        final Set<CellKey> reached = new HashSet<>();
        while (!work.isEmpty()) {
            final XiniPath path = work.poll();
            if (seen.add(path)) {
                for (final CellKey key : readers.getOrDefault(path, List.of())) {
                    if (reached.add(key)) {
                        work.add(key.path());
                    }
                }
            }
        }
        return reached;
    }

    /**
     * Returns the counters of the configuration.
     *
     * @return the log, shared by every state derived from the same first state
     */
    @NotNull
    public EvaluationLog log() {
        return this.log;
    }

    /**
     * Returns the data of this state.
     *
     * @return the view
     */
    @NotNull
    public ConfigurationView view() {
        return this.view;
    }

    /**
     * Returns a settled cell by its key.
     *
     * @param key path and defining file
     * @return the cell, or {@code null}
     */
    @Nullable
    ComputedCell cell(@NotNull final CellKey key) {
        return this.cells.get(key);
    }

    /**
     * Commits the results of nested evaluations; called with the evaluation lock held.
     *
     * @param settled results by cell
     */
    void commit(@NotNull final Map<CellKey, ComputedCell> settled) {
        this.cells.putAll(settled);
    }

    /**
     * Runs one target without an overlay.
     *
     * @param executor executor of the program
     * @param request whole request
     * @param target target to run
     * @return its outcome
     */
    @NotNull
    private ScriptOutcome run(@NotNull final ScriptExecutor executor, @NotNull final ExecutionRequest request,
                              @NotNull final XiniPath target) {
        final boolean evaluate = request.kind() == ExecutionRequest.Kind.EVALUATE;
        final ScriptOutcome early = evaluate ? this.answer(target) : null;
        if (early != null) {
            return early;
        }
        final ScriptFailure refused = this.acquire(executor, request, target);
        if (refused != null) {
            final boolean secret = this.isSecret(request.kind(), target);
            return ScriptOutcome.trapped(secret ? refused.redacted() : refused, ScriptStats.none()).withSecret(secret);
        }
        try {
            final ScriptOutcome late = evaluate ? this.answer(target) : null;
            if (late != null) {
                return late;
            }
            final ScriptOutcome outcome = executor.execute(alone(request, target)).single();
            if (evaluate && isKept(outcome)) {
                this.keep(target, outcome);
            }
            return outcome;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Answers a key from its settled cell.
     *
     * @param target path of the key
     * @return the outcome, or {@code null} if the key is not settled
     */
    @Nullable
    private ScriptOutcome answer(@NotNull final XiniPath target) {
        final ComputedCell cell = this.settled(target);
        if (cell == null) {
            return null;
        }
        this.log.hit(target);
        final ScriptOutcome outcome = switch (cell) {
            case ComputedCell.Value value -> value.value() == null ? ScriptOutcome.nothing(ScriptStats.none())
                    : ScriptOutcome.value(value.value(), ScriptStats.none());
            case ComputedCell.Failed failed -> ScriptOutcome.trapped(failed.outcome().failure(), ScriptStats.none());
        };
        return outcome.withReads(cell.reads()).withSecret(cell.isSecret());
    }

    /**
     * Reports whether an outcome may be kept: a value, an absent value, or a trap that does not depend on the limits
     * of the request. A failure of a step, depth, allocation or output limit is never memoisable, because the next
     * request may run under other limits.
     *
     * @param outcome outcome of a run
     * @return {@code true} if a cell may keep it
     */
    private static boolean isKept(@NotNull final ScriptOutcome outcome) {
        return outcome.isMemoisable();
    }

    /**
     * Keeps the outcome of a host request in the cell of the key's winning definition.
     *
     * @param target path of the key
     * @param outcome memoisable outcome
     */
    private void keep(@NotNull final XiniPath target, @NotNull final ScriptOutcome outcome) {
        final ConfigurationView.Entry entry = this.view.entry(target);
        if (entry == null || !entry.isComputed()) {
            return;
        }
        final Set<XiniPath> reads = Set.copyOf(outcome.reads());
        final ComputedCell cell = switch (outcome) {
            case ScriptOutcome.Value value -> new ComputedCell.Value(value.value(), reads, outcome.isSecret());
            case ScriptOutcome.Nothing _ -> new ComputedCell.Value(null, reads, outcome.isSecret());
            case ScriptOutcome.Trapped trapped -> new ComputedCell.Failed(trapped, null, reads, outcome.isSecret());
            case ScriptOutcome.ReturnedError _ -> null;
        };
        if (cell != null) {
            this.cells.put(new CellKey(target, entry.file()), cell);
        }
    }

    /**
     * Waits for the evaluation lock, at most as long as the request of another thread may hold it and only while it is
     * not cancelled.
     *
     * <p>An interrupt of the waiting thread ends the wait like a cancellation and stays set.
     *
     * @param executor executor whose requests hold the lock
     * @param request request with the deadline and the cancellation
     * @param target target that waits
     * @return {@code null} once the lock is held, or the failure that ended the wait
     */
    @Nullable
    private ScriptFailure acquire(@NotNull final ScriptExecutor executor, @NotNull final ExecutionRequest request,
                                  @NotNull final XiniPath target) {
        if (this.lock.tryLock()) {
            return null;
        }
        final Duration bound = executor.requestBoundOrNull();
        final Duration deadline = request.limits().deadline();
        final long budget = nanos(bound == null ? deadline : bound);
        final long start = System.nanoTime();
        final CallerInterrupt interrupt = new CallerInterrupt();
        while (true) {
            if (request.cancellation().isCancelled() || interrupt.observe()) {
                return Failures.cancelled(target);
            }
            final long left = budget - (System.nanoTime() - start);
            if (left <= 0L) {
                return bound == null ? Failures.lockWait(target, deadline) : Failures.heldUp(target, bound);
            }
            try {
                if (this.lock.tryLock(Math.min(left, LOCK_POLL_NANOS), TimeUnit.NANOSECONDS)) {
                    return null;
                }
            } catch (final InterruptedException _) {
                // The wait cleared the status; the caller keeps it, as after every other cancelled request.
                interrupt.remember();
                interrupt.restore();
                return Failures.cancelled(target);
            }
        }
    }

    /**
     * Reports whether the outcome of a target that never ran must be masked.
     *
     * @param kind kind of the request
     * @param target target
     * @return {@code true} for a secret key, a function, whose secrecy only the program knows, and an unknown key
     */
    private boolean isSecret(@NotNull final ExecutionRequest.Kind kind, @NotNull final XiniPath target) {
        return switch (kind) {
            case EVALUATE -> {
                final ConfigurationView.Entry entry = this.view.entry(target);
                yield entry == null || entry.secret() || this.isSecretScript(target);
            }
            case CHECK -> false;
            case CALL -> true;
        };
    }

    /**
     * Reports whether the script of a key is secret by what it reads, which only the program knows.
     *
     * @param target path of the key
     * @return {@code true} if it is, or if the program has not been seen or cannot tell
     */
    private boolean isSecretScript(@NotNull final XiniPath target) {
        final ScriptProgram known = this.program;
        if (known == null) {
            return true;
        }
        try {
            final CompiledScript script = known.computed(target);
            return script == null || script.isSecret();
        } catch (final RuntimeException _) {
            return true;
        }
    }

    /**
     * Returns the request for one of its targets.
     *
     * @param request whole request without an overlay
     * @param target one of its targets
     * @return the request itself if it has one target, otherwise a copy with only {@code target}
     */
    @NotNull
    private static ExecutionRequest alone(@NotNull final ExecutionRequest request, @NotNull final XiniPath target) {
        if (request.targets().size() == 1) {
            return request;
        }
        final ExecutionRequest single = switch (request.kind()) {
            case EVALUATE -> ExecutionRequest.evaluate(target);
            case CHECK -> ExecutionRequest.check(List.of(target));
            case CALL -> ExecutionRequest.call(target, request.arguments());
        };
        return single.withLimits(request.limits()).withCancellation(request.cancellation())
                .withOverlay(request.overlay());
    }

    /**
     * Converts a duration to nanoseconds without overflow.
     *
     * @param duration positive duration
     * @return its nanoseconds, at most {@link Long#MAX_VALUE}
     */
    private static long nanos(@NotNull final Duration duration) {
        try {
            return duration.toNanos();
        } catch (final ArithmeticException tooLong) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Describes the cells.
     *
     * @return the number of settled cells
     */
    @NotNull
    @Override
    public String toString() {
        return "ComputedCells[settled=" + this.cells.size() + ']';
    }

    /**
     * Identity of a cell: the path of a key and the file of the definition.
     *
     * @param path path of the key
     * @param file file of the definition, or {@code null} for a target the view does not know
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CellKey(@NotNull XiniPath path, @Nullable ResourceId file) {
    }
}
