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

import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoader;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Measures first reads of 64 computed keys by 1, 4 or 16 concurrent readers on one configuration.
 * The score is milliseconds per batch of 64 reads. One reader is the serial baseline; more readers show what
 * contention on the configuration's computed cells costs or saves.
 *
 * <p>Every invocation reads a configuration that no read has touched: an invocation-level setup loads
 * {@link BenchmarkTexts#computed(int) computed(64)} afresh, outside the measured time. JMH warns that invocation-level
 * fixtures distort scores of operations shorter than about a millisecond, because their bookkeeping is timed with the
 * operation. One batch of 64 first reads takes milliseconds, so the distortion stays small. Folding the load into the
 * operation instead would hide the contention behind the load.
 *
 * <p>Every wait is bounded: a read result is awaited for at most 30 seconds, and teardown waits at most 10 seconds
 * for the reader threads to end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ComputedValueBenchmark
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class ParallelReadBenchmark {

    /**
     * Number of computed keys read per invocation.
     */
    static final int KEYS = 64;

    /**
     * Longest wait for one read result, in seconds.
     */
    private static final long READ_TIMEOUT_SECONDS = 30;

    /**
     * Longest wait for the reader threads to end, in seconds.
     */
    private static final long TERMINATION_TIMEOUT_SECONDS = 10;

    /**
     * Name of the in-memory source.
     */
    @NotNull
    private static final String NAME = "computed.xini";

    /**
     * Creates benchmark state for JMH.
     */
    public ParallelReadBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Reads every computed key of a fresh configuration on the reader pool and sums the values.
     *
     * @param state the reader pool and the fresh configuration
     * @return the sum of the 64 values, 4032
     * @throws InterruptedException if the calling thread is interrupted while waiting
     * @throws ExecutionException if a read fails
     * @throws TimeoutException if a read does not finish within 30 seconds
     */
    @Benchmark
    public long firstReads(@NotNull final Reads state)
            throws InterruptedException, ExecutionException, TimeoutException {
        final XiniConfig config = state.config();
        final ExecutorService pool = state.pool();
        final List<Future<Integer>> reads = new ArrayList<>(KEYS);
        for (int i = 0; i < KEYS; i++) {
            final String key = "calc.value_" + i;
            reads.add(pool.submit(() -> config.getInt(key)));
        }
        long sum = 0;
        for (final Future<Integer> read : reads) {
            sum += read.get(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
        return sum;
    }

    /**
     * Holds the loader, the reader pool and the configuration of the current invocation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #firstReads(Reads)
     */
    @State(Scope.Benchmark)
    public static class Reads {

        /**
         * Number of reader threads.
         */
        @Param({"1", "4", "16"})
        public int readers = 1;

        /**
         * Script-granting loader; {@code null} before setup and after teardown.
         */
        @Nullable
        private XiniLoader loader;

        /**
         * Pool of daemon reader threads; {@code null} before setup and after teardown.
         */
        @Nullable
        private ExecutorService pool;

        /**
         * Configuration of the current invocation; {@code null} until the first invocation setup.
         */
        @Nullable
        private XiniConfig config;

        /**
         * Creates benchmark state for JMH.
         */
        public Reads() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Builds the loader and starts a fixed pool of {@code readers} daemon threads.
         *
         * @throws IllegalArgumentException if {@code readers} is less than one
         */
        @Setup(Level.Trial)
        public void setUp() {
            if (this.readers < 1) {
                throw new IllegalArgumentException("readers must be positive: " + this.readers);
            }
            this.loader = ComputedValueBenchmark.scriptLoader();
            this.pool = Executors.newFixedThreadPool(this.readers,
                    Thread.ofPlatform().daemon().name("xini-benchmark-reader-", 0).factory());
        }

        /**
         * Loads a fresh configuration, so that every read of the next invocation is a first read.
         *
         * @throws IllegalStateException if setup has not run or teardown has
         * @throws de.splatgames.aether.xini.exception.XiniLoadException if the fixture reports an error
         */
        @Setup(Level.Invocation)
        public void loadFresh() {
            final XiniLoader prepared = this.loader;
            if (prepared == null) {
                throw new IllegalStateException("setUp has not run");
            }
            this.config = prepared.load(XiniSource.text(NAME, BenchmarkTexts.computed(KEYS)));
        }

        /**
         * Stops the reader pool and waits at most 10 seconds for its threads to end. Safe to call twice and after a
         * failed setup.
         *
         * @throws InterruptedException if the calling thread is interrupted while waiting
         * @throws IllegalStateException if the threads have not ended within that time
         */
        @TearDown(Level.Trial)
        public void tearDown() throws InterruptedException {
            final ExecutorService running = this.pool;
            this.pool = null;
            this.loader = null;
            this.config = null;
            if (running != null) {
                running.shutdownNow();
                if (!running.awaitTermination(TERMINATION_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("the reader pool did not stop within "
                            + TERMINATION_TIMEOUT_SECONDS + " seconds");
                }
            }
        }

        /**
         * Returns the reader pool.
         *
         * @return the pool
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        ExecutorService pool() {
            final ExecutorService running = this.pool;
            if (running == null) {
                throw new IllegalStateException("setUp has not run");
            }
            return running;
        }

        /**
         * Returns the configuration of the current invocation.
         *
         * @return the configuration
         * @throws IllegalStateException if no invocation setup has run
         */
        @NotNull
        XiniConfig config() {
            final XiniConfig loaded = this.config;
            if (loaded == null) {
                throw new IllegalStateException("loadFresh has not run");
            }
            return loaded;
        }
    }
}
