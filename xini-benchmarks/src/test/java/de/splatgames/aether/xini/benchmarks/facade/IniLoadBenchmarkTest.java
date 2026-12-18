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

import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoadResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Runs the load benchmarks once outside JMH.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class IniLoadBenchmarkTest {

    @Test
    @DisplayName("loads one thousand keys from memory")
    void loadsOneThousandKeysFromMemory() {
        final IniLoadBenchmark.Input state = new IniLoadBenchmark.Input();
        state.keys = 1_000;
        state.setUp();

        final XiniConfig config = new IniLoadBenchmark().loadBytes(state);

        assertAll(
                () -> assertThat(config.keys()).hasSize(1_000),
                () -> assertThat(config.section("section_0009").keys()).hasSize(100),
                () -> assertThat(config.getString("section_0009.key_000999")).isEqualTo("value_999"));
    }

    @Test
    @DisplayName("loads one hundred thousand keys from memory")
    void loadsOneHundredThousandKeysFromMemory() {
        final IniLoadBenchmark.Input state = new IniLoadBenchmark.Input();
        state.keys = 100_000;
        state.setUp();

        final XiniLoadResult result = state.loader().tryLoad(state.source());
        final XiniConfig config = result.configOrThrow();

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(config.keys()).hasSize(100_000),
                () -> assertThat(config.getString("section_0999.key_099999")).isEqualTo("value_99999"));
    }

    @Test
    @DisplayName("loads a disk file and removes it on teardown")
    void loadsFromDiskAndRemovesTheFile() throws IOException {
        final IniLoadBenchmark.DiskFile state = new IniLoadBenchmark.DiskFile();
        state.keys = 1_000;
        state.setUp();
        final Path file = state.file();
        final Path directory = file.getParent();
        try {
            final XiniConfig config = new IniLoadBenchmark().loadFile(state);
            assertAll(
                    () -> assertThat(config.keys()).hasSize(1_000),
                    () -> assertThat(state.loader().tryLoad(file).diagnostics()).isEmpty());
        } finally {
            state.tearDown();
        }

        assertAll(
                () -> assertThat(Files.exists(file)).isFalse(),
                () -> assertThat(Files.exists(directory)).isFalse(),
                () -> assertThatCode(state::tearDown).doesNotThrowAnyException(),
                () -> assertThatIllegalStateException().isThrownBy(state::file));
    }

    @Test
    @DisplayName("loads the same prepared source twice")
    void loadedSourceIsReusable() {
        final IniLoadBenchmark.Input state = new IniLoadBenchmark.Input();
        state.keys = 1_000;
        state.setUp();
        final IniLoadBenchmark benchmark = new IniLoadBenchmark();

        final XiniConfig first = benchmark.loadBytes(state);
        final XiniConfig second = benchmark.loadBytes(state);

        assertAll(
                () -> assertThat(first.keys()).hasSize(1_000),
                () -> assertThat(second.keys()).hasSize(1_000));
    }

    @Test
    @DisplayName("tears down harmlessly before setup")
    void teardownBeforeSetupIsHarmless() {
        assertThatCode(() -> new IniLoadBenchmark.DiskFile().tearDown()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("loads both fixtures without diagnostics from memory and from disk")
    void fixturesLoadWithoutDiagnostics() throws IOException {
        for (final int keys : new int[]{1_000}) {
            final IniLoadBenchmark.Input memory = new IniLoadBenchmark.Input();
            memory.keys = keys;
            memory.setUp();
            final IniLoadBenchmark.DiskFile disk = new IniLoadBenchmark.DiskFile();
            disk.keys = keys;
            disk.setUp();
            try {
                assertAll(
                        () -> assertThat(memory.loader().tryLoad(memory.source()).diagnostics()).isEmpty(),
                        () -> assertThat(disk.loader().tryLoad(disk.file()).diagnostics()).isEmpty());
            } finally {
                disk.tearDown();
            }
        }
    }
}
