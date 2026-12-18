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
import de.splatgames.aether.nodes.testkit.corpus.CaseCheck;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the script lexing groups {@code script/lexing} and {@code script/quantity/lexing}.
 *
 * <p>The snapshots of both groups run in {@link ScriptHarnessConformanceTest}. This runner adds what a snapshot cannot
 * say: that the tokens of a file do not depend on its unit declarations or its symbol definitions, the layout of both
 * groups, the hint of an unterminated region, and the list of cases that state a rule the implementation does not yet
 * follow.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptLexingConformanceTest {

    /**
     * Parse options of the corpus loads.
     */
    private static final XiniParseOptions OPTIONS = ScriptSnapshots.structured(XiniProfile.INI_1);

    /**
     * Start of a unit declaration line, with or without {@code pub}.
     */
    private static final Pattern UNIT_DECLARATION = Pattern.compile("[ \\t]*(?:pub[ \\t]+)?unit[ \\t].*");

    /**
     * Start of a symbol definition line of the header.
     */
    private static final Pattern DEFINE = Pattern.compile("#define[ \\t].*");

    /**
     * Upper bound of input lines inspected by a blanking check.
     */
    private static final int MAX_LINES = 100_000;

    /**
     * Cases whose committed expectation states the rule while the implementation still deviates, with the deviation.
     */
    private static final Map<String, String> KNOWN_DEFECTS = Map.of();

    @TestFactory
    @DisplayName("the tokens behind unit declarations do not depend on the declarations")
    @NotNull
    Stream<DynamicNode> unitDeclarationsDoNotChangeTokens() {
        final Path group = ScriptGroups.root().resolve("quantity/lexing");
        final CaseCheck check = (name, input) -> sameTokensWithout(name, input, UNIT_DECLARATION, true);
        return AetherDynamicTests.toDynamicNodes(CorpusGroups.ofKinds(group, lexingKinds(), List.of(check)));
    }

    @TestFactory
    @DisplayName("a symbol reference lexes the same without its definition")
    @NotNull
    Stream<DynamicNode> symbolDefinitionsDoNotChangeTokens() {
        final Path group = ScriptGroups.root().resolve("lexing");
        final CaseCheck check = (name, input) -> sameTokensWithout(name, input, DEFINE, false);
        return AetherDynamicTests.toDynamicNodes(CorpusGroups.ofKinds(group, lexingKinds(), List.of(check)));
    }

    @Test
    @DisplayName("the lexing groups hold their corpora and directory cases")
    void layout() {
        final Path root = ScriptGroups.root();

        assertThat(ScriptGroups.layout(root.resolve("lexing"), 267, 1, Set.of("tokens", "tree", "diagnostics")))
                .isEmpty();
        assertThat(ScriptGroups.layout(root.resolve("quantity/lexing"), 88, 0, Set.of("tokens", "diagnostics")))
                .isEmpty();
    }

    @Test
    @DisplayName("every skipped lexing case is a listed defect that still deviates from its rule")
    void knownDefectsStillDeviate() {
        final Path root = ScriptGroups.root();
        final List<SkippedCases.Skipped> skipped = new ArrayList<>();
        for (final String group : List.of("lexing", "quantity/lexing")) {
            for (final SkippedCases.Skipped one : SkippedCases.below(root.resolve(group))) {
                skipped.add(new SkippedCases.Skipped(group + '/' + one.file(), one.name(), one.input(),
                        one.expected()));
            }
        }
        final Map<String, String> actual = new TreeMap<>();
        for (final SkippedCases.Skipped one : skipped) {
            actual.put(one.id(), snapshot(one));
            assertThat(one.expected()).as("rule expectation of %s", one.id()).isNotEmpty();
        }

        assertThat(actual.keySet()).containsExactlyInAnyOrderElementsOf(KNOWN_DEFECTS.keySet());
        for (final SkippedCases.Skipped one : skipped) {
            assertThat(actual.get(one.id())).as("%s: %s; remove :skip once repaired", one.id(),
                    KNOWN_DEFECTS.get(one.id())).isNotEqualTo(one.expected());
        }
    }

    @Test
    @DisplayName("an unterminated region points at the probable end before a later header")
    void unterminatedRegionHintsAtTheHeader() {
        final String input = "#xini 1\n#scripts allow\nx = ${ 1 +\n[next]\nk = 2\n";
        final List<Diagnostic> unterminated = XiniSyntax.parse(OPTIONS, input).diagnostics().stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI2001")).toList();

        assertThat(unterminated).hasSize(1);
        assertThat(unterminated.getFirst().labels()).hasSize(2);
        assertThat(unterminated.getFirst().labels().get(1).span().start()).isEqualTo(34);
        assertThat(unterminated.getFirst().labels().get(1).message().toPlainString())
                .isEqualTo("the region probably ends before here");
    }

    /**
     * Returns the corpus kinds of the lexing groups with the parse as error mark.
     *
     * <p>The blanking checks need only the input of a case; the snapshot of every kind is compared again, which keeps
     * a case of a diagnostics corpus valid here as well.
     *
     * @return kinds {@code tokens}, {@code tree} and {@code diagnostics}
     */
    @NotNull
    private static Map<String, CorpusKind> lexingKinds() {
        final Predicate<String> parseErrors = input -> XiniSyntax.hasErrors(OPTIONS, input);
        return Map.of(
                ScriptSnapshots.TOKENS, new CorpusKind(ScriptSnapshots::tokens, parseErrors),
                ScriptSnapshots.TREE, new CorpusKind(ScriptSnapshots::tree, parseErrors),
                ScriptSnapshots.DIAGNOSTICS, new CorpusKind(
                        input -> ScriptSnapshots.diagnostics(ScriptLoad.single(input)),
                        input -> ScriptSnapshots.hasErrors(ScriptLoad.single(input))));
    }

    /**
     * Blanks the matching lines of an input and compares the tokens behind the last blanked line.
     *
     * <p>Every character of a blanked line except its line end becomes a space, so lines and columns stay where they
     * were. A unit declaration continues over the following lines until its braces balance; only lines before the
     * first section header are inspected for one. An input without a matching line passes unchanged.
     *
     * @param name case name for the failure message
     * @param input case input
     * @param start pattern of the first line of a blanked declaration
     * @param braces whether a declaration continues until its braces balance
     * @throws AssertionError if a token behind the last blanked line differs
     * @throws IllegalStateException if the input has more than 100,000 lines
     */
    private static void sameTokensWithout(@NotNull final String name,
                                          @NotNull final String input,
                                          @NotNull final Pattern start,
                                          final boolean braces) {
        final String[] lines = input.split("\n", -1);
        if (lines.length > MAX_LINES) {
            throw new IllegalStateException("more than " + MAX_LINES + " lines in " + name);
        }
        int last = -1;
        int depth = 0;
        for (int index = 0; index < lines.length; index++) {
            final String line = lines[index];
            if (depth == 0 && line.startsWith("[")) {
                break;
            }
            if (depth > 0 || start.matcher(line).matches()) {
                if (braces) {
                    depth += count(line, '{') - count(line, '}');
                }
                lines[index] = " ".repeat(line.length());
                last = index + 1;
            }
        }
        if (last < 0) {
            return;
        }
        final String blanked = String.join("\n", lines);
        assertThat(behind(ScriptSnapshots.tokens(blanked), last)).as("tokens of %s without its declarations", name)
                .isEqualTo(behind(ScriptSnapshots.tokens(input), last)).isNotEmpty();
    }

    /**
     * Counts one character in a line.
     *
     * @param line text of one line
     * @param wanted character to count
     * @return number of occurrences
     */
    private static int count(@NotNull final String line, final char wanted) {
        int result = 0;
        for (int index = 0; index < line.length(); index++) {
            if (line.charAt(index) == wanted) {
                result++;
            }
        }
        return result;
    }

    /**
     * Keeps the token rows that start behind a line.
     *
     * @param tokens token snapshot with rows {@code KIND line:column "text"}
     * @param line last one-based line to drop
     * @return rows whose line is greater than {@code line}
     */
    @NotNull
    private static List<String> behind(@NotNull final String tokens, final int line) {
        final List<String> result = new ArrayList<>();
        for (final String row : tokens.split("\n")) {
            final String[] fields = row.split(" ", 3);
            if (fields.length == 3 && Integer.parseInt(fields[1].substring(0, fields[1].indexOf(':'))) > line) {
                result.add(row);
            }
        }
        return result;
    }

    /**
     * Recomputes the snapshot of a skipped case in the kind of its corpus.
     *
     * @param skipped skipped case
     * @return current snapshot
     * @throws IllegalStateException if the corpus kind is not one of the lexing kinds
     */
    @NotNull
    private static String snapshot(@NotNull final SkippedCases.Skipped skipped) {
        return switch (skipped.kind()) {
            case ScriptSnapshots.TOKENS -> ScriptSnapshots.tokens(skipped.input());
            case ScriptSnapshots.TREE -> ScriptSnapshots.tree(skipped.input());
            case ScriptSnapshots.DIAGNOSTICS -> ScriptSnapshots.diagnostics(ScriptLoad.single(skipped.input()));
            default -> throw new IllegalStateException("not a lexing kind: " + skipped.id());
        };
    }
}
