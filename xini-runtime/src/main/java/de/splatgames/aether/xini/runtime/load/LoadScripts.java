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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.compile.ClosureBackend;
import de.splatgames.aether.xini.runtime.eval.ComputedCells;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import de.splatgames.aether.xini.runtime.eval.RunEnvironment;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.EffectSet;
import de.splatgames.aether.xini.script.ScriptEffects;
import de.splatgames.aether.xini.script.ScriptForms;
import de.splatgames.aether.xini.script.ScriptMentions;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

/**
 * Scripts of one load for one query evaluator: its constants, evaluated once, and the backend that compiles its
 * computed keys and checks for {@link XiniRuntimeQueries#COMPILED_KEY}.
 *
 * <p>The facade creates one instance per evaluator and supplies it as the input {@link XiniRuntimeQueries#SCRIPTS}.
 * {@link #prepare(QueryEvaluator)} evaluates the constants in the order of their dependencies, before any key compiles;
 * {@link #program(QueryEvaluator, ComputedCells)} then answers the memo cells of a state with the compiled scripts of
 * its winning definitions, and a host call with the compiled section function, {@code fn} or {@code mut fn}, and the
 * keys it may write; and {@link #view(QueryEvaluator, XiniResolvedSnapshot)} describes the state to the cells.
 *
 * <p>A load whose script check reports an error evaluates no constant and compiles no key: its program reports
 * {@link ScriptProgram#hasErrors()}, and so does the program of a load whose constant could not be evaluated, which is
 * reported by {@link #constantFailures()}.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use. Compilations and the preparation run one at a time under one lock; compiled scripts,
 * compiled functions and evaluated constants are published through it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniRuntimeQueries
 */
@ApiStatus.Experimental
public final class LoadScripts {

    /**
     * Guards the source, the backend and the preparation.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * The load.
     */
    @NotNull
    private final LoadKey load;

    /**
     * Evaluator that runs the constants, or {@code null} to run them on the preparing thread.
     */
    @Nullable
    private final Evaluator evaluator;

    /**
     * Limits of every constant.
     */
    @NotNull
    private final ScriptLimits constantLimits;

    /**
     * Source of every compilation of this load.
     */
    @NotNull
    private final QuerySource source;

    /**
     * Backend that compiles the keys and checks.
     */
    @NotNull
    private final ClosureBackend backend;

    /**
     * Compiled section functions by definition, written under {@link #lock}.
     */
    @NotNull
    private final Map<KeyDefinition, CompiledFunction> functions = new HashMap<>();

    /**
     * Keys a section function and the {@code mut fn}s it can call may write, by definition.
     */
    @NotNull
    private final Map<KeyDefinition, Set<XiniPath>> writeTargets = new ConcurrentHashMap<>();

    /**
     * Number of walks over the calls of {@code mut fn}s, for tests of the cache.
     */
    @NotNull
    private final AtomicLong writeTargetWalks = new AtomicLong();

    /**
     * What the preparation found, or {@code null} before it ran.
     */
    @Nullable
    private volatile Prepared prepared;

    /**
     * Creates the scripts of a load.
     *
     * @param load the load
     * @param evaluator evaluator that runs the constants, or {@code null}
     * @param constantLimits limits of every constant
     * @throws NullPointerException if {@code load} or {@code constantLimits} is {@code null}
     */
    private LoadScripts(@NotNull final LoadKey load, @Nullable final Evaluator evaluator,
                        @NotNull final ScriptLimits constantLimits) {
        this.load = Objects.requireNonNull(load, "load");
        this.evaluator = evaluator;
        this.constantLimits = Objects.requireNonNull(constantLimits, "constantLimits");
        this.source = new QuerySource(load);
        this.backend = ClosureBackend.create(this.source);
    }

    /**
     * Creates the scripts of a load whose constants run on the given evaluator.
     *
     * @param load the load
     * @param evaluator evaluator that runs the constants; the caller keeps and closes it
     * @param constantLimits limits of every constant
     * @return the scripts, not yet prepared
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static LoadScripts create(@NotNull final LoadKey load, @NotNull final Evaluator evaluator,
                                     @NotNull final ScriptLimits constantLimits) {
        return new LoadScripts(load, Objects.requireNonNull(evaluator, "evaluator"), constantLimits);
    }

    /**
     * Creates the scripts of a load whose constants run on the thread that prepares them.
     *
     * @param load the load
     * @param constantLimits limits of every constant
     * @return the scripts, not yet prepared
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static LoadScripts create(@NotNull final LoadKey load, @NotNull final ScriptLimits constantLimits) {
        return new LoadScripts(load, null, constantLimits);
    }

    /**
     * Returns the load.
     *
     * @return the load
     */
    @NotNull
    public LoadKey load() {
        return this.load;
    }

    /**
     * Checks the scripts of the load and evaluates its constants, once.
     *
     * <p>Later calls return at once. The evaluator must carry this instance as {@link XiniRuntimeQueries#SCRIPTS} of
     * the load, and the call must not come from a query provider.
     *
     * @param queries evaluator of the load
     * @throws NullPointerException if {@code queries} is {@code null}
     */
    public void prepare(@NotNull final QueryEvaluator queries) {
        this.prepare(queries, diagnostic -> diagnostic.severity().isError());
    }

    /**
     * Checks the scripts of the load and evaluates its constants, once, unless a diagnostic of the script check blocks.
     *
     * <p>A host that lowers some errors of the check, such as a lenient override, names the diagnostics that still
     * block the constants. Later calls return at once, whatever their predicate. The evaluator must carry this
     * instance as {@link XiniRuntimeQueries#SCRIPTS} of the load, and the call must not come from a query provider.
     *
     * @param queries evaluator of the load
     * @param blocking whether a diagnostic of the script check keeps the constants from running
     * @throws NullPointerException if an argument is {@code null}
     */
    public void prepare(@NotNull final QueryEvaluator queries,
                        @NotNull final Predicate<? super Diagnostic> blocking) {
        Objects.requireNonNull(queries, "queries");
        Objects.requireNonNull(blocking, "blocking");
        if (this.prepared != null) {
            return;
        }
        synchronized (this.lock) {
            if (this.prepared != null) {
                return;
            }
            final Boolean _ = queries.get(XiniScriptQueries.SCRIPT_CHECK, this.load);
            final boolean failed = queries.accumulated(XiniScriptQueries.SCRIPT_CHECK, this.load,
                    Accumulator.DIAGNOSTICS).stream().anyMatch(blocking);
            if (failed) {
                this.prepared = new Prepared(true, List.of(), 0L);
                return;
            }
            this.source.bindPreparing(queries);
            try {
                this.source.readLayouts(queries);
                final ConstantOrder.Outcome outcome = this.evaluator != null
                        ? ConstantOrder.evaluate(queries, this.load, this.source, this.evaluator, this.constantLimits)
                        : this.evaluateHere(queries);
                this.prepared = new Prepared(outcome.blocked(), outcome.failures(), outcome.steps());
            } finally {
                this.source.unbind();
            }
        }
    }

    /**
     * Returns the constants that could not be evaluated.
     *
     * @return one {@code XINI3024} per constant that trapped or exceeded its limits, in file order; empty before
     *         {@link #prepare(QueryEvaluator)} and for a load whose script check failed
     */
    @NotNull
    @Unmodifiable
    public List<Diagnostic> constantFailures() {
        final Prepared done = this.prepared;
        return done == null ? List.of() : done.failures();
    }

    /**
     * Returns the steps the constants used.
     *
     * @return the sum over every evaluated constant; zero before {@link #prepare(QueryEvaluator)}
     */
    public @Range(from = 0, to = Long.MAX_VALUE) long constantSteps() {
        final Prepared done = this.prepared;
        return done == null ? 0L : done.steps();
    }

    /**
     * Returns the program of one state of the load, preparing the scripts first if needed.
     *
     * @param queries evaluator of the load
     * @param cells memo cells of the state; their view names the winning definitions
     * @return the program
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public ScriptProgram program(@NotNull final QueryEvaluator queries, @NotNull final ComputedCells cells) {
        Objects.requireNonNull(cells, "cells");
        this.prepare(queries);
        return new Program(queries, cells, Objects.requireNonNull(this.prepared, "prepared").blocked());
    }

    /**
     * Describes one state of the load to the memo cells.
     *
     * <p>Only {@code volatile} keys accept a write in this view; {@link #view(QueryEvaluator, XiniResolvedSnapshot,
     * Predicate)} names the files the host can write as well.
     *
     * @param queries evaluator of the load, called outside every provider
     * @param snapshot the resolved snapshot of the load
     * @return the view, built once
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public ConfigurationView view(@NotNull final QueryEvaluator queries, @NotNull final XiniResolvedSnapshot snapshot) {
        return this.view(queries, snapshot, file -> false);
    }

    /**
     * Describes one state of the load to the memo cells, with the files whose keys a mutating call may write.
     *
     * <p>A key accepts a write when it is {@code volatile} or {@code writableFile} accepts the file of its winning
     * definition. The predicate is asked for each write, on the thread of the call, and must not block.
     *
     * @param queries evaluator of the load, called outside every provider
     * @param snapshot the resolved snapshot of the load
     * @param writableFile whether the host can write a file
     * @return the view, built once
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public ConfigurationView view(@NotNull final QueryEvaluator queries, @NotNull final XiniResolvedSnapshot snapshot,
                                  @NotNull final Predicate<ResourceId> writableFile) {
        return SnapshotView.of(Objects.requireNonNull(queries, "queries"), this.load,
                Objects.requireNonNull(snapshot, "snapshot"), Objects.requireNonNull(writableFile, "writableFile"));
    }

    /**
     * Compiles the script of one definition for {@link XiniRuntimeQueries#COMPILED_KEY}.
     *
     * @param context context of the provider
     * @param definition the definition
     * @return its compiled script
     */
    @NotNull
    CompiledScript compile(@NotNull final QueryContext context, @NotNull final KeyDefinition definition) {
        final CheckedScript checked = context.get(XiniScriptQueries.CHECKED_KEY, definition);
        final KeyFacts facts = context.get(XiniScriptQueries.KEY_FACTS, definition);
        final EffectSet effects = context.get(XiniScriptQueries.SCRIPT_EFFECTS, this.load).of(definition);
        final boolean secret = secret(facts, effects, checked);
        synchronized (this.lock) {
            this.source.bind(context);
            try {
                // A definition without a computed value that has a body is a check: it passes or fails with XINI3022.
                if (facts.form() == KeyFacts.Form.DATA) {
                    return this.backend.compileCheck(checked.body(), definition.path().toString(), secret);
                }
                return this.backend.compileBody(checked.body(), definition.path().toString(), secret,
                        effects.isVolatile());
            } finally {
                this.source.unbind();
            }
        }
    }

    /**
     * Compiles a section function for calls from the host, once per definition.
     *
     * <p>Called outside every provider. The checked script is read before the lock is taken, so that no provider runs
     * under it; the compilation then reads through the evaluator, as the preparation does.
     *
     * @param queries evaluator of the load
     * @param definition definition of a {@code fn} or {@code mut fn} whose file runs scripts
     * @param mutating whether the definition is a {@code mut fn}
     * @return the compiled function, or {@code null} if its script has an error
     */
    @Nullable
    private CompiledFunction function(@NotNull final QueryEvaluator queries, @NotNull final KeyDefinition definition,
                                      final boolean mutating) {
        synchronized (this.lock) {
            final CompiledFunction known = this.functions.get(definition);
            if (known != null) {
                return known;
            }
        }
        final CheckedScript checked = queries.get(XiniScriptQueries.CHECKED_KEY, definition);
        if (checked.type().form() != CheckType.Form.FUNCTION || checked.type().hasError()
                || checked.body().body().tail() instanceof HirExpr.Error) {
            return null;
        }
        synchronized (this.lock) {
            final CompiledFunction known = this.functions.get(definition);
            if (known != null) {
                return known;
            }
            this.source.bindPreparing(queries);
            try {
                final CompiledFunction compiled = this.backend.compileFunction(checked, mutating);
                this.functions.put(definition, compiled);
                return compiled;
            } finally {
                this.source.unbind();
            }
        }
    }

    /**
     * Collects the keys a section function may write: its own static targets and those of every {@code mut fn} it
     * can call, transitively.
     *
     * <p>The walk is iterative and visits each definition once, so a recursion or a ring of calls ends. Its result is
     * kept per definition.
     *
     * @param queries evaluator of the load
     * @param definition definition of the function
     * @return the targets in the order the walk finds them
     */
    @NotNull
    @Unmodifiable
    private Set<XiniPath> writeTargets(@NotNull final QueryEvaluator queries, @NotNull final KeyDefinition definition) {
        final Set<XiniPath> known = this.writeTargets.get(definition);
        if (known != null) {
            return known;
        }
        this.writeTargetWalks.incrementAndGet();
        final ScriptEffects effects = queries.get(XiniScriptQueries.SCRIPT_EFFECTS, this.load);
        final Set<XiniPath> targets = new LinkedHashSet<>();
        final Set<KeyDefinition> visited = new HashSet<>();
        final Deque<KeyDefinition> pending = new ArrayDeque<>();
        pending.push(definition);
        while (!pending.isEmpty()) {
            final KeyDefinition next = pending.pop();
            if (!visited.add(next)) {
                continue;
            }
            targets.addAll(effects.writes(next));
            for (final KeyDefinition callee : effects.writingCalls(next)) {
                if (!visited.contains(callee)) {
                    pending.push(callee);
                }
            }
        }
        final Set<XiniPath> found = Collections.unmodifiableSet(targets);
        final Set<XiniPath> raced = this.writeTargets.putIfAbsent(definition, found);
        return raced != null ? raced : found;
    }

    /**
     * Returns how often {@link #writeTargets(QueryEvaluator, KeyDefinition)} walked the calls, for tests of its cache.
     *
     * @return the number of walks since creation
     */
    long writeTargetWalks() {
        return this.writeTargetWalks.get();
    }

    /**
     * Tells whether the script of a definition is secret: the key is, or it reads a secret.
     *
     * @param facts facts of the definition
     * @param effects effects of its script
     * @param checked its checked script
     * @return {@code true} if its result and its failures are secret
     */
    private static boolean secret(@NotNull final KeyFacts facts, @NotNull final EffectSet effects,
                                  @NotNull final CheckedScript checked) {
        return facts.secret() || effects.readsSecret() || !checked.secretReads().isEmpty();
    }

    /**
     * Evaluates the constants on an evaluator of the preparing thread.
     *
     * @param queries evaluator of the load
     * @return what the preparation found
     */
    @NotNull
    private ConstantOrder.Outcome evaluateHere(@NotNull final QueryEvaluator queries) {
        try (Evaluator here = Evaluator.builder().callerThread().build()) {
            return ConstantOrder.evaluate(queries, this.load, this.source, here, this.constantLimits);
        }
    }

    /**
     * Describes the scripts without any value.
     *
     * @return the load and whether it is prepared
     */
    @NotNull
    @Override
    public String toString() {
        return "LoadScripts[" + this.load + ", prepared=" + (this.prepared != null) + ']';
    }

    /**
     * What the preparation found.
     *
     * @param blocked whether the load cannot run its scripts
     * @param failures constants that could not be evaluated
     * @param steps steps the constants used
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Prepared(boolean blocked, @NotNull @Unmodifiable List<Diagnostic> failures, long steps) {
    }

    /**
     * Program of one state: the compiled scripts of the definitions its view names.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Program implements ScriptProgram {

        /**
         * Evaluator of the load.
         */
        @NotNull
        private final QueryEvaluator queries;

        /**
         * Memo cells of the state.
         */
        @NotNull
        private final ComputedCells cells;

        /**
         * Whether the load cannot run its scripts.
         */
        private final boolean errors;

        /**
         * Creates the program of a state.
         *
         * @param queries evaluator of the load
         * @param cells memo cells of the state
         * @param errors whether the load cannot run its scripts
         */
        Program(@NotNull final QueryEvaluator queries, @NotNull final ComputedCells cells, final boolean errors) {
            this.queries = queries;
            this.cells = cells;
            this.errors = errors;
        }

        /**
         * Reports whether the script check or a constant failed.
         *
         * @return {@code true} if no script of the load may run
         */
        @Override
        public boolean hasErrors() {
            return this.errors;
        }

        /**
         * Returns the compiled script of the winning definition of a computed key.
         *
         * @param key absolute path
         * @return the script, or {@code null} if the key is not computed, its file runs no script, or the load has
         *         errors
         */
        @Nullable
        @Override
        public CompiledScript computed(@NotNull final XiniPath key) {
            return this.compiled(this.cells.view().entry(key));
        }

        /**
         * Returns the compiled script of one file's definition of a computed key.
         *
         * @param key absolute path
         * @param definingFile the file
         * @return the script, or {@code null} if that definition is not computed, its file runs no script, or the
         *         load has errors
         */
        @Nullable
        @Override
        public CompiledScript computed(@NotNull final XiniPath key, @NotNull final ResourceId definingFile) {
            return this.compiled(this.cells.view().entry(key, definingFile));
        }

        /**
         * Returns the compiled script of a check.
         *
         * <p>The standing definition of the path supplies it; a refused override is not standing.
         *
         * @param check absolute path of the check
         * @return the script, or {@code null} if no file defines the check or the load has errors
         */
        @Nullable
        @Override
        public CompiledScript check(@NotNull final XiniPath check) {
            if (this.errors) {
                return null;
            }
            final ScriptForms.Form form = this.queries.get(XiniScriptQueries.SCRIPT_FORMS, LoadScripts.this.load)
                    .winner(check);
            if (form == null || form.kind() != ScriptForms.Kind.CHECK) {
                return null;
            }
            final KeyDefinition definition = form.definition();
            final CheckedScript checked = this.queries.get(XiniScriptQueries.CHECKED_KEY, definition);
            if (!(checked.body().body().tail() instanceof HirExpr.Error)) {
                return this.queries.get(XiniRuntimeQueries.COMPILED_KEY, definition);
            }
            return null;
        }

        /**
         * Returns the compiled winning definition of a section function, a {@code fn} or a {@code mut fn}.
         *
         * @param function absolute path
         * @return the function, compiled once per definition, or {@code null} if the path names no function whose
         *         file runs scripts, its script has an error, or the load has errors
         */
        @Nullable
        @Override
        public CompiledFunction function(@NotNull final XiniPath function) {
            final KeyDefinition definition = this.definition(function);
            if (definition == null) {
                return null;
            }
            return LoadScripts.this.function(this.queries, definition,
                    this.queries.get(XiniScriptQueries.KEY_FACTS, definition).form() == KeyFacts.Form.MUT_FUNCTION);
        }

        /**
         * Reports whether the winning definition of a section function is secret: it is declared {@code secret} or
         * reads a secret key.
         *
         * @param function absolute path
         * @return {@code true} if its results and failures are secret; {@code false} if the path names no function
         */
        @Override
        public boolean isSecretFunction(@NotNull final XiniPath function) {
            final KeyDefinition definition = this.definition(function);
            if (definition == null) {
                return false;
            }
            return secret(this.queries.get(XiniScriptQueries.KEY_FACTS, definition),
                    this.queries.get(XiniScriptQueries.SCRIPT_EFFECTS, LoadScripts.this.load).of(definition),
                    this.queries.get(XiniScriptQueries.CHECKED_KEY, definition));
        }

        /**
         * Reports whether the winning definition of a section function reads a volatile source.
         *
         * @param function absolute path
         * @return {@code true} if its result may change between calls; {@code false} if the path names no function
         */
        @Override
        public boolean isVolatileFunction(@NotNull final XiniPath function) {
            final KeyDefinition definition = this.definition(function);
            return definition != null && this.queries.get(XiniScriptQueries.SCRIPT_EFFECTS, LoadScripts.this.load)
                    .of(definition).isVolatile();
        }

        /**
         * Returns the keys the winning definition of a section function and every {@code mut fn} it can call may write.
         *
         * @param function absolute path
         * @return the static targets, computed once per definition; empty for a function that writes nothing and for
         *         a path that names no function
         */
        @NotNull
        @Override
        public @Unmodifiable Set<XiniPath> writeTargets(@NotNull final XiniPath function) {
            final KeyDefinition definition = this.definition(function);
            return definition == null ? Set.of() : LoadScripts.this.writeTargets(this.queries, definition);
        }

        /**
         * Opens a run through the memo cells of the state.
         *
         * @param request the request
         * @return the environment of the run
         */
        @NotNull
        @Override
        public RunEnvironment open(@NotNull final ExecutionRequest request) {
            return this.cells.open(this, request);
        }

        /**
         * Finds the winning definition of a section function whose script may run.
         *
         * @param function absolute path
         * @return the definition, or {@code null} if the path names no {@code fn} or {@code mut fn}, its file runs no
         *         script, or the load has errors
         */
        @Nullable
        private KeyDefinition definition(@NotNull final XiniPath function) {
            if (this.errors) {
                return null;
            }
            // functions are no entries of the snapshot: the winner is the one KEY_TYPE names, as for a call in a script
            final KeyFacts facts = this.queries.get(XiniScriptQueries.KEY_TYPE,
                    new KeyRef(LoadScripts.this.load, function));
            if (!facts.runs() || (facts.form() != KeyFacts.Form.FUNCTION
                    && facts.form() != KeyFacts.Form.MUT_FUNCTION)) {
                return null;
            }
            return new KeyDefinition(new FileKey(LoadScripts.this.load, facts.file()), function);
        }

        /**
         * Names what the script of a computed key takes from files.
         *
         * @param key absolute path
         * @return the references; empty if the key is not computed or its file runs no script; a refusal if the load
         *         has errors
         * @throws NullPointerException if {@code key} is {@code null}
         */
        @NotNull
        @Override
        public @Unmodifiable List<ScriptReference> referencesOf(@NotNull final XiniPath key) {
            Objects.requireNonNull(key, "key");
            final ConfigurationView.Entry entry = this.cells.view().entry(key);
            if (entry == null || !entry.isComputed() || !entry.scriptsRun()) {
                return List.of();
            }
            if (this.errors) {
                return List.of(new ScriptReference.Unsupported("a script of a load that has errors"));
            }
            final CheckedScript checked = this.queries.get(XiniScriptQueries.CHECKED_KEY,
                    new KeyDefinition(new FileKey(LoadScripts.this.load, entry.file()), entry.path()));
            return ScriptMentions.of(checked, Cancellation.NONE, (path, file) -> {
                final ConfigurationView.Entry winner = this.cells.view().entry(path);
                return winner != null && file.equals(winner.file());
            });
        }

        /**
         * Compiles the script of an entry, if it has one that runs.
         *
         * @param entry the entry, or {@code null}
         * @return the script, or {@code null}
         */
        @Nullable
        private CompiledScript compiled(@Nullable final ConfigurationView.Entry entry) {
            if (this.errors || entry == null || !entry.isComputed() || !entry.scriptsRun()) {
                return null;
            }
            return this.queries.get(XiniRuntimeQueries.COMPILED_KEY,
                    new KeyDefinition(new FileKey(LoadScripts.this.load, entry.file()), entry.path()));
        }

        /**
         * Describes the program without any value.
         *
         * @return the load and whether it has errors
         */
        @NotNull
        @Override
        public String toString() {
            return "LoadScripts.Program[" + LoadScripts.this.load + ", errors=" + this.errors + ']';
        }
    }
}
