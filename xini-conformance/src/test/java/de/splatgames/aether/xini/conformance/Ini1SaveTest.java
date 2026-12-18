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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that every frozen {@code INI-1} input saves unchanged byte for byte, through the store plan and the facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Ini1SaveTest {

    /**
     * Root name whose extension selects the INI level.
     */
    private static final String ROOT = "input.ini";

    @TestFactory
    @DisplayName("every INI-1 input that loads without an error plans to its own bytes")
    @NotNull
    Stream<DynamicTest> okInputsPlanUnchanged() {
        final List<Path> inputs = okInputs();
        return inputs.stream().map(input -> DynamicTest.dynamicTest(relative(input), input.toUri(), () -> {
            final byte[] bytes = Files.readAllBytes(input);
            assertThat(UnchangedSave.plan(bytes, ROOT, options -> options.withProfile(XiniProfile.INI_1)))
                    .as(relative(input))
                    .isEqualTo(bytes);
        }));
    }

    @TestFactory
    @DisplayName("every INI-1 input with an error is equal, not writable or not loaded, never different")
    @NotNull
    Stream<DynamicTest> errorInputsNeverSaveDifferently() {
        final List<Path> inputs = errorInputs();
        return inputs.stream().map(input -> DynamicTest.dynamicTest(relative(input), input.toUri(), () -> {
            final UnchangedSave.Outcome outcome = UnchangedSave.classify(Files.readAllBytes(input), ROOT,
                    options -> options.withProfile(XiniProfile.INI_1));
            assertThat(outcome.kind()).as(relative(input)).isNotEqualTo(UnchangedSave.Kind.DIFFERENT);
        }));
    }

    @TestFactory
    @DisplayName("saveTo without a change writes the input bytes twice alike, and save writes nothing")
    @NotNull
    Stream<DynamicTest> facadeSaveWithoutChangeIsUnchanged(@NotNull @TempDir final Path directory) {
        final List<Path> inputs = okInputs();
        final int[] index = {0};
        return inputs.stream().map(input -> {
            final int number = index[0]++;
            return DynamicTest.dynamicTest(relative(input), input.toUri(), () -> {
                final byte[] bytes = Files.readAllBytes(input);
                final XiniMemoryFiles files = XiniMemoryFiles.create().putBytes(ROOT, bytes);
                final XiniConfig config = Xini.loader().profile(XiniProfile.INI_1).build()
                        .load(XiniSource.memory(files, ROOT));
                final Path first = directory.resolve(number + "-first.ini");
                final Path second = directory.resolve(number + "-second.ini");

                config.saveTo(first);
                config.saveTo(second);
                config.save();

                assertThat(Files.readAllBytes(first)).as(relative(input)).isEqualTo(bytes);
                assertThat(Files.readAllBytes(second)).as(relative(input)).isEqualTo(bytes);
                assertThat(files.writeCount(ROOT)).as(relative(input)).isZero();
                assertThat(files.bytes(ROOT)).as(relative(input)).isEqualTo(bytes);
            });
        });
    }

    @TestFactory
    @DisplayName("planning twice on one load gives equal arrays for every INI-1 input that loads")
    @NotNull
    Stream<DynamicTest> secondPlanIsEqual() {
        final List<Path> inputs = okInputs();
        return inputs.stream().map(input -> DynamicTest.dynamicTest(relative(input), input.toUri(), () -> {
            final UnchangedSave.Loaded loaded = UnchangedSave.load(Files.readAllBytes(input), ROOT,
                    options -> options.withProfile(XiniProfile.INI_1));
            assertThat(UnchangedSave.plan(loaded)).as(relative(input)).isEqualTo(UnchangedSave.plan(loaded));
        }));
    }

    /**
     * Lists the inputs below {@code ini-1/ok} and {@code ini-1/bytes/ok}, guarded by literal lower bounds.
     *
     * @return sorted input paths
     */
    @NotNull
    private static List<Path> okInputs() {
        final List<Path> golden = inputs("ok");
        final List<Path> bytes = inputs("bytes/ok");
        assertThat(golden).hasSizeGreaterThanOrEqualTo(62);
        assertThat(bytes).hasSizeGreaterThanOrEqualTo(5);
        return Stream.concat(golden.stream(), bytes.stream()).toList();
    }

    /**
     * Lists the inputs below {@code ini-1/err} and {@code ini-1/bytes/err}, guarded by literal lower bounds.
     *
     * @return sorted input paths
     */
    @NotNull
    private static List<Path> errorInputs() {
        final List<Path> golden = inputs("err");
        final List<Path> bytes = inputs("bytes/err");
        assertThat(golden).hasSizeGreaterThanOrEqualTo(16);
        assertThat(bytes).hasSizeGreaterThanOrEqualTo(7);
        return Stream.concat(golden.stream(), bytes.stream()).toList();
    }

    /**
     * Lists every {@code .ini} file below one mark of the {@code ini-1} group in path order.
     *
     * @param mark mark path such as {@code ok} or {@code bytes/err}
     * @return sorted input paths
     * @throws UncheckedIOException if the directory cannot be walked
     */
    @NotNull
    private static List<Path> inputs(@NotNull final String mark) {
        try (Stream<Path> paths = Files.walk(ConformanceLayout.resolved().resolve("ini-1").resolve(mark))) {
            return paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".ini"))
                    .sorted()
                    .toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list INI-1 inputs below " + mark, exception);
        }
    }

    /**
     * Names an input relative to the {@code ini-1} group.
     *
     * @param input input path
     * @return slash-separated relative name
     */
    @NotNull
    private static String relative(@NotNull final Path input) {
        return ConformanceLayout.resolved().resolve("ini-1").relativize(input).toString()
                .replace(java.io.File.separatorChar, '/');
    }
}
