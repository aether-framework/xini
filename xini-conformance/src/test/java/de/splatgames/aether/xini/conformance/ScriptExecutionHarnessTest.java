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

import de.splatgames.aether.nodes.testkit.corpus.Corpus;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the execution kinds {@code results}, {@code counts} and {@code memo} of the script groups.
 *
 * <p>The snapshots run in {@link ScriptHarnessConformanceTest} with every other script kind. This runner proves that
 * they do not depend on the load, the locale or the time zone: every case of an execution kind gives the same text
 * from two fresh loads and once more under the Turkish locale and the zone of the Chatham Islands. It also pins the
 * layout of {@code script/evaluation} and the host seed below {@code script/files}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptExecutionHarnessTest {

    /**
     * Upper bound of files visited below the script root.
     */
    private static final int MAX_FILES = 100_000;

    /**
     * Every execution case gives equal snapshots from two loads and under another locale and time zone.
     *
     * @return one container per corpus and one test per kind of a directory case
     * @throws UncheckedIOException if the script root cannot be walked
     */
    @TestFactory
    @ResourceLock(Resources.LOCALE)
    @ResourceLock(Resources.TIME_ZONE)
    @DisplayName("every execution case gives equal snapshots on two loads and under tr-TR and Pacific/Chatham")
    @NotNull
    Stream<DynamicNode> executionIsStable() {
        final Path root = ScriptGroups.root();
        final List<DynamicNode> nodes = new ArrayList<>();
        for (final Path file : files(root)) {
            final String relative = root.relativize(file).toString().replace(java.io.File.separatorChar, '/');
            final String fileName = file.getFileName().toString();
            if (fileName.endsWith(ConformanceLayout.CORPUS_SUFFIX)) {
                final String[] parts = fileName.split("\\.", -1);
                if (parts.length == 3 && ScriptGroups.EXECUTION_KINDS.contains(parts[1])) {
                    final String kind = parts[1];
                    final Corpus corpus = Corpus.of(file)
                            .expected(input -> stable(() -> ExecutionSnapshots.single(kind, input)))
                            .errorPredicate(input -> ScriptSnapshots.hasErrors(ScriptLoad.single(input)));
                    nodes.add(DynamicContainer.dynamicContainer(relative, file.toUri(),
                            AetherDynamicTests.toDynamicNodes(corpus.toTests())));
                }
            } else if (fileName.equals(ConformanceLayout.MANIFEST)) {
                final Path directory = file.getParent();
                final String name = root.relativize(directory).toString().replace(java.io.File.separatorChar, '/');
                final CaseManifest manifest = CaseManifest.parse(CaseDirectories.readManifest(file, name), name);
                final ConformanceCase subject = new ConformanceCase(name, directory, manifest);
                for (final String kind : manifest.snapshots()) {
                    if (ScriptGroups.EXECUTION_KINDS.contains(kind)) {
                        nodes.add(DynamicTest.dynamicTest(name + " " + kind, file.toUri(),
                                () -> stable(() -> ExecutionSnapshots.ofCase(subject, kind))));
                    }
                }
            }
        }
        assertThat(nodes).as("execution cases below " + root).hasSizeGreaterThanOrEqualTo(4);
        return nodes.stream();
    }

    /**
     * Every known defect among the directory cases still deviates from its expectation in an execution kind, while
     * its other kinds match, since the directory run leaves the case out; a defect without an execution kind deviates
     * in one of its static kinds.
     *
     * @throws AssertionError if a listed case matches all its execution expectations, misses another expectation
     *         or is missing
     */
    @Test
    @DisplayName("every known defect among the directory cases still deviates from its rule")
    void knownDefectsStillDeviate() {
        final Path root = ScriptGroups.root();
        for (final Map.Entry<String, String> defect : ScriptGroups.KNOWN_DEFECTS.entrySet()) {
            final Path directory = root.resolve(defect.getKey());
            final Path file = directory.resolve(ConformanceLayout.MANIFEST);
            assertThat(file).as(defect.getKey()).isRegularFile();
            final CaseManifest manifest = CaseManifest.parse(CaseDirectories.readManifest(file, defect.getKey()),
                    defect.getKey());
            final ConformanceCase subject = new ConformanceCase(defect.getKey(), directory, manifest);
            final boolean executes = manifest.snapshots().stream().anyMatch(ScriptGroups.EXECUTION_KINDS::contains);
            boolean deviates = false;
            for (final String kind : manifest.snapshots()) {
                final String expected = read(directory.resolve(ConformanceLayout.EXPECTED_PREFIX + kind));
                if (ScriptGroups.EXECUTION_KINDS.contains(kind)) {
                    deviates |= !ExecutionSnapshots.ofCase(subject, kind).equals(expected);
                } else if (!executes) {
                    deviates |= !new ScriptCaseSubject().snapshot(subject, kind).equals(expected);
                } else {
                    assertThat(new ScriptCaseSubject().snapshot(subject, kind)).as("%s %s", defect.getKey(), kind)
                            .isEqualTo(expected);
                }
            }
            assertThat(deviates).as("%s: %s; remove it from the known defects once repaired", defect.getKey(),
                    defect.getValue()).isTrue();
        }
    }

    /**
     * The evaluation group holds its seeds and the host seed is a directory case.
     */
    @Test
    @DisplayName("the evaluation group holds its seed corpora and the host seed exists")
    void layout() {
        final Path root = ScriptGroups.root();
        final Path evaluation = root.resolve("evaluation");
        assertThat(ScriptGroups.layout(evaluation, 5, 0, ScriptGroups.EXECUTION_KINDS)).isEmpty();
        assertThat(ScriptGroups.countCases(read(evaluation.resolve("seed.results.corpus")))).isGreaterThanOrEqualTo(3);
        assertThat(ScriptGroups.countCases(read(evaluation.resolve("seed.counts.corpus")))).isGreaterThanOrEqualTo(1);
        assertThat(ScriptGroups.countCases(read(evaluation.resolve("seed.memo.corpus")))).isGreaterThanOrEqualTo(1);
        assertThat(root.resolve("files/run-host/" + ConformanceLayout.MANIFEST)).isRegularFile();
    }

    /**
     * Computes one snapshot on two fresh loads and once more under another locale and time zone.
     *
     * @param snapshot computation that loads afresh on every call
     * @return the text of the first load
     * @throws AssertionError if two of the three texts differ
     */
    @NotNull
    private static String stable(@NotNull final Supplier<String> snapshot) {
        final String first = snapshot.get();
        assertThat(snapshot.get()).as("second load").isEqualTo(first);
        final Locale locale = Locale.getDefault();
        final TimeZone zone = TimeZone.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Chatham"));
            assertThat(snapshot.get()).as("tr-TR and Pacific/Chatham").isEqualTo(first);
        } finally {
            Locale.setDefault(locale);
            TimeZone.setDefault(zone);
        }
        return first;
    }

    /**
     * Lists the regular files below a root in path order.
     *
     * @param root existing directory
     * @return sorted regular files
     * @throws IllegalStateException if more than 100,000 files are present
     * @throws UncheckedIOException if the root cannot be walked
     */
    @NotNull
    private static List<Path> files(@NotNull final Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            final List<Path> result = new ArrayList<>(paths.filter(Files::isRegularFile)
                    .limit(MAX_FILES + 1L).toList());
            if (result.size() > MAX_FILES) {
                throw new IllegalStateException("more than " + MAX_FILES + " files below " + root);
            }
            result.sort(Path::compareTo);
            return result;
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot walk " + root, exception);
        }
    }

    /**
     * Reads one UTF-8 file.
     *
     * @param file regular file
     * @return decoded text
     * @throws UncheckedIOException if the file cannot be read
     */
    @NotNull
    private static String read(@NotNull final Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }
}
