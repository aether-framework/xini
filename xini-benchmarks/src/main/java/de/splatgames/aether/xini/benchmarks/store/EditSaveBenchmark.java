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

package de.splatgames.aether.xini.benchmarks.store;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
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
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Measures a one-key edit followed by a save of the typed configuration of 1,000 keys, in memory and on disk.
 * The score is milliseconds per edit and save, setup excluded.
 *
 * <p>Every call sets {@code service_125.port}, the middle section, and saves. The value alternates between 9000 and
 * 9001, starting with 9000, so that every save has a change to write: a save of an unchanged value writes nothing and
 * would time an empty path. The memory variant isolates the edit pipeline; the disk variant adds reading the original
 * and replacing the file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BenchmarkTexts#typed()
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class EditSaveBenchmark {

    /**
     * Name of the typed file in memory and on disk.
     */
    @NotNull
    static final String NAME = "typed.xini";

    /**
     * Dotted path of the edited key.
     */
    @NotNull
    private static final String PORT = "service_125.port";

    /**
     * Creates benchmark state for JMH.
     */
    public EditSaveBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Sets the next port on the in-memory configuration and saves it.
     *
     * @param state the configuration over in-memory files
     * @return the port written, 9000 or 9001
     * @throws de.splatgames.aether.xini.exception.XiniSaveException if the save fails
     */
    @Benchmark
    public int editAndSaveMemory(@NotNull final Memory state) {
        return editAndSave(state.config(), state.nextPort());
    }

    /**
     * Sets the next port on the configuration of a disk file and saves it.
     *
     * @param state the configuration of a file in a private temporary directory
     * @return the port written, 9000 or 9001
     * @throws de.splatgames.aether.xini.exception.XiniSaveException if the save fails
     */
    @Benchmark
    public int editAndSaveFile(@NotNull final DiskFile state) {
        return editAndSave(state.config(), state.nextPort());
    }

    /**
     * Sets the port and saves.
     *
     * @param config the configuration to edit
     * @param port the port to write
     * @return {@code port}
     */
    private static int editAndSave(@NotNull final XiniConfig config, final int port) {
        config.set(PORT, port);
        config.save();
        return port;
    }

    /**
     * Holds a configuration over in-memory files and the alternating port.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #editAndSaveMemory(Memory)
     */
    @State(Scope.Thread)
    public static class Memory {

        /**
         * The in-memory files; {@code null} before setup and after teardown.
         */
        @Nullable
        private XiniMemoryFiles files;

        /**
         * Configuration loaded from the files; {@code null} before setup and after teardown.
         */
        @Nullable
        private XiniConfig config;

        /**
         * Number of ports handed out; its parity selects 9000 or 9001.
         */
        private long count;

        /**
         * Creates benchmark state for JMH.
         */
        public Memory() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Puts the typed text into new in-memory files and loads it.
         */
        @Setup(Level.Trial)
        public void setUp() {
            final XiniMemoryFiles created = XiniMemoryFiles.create().put(NAME, BenchmarkTexts.typed());
            this.config = Xini.load(XiniSource.memory(created, NAME));
            this.files = created;
            this.count = 0;
        }

        /**
         * Drops the files and the configuration. Safe to call twice and before setup.
         */
        @TearDown(Level.Trial)
        public void tearDown() {
            this.config = null;
            this.files = null;
        }

        /**
         * Returns the next port: 9000 on the first call, then alternating.
         *
         * @return 9000 or 9001
         */
        int nextPort() {
            final int port = this.count % 2 == 0 ? 9000 : 9001;
            this.count++;
            return port;
        }

        /**
         * Returns the in-memory files.
         *
         * @return the files
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        XiniMemoryFiles files() {
            final XiniMemoryFiles created = this.files;
            if (created == null) {
                throw new IllegalStateException("setUp has not run");
            }
            return created;
        }

        /**
         * Returns the loaded configuration.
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

    /**
     * Holds a configuration of a file in a private temporary directory and the alternating port.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #editAndSaveFile(DiskFile)
     */
    @State(Scope.Thread)
    public static class DiskFile {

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
         * Configuration loaded from the file; {@code null} before setup and after teardown.
         */
        @Nullable
        private XiniConfig config;

        /**
         * Number of ports handed out; its parity selects 9000 or 9001.
         */
        private long count;

        /**
         * Creates benchmark state for JMH.
         */
        public DiskFile() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Writes the typed text into a new temporary directory and loads it.
         *
         * @throws IOException if the directory or the file cannot be written
         */
        @Setup(Level.Trial)
        public void setUp() throws IOException {
            this.directory = Files.createTempDirectory("xini-benchmarks-");
            final Path written = this.directory.resolve(NAME);
            this.file = written;
            Files.writeString(written, BenchmarkTexts.typed(), StandardCharsets.UTF_8);
            this.config = Xini.load(XiniSource.file(written));
            this.count = 0;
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
            this.config = null;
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
         * Returns the next port: 9000 on the first call, then alternating.
         *
         * @return 9000 or 9001
         */
        int nextPort() {
            final int port = this.count % 2 == 0 ? 9000 : 9001;
            this.count++;
            return port;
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
         * Returns the loaded configuration.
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
