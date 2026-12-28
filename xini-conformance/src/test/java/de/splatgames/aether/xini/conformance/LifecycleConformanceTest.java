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
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the cases of the feature lifecycle: the grammar and placement of {@code #feature} lines, the help of the
 * reserved {@code #preview} directive, the near miss {@code #experimental} and the checks against the feature table
 * of the running release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LifecycleConformanceTest {

    /**
     * Corpus kinds of the lifecycle group.
     */
    @NotNull
    private static final Map<String, CorpusKind> KINDS = Map.of(
            "diagnostics", new CorpusKind(CoreSnapshots::diagnostics, LifecycleConformanceTest::hasErrors));

    /**
     * Subgroups of the lifecycle group.
     */
    @NotNull
    private static final List<String> GROUPS = List.of("directive");

    /**
     * Fewest cases the directive subgroup holds.
     */
    private static final long MINIMUM_CASES = 20L;

    /**
     * Upper bound of the case manifests a walk accepts.
     */
    private static final long MAX_FILES = 100_000L;

    /**
     * Runs the corpus cases.
     *
     * @return one dynamic test per case
     */
    @TestFactory
    @DisplayName("lifecycle corpus cases match their snapshots")
    @NotNull
    Stream<DynamicNode> corpus() {
        final Path root = ConformanceLayout.resolved().resolve("lifecycle");
        return AetherDynamicTests.toDynamicNodes(CorpusGroups.ofKinds(root, KINDS, List.of(CoreChecks.all())));
    }

    /**
     * Runs the directory cases.
     *
     * @return one dynamic test per case
     */
    @TestFactory
    @DisplayName("lifecycle directory cases match their snapshots")
    @NotNull
    Stream<DynamicNode> directories() {
        final Path root = ConformanceLayout.resolved().resolve("lifecycle");
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(root, LoadGraphSubject.create()));
    }

    /**
     * Verifies the subgroups and the number of cases.
     */
    @Test
    @DisplayName("lifecycle resources use the closed subgroup layout")
    void layout() {
        final Path root = ConformanceLayout.resolved().resolve("lifecycle");
        try (Stream<Path> children = Files.list(root)) {
            assertThat(children.filter(Files::isDirectory).map(path -> path.getFileName().toString()).sorted())
                    .containsExactlyElementsOf(GROUPS);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list " + root, exception);
        }
        final Path directive = root.resolve("directive");
        assertThat(CoreConformanceTest.corpusCases(directive) + directoryCases(directive))
                .as("lifecycle cases in directive").isGreaterThanOrEqualTo(MINIMUM_CASES);
    }

    /**
     * Tells whether a corpus input loads with errors.
     *
     * @param input complete file text
     * @return whether the load has an error
     */
    private static boolean hasErrors(@NotNull final String input) {
        return XiniModel.load(input).hasErrors();
    }

    /**
     * Counts the case manifests below one subgroup with an explicit bound.
     *
     * @param root subgroup root
     * @return number of directory cases
     * @throws IllegalStateException if the count exceeds the bound
     * @throws UncheckedIOException if walking fails
     */
    private static long directoryCases(@NotNull final Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            final List<Path> manifests = paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().equals(ConformanceLayout.MANIFEST))
                    .limit(MAX_FILES + 1L)
                    .toList();
            if (manifests.size() > MAX_FILES) {
                throw new IllegalStateException("more than " + MAX_FILES + " cases below " + root);
            }
            return manifests.size();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot count lifecycle cases below " + root, exception);
        }
    }
}
