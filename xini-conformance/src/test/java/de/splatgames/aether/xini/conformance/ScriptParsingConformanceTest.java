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
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Checks the script parsing group {@code script/parsing}.
 *
 * <p>The snapshots of the group run in {@link ScriptHarnessConformanceTest}. This runner adds an oracle for the
 * pairwise precedence corpus that is independent of the committed trees: the name of each case names its two
 * operators, and the outermost expression of its tree must be the one the operator table demands. It also checks the
 * layout of the group and that the group has no skipped case.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptParsingConformanceTest {

    /**
     * Parse options of the corpus loads.
     */
    private static final XiniParseOptions OPTIONS = ScriptSnapshots.structured(XiniProfile.INI_1);

    /**
     * Binary operators by case-name part: symbol and level of the operator table, weakest level 2.
     */
    private static final Map<String, Operator> BINARY = Map.ofEntries(
            Map.entry("coalesce", new Operator("??", 2)),
            Map.entry("or", new Operator("||", 3)),
            Map.entry("and", new Operator("&&", 4)),
            Map.entry("eq", new Operator("==", 5)),
            Map.entry("ne", new Operator("!=", 5)),
            Map.entry("lt", new Operator("<", 5)),
            Map.entry("le", new Operator("<=", 5)),
            Map.entry("gt", new Operator(">", 5)),
            Map.entry("ge", new Operator(">=", 5)),
            Map.entry("bitor", new Operator("|", 6)),
            Map.entry("bitxor", new Operator("^", 7)),
            Map.entry("bitand", new Operator("&", 8)),
            Map.entry("shl", new Operator("<<", 9)),
            Map.entry("shr", new Operator(">>", 9)),
            Map.entry("add", new Operator("+", 10)),
            Map.entry("sub", new Operator("-", 10)),
            Map.entry("add-wrapping", new Operator("+%", 10)),
            Map.entry("sub-wrapping", new Operator("-%", 10)),
            Map.entry("add-saturating", new Operator("+|", 10)),
            Map.entry("sub-saturating", new Operator("-|", 10)),
            Map.entry("mul", new Operator("*", 11)),
            Map.entry("div", new Operator("/", 11)),
            Map.entry("rem", new Operator("%", 11)),
            Map.entry("mul-wrapping", new Operator("*%", 11)),
            Map.entry("mul-saturating", new Operator("*|", 11)));

    /**
     * Prefix operators by case-name part.
     */
    private static final Map<String, String> PREFIX = Map.of("neg", "-", "not", "!");

    /**
     * Postfix steps by case-name part, with the node kind each step forms.
     */
    private static final Map<String, String> POSTFIX = Map.of(
            "field", "FIELD_EXPR",
            "tuple-field", "FIELD_EXPR",
            "method", "METHOD_CALL_EXPR",
            "generic-method", "METHOD_CALL_EXPR",
            "call", "CALL_EXPR",
            "index", "INDEX_EXPR",
            "try", "TRY_EXPR");

    /**
     * Upper bound of tree lines inspected for the outermost expression.
     */
    private static final int MAX_LINES = 100_000;

    @TestFactory
    @DisplayName("each precedence case nests its operators as the operator table demands")
    @NotNull
    Stream<DynamicNode> precedenceFollowsTheTable() {
        final Path file = ScriptGroups.root().resolve("parsing/precedence.tree.corpus");
        final Corpus corpus = Corpus.of(file).expected(ScriptSnapshots::tree)
                .errorPredicate(input -> XiniSyntax.hasErrors(OPTIONS, input))
                .check((name, input) -> {
                    final Expected expected = expected(name);
                    final Expected found = outermost(ScriptSnapshots.tree(input));
                    assertThat(found.kind()).as("outermost node of %s", name).isEqualTo(expected.kind());
                    if (expected.operator() != null) {
                        assertThat(found.operator()).as("outermost operator of %s", name)
                                .isEqualTo(expected.operator());
                    }
                    checkAssociativity(name, ScriptSnapshots.tree(input));
                });
        return AetherDynamicTests.toDynamicNodes(corpus.toTests());
    }

    @Test
    @DisplayName("the parsing group holds its corpora")
    void layout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("parsing"), 532, 0, Set.of("tree", "diagnostics")))
                .isEmpty();
    }

    @Test
    @DisplayName("the parsing group has no skipped case")
    void noSkippedCase() {
        assertThat(SkippedCases.below(ScriptGroups.root().resolve("parsing"))).isEmpty();
    }

    @Test
    @DisplayName("the associativity check fails for a nesting against the operator table")
    void associativityControl() {
        final String left = "FILE@0..9\n  COMPUTED_VALUE@0..9\n    SCRIPT_BODY@2..8\n      BINARY_EXPR@2..8\n"
                + "        BINARY_EXPR@2..6\n        PLUS@4..5 \"+\"\n        NAME_EXPR@6..8\n";
        final String right = "FILE@0..9\n  COMPUTED_VALUE@0..9\n    SCRIPT_BODY@2..8\n      BINARY_EXPR@2..8\n"
                + "        NAME_EXPR@2..4\n        PLUS@4..5 \"+\"\n        BINARY_EXPR@6..8\n";

        checkAssociativity("or-then-or-same-level", left);
        checkAssociativity("coalesce-then-coalesce-same-level", right);
        checkAssociativity("add-then-mul", right);
        assertThatThrownBy(() -> checkAssociativity("coalesce-then-coalesce-same-level", left))
                .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> checkAssociativity("bitand-then-bitand-same-level", right))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    @DisplayName("the precedence oracle reads the case names")
    void oracleReadsNames() {
        assertThat(expected("add-then-mul")).isEqualTo(new Expected("BINARY_EXPR", "+"));
        assertThat(expected("mul-then-add")).isEqualTo(new Expected("BINARY_EXPR", "+"));
        assertThat(expected("add-then-sub-saturating-same-level")).isEqualTo(new Expected("BINARY_EXPR", "-|"));
        assertThat(expected("coalesce-then-coalesce-same-level")).isEqualTo(new Expected("BINARY_EXPR", "??"));
        assertThat(expected("neg-then-mul")).isEqualTo(new Expected("BINARY_EXPR", "*"));
        assertThat(expected("div-then-not-operand")).isEqualTo(new Expected("BINARY_EXPR", "/"));
        assertThat(expected("not-then-try")).isEqualTo(new Expected("PREFIX_EXPR", "!"));
        assertThat(expected("neg-grouped-then-index")).isEqualTo(new Expected("INDEX_EXPR", null));
        assertThat(outermost("FILE@0..9\n  COMPUTED_VALUE@0..9\n    SCRIPT_BODY@2..8\n      BINARY_EXPR@2..8\n"
                + "        NAME_EXPR@2..4\n          IDENT@2..3 \"a\"\n          WHITESPACE@3..4 \" \"\n"
                + "        PLUS@4..5 \"+\"\n")).isEqualTo(new Expected("BINARY_EXPR", "+"));
    }

    /**
     * Checks the nesting direction of a case that repeats one operator.
     *
     * <p>The name {@code <op>-then-<op>-same-level} spells {@code a op b op c}. A left-associative operator nests the
     * first two operands, so the first child expression of the outermost one is a binary expression and the last is
     * not; the right-associative {@code ??} nests the last two. Other cases are not judged.
     *
     * @param name case name
     * @param tree tree snapshot of the case
     * @throws AssertionError if the nesting differs from the associativity of the operator
     */
    static void checkAssociativity(@NotNull final String name, @NotNull final String tree) {
        final String trimmed = name.replaceFirst("-(?:same-level|operand)$", "");
        final int separator = trimmed.indexOf("-then-");
        if (separator < 0 || !name.endsWith("-same-level")
                || !trimmed.substring(0, separator).equals(trimmed.substring(separator + "-then-".length()))
                || !BINARY.containsKey(trimmed.substring(0, separator))) {
            return;
        }
        final boolean right = trimmed.startsWith("coalesce");
        final List<String> children = childExpressions(tree);
        assertThat(children).as("operand expressions of %s", name).hasSize(2);
        assertThat(children.get(0).equals("BINARY_EXPR")).as("first operand of %s is nested: %s", name, children)
                .isEqualTo(!right);
        assertThat(children.get(1).equals("BINARY_EXPR")).as("last operand of %s is nested: %s", name, children)
                .isEqualTo(right);
    }

    /**
     * Lists the node kinds directly below the outermost expression of the first computed value.
     *
     * @param tree tree snapshot with two spaces of indentation per level
     * @return kinds of the child nodes in source order
     * @throws AssertionError if the tree has no computed value with a body expression
     */
    @NotNull
    static List<String> childExpressions(@NotNull final String tree) {
        final String[] lines = tree.split("\n");
        int index = 0;
        while (index < lines.length && !lines[index].strip().startsWith("COMPUTED_VALUE@")) {
            index++;
        }
        while (index < lines.length && !lines[index].strip().startsWith("SCRIPT_BODY@")) {
            index++;
        }
        if (index >= lines.length) {
            throw new AssertionError("no computed value with a body in the tree");
        }
        final int body = indent(lines[index]);
        final List<String> result = new ArrayList<>();
        boolean inside = false;
        for (int line = index + 1; line < lines.length; line++) {
            final int depth = indent(lines[line]);
            final String text = lines[line].strip();
            if (depth <= body || inside && depth <= body + 2) {
                break;
            }
            if (depth == body + 2) {
                inside = true;
            } else if (inside && depth == body + 4 && text.indexOf('"') < 0) {
                result.add(text.substring(0, text.indexOf('@')));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Derives the outermost node and operator of a precedence case from its name.
     *
     * <p>A name is {@code <first>-then-<second>}, optionally followed by {@code -same-level} or {@code -operand}; a
     * first part ending in {@code -grouped} is a parenthesized prefix expression. Of two binary operators on
     * different levels the weaker encloses the stronger; on one level the right one encloses the left, except on the
     * right-associative level 2.
     *
     * @param name case name
     * @return expected node kind and operator, the operator {@code null} when only the kind is fixed
     * @throws AssertionError if the name does not have one of the known forms
     */
    @NotNull
    private static Expected expected(@NotNull final String name) {
        final String trimmed = name.replaceFirst("-(?:same-level|operand)$", "");
        final int separator = trimmed.indexOf("-then-");
        if (separator < 0) {
            throw new AssertionError("not a precedence case name: " + name);
        }
        final String first = trimmed.substring(0, separator);
        final String second = trimmed.substring(separator + "-then-".length());
        if (first.endsWith("-grouped") && POSTFIX.containsKey(second)) {
            return new Expected(POSTFIX.get(second), null);
        }
        if (PREFIX.containsKey(first) && POSTFIX.containsKey(second)) {
            return new Expected("PREFIX_EXPR", PREFIX.get(first));
        }
        if (PREFIX.containsKey(first) && BINARY.containsKey(second)) {
            return new Expected("BINARY_EXPR", BINARY.get(second).symbol());
        }
        if (BINARY.containsKey(first) && PREFIX.containsKey(second)) {
            return new Expected("BINARY_EXPR", BINARY.get(first).symbol());
        }
        final Operator left = BINARY.get(first);
        final Operator right = BINARY.get(second);
        if (left == null || right == null) {
            throw new AssertionError("unknown operators in precedence case name: " + name);
        }
        final Operator outer;
        if (left.level() != right.level()) {
            outer = left.level() < right.level() ? left : right;
        } else {
            outer = left.level() == 2 ? left : right;
        }
        return new Expected("BINARY_EXPR", outer.symbol());
    }

    /**
     * Finds the outermost expression of the first computed value in a tree snapshot.
     *
     * <p>The expression is the first node directly below the {@code SCRIPT_BODY} of the {@code COMPUTED_VALUE}; its
     * operator is its first direct token that is not trivia.
     *
     * @param tree tree snapshot with two spaces of indentation per level
     * @return node kind and operator, the operator {@code null} when the node has no direct token
     * @throws AssertionError if the tree has no computed value with a body expression
     * @throws IllegalStateException if the tree has more than 100,000 lines
     */
    @NotNull
    private static Expected outermost(@NotNull final String tree) {
        final String[] lines = tree.split("\n");
        if (lines.length > MAX_LINES) {
            throw new IllegalStateException("more than " + MAX_LINES + " tree lines");
        }
        int index = 0;
        while (index < lines.length && !lines[index].strip().startsWith("COMPUTED_VALUE@")) {
            index++;
        }
        while (index < lines.length && !lines[index].strip().startsWith("SCRIPT_BODY@")) {
            index++;
        }
        if (index >= lines.length) {
            throw new AssertionError("no computed value with a body in the tree");
        }
        final int body = indent(lines[index]);
        String kind = null;
        String operator = null;
        for (int line = index + 1; line < lines.length; line++) {
            final int depth = indent(lines[line]);
            final String text = lines[line].strip();
            if (depth <= body || kind != null && depth <= body + 2) {
                break;
            }
            if (kind == null && depth == body + 2 && text.indexOf('"') < 0) {
                kind = text.substring(0, text.indexOf('@'));
            } else if (kind != null && depth == body + 4 && operator == null && token(text) != null) {
                operator = token(text);
            }
        }
        if (kind == null) {
            throw new AssertionError("no expression below the script body");
        }
        return new Expected(kind, operator);
    }

    /**
     * Returns the text of a tree line that is a token other than trivia.
     *
     * @param line stripped tree line
     * @return token text, or {@code null} for a node or a trivia token
     */
    @Nullable
    private static String token(@NotNull final String line) {
        final int quote = line.indexOf('"');
        if (quote < 0 || line.startsWith("WHITESPACE@") || line.startsWith("NEWLINE@")) {
            return null;
        }
        return line.substring(quote + 1, line.lastIndexOf('"'));
    }

    /**
     * Counts the leading spaces of a tree line.
     *
     * @param line tree line
     * @return number of leading spaces
     */
    private static int indent(@NotNull final String line) {
        int result = 0;
        while (result < line.length() && line.charAt(result) == ' ') {
            result++;
        }
        return result;
    }

    /**
     * One binary operator of the operator table.
     *
     * @param symbol operator as written
     * @param level level of the operator table, higher binds tighter
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Operator(@NotNull String symbol, int level) {
    }

    /**
     * The outermost expression of a computed value.
     *
     * @param kind node kind
     * @param operator first direct non-trivia token, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Expected(@NotNull String kind, @Nullable String operator) {
    }
}
