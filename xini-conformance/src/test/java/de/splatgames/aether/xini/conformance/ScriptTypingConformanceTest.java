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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.testkit.corpus.Corpus;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the script typing groups {@code script/literals}, {@code script/type-names} and {@code script/inference}.
 *
 * <p>The snapshots of the groups run in {@link ScriptHarnessConformanceTest}. This runner checks the layout of each
 * group, that none of them skips a case, and two properties of the type spelling that hold independently of the
 * committed snapshots: a key type is printed in its Java spelling, so no {@code types} expectation names a width
 * alias such as {@code i32} or {@code bool}, and a diagnostic message of the type-name group writes the widths in
 * their Java spelling and the truth type as {@code bool}, the name that scripts write.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptTypingConformanceTest {

    /**
     * A width alias that has a Java spelling, as a whole word.
     */
    private static final Pattern WIDTH_ALIAS = Pattern.compile("\\b(?:i32|i64|f32|f64|bool)\\b");

    /**
     * A type name that a diagnostic message does not use, as a whole word: a width alias or the long truth name.
     */
    private static final Pattern MESSAGE_ALIAS = Pattern.compile("\\b(?:i32|i64|f32|f64|boolean)\\b");

    /**
     * Upper bound of expectation lines inspected per file.
     */
    private static final int MAX_LINES = 100_000;

    @Test
    @DisplayName("the literal group holds its corpora")
    void literalsLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("literals"), 125, 0,
                Set.of(ScriptSnapshots.TYPES, ScriptSnapshots.DIAGNOSTICS))).isEmpty();
    }

    @Test
    @DisplayName("the type-name group holds its corpora and directory cases")
    void typeNamesLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("type-names"), 27, 2,
                Set.of(ScriptSnapshots.TYPES, ScriptSnapshots.DIAGNOSTICS))).isEmpty();
    }

    @Test
    @DisplayName("the inference group holds its corpora")
    void inferenceLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("inference"), 32, 0,
                Set.of(ScriptSnapshots.TYPES, ScriptSnapshots.DIAGNOSTICS))).isEmpty();
    }

    @Test
    @DisplayName("the typing groups have no skipped case")
    void noSkippedCase() {
        assertThat(SkippedCases.below(ScriptGroups.root().resolve("literals"))).isEmpty();
        assertThat(SkippedCases.below(ScriptGroups.root().resolve("type-names"))).isEmpty();
        assertThat(SkippedCases.below(ScriptGroups.root().resolve("inference"))).isEmpty();
    }

    @Test
    @DisplayName("no types expectation of the type-name group prints a width alias")
    void typesPrintTheJavaSpelling() throws IOException {
        final Path group = ScriptGroups.root().resolve("type-names");
        final List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(group)) {
            walk.filter(path -> {
                final String name = path.getFileName().toString();
                return name.endsWith(".types.corpus") || name.equals("expected.types");
            }).sorted().forEach(files::add);
        }
        assertThat(files).as("types expectations of the type-name group").hasSizeGreaterThanOrEqualTo(2);
        final List<String> findings = new ArrayList<>();
        for (final Path file : files) {
            findings.addAll(aliasLines(group.relativize(file).toString().replace('\\', '/'),
                    Files.readString(file, StandardCharsets.UTF_8), file.getFileName().toString().endsWith(".corpus")));
        }
        assertThat(findings).isEmpty();
    }

    @Test
    @DisplayName("the alias scan reads expectation sections only")
    void aliasScanReadsExpectations() {
        final String corpus = "===\ncase\n:ok\n===\n[t]\na: i32 = ${ 1 }\n---\nt.a = int computed declared runs\n"
                + "===\nother\n:ok\n===\nb: bool = ${ true }\n---\nt.b = bool computed declared runs\n";

        assertThat(aliasLines("x.types.corpus", corpus, true))
                .containsExactly("x.types.corpus:15: t.b = bool computed declared runs");
        assertThat(aliasLines("expected.types", "t.a = i64 computed runs\nt.b = long computed runs\n", false))
                .containsExactly("expected.types:1: t.a = i64 computed runs");
    }

    @TestFactory
    @DisplayName("a diagnostic message of a type-name case names widths in Java and the truth type as bool")
    @NotNull
    Stream<DynamicNode> messagesSpellTypesForScripts() {
        return Stream.of("printed.diagnostics.corpus", "non-names.diagnostics.corpus")
                .flatMap(name -> {
                    final Corpus corpus = Corpus.of(ScriptGroups.root().resolve("type-names").resolve(name))
                            .expected(input -> ScriptSnapshots.diagnostics(ScriptLoad.single(input)))
                            .errorPredicate(input -> ScriptSnapshots.hasErrors(ScriptLoad.single(input)))
                            .check((caseName, input) -> {
                                for (final Diagnostic diagnostic : ScriptLoad.single(input).diagnostics()) {
                                    assertThat(diagnostic.message().toPlainString())
                                            .as("message in %s", caseName)
                                            .doesNotContainPattern(MESSAGE_ALIAS);
                                }
                            });
                    return AetherDynamicTests.toDynamicNodes(corpus.toTests());
                });
    }

    /**
     * Lists the expectation lines of a file that name a width alias.
     *
     * <p>In a corpus only the lines between a {@code ---} separator and the next {@code ===} fence are expectations;
     * in a golden file every line is.
     *
     * @param name file name printed in each finding
     * @param text file text
     * @param corpus whether the file is a corpus with input and expectation sections
     * @return findings {@code name:line: text}, in file order
     */
    @NotNull
    private static List<String> aliasLines(@NotNull final String name, @NotNull final String text,
                                           final boolean corpus) {
        final List<String> findings = new ArrayList<>();
        final String[] lines = text.split("\n", -1);
        boolean expectation = !corpus;
        for (int index = 0; index < lines.length && index < MAX_LINES; index++) {
            final String line = lines[index];
            if (corpus && line.equals("===")) {
                expectation = false;
            } else if (corpus && line.equals("---")) {
                expectation = true;
            } else if (expectation && WIDTH_ALIAS.matcher(line).find()) {
                findings.add(name + ":" + (index + 1) + ": " + line);
            }
        }
        return findings;
    }
}
