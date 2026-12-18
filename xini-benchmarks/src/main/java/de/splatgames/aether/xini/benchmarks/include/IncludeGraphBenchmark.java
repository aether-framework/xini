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

package de.splatgames.aether.xini.benchmarks.include;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.benchmarks.fixture.BenchmarkTexts;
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

import java.util.concurrent.TimeUnit;

/**
 * Measures a snapshot across a flat include graph of 1, 16 and 256 in-memory files under the default limits.
 * The score is milliseconds per load and snapshot, setup excluded. 256 files is the default ceiling on the files of
 * one load, so the largest graph is the largest a default loader accepts. The graph is flat on purpose: the root
 * includes every part directly, which isolates the cost per file from the cost of include depth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BenchmarkTexts#includeGraph(int)
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class IncludeGraphBenchmark {

    /**
     * Creates benchmark state for JMH.
     */
    public IncludeGraphBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Loads the graph from its root, takes a snapshot and counts its keys.
     *
     * @param state the prepared loader and source
     * @return the number of keys: 1, 151 or 2,551
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the fixture reports an error
     */
    @Benchmark
    public int snapshot(@NotNull final Graph state) {
        return state.loader().load(state.source()).snapshot().keys().size();
    }

    /**
     * Holds the default loader and the in-memory graph.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #snapshot(Graph)
     */
    @State(Scope.Benchmark)
    public static class Graph {

        /**
         * Number of files in the graph, root included.
         */
        @Param({"1", "16", "256"})
        public int files;

        /**
         * Loader with the default limits.
         */
        @NotNull
        private XiniLoader loader = Xini.loader().build();

        /**
         * Source of the root file; {@code null} before setup and after teardown.
         */
        @Nullable
        private XiniSource source;

        /**
         * Creates benchmark state for JMH.
         */
        public Graph() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Builds the loader and the graph of the configured size.
         *
         * @throws IllegalArgumentException if {@code files} is outside 1 to 256
         */
        @Setup(Level.Trial)
        public void setUp() {
            this.loader = Xini.loader().build();
            this.source = XiniSource.memory(XiniMemoryFiles.of(BenchmarkTexts.includeGraph(this.files)),
                    BenchmarkTexts.ROOT_NAME);
        }

        /**
         * Drops the source. Safe to call twice and before setup.
         */
        @TearDown(Level.Trial)
        public void tearDown() {
            this.source = null;
        }

        /**
         * Returns the loader.
         *
         * @return the loader
         */
        @NotNull
        XiniLoader loader() {
            return this.loader;
        }

        /**
         * Returns the source of the root file.
         *
         * @return the source
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        XiniSource source() {
            final XiniSource prepared = this.source;
            if (prepared == null) {
                throw new IllegalStateException("setUp has not run");
            }
            return prepared;
        }
    }
}
