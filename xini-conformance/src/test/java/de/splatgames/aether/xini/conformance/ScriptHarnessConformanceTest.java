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
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs every script corpus and directory case and checks the seed cases of the harness.
 *
 * <p>This runner owns the whole {@code script} group: corpora and directory cases added below it run here. The runner
 * of a single script group adds the checks of that group only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptHarnessConformanceTest {

    /**
     * Upper bound of files inspected by the secret-marker scan.
     */
    private static final int MAX_FILES = 100_000;

    /**
     * Separator line between the input and the expectation of a corpus case.
     */
    private static final Pattern EXPECTATION = Pattern.compile("(?m)^---\\n");

    @TestFactory
    @DisplayName("script corpora match their snapshots")
    @NotNull
    Stream<DynamicNode> corpora() {
        return AetherDynamicTests.toDynamicNodes(ScriptGroups.corpora(ScriptGroups.root()));
    }

    @TestFactory
    @DisplayName("script directory cases match their snapshots")
    @NotNull
    Stream<DynamicNode> directories() {
        return AetherDynamicTests.toDynamicNodes(ScriptGroups.directories(ScriptGroups.root()));
    }

    @Test
    @DisplayName("the seed groups hold their corpora and directory cases")
    void seedLayout() {
        final Path root = ScriptGroups.root();

        assertThat(ScriptGroups.layout(root.resolve("lexing"), 2, 0, Set.of("tokens", "tree", "diagnostics")))
                .isEmpty();
        assertThat(root.resolve("lexing/seed.tokens.corpus")).isRegularFile();
        assertThat(ScriptGroups.layout(root.resolve("parsing"), 1, 0, Set.of("tree", "diagnostics"))).isEmpty();
        assertThat(root.resolve("parsing/seed.tree.corpus")).isRegularFile();
        assertThat(ScriptGroups.layout(root.resolve("inference"), 1, 0, Set.of("types", "diagnostics")))
                .isEmpty();
        assertThat(ScriptGroups.layout(root, 0, 3, Set.of())).isEmpty();
    }

    @Test
    @DisplayName("the layout check counts corpus cases and rejects stray files")
    void layoutCheckCounts(@NotNull @TempDir final Path group) throws IOException {
        Files.writeString(group.resolve("seed.tokens.corpus"), "===\none\n===\na\n---\nb\n===\ntwo\n===\nc\n",
                StandardCharsets.UTF_8);

        assertThat(ScriptGroups.countCases("===\none\n===\na\n---\nb\n===\ntwo\n:error\n===\nc\n---\nd\n"))
                .isEqualTo(2);
        assertThat(ScriptGroups.countCases("no case\n")).isZero();
        assertThat(ScriptGroups.layout(group, 3, 0, Set.of("tokens")))
                .containsExactly(group.getFileName() + ": 2 corpus cases, at least 3 required");
        assertThat(ScriptGroups.layout(group, 0, 0, Set.of("tree")))
                .containsExactly("seed.tokens.corpus: not a <stem>.<kind>.corpus file of the kinds [tree]");
    }

    @Test
    @DisplayName("corpus readers treat CRLF line ends like LF")
    void corpusReadersToleratCrlf(@NotNull @TempDir final Path group) throws IOException {
        final String corpus = "===\none\n:skip\n===\na\n---\nb\n===\ntwo\n:ok\n===\nc\n---\nd\n";
        final String crlf = corpus.replace("\n", "\r\n");
        Files.writeString(group.resolve("seed.tokens.corpus"), crlf, StandardCharsets.UTF_8);

        assertThat(ScriptGroups.countCases(crlf)).isEqualTo(ScriptGroups.countCases(corpus)).isEqualTo(2);
        assertThat(ScriptGroups.layout(group, 2, 0, Set.of("tokens"))).isEmpty();
        assertThat(SkippedCases.below(group)).containsExactly(
                new SkippedCases.Skipped("seed.tokens.corpus", "one", "a", "b\n"));
    }

    @Test
    @DisplayName("snapshots of every corpus case are stable across fresh loads and demand orders")
    void snapshotsAreStable() {
        final List<String> inputs = SkippedCases.every(ScriptGroups.root()).stream()
                .map(SkippedCases.Skipped::input).toList();

        assertThat(inputs).hasSizeGreaterThanOrEqualTo(1_000);
        assertThat(unstable(inputs, ScriptHarnessConformanceTest::typesFirst,
                ScriptHarnessConformanceTest::diagnosticsFirst)).isEmpty();
    }

    @Test
    @DisplayName("the stability check names a case whose snapshots change with the demand order")
    void stabilityControl() {
        final String input = "#xini 1\n#scripts allow\n[app]\nport: int = 8080\nsum = ${ 1 + 2 }\n"
                + "bad: int = ${ \"x\" }\n";
        final Function<String, String[]> drifting = text -> {
            final String[] pair = diagnosticsFirst(text);
            pair[0] = pair[0] + "drift\n";
            return pair;
        };

        assertThat(unstable(List.of(input), ScriptHarnessConformanceTest::typesFirst,
                ScriptHarnessConformanceTest::diagnosticsFirst)).isEmpty();
        assertThat(unstable(List.of(input), ScriptHarnessConformanceTest::typesFirst, drifting))
                .containsExactly(input);
    }

    /**
     * Returns the inputs whose two snapshots differ between two ways of loading them.
     *
     * @param inputs complete file texts
     * @param first first way, giving the types and the diagnostics snapshot
     * @param second second way, giving the same pair
     * @return the unstable inputs, in order
     */
    @NotNull
    private static List<String> unstable(@NotNull final List<String> inputs,
                                         @NotNull final Function<String, String[]> first,
                                         @NotNull final Function<String, String[]> second) {
        final List<String> result = new ArrayList<>();
        for (final String input : inputs) {
            if (!Arrays.equals(first.apply(input), second.apply(input))) {
                result.add(input);
            }
        }
        return result;
    }

    /**
     * Loads fresh and demands the types before the diagnostics.
     *
     * @param input complete file text
     * @return types and diagnostics snapshot
     */
    @NotNull
    private static String[] typesFirst(@NotNull final String input) {
        final ScriptLoad load = ScriptLoad.single(input);
        final String types = ScriptSnapshots.types(load);
        return new String[] {types, ScriptSnapshots.diagnostics(load)};
    }

    /**
     * Loads fresh and demands the diagnostics before the types.
     *
     * @param input complete file text
     * @return types and diagnostics snapshot
     */
    @NotNull
    private static String[] diagnosticsFirst(@NotNull final String input) {
        final ScriptLoad load = ScriptLoad.single(input);
        final String diagnostics = ScriptSnapshots.diagnostics(load);
        return new String[] {ScriptSnapshots.types(load), diagnostics};
    }

    @Test
    @DisplayName("a script request with mode deny is not checked and still types the data keys")
    void denySilencesScripts() throws IOException {
        final Path files = ScriptGroups.root().resolve(ScriptGroups.FILES);
        final String allow = read(files.resolve("mode-allow/input.xini"));
        final String deny = read(files.resolve("mode-deny/input.xini"));

        assertThat(deny.replace("#scripts deny", "#scripts allow")).isEqualTo(allow);
        assertThat(read(files.resolve("mode-allow/expected.diagnostics"))).isEqualTo("error XINI2301 6:15\n");
        assertThat(read(files.resolve("mode-deny/expected.diagnostics"))).isEqualTo("warning XINI2015 5:1\n");
        assertThat(read(files.resolve("mode-deny/expected.types"))).startsWith("app.port = int data declared\n")
                .doesNotContain("runs");
    }

    @Test
    @DisplayName("secret markers occur in script sources but never in script snapshots")
    void secretsNeverReachSnapshots() throws IOException {
        assertThat(markerSources(ScriptGroups.root())).as("script sources carrying the secret marker")
                .isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("every group that reads or guards a secret has a source with the marker")
    void everySecretGroupHasAMarker() throws IOException {
        final Path root = ConformanceLayout.resolved();
        for (final Path group : List.of(root.resolve("script/secrets"), root.resolve("script/access"),
                root.resolve("script/items"), root.resolve("security/escape"))) {
            assertThat(markerSources(group)).as("sources with the secret marker in %s", group.getFileName())
                    .isGreaterThanOrEqualTo(1);
        }
    }

    @Test
    @DisplayName("the marker scan reads corpora with CRLF line ends and finds a marker in an expectation")
    void markerScanToleratesCrlf(@NotNull @TempDir final Path directory) throws IOException {
        final String clean = "===\ncase\n:ok\n===\nsecret k = HUSH-a\n---\nk = string secret\n";
        final String leaking = "===\ncase\n:ok\n===\nsecret k = HUSH-a\n---\nk = HUSH-a\n";
        Files.writeString(directory.resolve("a.types.corpus"), clean.replace("\n", "\r\n"), StandardCharsets.UTF_8);

        assertThat(markerSources(directory)).isEqualTo(1);

        Files.writeString(directory.resolve("b.types.corpus"), leaking.replace("\n", "\r\n"),
                StandardCharsets.UTF_8);

        assertThatThrownBy(() -> markerSources(directory)).isInstanceOf(AssertionError.class);
    }

    /**
     * Counts the sources below a root that carry the secret marker and proves that no expectation does.
     *
     * <p>A corpus is read with LF or CRLF line ends alike.
     *
     * @param root directory searched recursively
     * @return number of corpus cases and source files that hold the marker
     * @throws IOException if a file cannot be read
     * @throws AssertionError if an expectation or a snapshot holds the marker
     */
    private static int markerSources(@NotNull final Path root) throws IOException {
        int sources = 0;
        final List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(Files::isRegularFile).limit(MAX_FILES).toList();
        }
        for (final Path file : files) {
            final String name = file.getFileName().toString();
            final String content = Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
            if (name.endsWith(ConformanceLayout.CORPUS_SUFFIX)) {
                for (final String block : content.split("(?m)^===\\n")) {
                    final Matcher separator = EXPECTATION.matcher(block);
                    if (separator.find()) {
                        final int expected = separator.start();
                        assertThat(block.substring(expected)).as("masked corpus expectation in %s", file)
                                .doesNotContain("HUSH");
                        if (block.substring(0, expected).contains("HUSH")) {
                            sources++;
                        }
                    }
                }
            } else if (ConformanceLayout.isExpectationName(name)) {
                assertThat(content).as("masked snapshot %s", file).doesNotContain("HUSH");
            } else if (content.contains("HUSH")) {
                sources++;
            }
        }
        return sources;
    }

    /**
     * Reads one UTF-8 case file.
     *
     * @param file case file
     * @return decoded text
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static String read(@NotNull final Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }
}
