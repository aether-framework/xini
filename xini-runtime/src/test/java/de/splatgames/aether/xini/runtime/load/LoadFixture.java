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
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.ComputedCells;
import de.splatgames.aether.xini.runtime.eval.InProcessExecutor;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.host.XiniCapabilities;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * One load built with the production queries: the files, the query evaluator with the scripts of the load as its
 * input, the memo cells of the state, the program and an executor on the calling thread.
 *
 * <p>{@link #next} builds the state after a change from new file texts and derives its cells from the cells of this
 * state, as a host does after a {@code set}.
 *
 * <p>The state of {@code de.splatgames.aether.xini.benchmarks.script.ExecutorBenchmark} in {@code xini-benchmarks}
 * repeats this wiring without the evaluator, the policy and the blocking filter; a change here belongs there too.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoadFixture implements AutoCloseable {

    /**
     * Header of a file that requests the execution of scripts.
     */
    @NotNull
    static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * The load.
     */
    @NotNull
    final LoadKey load;

    /**
     * Queries of the load.
     */
    @NotNull
    final QueryEvaluator queries;

    /**
     * Scripts of the load, prepared.
     */
    @NotNull
    final LoadScripts scripts;

    /**
     * Resolved snapshot of the load.
     */
    @NotNull
    final XiniResolvedSnapshot snapshot;

    /**
     * Memo cells of the state.
     */
    @NotNull
    final ComputedCells cells;

    /**
     * Program of the state.
     */
    @NotNull
    final ScriptProgram program;

    /**
     * Evaluator that runs the constants.
     */
    @NotNull
    private final Evaluator evaluator;

    /**
     * Executor of the program, or {@code null} for a load with errors.
     */
    @Nullable
    private final ScriptExecutor executor;

    /**
     * Grants of the host to every run, or {@code null} for an executor without grants.
     */
    @Nullable
    private final ScriptPolicy policy;

    /**
     * Builds and prepares a load.
     *
     * @param files names and texts, the root first
     * @param limits limits of each constant
     * @param previous cells of the state before, or {@code null} for a first state
     * @param changed paths changed since the state before
     * @param policy grants of the host, or {@code null} for none
     * @param blocking diagnostics of the script check that keep the constants from running, or {@code null} for the
     *         errors
     */
    private LoadFixture(@NotNull final Map<String, String> files, @NotNull final ScriptLimits limits,
                        @Nullable final ComputedCells previous, @NotNull final List<XiniPath> changed,
                        @Nullable final ScriptPolicy policy, @Nullable final Predicate<? super Diagnostic> blocking) {
        this.policy = policy;
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final Map<String, byte[]> bytes = new LinkedHashMap<>();
        files.forEach((name, text) -> bytes.put(name, text.getBytes(StandardCharsets.UTF_8)));
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(bytes, decoder));
        final String root = files.keySet().iterator().next();
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(root, null);
        this.load = LoadKey.of(found.resource());
        this.evaluator = Evaluator.builder().callerThread().build();
        this.scripts = LoadScripts.create(this.load, this.evaluator, limits);
        this.queries = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, this.load, XiniLoadOptions.of(resources)
                        .withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW))
                        .withSymbols(XiniSymbols.platform()))
                .input(XiniRuntimeQueries.SCRIPTS, this.load, this.scripts)
                .input(XiniScriptQueries.HOST_GRANTS, this.load,
                        policy == null ? HostGrants.NONE : XiniCapabilities.grants(policy))
                .cancellation(Cancellation.NONE)
                .build();
        if (blocking == null) {
            this.scripts.prepare(this.queries);
        } else {
            this.scripts.prepare(this.queries, blocking);
        }
        this.snapshot = this.queries.get(XiniModelQueries.SNAPSHOT, this.load);
        this.cells = previous == null ? ComputedCells.create(this.scripts.view(this.queries, this.snapshot))
                : previous.derive(this.scripts.view(this.queries, this.snapshot), changed);
        this.program = this.scripts.program(this.queries, this.cells);
        this.executor = this.program.hasErrors() ? null : this.executor(this.program);
    }

    /**
     * Loads files with the default limits.
     *
     * @param namesAndTexts names and texts in turn, the root first
     * @return the prepared load
     */
    @NotNull
    static LoadFixture of(@NotNull final String... namesAndTexts) {
        return new LoadFixture(files(namesAndTexts), ScriptLimits.defaults(), null, List.of(), null, null);
    }

    /**
     * Loads files whose runs the host grants a policy.
     *
     * @param policy grants of the host to every run of this state and of the states after it
     * @param namesAndTexts names and texts in turn, the root first
     * @return the prepared load
     */
    @NotNull
    static LoadFixture withPolicy(@NotNull final ScriptPolicy policy, @NotNull final String... namesAndTexts) {
        return new LoadFixture(files(namesAndTexts), ScriptLimits.defaults(), null, List.of(), policy, null);
    }

    /**
     * Loads files with the given limits for constants.
     *
     * @param limits limits of each constant
     * @param namesAndTexts names and texts in turn, the root first
     * @return the prepared load
     */
    @NotNull
    static LoadFixture withLimits(@NotNull final ScriptLimits limits, @NotNull final String... namesAndTexts) {
        return new LoadFixture(files(namesAndTexts), limits, null, List.of(), null, null);
    }

    /**
     * Loads files whose constants run unless a diagnostic of the script check blocks them.
     *
     * @param blocking diagnostics of the script check that keep the constants from running
     * @param namesAndTexts names and texts in turn, the root first
     * @return the prepared load
     */
    @NotNull
    static LoadFixture blockedBy(@NotNull final Predicate<? super Diagnostic> blocking,
                                 @NotNull final String... namesAndTexts) {
        return new LoadFixture(files(namesAndTexts), ScriptLimits.defaults(), null, List.of(), null, blocking);
    }

    /**
     * Builds the next state from new file texts and derives its cells from this state.
     *
     * @param changed changed paths
     * @param namesAndTexts names and texts in turn, the root first
     * @return the next state
     */
    @NotNull
    LoadFixture next(@NotNull final List<String> changed, @NotNull final String... namesAndTexts) {
        final List<XiniPath> paths = new ArrayList<>();
        for (final String name : changed) {
            paths.add(XiniPath.parse(name));
        }
        return new LoadFixture(files(namesAndTexts), ScriptLimits.defaults(), this.cells, paths, this.policy, null);
    }

    /**
     * Reads one computed key through the cells.
     *
     * @param key path of the key
     * @return the outcome
     */
    @NotNull
    ScriptOutcome read(@NotNull final String key) {
        return this.run(ExecutionRequest.evaluate(XiniPath.parse(key)));
    }

    /**
     * Runs a request through the cells.
     *
     * @param request request with one target
     * @return the outcome
     * @throws IllegalStateException if the load has errors
     */
    @NotNull
    ScriptOutcome run(@NotNull final ExecutionRequest request) {
        if (this.executor == null) {
            throw new IllegalStateException("the load has errors");
        }
        return this.cells.run(this.executor, request).single();
    }

    /**
     * Runs a request with any number of targets through the cells of the state.
     *
     * @param request request
     * @return its response
     * @throws IllegalStateException if the load has errors
     */
    @NotNull
    ExecutionResponse runAll(@NotNull final ExecutionRequest request) {
        if (this.executor == null) {
            throw new IllegalStateException("the load has errors");
        }
        return this.cells.run(this.executor, request);
    }

    /**
     * Runs a request of this state with empty memo cells of its own, so nothing is answered from a memo.
     *
     * @param request request with one target
     * @return the outcome
     * @throws IllegalStateException if the load has errors
     */
    @NotNull
    ScriptOutcome fresh(@NotNull final ExecutionRequest request) {
        if (this.executor == null) {
            throw new IllegalStateException("the load has errors");
        }
        final ComputedCells empty = ComputedCells.create(this.scripts.view(this.queries, this.snapshot));
        try (ScriptExecutor fresh = this.executor(this.scripts.program(this.queries, empty))) {
            return empty.run(fresh, request).single();
        }
    }

    /**
     * Creates an executor on the calling thread with the grants of this load.
     *
     * @param scripts program to run
     * @return a new executor
     */
    @NotNull
    ScriptExecutor executor(@NotNull final ScriptProgram scripts) {
        return this.policy == null ? InProcessExecutor.callerThread(scripts)
                : InProcessExecutor.create(scripts, this.evaluator, this.policy);
    }

    /**
     * Returns the resource of a file of the load.
     *
     * @param name name of the file
     * @return its resource
     */
    @NotNull
    ResourceId resource(@NotNull final String name) {
        return this.snapshot.files().stream().map(this.snapshot::resource)
                .filter(resource -> resource.canonical().endsWith(name)).findFirst().orElseThrow();
    }

    /**
     * Returns the error diagnostics of the script check.
     *
     * @return codes and messages of the errors
     */
    @NotNull
    List<String> errors() {
        final Boolean _ = this.queries.get(XiniScriptQueries.SCRIPT_CHECK, this.load);
        return this.queries.accumulated(XiniScriptQueries.SCRIPT_CHECK, this.load, Accumulator.DIAGNOSTICS).stream()
                .filter(diagnostic -> diagnostic.severity().isError())
                .map(LoadFixture::describe).toList();
    }

    /**
     * Describes a diagnostic by its code and message.
     *
     * @param diagnostic the diagnostic
     * @return code, a space and the plain message
     */
    @NotNull
    static String describe(@NotNull final Diagnostic diagnostic) {
        return diagnostic.code().id() + " " + diagnostic.message().toPlainString();
    }

    /**
     * Pairs names and texts.
     *
     * @param namesAndTexts names and texts in turn
     * @return the files in order
     */
    @NotNull
    private static Map<String, String> files(@NotNull final String... namesAndTexts) {
        final Map<String, String> files = new LinkedHashMap<>();
        for (int index = 0; index < namesAndTexts.length; index += 2) {
            files.put(namesAndTexts[index], namesAndTexts[index + 1]);
        }
        return files;
    }

    /**
     * Closes the executor and the evaluator of the constants.
     */
    @Override
    public void close() {
        if (this.executor != null) {
            this.executor.close();
        }
        this.evaluator.close();
    }
}
