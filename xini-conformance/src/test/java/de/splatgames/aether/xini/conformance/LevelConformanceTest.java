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

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs directory-form language-level detection and version cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LevelConformanceTest {

    /**
     * Minimum number of committed language-level cases.
     */
    private static final long MINIMUM_CASES = 92L;

    /**
     * Maximum number of files inspected by the layout test.
     */
    private static final long MAX_FILES = 100_000L;

    /**
     * Snapshot kind that reads one input at both levels.
     */
    static final String LEVELS = "levels";

    /**
     * Marker that raises a corpus input to the XINI level.
     */
    private static final String MARKER = "#xini 1\n";

    /**
     * Corpus file of the feature matrix, relative to the level root.
     */
    private static final String FEATURES = "features.levels.corpus";

    /**
     * Minimum number of feature-matrix cases: every row except the byte-identical save.
     */
    private static final long MINIMUM_FEATURES = 41L;

    @TestFactory
    @DisplayName("language-level cases match their snapshots")
    @NotNull
    Stream<DynamicNode> levels() {
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(
                ConformanceLayout.resolved().resolve("level"), new LevelSubject()));
    }

    @TestFactory
    @DisplayName("every feature reads at the INI level and at the XINI level")
    @NotNull
    Stream<DynamicNode> features() {
        return AetherDynamicTests.toDynamicNodes(CorpusGroups.ofKinds(ConformanceLayout.resolved().resolve("level"),
                Map.of(LEVELS, new CorpusKind(LevelConformanceTest::levels,
                        input -> XiniModel.load(MARKER + input).hasErrors())),
                List.of()));
    }

    @Test
    @DisplayName("the feature matrix keeps its committed number of cases")
    void featureCount() throws IOException {
        final List<String> lines = Files.readAllLines(ConformanceLayout.resolved().resolve("level").resolve(FEATURES));
        long marks = 0L;
        for (int index = 2; index < lines.size(); index++) {
            if (lines.get(index - 2).equals("===") && lines.get(index).matches(":(ok|error)")) {
                marks++;
            }
        }
        assertThat(marks).isGreaterThanOrEqualTo(MINIMUM_FEATURES);
    }

    @Test
    @DisplayName("the levels snapshot lists the INI reading before the XINI reading")
    void levelsSnapshot() {
        assertThat(levels("[a.b]\nk = 1\n")).isEqualTo("ini:\na.b\tk\t0\t=1\nxini:\na.b.k = int 1\nsection a.b\n");
        assertThatThrownBy(() -> levels(MARKER + "k = 1\n")).isInstanceOf(AssertionError.class);
    }

    /**
     * Reads one INI input at both levels: as it is, and below a XINI marker.
     *
     * @param input INI text without a first-line marker
     * @return the INI mapping and diagnostics, then the XINI entries and diagnostics
     * @throws AssertionError if the input already starts with a XINI marker
     */
    @NotNull
    static String levels(@NotNull final String input) {
        return "ini:\n" + CoreSnapshots.ini(input) + "xini:\n" + CoreSnapshots.entries(MARKER + input);
    }

    @Test
    @DisplayName("language-level resources are case directories with a committed count")
    void layout() {
        final Path root = ConformanceLayout.resolved().resolve("level");
        final List<Path> files = regularFiles(root);
        final Set<Path> caseDirectories = files.stream()
                .filter(path -> path.getFileName().toString().equals(ConformanceLayout.MANIFEST))
                .map(Path::getParent)
                .collect(Collectors.toUnmodifiableSet());

        assertThat(caseDirectories).hasSizeGreaterThanOrEqualTo((int) MINIMUM_CASES);
        for (final Path file : files) {
            if (file.equals(root.resolve(FEATURES))) {
                continue;
            }
            assertThat(caseDirectories.stream().anyMatch(file::startsWith))
                    .as("%s lies inside a language-level case directory", root.relativize(file))
                    .isTrue();
        }
    }

    /**
     * Collects regular files with an explicit count bound.
     *
     * @param root level resource root
     * @return regular files below the root
     * @throws IllegalStateException if the count exceeds the fixed bound
     * @throws UncheckedIOException if the root cannot be walked
     */
    @NotNull
    private static List<Path> regularFiles(@NotNull final Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            final List<Path> files = paths.filter(Files::isRegularFile).limit(MAX_FILES + 1L).toList();
            if (files.size() > MAX_FILES) {
                throw new IllegalStateException("more than " + MAX_FILES + " files below " + root);
            }
            return files;
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot inspect language-level resources " + root, exception);
        }
    }

    /**
     * Restricts graph-backed snapshots to the language-level case contract.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LevelSubject implements CaseSubject {

        /**
         * General load subject that computes each projection.
         */
        @NotNull
        private final CaseSubject delegate = LoadGraphSubject.create();

        /**
         * Reports that language-level cases pass their host settings to the graph-backed delegate.
         *
         * @return always {@code true}
         */
        @Override
        public boolean acceptsHost() {
            return this.delegate.acceptsHost();
        }

        /**
         * Delegates one language-level snapshot kind.
         *
         * @param subject case and parsed manifest
         * @param kind requested snapshot kind
         * @return deterministic snapshot text
         * @throws Exception if subject processing cannot complete
         */
        @NotNull
        @Override
        public String snapshot(@NotNull final ConformanceCase subject,
                               @NotNull final String kind) throws Exception {
            if (!List.of("level", "diagnostics", "merged", "rendered").contains(kind)) {
                throw new IllegalArgumentException("unknown language-level snapshot kind '" + kind + "'");
            }
            return this.delegate.snapshot(subject, kind);
        }

        /**
         * Delegates effective error detection.
         *
         * @param subject case and parsed manifest
         * @return whether model checking emits an error
         * @throws Exception if subject processing cannot complete
         */
        @Override
        public boolean hasErrors(@NotNull final ConformanceCase subject) throws Exception {
            return this.delegate.hasErrors(subject);
        }

        /**
         * Checks snapshot order and the expected error mark.
         *
         * @param subject case and parsed manifest
         * @throws Exception if subject processing cannot complete
         */
        @Override
        public void check(@NotNull final ConformanceCase subject) throws Exception {
            final List<String> snapshots = subject.manifest().snapshots();
            if (!snapshots.equals(List.of("level", "diagnostics"))
                    && !snapshots.equals(List.of("level", "diagnostics", "merged"))
                    && !snapshots.equals(List.of("level", "diagnostics", "merged", "rendered"))) {
                throw new AssertionError(subject.name()
                        + ": level cases require level and diagnostics, optionally followed by merged and rendered");
            }
            final boolean actual = this.hasErrors(subject);
            if (actual != subject.manifest().expectErrors()) {
                throw new AssertionError(subject.name() + ": error mark does not match diagnostics");
            }
        }
    }
}
