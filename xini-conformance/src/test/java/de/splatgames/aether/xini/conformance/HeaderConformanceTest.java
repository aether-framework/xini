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
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs header corpus and directory cases across recognition, placement and directive groups.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HeaderConformanceTest {

    /**
     * Closed set of header corpus snapshot kinds.
     */
    private static final Map<String, CorpusKind> KINDS = Map.of(
            "diagnostics", new CorpusKind(CoreSnapshots::diagnostics, HeaderConformanceTest::hasErrors),
            "entries", new CorpusKind(CoreSnapshots::entries, HeaderConformanceTest::hasErrors),
            "tree", new CorpusKind(
                    input -> XiniSyntax.tree(XiniParseOptions.defaults(), input), HeaderConformanceTest::hasErrors));

    /**
     * Closed subgroup order below the header root.
     */
    private static final List<String> GROUPS = List.of(
            "boundary", "placement", "recognition", "catalogue", "scripts");

    /**
     * Minimum committed case counts by header subgroup.
     */
    private static final Map<String, Integer> MINIMUM_CASE_COUNTS = Map.of(
            "boundary", 4,
            "placement", 13,
            "recognition", 221,
            "catalogue", 62,
            "scripts", 13);

    /**
     * Maximum regular files inspected by one layout pass.
     */
    private static final long MAX_FILES = 100_000L;

    @TestFactory
    @DisplayName("header corpus cases match their snapshots")
    @NotNull
    Stream<DynamicNode> corpus() {
        final Path root = ConformanceLayout.resolved().resolve("header");
        return AetherDynamicTests.toDynamicNodes(CorpusGroups.ofKinds(root, KINDS, List.of(CoreChecks.all())));
    }

    @TestFactory
    @DisplayName("header directory cases match their snapshots")
    @NotNull
    Stream<DynamicNode> directories() {
        final Path root = ConformanceLayout.resolved().resolve("header");
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(root, LoadGraphSubject.create()));
    }

    @Test
    @DisplayName("header resources use the closed subgroup and corpus-kind layout")
    void layout() {
        final Path root = ConformanceLayout.resolved().resolve("header");
        assertThat(directories(root)).containsExactlyInAnyOrderElementsOf(GROUPS);
        final List<Path> files = regularFiles(root);
        for (final Path file : files) {
            if (!file.getFileName().toString().endsWith(ConformanceLayout.CORPUS_SUFFIX)) {
                continue;
            }
            assertThat(KINDS).as("registered kind of %s", root.relativize(file))
                    .containsKey(corpusKind(file));
            assertMarkedInputs(file, root.relativize(file).toString());
        }
        for (final String group : GROUPS) {
            final Path groupRoot = root.resolve(group);
            final long count = CoreConformanceTest.corpusCases(groupRoot) + directoryCases(groupRoot);
            assertThat(count).as("header cases in %s", group)
                    .isGreaterThanOrEqualTo(MINIMUM_CASE_COUNTS.get(group).longValue());
        }
    }

    /**
     * Reports whether loading one header corpus input produces an error.
     *
     * @param input exact corpus input
     * @return whether model checking reports an error
     */
    private static boolean hasErrors(@NotNull final String input) {
        return XiniModel.load(input).hasErrors();
    }

    /**
     * Lists direct subgroup directory names in lexical order.
     *
     * @param root header root
     * @return sorted direct directory names
     * @throws UncheckedIOException if listing fails
     */
    @NotNull
    private static List<String> directories(@NotNull final Path root) {
        try (Stream<Path> children = Files.list(root)) {
            return children.filter(Files::isDirectory)
                    .map(path -> path.getFileName().toString())
                    .sorted()
                    .toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list header groups " + root, exception);
        }
    }

    /**
     * Collects regular files under a fixed bound.
     *
     * @param root header root
     * @return regular files
     * @throws IllegalStateException if the count exceeds the bound
     * @throws UncheckedIOException if walking fails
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
            throw new UncheckedIOException("cannot inspect header resources " + root, exception);
        }
    }

    /**
     * Extracts the corpus kind from one direct file name.
     *
     * @param file corpus path
     * @return kind between the final two dots
     */
    @NotNull
    private static String corpusKind(@NotNull final Path file) {
        final String name = file.getFileName().toString();
        final String stem = name.substring(0, name.length() - ConformanceLayout.CORPUS_SUFFIX.length());
        final int dot = stem.lastIndexOf('.');
        return dot < 0 ? "" : stem.substring(dot + 1);
    }

    /**
     * Requires every corpus input to begin with the canonical level marker and an LF.
     *
     * @param corpus readable corpus file
     * @param display relative display path
     * @throws UncheckedIOException if the file cannot be read
     */
    private static void assertMarkedInputs(@NotNull final Path corpus, @NotNull final String display) {
        final String text;
        try {
            text = Files.readString(corpus, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read header corpus " + corpus, exception);
        }
        assertThat(text).as("LF-only corpus %s", display).doesNotContain("\r");
        final String[] lines = text.split("\n", -1);
        final List<String> unmarked = new ArrayList<>();
        int index = 0;
        while (index + 4 < lines.length) {
            if (lines[index].equals("===")
                    && (lines[index + 2].equals(":ok") || lines[index + 2].equals(":error"))
                    && lines[index + 3].equals("===")) {
                if (!lines[index + 4].equals("#xini 1")) {
                    unmarked.add(lines[index + 1]);
                }
                index += 4;
                while (index < lines.length && !lines[index].equals("---")) {
                    index++;
                }
            }
            index++;
        }
        assertThat(unmarked).as("header corpus inputs without a canonical marker in %s", display).isEmpty();
    }

    /**
     * Counts case manifests under one subgroup with an explicit bound.
     *
     * @param root subgroup root
     * @return number of directory-form cases
     * @throws IllegalStateException if the count exceeds the fixed bound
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
            throw new UncheckedIOException("cannot count header cases below " + root, exception);
        }
    }
}
