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

package de.splatgames.aether.xini.benchmarks.isolation;

import de.splatgames.aether.nodes.process.isolation.worker.AotCache;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.benchmarks.fixture.BenchmarkTexts;
import de.splatgames.aether.xini.isolation.IsolationSettings;
import de.splatgames.aether.xini.isolation.XiniIsolation;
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

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Measures what a user pays for computed values that run in a worker process: the first read with the start of the
 * worker, the second read, a read on a warm worker, and many reads with and without the evaluation of every key in one
 * round. The score is milliseconds per operation.
 *
 * <p>The single reads use {@link BenchmarkTexts#ANSWER_TEXT}, whose {@code calc.answer} is 42; the comparison of rounds
 * uses a file of sixteen computed keys. A configuration keeps the values it has computed, so every measured read works
 * on a freshly loaded configuration; loading runs no script and is excluded except in {@link #coldRead}.
 *
 * <p>All isolations use the default settings apart from the ahead-of-time cache. The averages therefore contain the
 * default recycling of a worker after a fixed number of tasks, as a long-running host pays it.
 *
 * <p>The managed cache needs a class path of jars without a manifest class path. The packaged {@code benchmarks.jar}
 * is one; class directories are not, and the setup then fails rather than time uncached workers as cached ones.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniIsolation
 */
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 5, time = 2)
public class IsolationBenchmark {

    /**
     * Parameter value for workers without an ahead-of-time cache.
     */
    @NotNull
    static final String NONE = "none";

    /**
     * Parameter value for workers started from a trained ahead-of-time cache.
     */
    @NotNull
    static final String MANAGED = "managed";

    /**
     * Number of computed keys of the chatty file.
     */
    static final int CHATTY_KEYS = 16;

    /**
     * Name of the in-memory source.
     */
    @NotNull
    private static final String NAME = "answer.xini";

    /**
     * Dotted path of the computed key of the answer text.
     */
    @NotNull
    private static final String ANSWER = "calc.answer";

    /**
     * Greatest time to wait for the training worker to write its cache file.
     */
    private static final long TRAINING_BOUND_NANOS = TimeUnit.SECONDS.toNanos(60L);

    /**
     * Pause between two looks at the cache directory.
     */
    private static final long TRAINING_POLL_MILLIS = 50L;

    /**
     * Creates benchmark state for JMH.
     */
    public IsolationBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates an isolation, loads the file, reads the computed key, which starts a worker, and stops the worker.
     *
     * @param state the cache the worker starts with
     * @return the answer, 42
     * @throws de.splatgames.aether.xini.exception.XiniScriptException if the script is denied or fails
     */
    @Benchmark
    @BenchmarkMode(Mode.SingleShotTime)
    @Warmup(iterations = 5)
    @Measurement(iterations = 20)
    public long coldRead(@NotNull final Cold state) {
        return readOnce(state.cache());
    }

    /**
     * Makes the second round trip to a worker that has answered one request.
     *
     * @param state a worker after its first answer and an unread configuration
     * @return the answer, 42
     * @throws de.splatgames.aether.xini.exception.XiniScriptException if the script is denied or fails
     */
    @Benchmark
    @BenchmarkMode(Mode.SingleShotTime)
    @Warmup(iterations = 5)
    @Measurement(iterations = 20)
    public long secondRead(@NotNull final Second state) {
        return state.config().getInt(ANSWER);
    }

    /**
     * Makes one round trip to a warm worker, which loads the files of the fresh configuration again.
     *
     * @param state a running worker and an unread configuration
     * @return the answer, 42
     * @throws de.splatgames.aether.xini.exception.XiniScriptException if the script is denied or fails
     */
    @Benchmark
    @BenchmarkMode(Mode.AverageTime)
    public long warmRead(@NotNull final Pool state) {
        return state.config().getInt(ANSWER);
    }

    /**
     * Reads all sixteen computed keys of a fresh configuration one after the other.
     *
     * @param state a running worker and an unread configuration
     * @return the sum of the values, 456
     * @throws de.splatgames.aether.xini.exception.XiniScriptException if a script is denied or fails
     */
    @Benchmark
    @BenchmarkMode(Mode.AverageTime)
    public long readSixteen(@NotNull final Chatty state) {
        final XiniConfig config = state.config();
        long sum = 0L;
        for (int i = 0; i < CHATTY_KEYS; i++) {
            sum += config.getInt("calc.v_" + i);
        }
        return sum;
    }

    /**
     * Reads the last of the sixteen computed keys of a fresh configuration and no other.
     *
     * @param state a running worker and an unread configuration
     * @return the value, 36
     * @throws de.splatgames.aether.xini.exception.XiniScriptException if the script is denied or fails
     */
    @Benchmark
    @BenchmarkMode(Mode.AverageTime)
    public long readOne(@NotNull final Chatty state) {
        return state.config().getInt("calc.v_15");
    }

    /**
     * Builds the chatty file: {@code calc.base = 21} and the keys {@code v_0} to {@code v_15}, each adding its number
     * to the base.
     *
     * @return the file text
     */
    @NotNull
    static String chattyText() {
        final StringBuilder text = new StringBuilder(640);
        text.append("#xini 1\n#scripts allow\n[calc]\nbase = 21\n");
        for (int i = 0; i < CHATTY_KEYS; i++) {
            text.append("v_").append(i).append(" = ${ self.base + ").append(i).append(" }\n");
        }
        return text.toString();
    }

    /**
     * Creates an isolation with the default settings; starts no worker.
     *
     * @param cache the cache its workers start with
     * @param evaluateAll whether the first evaluation of a state evaluates every computed key
     * @return a new isolation, which the caller closes
     */
    @NotNull
    private static XiniIsolation isolation(@NotNull final AotCache cache, final boolean evaluateAll) {
        return XiniIsolation.builder()
                .settings(IsolationSettings.defaults().withWorkerSpec(spec -> spec.aotCache(cache)))
                .evaluateAllAfterLoad(evaluateAll)
                .build();
    }

    /**
     * Builds a loader that runs scripts in an isolation.
     *
     * @param isolation the isolation, whose task grants scripts
     * @return the loader
     */
    @NotNull
    private static XiniLoader loader(@NotNull final XiniIsolation isolation) {
        return Xini.loader().executor(isolation).build();
    }

    /**
     * Returns the source of the answer text.
     *
     * @return a new in-memory source
     */
    @NotNull
    private static XiniSource answer() {
        return XiniSource.text(NAME, BenchmarkTexts.ANSWER_TEXT);
    }

    /**
     * Runs one isolation from its creation to its end around a single read.
     *
     * @param cache the cache the worker starts with
     * @return the answer, 42
     */
    private static long readOnce(@NotNull final AotCache cache) {
        try (XiniIsolation isolation = isolation(cache, false)) {
            return loader(isolation).load(answer()).getInt(ANSWER);
        }
    }

    /**
     * Returns a value that a setup has prepared.
     *
     * @param <T> the type of the value
     * @param value the value, or {@code null} before setup and after teardown
     * @return {@code value}
     * @throws IllegalStateException if {@code value} is {@code null}
     */
    @NotNull
    private static <T> T prepared(@Nullable final T value) {
        if (value == null) {
            throw new IllegalStateException("setUp has not run");
        }
        return value;
    }

    /**
     * Holds the ahead-of-time cache the workers start with, trained before the first measurement.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #coldRead(Cold)
     */
    @State(Scope.Benchmark)
    public static class Cold {

        /**
         * Whether workers start from a cache: {@code none} or {@code managed}.
         */
        @Param({NONE, MANAGED})
        @NotNull
        public String aot = NONE;

        /**
         * Cache directory created in setup; {@code null} without a managed cache.
         */
        @Nullable
        private Path directory;

        /**
         * The cache; {@code null} before setup and after teardown.
         */
        @Nullable
        private AotCache cache;

        /**
         * Whether a warning of the cache fails the trial.
         */
        private boolean strict;

        /**
         * Creates benchmark state for JMH.
         */
        public Cold() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Prepares the cache and fails the trial if workers would start without it.
         *
         * @throws IOException if the cache directory cannot be created, read or deleted
         * @throws InterruptedException if the thread is interrupted while the cache is trained
         * @throws IllegalStateException if the cache reports a warning or is not written in time
         */
        @Setup(Level.Trial)
        public void setUp() throws IOException, InterruptedException {
            this.start(true);
        }

        /**
         * Prepares the cache. A managed cache is trained by one worker and then used by a second one, because the JVM
         * rejects an unusable file only when a worker starts from it.
         *
         * @param strict whether a warning of the cache is a failure; if not, workers may start without the cache
         * @throws IOException if the cache directory cannot be created, read or deleted
         * @throws InterruptedException if the thread is interrupted while the cache is trained
         * @throws IllegalArgumentException if {@link #aot} is neither {@code none} nor {@code managed}
         * @throws IllegalStateException if {@code strict} and the cache reports a warning, or if the cache is not
         *         written in time
         */
        void start(final boolean strict) throws IOException, InterruptedException {
            if (NONE.equals(this.aot)) {
                this.cache = AotCache.none();
                return;
            }
            if (!MANAGED.equals(this.aot)) {
                throw new IllegalArgumentException("aot must be none or managed: " + this.aot);
            }
            final Path created = Files.createTempDirectory("xini-benchmarks-aot-");
            this.directory = created;
            final AotCache managed = AotCache.managed(created);
            this.cache = managed;
            this.strict = strict;
            boolean ready = false;
            try {
                readOnce(managed);
                this.requireNoWarnings(managed);
                if (managed.warnings().isEmpty()) {
                    awaitCacheFile(created);
                    readOnce(managed);
                    this.requireNoWarnings(managed);
                }
                ready = true;
            } finally {
                if (!ready) {
                    this.strict = false;
                    this.tearDown();
                }
            }
        }

        /**
         * Deletes the cache directory this state created, and nothing else. Safe to call twice and before setup.
         *
         * @throws IOException if a path cannot be deleted
         * @throws IllegalStateException if the setup was strict and the cache reported a warning during the trial
         */
        @TearDown(Level.Trial)
        public void tearDown() throws IOException {
            final Path created = this.directory;
            final AotCache used = this.cache;
            this.directory = null;
            this.cache = null;
            if (created != null) {
                try (DirectoryStream<Path> files = Files.newDirectoryStream(created)) {
                    for (final Path file : files) {
                        Files.deleteIfExists(file);
                    }
                }
                Files.deleteIfExists(created);
            }
            if (used != null) {
                this.requireNoWarnings(used);
            }
        }

        /**
         * Fails a strict trial whose workers did not all start from the cache.
         *
         * @param used the cache
         * @throws IllegalStateException if the trial is strict and the cache reported a warning
         */
        private void requireNoWarnings(@NotNull final AotCache used) {
            if (this.strict && !used.warnings().isEmpty()) {
                throw new IllegalStateException("workers start without the cache: " + used.warnings());
            }
        }

        /**
         * Waits until the training worker has written the cache file, which happens after its answer.
         *
         * @param directory the cache directory
         * @throws IOException if the directory cannot be read
         * @throws InterruptedException if the thread is interrupted while it waits
         * @throws IllegalStateException if no file appears within the bound
         */
        private static void awaitCacheFile(@NotNull final Path directory) throws IOException, InterruptedException {
            final long start = System.nanoTime();
            while (true) {
                try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.aot")) {
                    if (files.iterator().hasNext()) {
                        return;
                    }
                }
                if (System.nanoTime() - start > TRAINING_BOUND_NANOS) {
                    throw new IllegalStateException("the training worker wrote no cache file within 60 seconds");
                }
                Thread.sleep(TRAINING_POLL_MILLIS);
            }
        }

        /**
         * Returns the cache.
         *
         * @return the cache
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        AotCache cache() {
            return prepared(this.cache);
        }

        /**
         * Returns the cache directory.
         *
         * @return the directory, or {@code null} without a managed cache
         */
        @Nullable
        Path directory() {
            return this.directory;
        }
    }

    /**
     * Holds a worker that has answered exactly one request and a configuration nobody has read, both new for every
     * invocation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #secondRead(Second)
     */
    @State(Scope.Benchmark)
    public static class Second {

        /**
         * Isolation of the invocation; {@code null} outside one.
         */
        @Nullable
        private XiniIsolation isolation;

        /**
         * Unread configuration; {@code null} outside an invocation.
         */
        @Nullable
        private XiniConfig config;

        /**
         * Creates benchmark state for JMH.
         */
        public Second() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Starts a worker with a first read and loads the configuration of the second.
         *
         * @param cold the cache the worker starts with
         * @throws de.splatgames.aether.xini.exception.XiniScriptException if the script is denied or fails
         */
        @Setup(Level.Invocation)
        public void setUp(@NotNull final Cold cold) {
            final XiniIsolation created = isolation(cold.cache(), false);
            this.isolation = created;
            final XiniLoader loader = loader(created);
            loader.load(answer()).getInt(ANSWER);
            this.config = loader.load(answer());
        }

        /**
         * Stops the worker. Safe to call twice and before setup.
         */
        @TearDown(Level.Invocation)
        public void tearDown() {
            final XiniIsolation created = this.isolation;
            this.isolation = null;
            this.config = null;
            if (created != null) {
                created.close();
            }
        }

        /**
         * Returns the unread configuration.
         *
         * @return the configuration
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        XiniConfig config() {
            return prepared(this.config);
        }
    }

    /**
     * Holds a worker that runs for the whole trial and a configuration that is new for every invocation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #warmRead(Pool)
     */
    @State(Scope.Benchmark)
    public static class Pool {

        /**
         * Isolation of the trial; {@code null} before setup and after teardown.
         */
        @Nullable
        private XiniIsolation isolation;

        /**
         * Loader over the isolation; {@code null} before setup and after teardown.
         */
        @Nullable
        private XiniLoader loader;

        /**
         * Unread configuration; {@code null} before the first invocation and after teardown.
         */
        @Nullable
        private XiniConfig config;

        /**
         * Creates benchmark state for JMH.
         */
        public Pool() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Creates the isolation and starts its worker with one read.
         *
         * @param cold the cache the worker starts with
         * @throws de.splatgames.aether.xini.exception.XiniScriptException if the script is denied or fails
         */
        @Setup(Level.Trial)
        public void setUp(@NotNull final Cold cold) {
            final XiniIsolation created = isolation(cold.cache(), false);
            this.isolation = created;
            final XiniLoader built = loader(created);
            this.loader = built;
            built.load(answer()).getInt(ANSWER);
        }

        /**
         * Loads the configuration of the next read; runs no script.
         *
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @Setup(Level.Invocation)
        public void load() {
            this.config = prepared(this.loader).load(answer());
        }

        /**
         * Stops the worker. Safe to call twice and before setup.
         */
        @TearDown(Level.Trial)
        public void tearDown() {
            final XiniIsolation created = this.isolation;
            this.isolation = null;
            this.loader = null;
            this.config = null;
            if (created != null) {
                created.close();
            }
        }

        /**
         * Returns the unread configuration.
         *
         * @return the configuration
         * @throws IllegalStateException if no invocation is prepared
         */
        @NotNull
        XiniConfig config() {
            return prepared(this.config);
        }
    }

    /**
     * Holds a worker that runs for the whole trial and a configuration of sixteen computed keys that is new for every
     * invocation. The worker starts without a cache.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #readSixteen(Chatty)
     * @see #readOne(Chatty)
     */
    @State(Scope.Benchmark)
    public static class Chatty {

        /**
         * Whether the first evaluation of a configuration evaluates all sixteen keys in the same round.
         */
        @Param({"false", "true"})
        public boolean evaluateAll;

        /**
         * Isolation of the trial; {@code null} before setup and after teardown.
         */
        @Nullable
        private XiniIsolation isolation;

        /**
         * Loader over the isolation; {@code null} before setup and after teardown.
         */
        @Nullable
        private XiniLoader loader;

        /**
         * Source of the chatty file; {@code null} before setup and after teardown.
         */
        @Nullable
        private XiniSource source;

        /**
         * Unread configuration; {@code null} before the first invocation and after teardown.
         */
        @Nullable
        private XiniConfig config;

        /**
         * Creates benchmark state for JMH.
         */
        public Chatty() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Creates the isolation and starts its worker with one read.
         *
         * @throws de.splatgames.aether.xini.exception.XiniScriptException if the script is denied or fails
         */
        @Setup(Level.Trial)
        public void setUp() {
            final XiniIsolation created = isolation(AotCache.none(), this.evaluateAll);
            this.isolation = created;
            final XiniLoader built = loader(created);
            this.loader = built;
            final XiniSource text = XiniSource.text("chatty.xini", chattyText());
            this.source = text;
            built.load(text).getInt("calc.v_0");
        }

        /**
         * Loads the configuration of the next reads; runs no script.
         *
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @Setup(Level.Invocation)
        public void load() {
            this.config = prepared(this.loader).load(prepared(this.source));
        }

        /**
         * Stops the worker. Safe to call twice and before setup.
         */
        @TearDown(Level.Trial)
        public void tearDown() {
            final XiniIsolation created = this.isolation;
            this.isolation = null;
            this.loader = null;
            this.source = null;
            this.config = null;
            if (created != null) {
                created.close();
            }
        }

        /**
         * Returns the unread configuration.
         *
         * @return the configuration
         * @throws IllegalStateException if no invocation is prepared
         */
        @NotNull
        XiniConfig config() {
            return prepared(this.config);
        }
    }
}
