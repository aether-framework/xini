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
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Measures loading an INI file through the facade, from memory and from a disk file.
 * The score is milliseconds per load of one file, setup excluded. The loader raises the byte and key limits so that
 * the file of 100,000 keys loads without diagnostics. The file consists of sections of one hundred lines such as
 * {@code key_000042 = value_42}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniLoader
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class IniLoadBenchmark {

    /**
     * Creates benchmark state for JMH.
     */
    public IniLoadBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Loads an in-memory source: detection, lexing, parsing, model build and snapshot.
     *
     * @param state the prepared loader and source
     * @return the loaded configuration
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the fixture reports an error
     */
    @Benchmark
    @NotNull
    public XiniConfig loadBytes(@NotNull final Input state) {
        return state.loader().load(state.source());
    }

    /**
     * Loads a disk file: the work of {@link #loadBytes(Input)} plus reading the file.
     *
     * @param state the prepared loader and file
     * @return the loaded configuration
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the fixture reports an error
     */
    @Benchmark
    @NotNull
    public XiniConfig loadFile(@NotNull final DiskFile state) {
        return state.loader().load(state.file());
    }

    /**
     * Builds the measured loader.
     *
     * @return a loader with the benchmark limits
     */
    @NotNull
    private static XiniLoader newLoader() {
        return Xini.loader().limits(BenchmarkInputs.loadLimits()).build();
    }

    /**
     * Holds the loader and the in-memory source.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #loadBytes(Input)
     */
    @State(Scope.Benchmark)
    public static class Input {

        /**
         * Number of keys in the generated file.
         */
        @Param({"1000", "100000"})
        public int keys;

        /**
         * Loader built in setup.
         */
        @NotNull
        private XiniLoader loader = newLoader();

        /**
         * Source prepared in setup; empty before.
         */
        @NotNull
        private XiniSource source = XiniSource.bytes(BenchmarkInputs.INI_NAME, new byte[0]);

        /**
         * Creates benchmark state for JMH.
         */
        public Input() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Builds the loader and the source of the configured size.
         */
        @Setup(Level.Trial)
        public void setUp() {
            this.loader = newLoader();
            this.source = XiniSource.bytes(BenchmarkInputs.INI_NAME, BenchmarkInputs.iniBytes(this.keys));
        }

        /**
         * Returns the prepared loader.
         *
         * @return the loader
         */
        @NotNull
        XiniLoader loader() {
            return this.loader;
        }

        /**
         * Returns the prepared source.
         *
         * @return the source
         */
        @NotNull
        XiniSource source() {
            return this.source;
        }
    }

    /**
     * Holds the loader and a file in a private temporary directory.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #loadFile(DiskFile)
     */
    @State(Scope.Benchmark)
    public static class DiskFile {

        /**
         * Number of keys in the generated file.
         */
        @Param({"1000", "100000"})
        public int keys;

        /**
         * Directory created in setup; {@code null} before setup and after teardown.
         */
        @Nullable
        private Path directory;

        /**
         * File written in setup; {@code null} before setup and after teardown.
         */
        @Nullable
        private Path file;

        /**
         * Loader built in setup.
         */
        @NotNull
        private XiniLoader loader = newLoader();

        /**
         * Creates benchmark state for JMH.
         */
        public DiskFile() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Writes the file into a new temporary directory and builds the loader.
         *
         * @throws IOException if the directory or the file cannot be written
         */
        @Setup(Level.Trial)
        public void setUp() throws IOException {
            this.directory = Files.createTempDirectory("xini-benchmarks-");
            this.file = this.directory.resolve(BenchmarkInputs.INI_NAME);
            Files.write(this.file, BenchmarkInputs.iniBytes(this.keys));
            this.loader = newLoader();
        }

        /**
         * Removes the file and the directory this state created, and nothing else. Safe to call twice and before
         * setup.
         *
         * @throws IOException if a path cannot be deleted
         */
        @TearDown(Level.Trial)
        public void tearDown() throws IOException {
            final Path created = this.file;
            final Path parent = this.directory;
            this.file = null;
            this.directory = null;
            if (created != null) {
                Files.deleteIfExists(created);
            }
            if (parent != null) {
                Files.deleteIfExists(parent);
            }
        }

        /**
         * Returns the written file.
         *
         * @return the file
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        Path file() {
            final Path written = this.file;
            if (written == null) {
                throw new IllegalStateException("setUp has not run");
            }
            return written;
        }

        /**
         * Returns the prepared loader.
         *
         * @return the loader
         */
        @NotNull
        XiniLoader loader() {
            return this.loader;
        }
    }
}
