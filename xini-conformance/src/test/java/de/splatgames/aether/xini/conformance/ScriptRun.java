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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.ComputedCells;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import de.splatgames.aether.xini.runtime.eval.EvaluationLog;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.load.LoadScripts;
import de.splatgames.aether.xini.runtime.load.XiniRuntimeQueries;
import de.splatgames.aether.xini.script.ScriptForms;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * One runtime load of a conformance case whose computed keys are read through memo cells.
 *
 * <p>The load is built the way the runtime builds it: the scripts of the load are prepared on the query evaluator, the
 * cells are created on the view of the resolved snapshot, and the program runs on an executor of one
 * {@link ExecutionTier}. Every read carries the limits of the case host. {@link #next(Map)} builds the state after a
 * change of files and derives its cells from this state with every path whose resolved entry differs between the two
 * snapshots, so a case never lists changed paths by hand. On a tier whose executor does not report its reads the next
 * state starts with new cells, as it does in the runtime.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptRun implements AutoCloseable {

    /**
     * Name of the root file.
     */
    private final String root;

    /**
     * Profile of the load.
     */
    private final XiniProfile profile;

    /**
     * Host of the case.
     */
    private final CaseHost host;

    /**
     * Tier whose executor runs the program.
     */
    private final ExecutionTier tier;

    /**
     * Files of the load by name, the root among them.
     */
    private final Map<String, byte[]> files;

    /**
     * Query evaluator of the load.
     */
    private final QueryEvaluator queries;

    /**
     * Key of the load.
     */
    private final LoadKey load;

    /**
     * Scripts of the load.
     */
    private final LoadScripts scripts;

    /**
     * Resolved snapshot of the load.
     */
    private final XiniResolvedSnapshot snapshot;

    /**
     * Memo cells of this state.
     */
    private final ComputedCells cells;

    /**
     * Executor of the program on the cells, or {@code null} when the program has errors.
     */
    @Nullable
    private final ScriptExecutor executor;

    /**
     * Builds one state of a load.
     *
     * @param files files of the load by name
     * @param root name of the root file
     * @param profile profile of the load
     * @param host host of the case
     * @param tier tier whose executor runs the program
     * @param previous state whose cells this state derives, or {@code null} for new cells
     * @throws IllegalArgumentException if the root is not a file of the load
     */
    private ScriptRun(@NotNull final Map<String, byte[]> files, @NotNull final String root,
                      @NotNull final XiniProfile profile, @NotNull final CaseHost host,
                      @NotNull final ExecutionTier tier, @Nullable final ScriptRun previous) {
        this.files = new LinkedHashMap<>(files);
        this.root = root;
        this.profile = profile;
        this.host = host;
        this.tier = tier;
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(this.files, decoder));
        if (!(resources.resolve(root, null) instanceof final ResourceLookup.Found found)) {
            throw new IllegalArgumentException("the root file '" + root + "' is not part of the load");
        }
        this.load = LoadKey.of(found.resource());
        final ScriptPolicy policy = host.policy();
        this.scripts = LoadScripts.create(this.load, host.limits());
        final XiniLoadOptions options = host.apply(XiniLoadOptions.of(resources).withProfile(profile));
        this.queries = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, this.load, options)
                .input(XiniRuntimeQueries.SCRIPTS, this.load, this.scripts)
                .input(XiniScriptQueries.HOST_GRANTS, this.load, host.grants())
                .cancellation(Cancellation.NONE)
                .build();
        this.scripts.prepare(this.queries);
        this.snapshot = this.queries.get(XiniModelQueries.SNAPSHOT, this.load);
        final ConfigurationView view = this.scripts.view(this.queries, this.snapshot);
        if (previous == null) {
            this.cells = ComputedCells.create(view);
        } else if (previous.executor != null && previous.executor.reportsReads()) {
            this.cells = previous.cells.derive(view, changed(previous.snapshot, this.snapshot));
        } else {
            this.cells = previous.cells.renew(view);
        }
        final ScriptProgram program = this.scripts.program(this.queries, this.cells);
        this.executor = program.hasErrors() ? null
                : tier.create(new TierInput(program, policy, this.files, root, profile, host));
    }

    /**
     * Builds the first state of a load on the files of a script load.
     *
     * @param files files of the load by name
     * @param root name of the root file
     * @param profile profile of the load
     * @param host host of the case
     * @param tier tier whose executor runs the program
     * @return the state with new cells
     * @throws IllegalArgumentException if the root is not a file of the load
     */
    @NotNull
    static ScriptRun of(@NotNull final Map<String, byte[]> files, @NotNull final String root,
                        @NotNull final XiniProfile profile, @NotNull final CaseHost host,
                        @NotNull final ExecutionTier tier) {
        return new ScriptRun(Objects.requireNonNull(files, "files"), Objects.requireNonNull(root, "root"),
                Objects.requireNonNull(profile, "profile"), Objects.requireNonNull(host, "host"),
                Objects.requireNonNull(tier, "tier"), null);
    }

    /**
     * Builds the state after a change of files and derives its cells from this state.
     *
     * @param replaced files that replace files of this state, or are added to it, by name
     * @return the next state
     */
    @NotNull
    ScriptRun next(@NotNull final Map<String, byte[]> replaced) {
        final Map<String, byte[]> next = new LinkedHashMap<>(this.files);
        next.putAll(Objects.requireNonNull(replaced, "replaced"));
        return new ScriptRun(next, this.root, this.profile, this.host, this.tier, this);
    }

    /**
     * Reads one computed key through the cells of this state.
     *
     * @param key path of the key
     * @return its outcome
     * @throws IllegalStateException if the program has errors
     */
    @NotNull
    ScriptOutcome read(@NotNull final XiniPath key) {
        return this.cells.run(this.executor(), this.limited(ExecutionRequest.evaluate(key))).single();
    }

    /**
     * Reads one computed key through the cells of this state under a cancellation another thread may fire.
     *
     * @param key path of the key
     * @param cancellation token whose cancellation stops the evaluation
     * @return its outcome
     * @throws IllegalStateException if the program has errors
     */
    @NotNull
    ScriptOutcome read(@NotNull final XiniPath key, @NotNull final Cancellation cancellation) {
        return this.cells.run(this.executor(), this.limited(ExecutionRequest.evaluate(key))
                .withCancellation(cancellation)).single();
    }

    /**
     * Reads one computed key on new empty cells, so nothing is answered from a memo.
     *
     * @param key path of the key
     * @return its outcome
     * @throws IllegalStateException if the program has errors
     */
    @NotNull
    ScriptOutcome fresh(@NotNull final XiniPath key) {
        this.executor();
        final ComputedCells empty = ComputedCells.create(this.scripts.view(this.queries, this.snapshot));
        try (ScriptExecutor fresh = this.tier.create(new TierInput(this.scripts.program(this.queries, empty),
                this.host.policy(), this.files, this.root, this.profile, this.host))) {
            return empty.run(fresh, this.limited(ExecutionRequest.evaluate(key))).single();
        }
    }

    /**
     * Calls one script function through the cells of this state.
     *
     * @param function path of the function
     * @param arguments arguments in parameter order
     * @return its outcome
     * @throws IllegalStateException if the program has errors
     */
    @NotNull
    ScriptOutcome call(@NotNull final XiniPath function, @NotNull final List<XiniValue> arguments) {
        return this.cells.run(this.executor(), this.limited(ExecutionRequest.call(function, arguments))).single();
    }

    /**
     * Runs one check through the cells of this state.
     *
     * @param check path of the check
     * @return its outcome: {@code true} when it passes, otherwise the trap of its failure
     * @throws IllegalStateException if the program has errors
     */
    @NotNull
    ScriptOutcome check(@NotNull final XiniPath check) {
        return this.cells.run(this.executor(), this.limited(ExecutionRequest.check(List.of(check)))).single();
    }

    /**
     * Returns the checks that run, in the order the load runs them.
     *
     * @return the check paths
     */
    @NotNull
    @Unmodifiable
    List<XiniPath> checks() {
        final List<XiniPath> checks = new ArrayList<>();
        for (final ScriptForms.Form form : this.queries.get(XiniScriptQueries.SCRIPT_FORMS, this.load).checks()) {
            checks.add(form.definition().path());
        }
        return List.copyOf(checks);
    }

    /**
     * Returns the host of the case.
     *
     * @return host settings, grants and calls
     */
    @NotNull
    CaseHost host() {
        return this.host;
    }

    /**
     * Returns the resolved snapshot of this state.
     *
     * @return the snapshot
     */
    @NotNull
    XiniResolvedSnapshot snapshot() {
        return this.snapshot;
    }

    /**
     * Returns the evaluation log of the cells of this state.
     *
     * @return the live log
     */
    @NotNull
    EvaluationLog log() {
        return this.cells.log();
    }

    /**
     * Returns the computed keys whose scripts run, in the order of the resolved snapshot.
     *
     * @return the keys
     */
    @NotNull
    @Unmodifiable
    List<XiniPath> computedKeys() {
        return this.computed(true);
    }

    /**
     * Returns the computed keys whose scripts do not run under the modes of the load, in snapshot order.
     *
     * @return the keys
     */
    @NotNull
    @Unmodifiable
    List<XiniPath> denied() {
        return this.computed(false);
    }

    /**
     * Returns the diagnostics of constants that failed while the load was prepared.
     *
     * @return the failures in order
     */
    @NotNull
    @Unmodifiable
    List<Diagnostic> constantFailures() {
        return this.scripts.constantFailures();
    }

    /**
     * Returns the position of a diagnostic of this load as {@code line:column}, both one-based and counted in code
     * points, or {@code -} when it has no anchor.
     *
     * @param diagnostic diagnostic of this load
     * @return the position text
     */
    @NotNull
    String position(@NotNull final Diagnostic diagnostic) {
        final Span span = diagnostic.anchorSpan();
        if (span == null) {
            return "-";
        }
        final XiniSourceGraph graph = this.queries.get(XiniModelQueries.SOURCE_GRAPH, this.load);
        final SourceText text = graph.sources().unit(span.unit()).text();
        return (text.lines().lineOf(span.start()) + 1) + ":"
                + (text.lines().column(span.start(), ColumnUnit.CODE_POINT) + 1);
    }

    /**
     * Closes the executor of this state.
     */
    @Override
    public void close() {
        if (this.executor != null) {
            this.executor.close();
        }
    }

    /**
     * Returns the computed keys of the snapshot that run or that do not.
     *
     * @param runs {@code true} for the keys that run
     * @return the keys in snapshot order
     */
    @NotNull
    @Unmodifiable
    private List<XiniPath> computed(final boolean runs) {
        final List<XiniPath> keys = new ArrayList<>();
        for (final XiniPath path : this.snapshot.paths()) {
            final KeyFacts facts = this.queries.get(XiniScriptQueries.KEY_TYPE, new KeyRef(this.load, path));
            if (facts.form() == KeyFacts.Form.COMPUTED && facts.runs() == runs) {
                keys.add(path);
            }
        }
        return List.copyOf(keys);
    }

    /**
     * Applies the limits of the case host to a request.
     *
     * @param request request
     * @return the limited request
     */
    @NotNull
    private ExecutionRequest limited(@NotNull final ExecutionRequest request) {
        return request.withLimits(this.host.limits());
    }

    /**
     * Returns the executor of this state.
     *
     * @return the executor
     * @throws IllegalStateException if the program has errors
     */
    @NotNull
    private ScriptExecutor executor() {
        if (this.executor == null) {
            throw new IllegalStateException("execution kind on a load with errors");
        }
        return this.executor;
    }

    /**
     * Computes every path whose resolved entry differs between two snapshots: present in one only, or with another
     * value or another declared type.
     *
     * @param before snapshot of the earlier state
     * @param after snapshot of the later state
     * @return the changed paths, earlier paths first
     */
    @NotNull
    @Unmodifiable
    static List<XiniPath> changed(@NotNull final XiniResolvedSnapshot before,
                                  @NotNull final XiniResolvedSnapshot after) {
        final Set<XiniPath> changed = new LinkedHashSet<>();
        for (final XiniPath path : before.paths()) {
            if (differs(before.find(path), after.find(path))) {
                changed.add(path);
            }
        }
        for (final XiniPath path : after.paths()) {
            if (differs(before.find(path), after.find(path))) {
                changed.add(path);
            }
        }
        return List.copyOf(changed);
    }

    /**
     * Reports whether two resolved entries of one path differ in presence, value or declared type.
     *
     * @param before earlier entry, or {@code null} when absent
     * @param after later entry, or {@code null} when absent
     * @return {@code true} when they differ
     */
    private static boolean differs(@Nullable final ResolvedEntry before, @Nullable final ResolvedEntry after) {
        if (before == null || after == null) {
            return before != after;
        }
        return !Objects.equals(before.value(), after.value())
                || !Objects.equals(before.declaredType(), after.declaredType());
    }
}
