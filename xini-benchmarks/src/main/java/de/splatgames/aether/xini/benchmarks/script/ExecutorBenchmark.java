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

package de.splatgames.aether.xini.benchmarks.script;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.benchmarks.fixture.BenchmarkTexts;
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
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.ComputedCells;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import de.splatgames.aether.xini.runtime.eval.InProcessExecutor;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.load.LoadScripts;
import de.splatgames.aether.xini.runtime.load.XiniRuntimeQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Measures one computed value at the runtime level, on the shared evaluation pool and on the caller thread.
 * The score is microseconds per read, setup excluded. The facade always runs scripts on the shared pool, so the
 * comparison between handing the script to a pool thread and running it in place is only visible below it.
 *
 * <p>The state wires one load of {@link BenchmarkTexts#ANSWER_TEXT} the way the facade does: an in-memory resource
 * snapshot, a {@link LoadKey}, the load options with the script ceiling {@code ALLOW}, no host grants, and
 * {@link LoadScripts} whose constants run on the preparing thread. The same wiring, with an evaluator, a policy and a
 * blocking filter, is the {@code LoadFixture} of the runtime tests; the two are copies.
 *
 * <p>{@link #firstRead(Wired)} builds fresh cells, a program and an executor on every call and closes the executor
 * before it returns. The load caches its compiled scripts and setup compiles the answer once, so the "first"
 * read of every call measures building cells and a program, opening an executor and running the script, and
 * excludes compilation. {@link #memoisedRead(Wired)} reads from cells that setup has already settled, through an
 * executor the state keeps open until teardown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ComputedValueBenchmark
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class ExecutorBenchmark {

    /**
     * Path of the computed key of the answer text.
     */
    @NotNull
    static final XiniPath ANSWER = XiniPath.parse("calc.answer");

    /**
     * Name of the in-memory resource.
     */
    @NotNull
    private static final String NAME = "answer.xini";

    /**
     * Parameter value that selects the shared evaluation pool.
     */
    @NotNull
    private static final String POOL = "pool";

    /**
     * Parameter value that selects the caller thread.
     */
    @NotNull
    private static final String CALLER = "caller";

    /**
     * Creates benchmark state for JMH.
     */
    public ExecutorBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Computes the answer on fresh cells: builds the program, opens the selected executor, runs the script and closes
     * the executor.
     *
     * @param state the prepared load
     * @return the outcome, a value of kind {@code INTEGER} with the text 42
     */
    @Benchmark
    @NotNull
    public ScriptOutcome firstRead(@NotNull final Wired state) {
        final ComputedCells cells = ComputedCells.create(state.view());
        final ScriptProgram program = state.scripts().program(state.queries(), cells);
        try (InProcessExecutor executor = state.open(program)) {
            return cells.run(executor, ExecutionRequest.evaluate(ANSWER)).single();
        }
    }

    /**
     * Reads the answer from cells on which it is already settled.
     *
     * @param state the prepared load with settled cells
     * @return the outcome, a value of kind {@code INTEGER} with the text 42
     */
    @Benchmark
    @NotNull
    public ScriptOutcome memoisedRead(@NotNull final Wired state) {
        return state.settledCells().run(state.settledExecutor(), ExecutionRequest.evaluate(ANSWER)).single();
    }

    /**
     * Holds the wired load, the settled cells and the executor of the memoised read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #firstRead(Wired)
     */
    @State(Scope.Benchmark)
    public static class Wired {

        /**
         * Executor of the script: {@code pool} for the shared evaluation pool, {@code caller} for the calling thread.
         */
        @Param({"pool", "caller"})
        @NotNull
        public String executor = POOL;

        /**
         * Query evaluator of the load; {@code null} before setup and after teardown.
         */
        @Nullable
        private QueryEvaluator queries;

        /**
         * Scripts of the load; {@code null} before setup and after teardown.
         */
        @Nullable
        private LoadScripts scripts;

        /**
         * View of the loaded configuration; {@code null} before setup and after teardown.
         */
        @Nullable
        private ConfigurationView view;

        /**
         * Program built on the settled cells; {@code null} before setup and after teardown.
         */
        @Nullable
        private ScriptProgram program;

        /**
         * Cells on which the answer is settled; {@code null} before setup and after teardown.
         */
        @Nullable
        private ComputedCells cells;

        /**
         * Executor of the memoised read, open from setup to teardown; {@code null} outside.
         */
        @Nullable
        private InProcessExecutor settled;

        /**
         * Creates benchmark state for JMH.
         */
        public Wired() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Wires the load, settles the answer on cells of its own and keeps their executor open.
         *
         * @throws IllegalArgumentException if {@code executor} names no executor
         * @throws IllegalStateException if the answer text does not resolve or its program has errors
         */
        @Setup(Level.Trial)
        public void setUp() {
            if (!POOL.equals(this.executor) && !CALLER.equals(this.executor)) {
                throw new IllegalArgumentException("executor must be pool or caller: " + this.executor);
            }
            final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                    LoadLimits.MAX_FILE_BYTES_CEILING);
            final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(
                    Map.of(NAME, BenchmarkTexts.ANSWER_TEXT.getBytes(StandardCharsets.UTF_8)), decoder));
            if (!(resources.resolve(NAME, null) instanceof final ResourceLookup.Found found)) {
                throw new IllegalStateException("the answer text does not resolve");
            }
            final LoadKey load = LoadKey.of(found.resource());
            final LoadScripts loadScripts = LoadScripts.create(load, ScriptLimits.defaults());
            final QueryEvaluator evaluator = QueryEvaluator.builder()
                    .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources)
                            .withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW))
                            .withSymbols(XiniSymbols.platform()))
                    .input(XiniRuntimeQueries.SCRIPTS, load, loadScripts)
                    .input(XiniScriptQueries.HOST_GRANTS, load, HostGrants.NONE)
                    .cancellation(Cancellation.NONE)
                    .build();
            loadScripts.prepare(evaluator);
            final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, load);
            final ConfigurationView configuration = loadScripts.view(evaluator, snapshot, file -> true);
            // the facade builds the same view: a file is judged writable when a write commits, not when it is read
            final ComputedCells settledCells = ComputedCells.create(configuration);
            final ScriptProgram settledProgram = loadScripts.program(evaluator, settledCells);
            if (settledProgram.hasErrors()) {
                throw new IllegalStateException("the answer program has errors");
            }
            this.queries = evaluator;
            this.scripts = loadScripts;
            this.view = configuration;
            this.program = settledProgram;
            this.cells = settledCells;
            this.settled = this.open(settledProgram);
            settledCells.run(this.settled, ExecutionRequest.evaluate(ANSWER)).single();
        }

        /**
         * Closes the executor of the memoised read and drops the load. Safe to call twice and after a failed setup.
         */
        @TearDown(Level.Trial)
        public void tearDown() {
            final InProcessExecutor open = this.settled;
            this.settled = null;
            this.cells = null;
            this.program = null;
            this.view = null;
            this.scripts = null;
            this.queries = null;
            if (open != null) {
                open.close();
            }
        }

        /**
         * Opens the selected executor on a program.
         *
         * @param target program the executor runs
         * @return a new executor the caller closes
         */
        @NotNull
        InProcessExecutor open(@NotNull final ScriptProgram target) {
            return CALLER.equals(this.executor) ? InProcessExecutor.callerThread(target)
                    : InProcessExecutor.create(target);
        }

        /**
         * Returns the query evaluator of the load.
         *
         * @return the evaluator
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        QueryEvaluator queries() {
            return require(this.queries);
        }

        /**
         * Returns the scripts of the load.
         *
         * @return the scripts
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        LoadScripts scripts() {
            return require(this.scripts);
        }

        /**
         * Returns the view of the loaded configuration.
         *
         * @return the view
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        ConfigurationView view() {
            return require(this.view);
        }

        /**
         * Returns the program built on the settled cells.
         *
         * @return the program
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        ScriptProgram program() {
            return require(this.program);
        }

        /**
         * Returns the cells on which the answer is settled.
         *
         * @return the cells
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        ComputedCells settledCells() {
            return require(this.cells);
        }

        /**
         * Returns the executor of the memoised read.
         *
         * @return the open executor
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        InProcessExecutor settledExecutor() {
            return require(this.settled);
        }

        /**
         * Returns a prepared part of the state.
         *
         * @param <T> type of the part
         * @param value the part, {@code null} outside setup and teardown
         * @return the part
         * @throws IllegalStateException if {@code value} is {@code null}
         */
        @NotNull
        private static <T> T require(@Nullable final T value) {
            if (value == null) {
                throw new IllegalStateException("setUp has not run");
            }
            return value;
        }
    }
}
