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

package de.splatgames.aether.xini.internal.script;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.internal.state.LiveLayer;
import de.splatgames.aether.xini.internal.state.LiveReads;
import de.splatgames.aether.xini.internal.state.LiveView;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.eval.CheckVerdict;
import de.splatgames.aether.xini.runtime.eval.ComputedCells;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import de.splatgames.aether.xini.runtime.eval.EvaluationLog;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.load.LoadScripts;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Scripts of one published state: the memo cells of its computed keys, the program bound to them and the executor
 * that evaluates them.
 *
 * <p>A load whose files run no script holds {@link #NONE}, which touches nothing of the script runtime. Any other load
 * starts one state with empty cells; a change derives the next state, which keeps every cell the change did not reach,
 * and a save carries the cells over to the evaluator of the saved files. A snapshot keeps the state it was taken from,
 * so it stays consistent while the configuration moves on.
 *
 * <p>The executor is made once per load, by the factory of the host, for a hosted program that answers with the
 * program of the state that runs; every state derived from the loaded one, and the state after a save, keeps it. XINI
 * never closes it: it belongs to the owner of the factory, and an old snapshot may still evaluate through it.
 *
 * <h2>Thread safety</h2>
 * Immutable and safe for concurrent use; concurrent evaluations of one configuration are ordered by the evaluation lock
 * of its cells.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ScriptState {

    /**
     * State of a load in which no file runs scripts.
     */
    @NotNull
    public static final ScriptState NONE = new ScriptState(null, null, null, null, null, null, null, null, null,
            Map.of());

    /**
     * Scripts of the load, or {@code null} for {@link #NONE}.
     */
    @Nullable
    private final LoadScripts scripts;

    /**
     * Evaluator of the load, or {@code null} for {@link #NONE}.
     */
    @Nullable
    private final QueryEvaluator queries;

    /**
     * Memo cells of this state, or {@code null} for {@link #NONE}.
     */
    @Nullable
    private final ComputedCells cells;

    /**
     * Executor of the load, made for {@link #hosted}, or {@code null} for {@link #NONE}.
     */
    @Nullable
    private final ScriptExecutor executor;

    /**
     * Program of the cells of this state, or {@code null} for {@link #NONE}.
     */
    @Nullable
    private final ScriptProgram program;

    /**
     * Program the executor was made for, which answers with {@link #program} during a run of this state, or
     * {@code null} for {@link #NONE}.
     */
    @Nullable
    private final HostedProgram hosted;

    /**
     * Threads that run an evaluation of this state right now.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Set<Thread> evaluating = ConcurrentHashMap.newKeySet();

    /**
     * Limits of the evaluations a getter starts, or {@code null} for {@link #NONE}.
     */
    @Nullable
    private final ScriptLimits limits;

    /**
     * Data of the loaded files without live changes, or {@code null} for {@link #NONE}.
     */
    @Nullable
    private final ConfigurationView base;

    /**
     * The first error of scripts that cannot run, or {@code null} for a state that runs them or has none.
     */
    @Nullable
    private final Diagnostic broken;

    /**
     * What each check read when it last ran against this state or one it was derived from, by check path.
     */
    @NotNull
    private final @Unmodifiable Map<XiniPath, CheckRecord> checks;

    /**
     * Stores the parts of one state.
     *
     * @param scripts scripts of the load, or {@code null}
     * @param queries evaluator of the load, or {@code null}
     * @param cells memo cells, or {@code null}
     * @param executor executor of the load, or {@code null}
     * @param program program of the cells, or {@code null}
     * @param hosted program the executor was made for, or {@code null}
     * @param limits limits of the evaluations a getter starts, or {@code null}
     * @param base data of the loaded files without live changes, or {@code null}
     * @param broken first error of scripts that cannot run, or {@code null}
     * @param checks what each check read when it last ran
     */
    private ScriptState(@Nullable final LoadScripts scripts, @Nullable final QueryEvaluator queries,
                        @Nullable final ComputedCells cells, @Nullable final ScriptExecutor executor,
                        @Nullable final ScriptProgram program, @Nullable final HostedProgram hosted,
                        @Nullable final ScriptLimits limits, @Nullable final ConfigurationView base,
                        @Nullable final Diagnostic broken,
                        @NotNull final @Unmodifiable Map<XiniPath, CheckRecord> checks) {
        this.scripts = scripts;
        this.queries = queries;
        this.cells = cells;
        this.executor = executor;
        this.program = program;
        this.hosted = hosted;
        this.limits = limits;
        this.base = base;
        this.broken = broken;
        this.checks = checks;
    }

    /**
     * Starts the scripts of a freshly loaded state with empty cells.
     *
     * <p>A load with a script error or a failed constant publishes nothing, so its scripts are normally free of
     * errors. Scripts that refuse to run all the same give {@link #NONE}. Otherwise the host's factory makes the
     * executor of the load, the one call of the factory for this load.
     *
     * @param scripts scripts of the load, supplied to {@code queries} as their input
     * @param queries evaluator of the load
     * @param view data of the state
     * @param limits limits of the evaluations a getter starts
     * @param host policy and executor factory of the host
     * @return a state that runs scripts, or {@link #NONE} if the scripts of the load report errors
     * @throws NullPointerException if an argument is {@code null}
     * @throws ExecutorUnavailableException if the factory throws or returns no executor
     */
    @NotNull
    public static ScriptState start(@NotNull final LoadScripts scripts, @NotNull final QueryEvaluator queries,
                             @NotNull final ConfigurationView view, @NotNull final ScriptLimits limits,
                             @NotNull final ScriptHost host) {
        return start(scripts, queries, view, view, limits, host);
    }

    /**
     * Starts the scripts of a load whose first state already differs from its files.
     *
     * <p>The executor is made for a program that reads {@code view}, so an executor that runs a request without a
     * getter never sees the files without the live changes. A later change of the live layer starts from
     * {@code base}.
     *
     * @param scripts scripts of the load, supplied to {@code queries} as their input
     * @param queries evaluator of the load
     * @param base data of the loaded files without live changes
     * @param view data of the first state
     * @param limits limits of the evaluations a getter starts
     * @param host policy and executor factory of the host
     * @return a state that runs scripts, or {@link #NONE} if the scripts of the load report errors
     * @throws NullPointerException if an argument is {@code null}
     * @throws ExecutorUnavailableException if the factory throws or returns no executor
     */
    @NotNull
    public static ScriptState start(@NotNull final LoadScripts scripts, @NotNull final QueryEvaluator queries,
                             @NotNull final ConfigurationView base, @NotNull final ConfigurationView view,
                             @NotNull final ScriptLimits limits, @NotNull final ScriptHost host) {
        Objects.requireNonNull(scripts, "scripts");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(queries, "queries");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(host, "host");
        final ComputedCells cells = ComputedCells.create(Objects.requireNonNull(view, "view"));
        final ScriptProgram program = imaged(scripts, queries, cells, limits);
        if (program.hasErrors()) {
            return NONE;
        }
        final HostedProgram hosted = new HostedProgram(program);
        final ScriptExecutor executor;
        try {
            executor = host.open(hosted);
        } catch (final RuntimeException failure) {
            throw new ExecutorUnavailableException(failure);
        }
        return new ScriptState(scripts, queries, cells, executor, program, hosted, limits, base, null, Map.of());
    }

    /**
     * Compiles the program of some cells and lets it describe their state.
     *
     * @param scripts scripts of the load
     * @param queries evaluator of the load
     * @param cells memo cells of the state
     * @param limits script limits of the loader, part of the image
     * @return the program of the cells, able to hand out the image of their state
     */
    @NotNull
    private static ScriptProgram imaged(@NotNull final LoadScripts scripts, @NotNull final QueryEvaluator queries,
                                        @NotNull final ComputedCells cells, @NotNull final ScriptLimits limits) {
        return new ImagedProgram(scripts.program(queries, cells), scripts.load(), queries, cells.view(), limits);
    }

    /**
     * Binds a program to cells and keeps the executor of the load.
     *
     * @param scripts scripts of the load
     * @param queries evaluator of the load
     * @param cells memo cells of the state
     * @param limits limits of the evaluations a getter starts
     * @param base data of the loaded files without live changes
     * @param executor executor of the load
     * @param hosted program the executor was made for
     * @param checks what each check read when it last ran
     * @return the state, or {@link #NONE} if the scripts of the load report errors
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private static ScriptState bind(@NotNull final LoadScripts scripts, @NotNull final QueryEvaluator queries,
                                    @NotNull final ComputedCells cells, @NotNull final ScriptLimits limits,
                                    @NotNull final ConfigurationView base, @NotNull final ScriptExecutor executor,
                                    @NotNull final HostedProgram hosted,
                                    @NotNull final @Unmodifiable Map<XiniPath, CheckRecord> checks) {
        Objects.requireNonNull(scripts, "scripts");
        Objects.requireNonNull(queries, "queries");
        final ScriptProgram program = imaged(scripts, queries, cells, limits);
        if (program.hasErrors()) {
            return NONE;
        }
        return new ScriptState(scripts, queries, cells, Objects.requireNonNull(executor, "executor"), program,
                Objects.requireNonNull(hosted, "hosted"), Objects.requireNonNull(limits, "limits"),
                Objects.requireNonNull(base, "base"), null, Objects.requireNonNull(checks, "checks"));
    }

    /**
     * Runs a request of this state through the executor of the load, with the program of this state bound.
     *
     * @param request the request, with one target
     * @return the response
     * @throws IllegalStateException if this state runs no scripts or the calling thread evaluates this configuration
     *                               already
     */
    @NotNull
    private ExecutionResponse run(@NotNull final ExecutionRequest request) {
        final ComputedCells memo = this.cells;
        final ScriptExecutor running = this.executor;
        final ScriptProgram own = this.program;
        final HostedProgram shared = this.hosted;
        if (memo == null || running == null || own == null || shared == null) {
            throw new IllegalStateException("this state runs no scripts");
        }
        final ExecutionRequest tagged = request.withCancellation(new ProgramTag(own, request.cancellation()));
        final Thread thread = Thread.currentThread();
        final boolean outermost = this.evaluating.add(thread);
        try {
            return shared.with(own, () -> memo.run(running, tagged));
        } finally {
            if (outermost) {
                this.evaluating.remove(thread);
            }
        }
    }

    /**
     * Reports whether the calling thread runs an evaluation of this state, as a function of the host does that runs on
     * the thread of the evaluation.
     *
     * @return {@code true} inside an evaluation of this state on this thread
     * @since 0.2.0
     */
    public boolean isEvaluatingHere() {
        return this.evaluating.contains(Thread.currentThread());
    }

    /**
     * Creates the state of files whose scripts report errors although the files are written already.
     *
     * <p>A computed key of such a state evaluates to {@link Evaluation.Broken}: a read reports the error that a load
     * of the files reports, never that scripts are denied.
     *
     * @param error the first error of the scripts
     * @param limits limits of the evaluations a getter starts
     * @return the state
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ScriptState broken(@NotNull final Diagnostic error, @NotNull final ScriptLimits limits) {
        return new ScriptState(null, null, null, null, null, null, Objects.requireNonNull(limits, "limits"), null,
                Objects.requireNonNull(error, "error"), Map.of());
    }

    /**
     * Reports whether scripts of this state run, or fail with the error of their files.
     *
     * @return {@code false} only for {@link #NONE}
     */
    public boolean runsScripts() {
        return this.cells != null || this.broken != null;
    }

    /**
     * Reports whether the checks of this state run when the configuration changes.
     *
     * @return {@code true} for a state whose scripts run without an error; {@code false} for {@link #NONE} and for
     *         scripts that cannot run
     */
    public boolean runsChecks() {
        return this.cells != null && this.broken == null;
    }

    /**
     * Returns what a check read when it last ran.
     *
     * @param check path of a check
     * @return its record, or {@code null} if it has not run against this state or one it was derived from
     * @throws NullPointerException if {@code check} is {@code null}
     */
    @Nullable
    public CheckRecord checkRecord(@NotNull final XiniPath check) {
        return this.checks.get(Objects.requireNonNull(check, "check"));
    }

    /**
     * Returns this state with other check records and the same cells.
     *
     * @param records what each check read when it last ran, by check path
     * @return a state that shares everything else with this one; {@link #NONE} stays {@link #NONE}
     * @throws NullPointerException if {@code records} is {@code null} or holds {@code null}
     */
    @NotNull
    public ScriptState withChecks(@NotNull final Map<XiniPath, CheckRecord> records) {
        final Map<XiniPath, CheckRecord> copy = Map.copyOf(records);
        if (this.cells == null) {
            return this;
        }
        return new ScriptState(this.scripts, this.queries, this.cells, this.executor, this.program, this.hosted,
                this.limits, this.base, this.broken, copy);
    }

    /**
     * Names the computed keys whose settled cells a change of some paths reaches.
     *
     * @param changed paths of changed keys and of sections whose members changed
     * @return the paths of the computed keys that read a changed path, directly or through another such key; empty
     *         for a state whose scripts do not run
     * @throws NullPointerException if {@code changed} is {@code null} or holds {@code null}
     */
    @NotNull
    public @Unmodifiable Set<XiniPath> readersOf(@NotNull final Collection<XiniPath> changed) {
        final ComputedCells memo = this.cells;
        return memo == null ? Set.of() : memo.readersOf(changed);
    }

    /**
     * Names what the script of a computed key takes from files.
     *
     * @param key path of a computed key
     * @return the references, empty when this state runs no scripts or the key needs nothing
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public @Unmodifiable List<ScriptReference> referencesOf(@NotNull final XiniPath key) {
        Objects.requireNonNull(key, "key");
        final ScriptProgram own = this.program;
        return own == null ? List.of() : own.referencesOf(key);
    }

    /**
     * Evaluates one computed key under the limits of the load, or answers from its cell.
     *
     * @param key path of a computed key of a file whose scripts run
     * @return the unwrapped value, or the failure, redacted when the key is secret
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if this state runs no scripts, if the calling thread evaluates this configuration
     *                               already, or if the evaluation returns a function error
     */
    @NotNull
    Evaluation evaluate(@NotNull final XiniPath key) {
        final Diagnostic error = this.broken;
        if (error != null) {
            return new Evaluation.Broken(error);
        }
        final ScriptLimits configured = this.limits;
        if (configured == null) {
            throw new IllegalStateException("this state runs no scripts");
        }
        return this.evaluate(key, configured);
    }

    /**
     * Evaluates one computed key, or answers from its cell.
     *
     * @param key path of a computed key of a file whose scripts run
     * @param limits limits of the evaluation
     * @return the unwrapped value, or the failure, redacted when the key is secret
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if this state runs no scripts, if the calling thread evaluates this configuration
     *                               already, or if the evaluation returns a function error
     */
    @NotNull
    Evaluation evaluate(@NotNull final XiniPath key, @NotNull final ScriptLimits limits) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(limits, "limits");
        final Diagnostic error = this.broken;
        if (error != null) {
            return new Evaluation.Broken(error);
        }
        final ComputedCells memo = this.cells;
        if (memo == null) {
            throw new IllegalStateException("this state runs no scripts");
        }
        final ScriptOutcome outcome = this.run(ExecutionRequest.evaluate(key).withLimits(limits)).single();
        final ConfigurationView.Entry entry = memo.view().entry(key);
        final boolean secret = outcome.isSecret() || (entry != null && entry.secret());
        return switch (outcome) {
            case final ScriptOutcome.Value value -> new Evaluation.Value(value.value(), secret);
            case final ScriptOutcome.Nothing _ -> new Evaluation.Value(null, secret);
            case final ScriptOutcome.Trapped trapped ->
                    new Evaluation.Failed(secret ? trapped.failure().redacted() : trapped.failure());
            case final ScriptOutcome.ReturnedError _ ->
                    throw new IllegalStateException("the evaluation of a key returned a function error");
        };
    }

    /**
     * Returns an error of a running script with its mark on one line.
     *
     * @param diagnostic the error
     * @return the narrowed error; the given one if this state runs no scripts
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    public Diagnostic marked(@NotNull final Diagnostic diagnostic) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        final QueryEvaluator evaluator = this.queries;
        final LoadScripts loaded = this.scripts;
        return evaluator == null || loaded == null ? diagnostic
                : RuntimeMarks.narrowed(evaluator, loaded.load(), diagnostic);
    }

    /**
     * Returns the signature of a function of this state.
     *
     * @param function absolute path
     * @return the declared signature, or {@code null} if no function of a file that runs scripts is at the path
     * @throws NullPointerException if {@code function} is {@code null}
     */
    @Nullable
    public FunctionSignature signature(@NotNull final XiniPath function) {
        Objects.requireNonNull(function, "function");
        final ScriptProgram own = this.program;
        if (own == null || this.broken != null) {
            return null;
        }
        final CompiledFunction compiled;
        try {
            compiled = own.function(function);
        } catch (final QueryFailedException unsupported) {
            // a function the backend cannot compile is no function a host can call
            return null;
        }
        return compiled == null ? null : compiled.signature();
    }

    /**
     * Returns how long a call of this state may take, which bounds its wait for the writer lock too.
     *
     * @return the deadline of the limits of the load, or the default deadline for a state that runs no scripts
     */
    @NotNull
    public Duration deadline() {
        final ScriptLimits configured = this.limits;
        return configured == null ? ScriptLimits.defaults().deadline() : configured.deadline();
    }

    /**
     * Reports whether a function of this state is secret.
     *
     * @param function absolute path
     * @return {@code true} for a function declared {@code secret} or reading a secret
     * @throws NullPointerException if {@code function} is {@code null}
     */
    public boolean isSecretFunction(@NotNull final XiniPath function) {
        Objects.requireNonNull(function, "function");
        final ScriptProgram own = this.program;
        return own != null && own.isSecretFunction(function);
    }

    /**
     * Calls a function of this state; a call is never memoised.
     *
     * @param function absolute path of a function whose signature the caller checked
     * @param arguments revealed arguments in parameter order, {@code null} for {@code None} of an optional parameter
     * @return the outcome of the call
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if this state runs no scripts or the calling thread evaluates this configuration
     *                               already
     */
    @NotNull
    public ScriptOutcome call(@NotNull final XiniPath function, @NotNull final List<XiniValue> arguments) {
        Objects.requireNonNull(function, "function");
        final ScriptLimits configured = this.limits;
        if (configured == null) {
            throw new IllegalStateException("this state runs no scripts");
        }
        return this.run(ExecutionRequest.call(function, arguments).withLimits(configured)).single();
    }

    /**
     * Runs one check against this state under the limits of the load.
     *
     * <p>The keys the check forces stay settled in the cells of this state, so a later read answers from them.
     *
     * @param check path of a check of a file whose scripts run
     * @return the steps the run used, what it read and its failure, if the check failed
     * @throws NullPointerException if {@code check} is {@code null}
     * @throws IllegalStateException if this state runs no scripts or the calling thread evaluates this configuration
     *                               already
     */
    @NotNull
    public CheckRun check(@NotNull final XiniPath check) {
        final ScriptLimits configured = this.limits;
        if (configured == null) {
            throw new IllegalStateException("this state runs no scripts");
        }
        return this.check(check, configured);
    }

    /**
     * Runs one check against this state.
     *
     * <p>The keys the check forces stay settled in the cells of this state, so a later read answers from them.
     *
     * @param check path of a check of a file whose scripts run
     * @param limits limits of the run
     * @return the steps the run used, what it read and its failure, if the check failed
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if this state runs no scripts or the calling thread evaluates this configuration
     *                               already
     */
    @NotNull
    public CheckRun check(@NotNull final XiniPath check, @NotNull final ScriptLimits limits) {
        Objects.requireNonNull(check, "check");
        Objects.requireNonNull(limits, "limits");
        final ComputedCells memo = this.cells;
        if (memo == null) {
            throw new IllegalStateException("this state runs no scripts");
        }
        final ScriptOutcome outcome = this.run(ExecutionRequest.check(List.of(check)).withLimits(limits)).single();
        return new CheckRun(outcome.stats().steps(), CheckVerdict.of(check, outcome, memo),
                new CheckRecord(Set.copyOf(outcome.reads()), outcome.isVolatile()));
    }

    /**
     * Derives the state of a publication whose live changes differ from those of this state.
     *
     * <p>The cells of the next state see the loaded files with the live changes on top. A cell is dropped if its key
     * changed, if it read a changed key, or if it read a section in which a key appeared or disappeared; a key read
     * through a section listing, {@code has} or a dynamic {@code get} therefore follows an insertion or a removal as
     * well. Every other cell is carried over, and nothing runs.
     *
     * @param before reads of this state
     * @param after reads of the next state
     * @param from live changes of this state
     * @param to live changes of the next state
     * @return the next state, sharing the evaluation lock and the log; {@link #NONE} stays {@link #NONE}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public ScriptState relayer(@NotNull final LiveReads before, @NotNull final LiveReads after,
                        @NotNull final LiveLayer from, @NotNull final LiveLayer to) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        final ConfigurationView loaded = this.base;
        if (loaded == null) {
            return this;
        }
        return this.derive(to.isEmpty() ? loaded : new LiveView(loaded, after, to), changed(before, after, from, to));
    }

    /**
     * Names the paths at which two live layers of one snapshot differ.
     *
     * @param before reads of the earlier state
     * @param after reads of the later state
     * @param from live changes of the earlier state
     * @param to live changes of the later state
     * @return each changed path and, for a key that appeared or disappeared, every ancestor section, in first-seen
     *         order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static @Unmodifiable Set<XiniPath> changed(@NotNull final LiveReads before, @NotNull final LiveReads after,
                                               @NotNull final LiveLayer from, @NotNull final LiveLayer to) {
        final Set<XiniPath> changed = new LinkedHashSet<>();
        changes(before, after, from, to, from.paths(), changed);
        changes(before, after, from, to, to.paths(), changed);
        return Collections.unmodifiableSet(changed);
    }

    /**
     * Collects the changed paths among some paths of two live layers.
     *
     * @param before reads of the earlier state
     * @param after reads of the later state
     * @param from live changes of the earlier state
     * @param to live changes of the later state
     * @param paths paths to compare
     * @param changed receives each changed path and, for a key that appeared or disappeared, every ancestor section
     */
    private static void changes(@NotNull final LiveReads before, @NotNull final LiveReads after,
                                @NotNull final LiveLayer from, @NotNull final LiveLayer to,
                                @NotNull final Collection<XiniPath> paths, @NotNull final Set<XiniPath> changed) {
        for (final XiniPath path : paths) {
            if (changed.contains(path) || from.sameAt(to, path)) {
                continue;
            }
            changed.add(path);
            if (before.hasKey(path) != after.hasKey(path)) {
                XiniPath section = path.parent();
                while (section != null) {
                    changed.add(section);
                    section = section.parent();
                }
            }
        }
    }

    /**
     * Reports whether the reads of an evaluation or a check are known completely.
     *
     * @return whether the executor of this state reports every read; {@code true} without scripts
     */
    public boolean reportsReads() {
        final ScriptExecutor running = this.executor;
        return running == null || running.reportsReads();
    }

    /**
     * Returns how long a wait for another evaluation or change may take, if the deadline of a script does not bound it.
     *
     * @return the bound the executor of this state names, or {@code null}
     */
    @Nullable
    public Duration requestBoundOrNull() {
        final ScriptExecutor running = this.executor;
        return running == null ? null : running.requestBoundOrNull();
    }

    /**
     * Derives the state after a change.
     *
     * <p>The cells no changed path reaches stay. Under an executor that does not report every read none stays, because
     * nobody could tell which of them the change reaches.
     *
     * @param next data of the next state
     * @param changed paths of changed keys and of sections whose members changed
     * @return the next state, sharing the evaluation lock and the log; {@link #NONE} stays {@link #NONE}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    ScriptState derive(@NotNull final ConfigurationView next, @NotNull final Collection<XiniPath> changed) {
        Objects.requireNonNull(next, "next");
        Objects.requireNonNull(changed, "changed");
        final ComputedCells memo = this.cells;
        final LoadScripts loaded = this.scripts;
        final QueryEvaluator evaluator = this.queries;
        final ScriptLimits configured = this.limits;
        final ConfigurationView files = this.base;
        final ScriptExecutor running = this.executor;
        final HostedProgram shared = this.hosted;
        if (memo == null || loaded == null || evaluator == null || configured == null || files == null
                || running == null || shared == null) {
            return this;
        }
        final ComputedCells kept = running.reportsReads() ? memo.derive(next, changed) : memo.renew(next);
        return bind(loaded, evaluator, kept, configured, files, running, shared, this.checks);
    }

    /**
     * Carries the cells over to the evaluator of saved files.
     *
     * <p>A save changes no data value, so the settled cells stay, unless the executor does not report every read. Only
     * a cell that listed a section whose order the save changed is dropped, and the record of a check that
     * listed such a section or read such a cell, so that the next change runs the check. The program is bound anew to
     * the scripts of the new evaluator, which compile keys that were not evaluated yet.
     *
     * @param next scripts of the saved files, supplied to {@code nextQueries} as their input and prepared
     * @param nextQueries evaluator of the saved files
     * @param view data of the saved files, without live changes
     * @param nextLimits limits of the evaluations a getter starts, used when this state runs no scripts
     * @param host policy and executor factory of the host, used when this state runs no scripts
     * @return the carried state; for {@link #NONE} the state that {@link #start} gives; {@link #NONE} if the scripts of
     *         the saved files report errors
     * @throws NullPointerException if an argument is {@code null}
     * @throws ExecutorUnavailableException if this state runs no scripts and the factory fails
     */
    @NotNull
    public ScriptState carry(@NotNull final LoadScripts next, @NotNull final QueryEvaluator nextQueries,
                      @NotNull final ConfigurationView view, @NotNull final ScriptLimits nextLimits,
                      @NotNull final ScriptHost host) {
        Objects.requireNonNull(view, "view");
        final ComputedCells memo = this.cells;
        final ScriptLimits configured = this.limits;
        final ScriptExecutor running = this.executor;
        final HostedProgram shared = this.hosted;
        if (memo == null || configured == null || running == null || shared == null) {
            return start(next, nextQueries, view, nextLimits, host);
        }
        final ComputedCells kept = running.reportsReads() ? memo.carry(view) : memo.renew(view);
        return bind(next, nextQueries, kept, configured, view, running, shared,
                carried(this.checks, memo, kept));
    }

    /**
     * Keeps the records of the checks whose reads a save left as they were.
     *
     * @param checks records of the checks before the save
     * @param before cells before the save
     * @param after cells after it
     * @return the records without those that read a section in another order or a cell the save dropped
     */
    @NotNull
    private static Map<XiniPath, CheckRecord> carried(@NotNull final Map<XiniPath, CheckRecord> checks,
                                                      @NotNull final ComputedCells before,
                                                      @NotNull final ComputedCells after) {
        final ConfigurationView old = before.view();
        final ConfigurationView view = after.view();
        final Set<XiniPath> moved = new HashSet<>();
        for (final CheckRecord check : checks.values()) {
            moved.addAll(check.reads());
        }
        // Both name the settled cells among the paths they are asked for, so the difference is what the save dropped.
        final Set<XiniPath> dropped = new HashSet<>(before.readersOf(moved));
        dropped.removeAll(after.readersOf(moved));
        moved.removeIf(read -> old.keys(read).equals(view.keys(read))
                && old.sections(read).equals(view.sections(read)));
        moved.addAll(dropped);
        final Map<XiniPath, CheckRecord> kept = new HashMap<>(checks);
        kept.values().removeIf(record -> !Collections.disjoint(record.reads(), moved));
        return kept;
    }

    /**
     * Returns the evaluation log of the configuration.
     *
     * @return the log shared by every state derived from the loaded one; an empty log for {@link #NONE}
     */
    @NotNull
    public EvaluationLog log() {
        final ComputedCells memo = this.cells;
        return memo == null ? Empty.LOG : memo.log();
    }

    /**
     * Describes the state without any value.
     *
     * @return whether scripts run
     */
    @NotNull
    @Override
    public String toString() {
        return this.cells == null ? "ScriptState[NONE]" : "ScriptState[" + this.cells.log() + ']';
    }

    /**
     * Result of one check.
     *
     * @param steps steps the run used, the keys it evaluated included
     * @param failure the failure, or {@code null} if the check passed
     * @param record what the run read
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CheckRun(long steps, @Nullable ScriptFailure failure, @NotNull CheckRecord record) {
    }

    /**
     * What one run of a check read.
     *
     * <p>A change re-runs a check if the change reaches a path in {@code reads}, directly or through a computed key
     * that reads it, or if the run was volatile.
     *
     * @param reads paths the check read directly: keys, through a static path, {@code get} or {@code has}, and
     *              sections it listed
     * @param volatileRun whether the run read a volatile key or called a volatile function
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CheckRecord(@NotNull @Unmodifiable Set<XiniPath> reads, boolean volatileRun) {

        /**
         * Copies the read paths.
         *
         * @throws NullPointerException if {@code reads} is {@code null} or holds {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CheckRecord {
            reads = Set.copyOf(reads);
        }
    }

    /**
     * Result of one evaluation as the facade reads it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Evaluation permits Evaluation.Value, Evaluation.Failed, Evaluation.Broken {

        /**
         * A value of the key.
         *
         * @param value unwrapped value, or {@code null} for {@code None} of an optional key
         * @param secret whether the key or its result is secret
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Value(@Nullable XiniValue value, boolean secret) implements Evaluation {

            /**
             * Describes the value without revealing a secret.
             *
             * @return the canonical text, or a mask when the value is secret
             */
            @NotNull
            @Override
            public String toString() {
                return "Value[" + (this.secret ? "***" : String.valueOf(this.value)) + ']';
            }
        }

        /**
         * The scripts of the files report an error, so no key evaluates.
         *
         * @param diagnostic the first error of the scripts, as a load of the files reports it
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Broken(@NotNull Diagnostic diagnostic) implements Evaluation {

            /**
             * Validates the diagnostic.
             *
             * @throws NullPointerException if {@code diagnostic} is {@code null}
             */
            @SuppressWarnings("RequireJavadocComplete")
            public Broken {
                Objects.requireNonNull(diagnostic, "diagnostic");
            }
        }

        /**
         * A failure of the evaluation.
         *
         * @param failure the failure, redacted when the key is secret
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Failed(@NotNull ScriptFailure failure) implements Evaluation {

            /**
             * Validates the failure.
             *
             * @throws NullPointerException if {@code failure} is {@code null}
             */
            @SuppressWarnings("RequireJavadocComplete")
            public Failed {
                Objects.requireNonNull(failure, "failure");
            }
        }
    }

    /**
     * Holds the empty log of {@link #NONE}, created only when asked for.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Empty {

        /**
         * Log of cells over a configuration without keys.
         */
        @NotNull
        static final EvaluationLog LOG = ComputedCells.create(new EmptyView()).log();

        /**
         * Prevents instances.
         */
        private Empty() {
        }
    }

    /**
     * Data of a configuration without keys.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EmptyView implements ConfigurationView {

        /**
         * Answers that no key has the path.
         *
         * @param path absolute path
         * @return {@code null}
         */
        @Nullable
        @Override
        public Entry entry(@NotNull final XiniPath path) {
            return null;
        }

        /**
         * Answers that no file defines the key.
         *
         * @param path absolute path
         * @param definingFile file whose definition is asked for
         * @return {@code null}
         */
        @Nullable
        @Override
        public Entry entry(@NotNull final XiniPath path,
                           @NotNull final ResourceId definingFile) {
            return null;
        }

        /**
         * Answers that the section has no key.
         *
         * @param section absolute path of a section
         * @return an empty list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<String> keys(@NotNull final XiniPath section) {
            return List.of();
        }

        /**
         * Answers that the section has no subsection.
         *
         * @param section absolute path of a section
         * @return an empty list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<String> sections(@NotNull final XiniPath section) {
            return List.of();
        }

        /**
         * Answers that no section has the path.
         *
         * @param path absolute path
         * @return {@code false}
         */
        @Override
        public boolean isSection(@NotNull final XiniPath path) {
            return false;
        }

        /**
         * Answers that no key accepts a write, because the view has none.
         *
         * @param key absolute key
         * @return {@code false}
         */
        @Override
        public boolean acceptsWrite(@NotNull final XiniPath key) {
            return false;
        }
    }
}
