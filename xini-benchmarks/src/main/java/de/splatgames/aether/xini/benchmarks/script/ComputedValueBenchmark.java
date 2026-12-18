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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.benchmarks.fixture.BenchmarkTexts;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

/**
 * Measures what a user pays for one computed value through the facade: a load, a load with the first read, and a
 * read of a value that has already been computed. The score is microseconds per operation, setup excluded.
 *
 * <p>The file is {@link BenchmarkTexts#ANSWER_TEXT}, whose {@code calc.answer} doubles {@code calc.base} to 42. The
 * loader grants scripts with {@link ScriptMode#ALLOW}; without that grant the load reports the denial and the read
 * throws, so a lost grant fails the benchmark instead of timing the error path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutorBenchmark
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class ComputedValueBenchmark {

    /**
     * Dotted path of the computed key.
     */
    @NotNull
    private static final String ANSWER = "calc.answer";

    /**
     * Name of the in-memory source.
     */
    @NotNull
    private static final String NAME = "answer.xini";

    /**
     * Creates benchmark state for JMH.
     */
    public ComputedValueBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Loads the file without reading the computed key.
     *
     * @param state the prepared loader and source
     * @return the number of keys, 2
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the fixture reports an error
     */
    @Benchmark
    public int load(@NotNull final Source state) {
        return state.loader().load(state.source()).keys().size();
    }

    /**
     * Loads the file and reads the computed key once, which runs its script.
     *
     * @param state the prepared loader and source
     * @return the answer, 42
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the fixture reports an error
     * @throws de.splatgames.aether.xini.exception.XiniScriptException if the script is denied or fails
     */
    @Benchmark
    public int loadAndFirstRead(@NotNull final Source state) {
        return state.loader().load(state.source()).getInt(ANSWER);
    }

    /**
     * Reads the computed key of a configuration on which it has already been read.
     *
     * @param state the loaded and read configuration
     * @return the answer, 42
     * @throws de.splatgames.aether.xini.exception.XiniScriptException if the script is denied or fails
     */
    @Benchmark
    public int memoisedRead(@NotNull final Loaded state) {
        return state.config().getInt(ANSWER);
    }

    /**
     * Builds the measured loader, which grants scripts.
     *
     * @return a loader with the default limits and the script ceiling {@code ALLOW}
     */
    @NotNull
    static XiniLoader scriptLoader() {
        return Xini.loader().scripts(ScriptMode.ALLOW).build();
    }

    /**
     * Holds the script-granting loader and the source of the answer text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #load(Source)
     */
    @State(Scope.Benchmark)
    public static class Source {

        /**
         * Loader built in setup.
         */
        @NotNull
        private XiniLoader loader = scriptLoader();

        /**
         * Source of the answer text; {@code null} before setup and after teardown.
         */
        @Nullable
        private XiniSource source;

        /**
         * Creates benchmark state for JMH.
         */
        public Source() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Builds the loader and the source.
         */
        @Setup(Level.Trial)
        public void setUp() {
            this.loader = scriptLoader();
            this.source = XiniSource.text(NAME, BenchmarkTexts.ANSWER_TEXT);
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
         * Returns the source.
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

    /**
     * Holds a configuration whose computed key has been read once, so that further reads are memoised.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #memoisedRead(Loaded)
     */
    @State(Scope.Benchmark)
    public static class Loaded {

        /**
         * Loaded and read configuration; {@code null} before setup and after teardown.
         */
        @Nullable
        private XiniConfig config;

        /**
         * Creates benchmark state for JMH.
         */
        public Loaded() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Loads the answer text and reads the computed key once.
         *
         * @throws de.splatgames.aether.xini.exception.XiniScriptException if the script is denied or fails
         */
        @Setup(Level.Trial)
        public void setUp() {
            final XiniConfig loaded = scriptLoader().load(XiniSource.text(NAME, BenchmarkTexts.ANSWER_TEXT));
            loaded.getInt(ANSWER);
            this.config = loaded;
        }

        /**
         * Drops the configuration. Safe to call twice and before setup.
         */
        @TearDown(Level.Trial)
        public void tearDown() {
            this.config = null;
        }

        /**
         * Returns the read configuration.
         *
         * @return the configuration
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        XiniConfig config() {
            final XiniConfig loaded = this.config;
            if (loaded == null) {
                throw new IllegalStateException("setUp has not run");
            }
            return loaded;
        }
    }
}
