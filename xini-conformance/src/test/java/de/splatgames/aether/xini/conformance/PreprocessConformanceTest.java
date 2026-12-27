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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs directory-form preprocessor cases and pins the security-sensitive corpus layout.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PreprocessConformanceTest {

    /**
     * Required group names and minimum direct case counts in lexical order.
     */
    private static final List<GroupMinimum> GROUPS = List.of(
            new GroupMinimum("elifdef", 6),
            new GroupMinimum("p1-structure", 8),
            new GroupMinimum("p2-placement", 12),
            new GroupMinimum("p3-symbols", 18),
            new GroupMinimum("p4-conditions", 18),
            new GroupMinimum("p5-symbol-reference", 18),
            new GroupMinimum("p6-inactive", 20),
            new GroupMinimum("p7-macros", 2));

    /**
     * Portable lower-case case-directory spelling.
     */
    private static final Pattern CASE_NAME = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    @TestFactory
    @DisplayName("preprocessor cases match their snapshots")
    @NotNull
    Stream<DynamicNode> preprocess() {
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(root(), LoadGraphSubject.create()));
    }

    @Test
    @DisplayName("the eight preprocess groups retain their complete portable layout")
    void layoutIsComplete() throws IOException {
        final Path preprocess = root();
        final List<Path> actualGroups = directories(preprocess);
        assertThat(actualGroups).extracting(path -> path.getFileName().toString())
                .containsExactlyElementsOf(GROUPS.stream().map(GroupMinimum::name).toList());
        assertThat(preprocess.resolve(ConformanceLayout.MANIFEST)).doesNotExist();

        for (final GroupMinimum group : GROUPS) {
            final Path groupDirectory = preprocess.resolve(group.name());
            assertThat(groupDirectory.resolve(ConformanceLayout.MANIFEST)).doesNotExist();
            final List<Path> cases = directories(groupDirectory);
            assertThat(cases).hasSizeGreaterThanOrEqualTo(group.minimum());
            for (final Path caseDirectory : cases) {
                final String name = caseDirectory.getFileName().toString();
                assertThat(name).matches(CASE_NAME);
                assertThat(isWindowsDeviceName(name)).as("portable case name %s", name).isFalse();
                assertThat(caseDirectory.resolve(ConformanceLayout.MANIFEST)).isRegularFile();
            }
        }
    }

    @Test
    @DisplayName("symbol references are independent of deny, text and allow script modes")
    void symbolReferencesAreModeIndependent() throws IOException {
        final Path group = root().resolve("p5-symbol-reference");
        final Path deny = group.resolve("example-deny");
        final Path text = group.resolve("example-text");
        final Path allow = group.resolve("example-allow");
        final List<String> denyInput = Files.readAllLines(deny.resolve("input.xini"), StandardCharsets.UTF_8);
        final List<String> textInput = Files.readAllLines(text.resolve("input.xini"), StandardCharsets.UTF_8);
        final List<String> allowInput = Files.readAllLines(allow.resolve("input.xini"), StandardCharsets.UTF_8);

        assertThat(denyInput.get(1)).isEqualTo("#scripts deny");
        assertThat(textInput.get(1)).isEqualTo("#scripts text");
        assertThat(allowInput.get(1)).isEqualTo("#scripts allow");
        assertThat(denyInput.subList(0, 1)).isEqualTo(textInput.subList(0, 1));
        assertThat(denyInput.subList(0, 1)).isEqualTo(allowInput.subList(0, 1));
        assertThat(denyInput.subList(2, denyInput.size())).isEqualTo(textInput.subList(2, textInput.size()));
        assertThat(denyInput.subList(2, denyInput.size())).isEqualTo(allowInput.subList(2, allowInput.size()));

        assertThat(read(deny.resolve("expected.merged"))).isEqualTo(read(text.resolve("expected.merged")))
                .isEqualTo(read(allow.resolve("expected.merged")));
        assertThat(read(deny.resolve("expected.values"))).isEqualTo(read(text.resolve("expected.values")))
                .isEqualTo(read(allow.resolve("expected.values")));
        assertThat(read(deny.resolve("expected.diagnostics")))
                .isEqualTo(read(text.resolve("expected.diagnostics")))
                .contains("XINI1727");
        assertThat(read(allow.resolve("expected.diagnostics"))).isEmpty();
    }

    @Test
    @DisplayName("secret markers occur in sources but never in preprocess snapshots")
    void maskedValuesNeverReachSnapshots() throws IOException {
        final int[] markerSources = new int[] {0};
        for (final GroupMinimum group : GROUPS) {
            for (final Path caseDirectory : directories(root().resolve(group.name()))) {
                try (Stream<Path> files = Files.list(caseDirectory)) {
                    for (final Path file : files.filter(Files::isRegularFile).toList()) {
                        final String fileName = file.getFileName().toString();
                        final String content = read(file);
                        if (ConformanceLayout.isExpectationName(fileName)) {
                            assertThat(content).as("masked snapshot %s", file).doesNotContain("HUSH");
                        } else if ((fileName.equals("input.xini") || ConformanceLayout.isManifestName(fileName))
                                && content.contains("HUSH")) {
                            markerSources[0]++;
                        }
                    }
                }
            }
        }
        assertThat(markerSources[0]).as("source files carrying the non-vacuous secret marker")
                .isGreaterThanOrEqualTo(3);
    }

    /**
     * Returns the resolved preprocess resource root.
     *
     * @return existing preprocess directory
     */
    @NotNull
    private static Path root() {
        return ConformanceLayout.resolved().resolve("preprocess");
    }

    /**
     * Lists direct child directories in lexical file-name order.
     *
     * @param parent directory to inspect
     * @return immutable sorted direct child list
     * @throws IOException if the directory cannot be listed
     */
    @NotNull
    private static List<Path> directories(@NotNull final Path parent) throws IOException {
        try (Stream<Path> children = Files.list(parent)) {
            return children.filter(Files::isDirectory)
                    .sorted((left, right) -> left.getFileName().toString()
                            .compareTo(right.getFileName().toString()))
                    .toList();
        }
    }

    /**
     * Reads one exact UTF-8 fixture.
     *
     * @param file fixture path
     * @return decoded text
     * @throws IOException if the fixture cannot be read
     */
    @NotNull
    private static String read(@NotNull final Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /**
     * Reports whether one case name collides with a Windows device basename.
     *
     * @param name portable lower-case candidate
     * @return whether the name is reserved by Windows
     */
    private static boolean isWindowsDeviceName(@NotNull final String name) {
        final String folded = name.toLowerCase(Locale.ROOT);
        return folded.equals("con") || folded.equals("prn") || folded.equals("aux") || folded.equals("nul")
                || folded.matches("(?:com|lpt)[1-9]");
    }

    /**
     * Couples one direct group name to its non-vacuous minimum case count.
     *
     * @param name portable group directory name
     * @param minimum minimum number of direct manifest-bearing case directories
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record GroupMinimum(@NotNull String name, int minimum) {
    }
}
