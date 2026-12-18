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

package de.splatgames.aether.xini.benchmarks.facade;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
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
import org.openjdk.jmh.annotations.Warmup;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Measures typed reads on a loaded configuration.
 * The score is nanoseconds per lookup by dotted path on a configuration of 1,000 keys that is loaded once per trial.
 * The keys sit in the middle section of 250.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniConfig
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class TypedReadBenchmark {

    /**
     * Path of the integer key.
     */
    @NotNull
    static final String PORT = "service_125.port";

    /**
     * Path of the string key.
     */
    @NotNull
    static final String NAME = "service_125.name";

    /**
     * Path of the boolean key.
     */
    @NotNull
    static final String ENABLED = "service_125.enabled";

    /**
     * Path of the duration key.
     */
    @NotNull
    static final String TIMEOUT = "service_125.timeout";

    /**
     * Creates benchmark state for JMH.
     */
    public TypedReadBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Reads an integer by path.
     *
     * @param state the loaded configuration
     * @return the value
     */
    @Benchmark
    public int readInt(@NotNull final Loaded state) {
        return state.config().getInt(PORT);
    }

    /**
     * Reads a string by path.
     *
     * @param state the loaded configuration
     * @return the value
     */
    @Benchmark
    @NotNull
    public String readString(@NotNull final Loaded state) {
        return state.config().getString(NAME);
    }

    /**
     * Reads a boolean by path.
     *
     * @param state the loaded configuration
     * @return the value
     */
    @Benchmark
    public boolean readBoolean(@NotNull final Loaded state) {
        return state.config().getBoolean(ENABLED);
    }

    /**
     * Reads a duration by path.
     *
     * @param state the loaded configuration
     * @return the value
     */
    @Benchmark
    @NotNull
    public Duration readDuration(@NotNull final Loaded state) {
        return state.config().getDuration(TIMEOUT);
    }

    /**
     * Holds the configuration the reads run against.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #readInt(Loaded)
     */
    @State(Scope.Benchmark)
    public static class Loaded {

        /**
         * Configuration loaded in setup; an empty placeholder before.
         */
        @NotNull
        private XiniConfig config = Xini.parse("");

        /**
         * Creates benchmark state for JMH.
         */
        public Loaded() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Loads the typed fixture.
         */
        @Setup(Level.Trial)
        public void setUp() {
            this.config = Xini.load(XiniSource.text(BenchmarkInputs.TYPED_NAME, BenchmarkInputs.typedText()));
        }

        /**
         * Returns the loaded configuration for the benchmark and smoke test.
         *
         * @return the loaded configuration
         */
        @NotNull
        XiniConfig config() {
            return this.config;
        }
    }
}
