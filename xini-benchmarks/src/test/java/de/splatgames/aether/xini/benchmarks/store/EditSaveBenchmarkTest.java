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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Runs the edit-and-save benchmarks once outside JMH.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class EditSaveBenchmarkTest {

    @Test
    @DisplayName("alternates the port in memory and writes on every call")
    void memorySaveAlternatesAndWrites() {
        final EditSaveBenchmark.Memory state = new EditSaveBenchmark.Memory();
        try {
            state.setUp();
            final EditSaveBenchmark benchmark = new EditSaveBenchmark();
            final XiniMemoryFiles files = state.files();
            final int before = files.writeCount("typed.xini");

            final int first = benchmark.editAndSaveMemory(state);
            final int afterFirst = files.writeCount("typed.xini");
            final String firstText = files.text("typed.xini");
            final int second = benchmark.editAndSaveMemory(state);
            final int afterSecond = files.writeCount("typed.xini");

            assertAll(
                    () -> assertThat(first).isEqualTo(9000),
                    () -> assertThat(second).isEqualTo(9001),
                    () -> assertThat(afterFirst).isEqualTo(before + 1),
                    () -> assertThat(afterSecond).isEqualTo(before + 2),
                    () -> assertThat(firstText).contains("[service_125]\nport = 9000\n"),
                    () -> assertThat(files.text("typed.xini")).contains("[service_125]\nport = 9001\n"),
                    () -> assertThat(Xini.load(XiniSource.memory(files, "typed.xini")).getInt("service_125.port"))
                            .isEqualTo(9001));
        } finally {
            state.tearDown();
        }
    }

    @Test
    @DisplayName("a save of an unchanged value does not write")
    void unchangedSaveDoesNotWrite() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("typed.xini", BenchmarkTexts.typed());
        final XiniConfig config = Xini.load(XiniSource.memory(files, "typed.xini"));
        config.set("service_125.port", 9000);
        config.save();
        final int afterChange = files.writeCount("typed.xini");

        config.set("service_125.port", 9000);
        config.save();

        assertThat(files.writeCount("typed.xini")).isEqualTo(afterChange);
    }

    @Test
    @DisplayName("alternates the port in a disk file and removes the file and directory on teardown")
    void diskSaveAlternatesAndCleansUp() throws IOException {
        final EditSaveBenchmark.DiskFile state = new EditSaveBenchmark.DiskFile();
        final Path file;
        final Path directory;
        try {
            state.setUp();
            file = state.file();
            directory = file.getParent();
            final EditSaveBenchmark benchmark = new EditSaveBenchmark();

            final int first = benchmark.editAndSaveFile(state);
            final String firstText = Files.readString(file, StandardCharsets.UTF_8);
            final int second = benchmark.editAndSaveFile(state);
            final String secondText = Files.readString(file, StandardCharsets.UTF_8);

            assertAll(
                    () -> assertThat(first).isEqualTo(9000),
                    () -> assertThat(second).isEqualTo(9001),
                    () -> assertThat(firstText).contains("[service_125]\nport = 9000\n"),
                    () -> assertThat(secondText).contains("[service_125]\nport = 9001\n"));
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
    @DisplayName("tears down harmlessly before setup")
    void teardownBeforeSetupIsHarmless() {
        final EditSaveBenchmark.Memory memory = new EditSaveBenchmark.Memory();
        assertAll(
                () -> assertThatCode(() -> new EditSaveBenchmark.DiskFile().tearDown()).doesNotThrowAnyException(),
                () -> assertThatCode(memory::tearDown).doesNotThrowAnyException(),
                () -> assertThatIllegalStateException().isThrownBy(memory::config));
    }
}
