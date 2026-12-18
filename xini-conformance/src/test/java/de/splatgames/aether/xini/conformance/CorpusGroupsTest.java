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

import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.corpus.CaseCheck;
import de.splatgames.aether.nodes.testkit.corpus.SnapshotFunction;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies kind dispatch, error marks and deterministic corpus-file discovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CorpusGroupsTest {

    /**
     * Registered identity snapshot used to isolate corpus dispatch from syntax behaviour.
     */
    private static final Map<String, SnapshotFunction> KINDS = Map.of("tree", input -> input);

    @Test
    @DisplayName("a case of a registered corpus kind runs")
    void runsACaseOfARegisteredKind(@NotNull @TempDir final Path root) throws IOException {
        write(root.resolve("lines.tree.corpus"), corpus("case", ":ok", "a=1"));

        final Map<String, Throwable> results = TestNodes.run(
                CorpusGroups.of(root, KINDS, input -> false, List.of()));
        assertThat(results.keySet()).containsExactly("lines.tree.corpus/case");
        assertThat(results.get("lines.tree.corpus/case")).isNull();
    }

    @Test
    @DisplayName("each corpus kind uses its own error predicate")
    void eachKindUsesItsOwnErrorPredicate(@NotNull @TempDir final Path root) throws IOException {
        write(root.resolve("x.xini.corpus"), corpus("xini", ":ok", "subject"));
        write(root.resolve("i.ini.corpus"), corpus("ini", ":error", "subject"));
        final Map<String, CorpusKind> kinds = Map.of(
                "xini", new CorpusKind(input -> input, input -> false),
                "ini", new CorpusKind(input -> input, input -> true));

        final Map<String, Throwable> results = TestNodes.run(CorpusGroups.ofKinds(root, kinds, List.of()));
        assertThat(results.keySet()).containsExactly("i.ini.corpus/ini", "x.xini.corpus/xini");
        assertThat(results.values()).containsOnlyNulls();
    }

    @Test
    @DisplayName("a configured check runs for every registered corpus case")
    void configuredCheckRuns(@NotNull @TempDir final Path root) throws IOException {
        write(root.resolve("lines.tree.corpus"), corpus("case", ":ok", "a=1"));
        final CaseCheck check = (name, input) -> {
            throw new AssertionError(name + ": configured check ran");
        };

        assertThat(TestNodes.run(CorpusGroups.of(root, KINDS, input -> false, List.of(check)))
                .get("lines.tree.corpus/case"))
                .isInstanceOf(AssertionError.class)
                .hasMessage("case: configured check ran");
    }

    @Test
    @DisplayName("an error corpus mark is enforced")
    void errorMarkIsEnforced(@NotNull @TempDir final Path root) throws IOException {
        write(root.resolve("lines.tree.corpus"), corpus("case", ":error", "a=1"));

        assertThat(TestNodes.run(CorpusGroups.of(root, KINDS, input -> false, List.of()))
                .get("lines.tree.corpus/case"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("expected at least one error");
    }

    @Test
    @DisplayName("an unknown or missing corpus kind becomes a failing node")
    void unknownKindIsAFailingNode(@NotNull @TempDir final Path root) throws IOException {
        write(root.resolve("lines.model.corpus"), "unused\n");
        write(root.resolve("lines.corpus"), "unused\n");

        final Map<String, Throwable> results = TestNodes.run(
                CorpusGroups.of(root, KINDS, input -> false, List.of()));
        assertThat(results.get("lines.model.corpus"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("unknown or missing kind 'model'");
        assertThat(results.get("lines.corpus"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("unknown or missing kind ''");
    }

    @Test
    @DisplayName("a dot in the parent directory does not become a corpus kind")
    void kindComesFromTheFileName(@NotNull @TempDir final Path root) throws IOException {
        final Path nested = Files.createDirectories(root.resolve("a.b"));
        write(nested.resolve("lines.corpus"), "unused\n");

        assertThat(TestNodes.run(CorpusGroups.of(root, KINDS, input -> false, List.of()))
                .get("a.b/lines.corpus"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("unknown or missing kind ''");
    }

    @Test
    @DisplayName("corpus files run in slash-separated lexical path order")
    void filesRunInPathOrder(@NotNull @TempDir final Path root) throws IOException {
        write(root.resolve("z.tree.corpus"), corpus("z", "", "z"));
        final Path nested = Files.createDirectories(root.resolve("a"));
        write(nested.resolve("a.tree.corpus"), corpus("a", "", "a"));

        final TestGroup group = CorpusGroups.of(root, KINDS, input -> false, List.of());
        assertThat(group.children()).extracting(node -> node.name())
                .containsExactly("a/a.tree.corpus", "z.tree.corpus");
    }

    @Test
    @DisplayName("corpus discovery accepts the file limit and rejects one file over")
    void corpusFilesEnforceTheInclusiveLimit(@NotNull @TempDir final Path root) throws IOException {
        write(root.resolve("one.tree.corpus"), corpus("one", ":ok", "one"));

        assertThat(CorpusGroups.of(root, KINDS, input -> false, List.of(), 1).children())
                .hasSize(1);
        write(root.resolve("two.tree.corpus"), corpus("two", ":ok", "two"));
        assertThatThrownBy(() -> CorpusGroups.of(root, KINDS, input -> false, List.of(), 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("more than 1 corpus files");
    }

    @Test
    @DisplayName("a missing corpus root produces an empty group")
    void missingRootIsEmpty(@NotNull @TempDir final Path root) {
        final TestGroup group = CorpusGroups.of(root.resolve("missing"), KINDS, input -> false, List.of());

        assertThat(group.children()).isEmpty();
    }

    @Test
    @DisplayName("corpus group construction rejects null arguments and elements")
    void rejectsNull(@NotNull @TempDir final Path root) {
        final List<CaseCheck> checks = List.of();
        assertThatThrownBy(() -> CorpusGroups.of(null, KINDS, input -> false, checks))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> CorpusGroups.of(root, null, input -> false, checks))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> CorpusGroups.of(root, KINDS, null, checks))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> CorpusGroups.of(root, KINDS, input -> false, null))
                .isInstanceOf(NullPointerException.class);
        final Map<String, SnapshotFunction> kindsWithNull = new HashMap<>();
        kindsWithNull.put("tree", null);
        assertThatThrownBy(() -> CorpusGroups.of(root, kindsWithNull, input -> false, checks))
                .isInstanceOf(NullPointerException.class);
        final List<CaseCheck> checksWithNull = new java.util.ArrayList<>();
        checksWithNull.add(null);
        assertThatThrownBy(() -> CorpusGroups.of(root, KINDS, input -> false, checksWithNull))
                .isInstanceOf(NullPointerException.class);
    }

    /**
     * Creates one complete corpus case whose expected output equals its input.
     *
     * @param name case name
     * @param mark optional {@code :ok} or {@code :error} line
     * @param input one-line input and expectation
     * @return complete LF-only corpus text
     */
    @NotNull
    private static String corpus(@NotNull final String name,
                                 @NotNull final String mark,
                                 @NotNull final String input) {
        final String attribute = mark.isEmpty() ? "" : mark + '\n';
        return "===\n" + name + '\n' + attribute + "===\n" + input + "\n---\n" + input + '\n';
    }

    /**
     * Writes one UTF-8 corpus fixture.
     *
     * @param path fixture path
     * @param text exact LF-only text
     * @throws IOException if writing fails
     */
    private static void write(@NotNull final Path path, @NotNull final String text) throws IOException {
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }
}
