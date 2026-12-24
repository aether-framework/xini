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

package de.splatgames.aether.xini.syntax.parse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies structured computed-value expression productions and their tree shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptExpressionsParseTest {

    /**
     * Parses one representative of every expression family without a diagnostic.
     *
     * @param source script body source
     * @param kind expected expression kind
     */
    @ParameterizedTest(name = "{1}: {0}")
    @MethodSource("expressions")
    @DisplayName("every script expression family produces its dedicated node")
    void parsesExpressionFamilies(@NotNull final String source, @NotNull final String kind) {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ " + source + " }\nk = 1\n");

        assertThat(parsed.diagnostics()).as(source).isEmpty();
        assertThat(parsed.dump()).as(source).contains(kind).contains("ENTRY@");
        assertThat(parsed.tree().text()).isEqualTo("x = ${ " + source + " }\nk = 1\n");
    }

    /**
     * Pins the left-shaped binary tree and direct computed-value closer.
     */
    @Test
    @DisplayName("binary expressions are left shaped and the script closer stays outside the body")
    void binaryShapeAndCloserOwnership() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ 1 + 2 * 3 }\n");

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.dump()).containsSubsequence(
                "COMPUTED_VALUE@4..19",
                "SCRIPT_BODY@7..17",
                "BINARY_EXPR@7..17",
                "LITERAL_EXPR@7..9",
                "PLUS@9..10",
                "BINARY_EXPR@11..17",
                "STAR@13..14",
                "SCRIPT_CLOSE@17..18");
    }

    /**
     * Rejects the one-element trailing-comma spelling while retaining its tuple shape.
     */
    @Test
    @DisplayName("a one-element tuple needs a second element")
    void rejectsSingleTrailingTupleElement() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ (a,) }\nk = 1\n");

        assertThat(parsed.diagnostics()).containsExactly("XINI2100@10..10");
        assertThat(parsed.dump()).containsSubsequence(
                "TUPLE_EXPR@7..12",
                "ERROR@10..10",
                "R_PAREN@10..11",
                "SCRIPT_CLOSE@12..13",
                "ENTRY@14..20");
    }

    /**
     * Retains malformed content after an empty-map marker inside the map node.
     */
    @Test
    @DisplayName("an empty-map marker must stand directly before its closer")
    void rejectsContentAfterEmptyMapMarker() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ [: ,] }\nk = 1\n");

        assertThat(parsed.diagnostics()).containsExactly("XINI2100@10..11");
        assertThat(parsed.dump()).containsSubsequence(
                "MAP_EXPR@7..13",
                "ERROR@10..11",
                "R_BRACKET@11..12",
                "SCRIPT_CLOSE@13..14",
                "ENTRY@15..21");
    }

    /**
     * Leaves diagnostics for an unterminated template to the lexer and enclosing script form.
     */
    @Test
    @DisplayName("an unterminated template adds no expression-parser diagnostic")
    void unterminatedTemplateDoesNotAddExpectedSyntax() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ \"a\\{x} }\nk = 1\n");

        assertThat(parsed.diagnostics()).containsExactly("XINI2009@13..15", "XINI2001@4..6");
        assertThat(parsed.dump()).containsSubsequence(
                "TEMPLATE_EXPR@7..16", "INTERPOLATION_CLOSE@12..13", "ENTRY@16..22");
    }

    /**
     * Places recovery for a missing generic closer inside the type-argument node.
     */
    @Test
    @DisplayName("a malformed closure return type contains a recovery node")
    void malformedClosureReturnTypeContainsError() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(
                "x = ${ || -> List<T { 1 } }\nk = 1\n");

        assertThat(parsed.diagnostics()).containsExactly("XINI2100@20..21");
        assertThat(parsed.dump()).containsSubsequence(
                "TYPE_ARGUMENTS@17..20",
                "ERROR@20..20",
                "BLOCK_EXPR@20..26",
                "SCRIPT_CLOSE@26..27",
                "ENTRY@28..34");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("malformedMethodTypeArguments")
    @DisplayName("malformed method type arguments recover without throwing")
    void malformedMethodTypeArgumentsRecover(@NotNull final String source) {
        final String text = "x = ${ " + source + " }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).as(source).isNotEmpty();
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    @Test
    @DisplayName("a malformed parenthesized expression retains its closer")
    void parenthesizedRecoveryRetainsCloser() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ (1 2) }\n");

        assertThat(parsed.diagnostics()).containsExactly("XINI2100@10..11");
        assertThat(parsed.dump()).containsSubsequence("PAREN_EXPR@7..13", "ERROR@10..11", "R_PAREN@11..12",
                "SCRIPT_CLOSE@13..14");
    }

    @Test
    @DisplayName("a malformed index expression retains its closer")
    void indexRecoveryRetainsCloser() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ a[1 2] }\n");

        assertThat(parsed.diagnostics()).containsExactly("XINI2100@11..12");
        assertThat(parsed.dump()).containsSubsequence("INDEX_EXPR@7..14", "ERROR@11..12", "R_BRACKET@12..13",
                "SCRIPT_CLOSE@14..15");
    }

    @Test
    @DisplayName("a malformed tuple element retains its closer and later element")
    void tupleRecoveryRetainsCloserAndLaterElement() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ (a, b c, d) }\n");

        assertThat(parsed.diagnostics()).containsExactly("XINI2100@13..14");
        assertThat(parsed.dump()).containsSubsequence("TUPLE_EXPR@7..19", "ERROR@13..14", "NAME_EXPR@16..17",
                "R_PAREN@17..18", "SCRIPT_CLOSE@19..20");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("blockStatementFollowers")
    @DisplayName("block statements leave expression-starting binary tokens for the next statement")
    void blockStatementsLeaveExpressionStarts(@NotNull final String source) {
        final String text = "x = ${ " + source + " }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).as(source).isEmpty();
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("acceptedReservedNameChains")
    @DisplayName("reserved words remain valid only in dotted symbol-shaped chains")
    void acceptsReservedWordsInSymbolShapedChains(@NotNull final String source, @NotNull final String kind) {
        final String text = "x = ${ " + source + " }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).as(source).isEmpty();
        assertThat(parsed.dump()).as(source).contains(kind).contains("SCRIPT_CLOSE@").contains("ENTRY@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("rejectedReservedNameChains")
    @DisplayName("reserved words outside dotted symbol-shaped chains are rejected")
    void rejectsReservedWordsOutsideSymbolShapedChains(@NotNull final String source,
                                                        @NotNull final String diagnostic) {
        final String text = "x = ${ " + source + " }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).containsExactly(diagnostic);
        assertThat(parsed.dump()).contains("ERROR@").contains("SCRIPT_CLOSE@").contains("ENTRY@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    @Test
    @Timeout(60)
    @DisplayName("a flat binary chain of one hundred thousand operands remains lossless")
    void parsesOneHundredThousandBinaryOperands() {
        final String body = "a" + " + a".repeat(99_999);
        final String text = "x = ${ " + body + " }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    @Test
    @Timeout(60)
    @DisplayName("a flat postfix chain of one hundred thousand steps remains lossless")
    void parsesOneHundredThousandPostfixSteps() {
        final String body = "self" + ".b".repeat(100_000);
        final String text = "x = ${ " + body + " }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    @Test
    @Timeout(60)
    @DisplayName("ten thousand else-if arms remain lossless")
    void parsesTenThousandElseIfArms() {
        final String body = "if a { }" + " else if a { }".repeat(10_000);
        final String text = "x = ${ " + body + " }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    @NotNull
    private static Stream<String> malformedMethodTypeArguments() {
        return Stream.of("a.f<b c>(1)", "a.f<fn(x)>(1)", "a.f<b.c>(1)", "a.f<T>(1");
    }

    @NotNull
    private static Stream<String> blockStatementFollowers() {
        return Stream.of("if a { 1 } else { 2 } -1", "{ 1 } |x| x", "loop { break } || f()");
    }

    @NotNull
    private static Stream<Arguments> acceptedReservedNameChains() {
        return Stream.of(
                Arguments.of("xini.impl", "FIELD_EXPR"),
                Arguments.of("os.family.len()", "METHOD_CALL_EXPR"),
                Arguments.of("super.super.k", "FIELD_EXPR"));
    }

    @NotNull
    private static Stream<Arguments> rejectedReservedNameChains() {
        return Stream.of(
                Arguments.of("self.match", "XINI2100@12..17"),
                Arguments.of("5.in", "XINI2100@9..11"),
                Arguments.of("f().in", "XINI2100@11..13"),
                Arguments.of("a::in", "XINI2100@10..12"),
                Arguments.of("x.true", "XINI2100@9..13"));
    }

    /**
     * Supplies representative expression forms and their expected node names.
     *
     * @return expression source and kind pairs
     */
    @NotNull
    private static Stream<Arguments> expressions() {
        return Stream.of(
                Arguments.of("1", "LITERAL_EXPR"),
                Arguments.of("name", "NAME_EXPR"),
                Arguments.of("self", "ANCHOR_EXPR"),
                Arguments.of("(1)", "PAREN_EXPR"),
                Arguments.of("()", "TUPLE_EXPR"),
                Arguments.of("[1, 2]", "LIST_EXPR"),
                Arguments.of("[: ]", "MAP_EXPR"),
                Arguments.of("Point { x: 1 }", "STRUCT_EXPR"),
                Arguments.of("{ 1 }", "BLOCK_EXPR"),
                Arguments.of("if true { 1 } else { 2 }", "IF_EXPR"),
                Arguments.of("match x { _ => 1 }", "MATCH_EXPR"),
                Arguments.of("loop { break }", "LOOP_EXPR"),
                Arguments.of("while true { continue }", "WHILE_EXPR"),
                Arguments.of("for x in xs { x }", "FOR_EXPR"),
                Arguments.of("|x| x", "CLOSURE_EXPR"),
                Arguments.of("|| return 1", "RETURN_EXPR"),
                Arguments.of("-1", "PREFIX_EXPR"),
                Arguments.of("a + b", "BINARY_EXPR"),
                Arguments.of("a.b", "FIELD_EXPR"),
                Arguments.of("a.b()", "METHOD_CALL_EXPR"),
                Arguments.of("a()", "CALL_EXPR"),
                Arguments.of("a[0]", "INDEX_EXPR"),
                Arguments.of("a?", "TRY_EXPR"));
    }
}
