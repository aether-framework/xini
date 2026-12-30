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

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies bounded script recovery and ownership of the computed-value closer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptRecoveryTest {

    /**
     * Verifies that a top-level semicolon, including after a nested block, requires another tail expression.
     */
    @Test
    @DisplayName("computed values ending in statements report the missing tail without losing the next entry")
    void reportsMissingTail() {
        final ScriptParseSupport.Parsed direct = ScriptParseSupport.parse("x = ${ 1; }\nk = 1\n");
        final ScriptParseSupport.Parsed nested = ScriptParseSupport.parse("x = ${ { 1 }; }\nk = 1\n");

        assertThat(direct.diagnostics()).singleElement().asString().startsWith("XINI2111@");
        assertThat(nested.diagnostics()).singleElement().asString().startsWith("XINI2111@");
        assertThat(direct.dump()).contains("        SCRIPT_CLOSE@").contains("    ENTRY@");
        assertThat(nested.dump()).contains("        SCRIPT_CLOSE@").contains("    ENTRY@");
    }

    /**
     * Verifies a malformed final statement does not cascade to a missing-tail diagnostic for an earlier semicolon.
     */
    @Test
    @DisplayName("a malformed final statement suppresses the missing-tail diagnostic")
    void malformedFinalStatementSuppressesMissingTail() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ a; b c }\n");

        assertThat(parsed.diagnostics()).containsExactly("XINI2100@12..13");
    }

    /**
     * Verifies one owned diagnostic and an error wrapper for a comparison chain.
     */
    @Test
    @DisplayName("a comparison chain reports exactly once and remains lossless")
    void reportsComparisonChainOnce() {
        final String text = "x = ${ a < b < c < d }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).containsExactly("XINI2104@13..14");
        assertThat(parsed.dump()).contains("ERROR@").contains("SCRIPT_CLOSE@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Verifies that recovery advances across closers whose matched opener is behind the cursor.
     */
    @Test
    @Timeout(60)
    @DisplayName("crossed delimiters recover without revisiting an earlier opener")
    void crossedDelimitersRecoverForward() {
        final String text = "x = ${ ( [ a ) ] }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.tree().text()).isEqualTo(text);
        assertThat(parsed.diagnostics()).containsExactly("XINI2100@13..14", "XINI2100@15..16");
        assertThat(parsed.dump()).contains("        SCRIPT_CLOSE@").contains("    ENTRY@");
    }

    /**
     * Verifies recursive parenthesized forms pass just below every configured limit and reject one additional level.
     */
    @Test
    @DisplayName("every nesting limit accepts one fewer parenthesized group and rejects the next")
    void nestingLimitsAcceptAtLimitAndRejectOneOver() {
        for (final int limit : new int[]{1, 2, 3, 128}) {
            final SyntaxLimits limits = SyntaxLimits.defaults().withMaxNesting(limit);
            final String acceptedBody = "(".repeat(limit - 1) + "x" + ")".repeat(limit - 1);
            final String refusedBody = "(".repeat(limit) + "x" + ")".repeat(limit);
            final String acceptedText = "x = ${ " + acceptedBody + " }\n";
            final String refusedText = "x = ${ " + refusedBody + " }\n";
            final ScriptParseSupport.Parsed accepted = ScriptParseSupport.parse(acceptedText, limits);
            final ScriptParseSupport.Parsed refused = ScriptParseSupport.parse(refusedText, limits);

            assertThat(accepted.diagnostics()).as("max nesting %s", limit).isEmpty();
            assertThat(refused.diagnostics()).as("max nesting %s", limit)
                    .anySatisfy(code -> assertThat(code).startsWith("XINI2118@"));
            assertThat(refused.dump()).contains("SCRIPT_CLOSE@");
        }
    }

    /**
     * Verifies all recursively recovered script shapes remain stable at the minimum parser fuel.
     */
    @Test
    @DisplayName("recovery trees are identical at minimum fuel")
    void recoveryTreesAreStableAtMinimumFuel() {
        final List<String> bodies = List.of(
                "((((a",
                "{ { x } }",
                "[ [x] ]",
                "[a: [b: c]]",
                "|((a,b),c)| x",
                "|x: T<T<U>>| x",
                "|a| ".repeat(8) + "x");

        for (final String body : bodies) {
            assertFuelStable(body);
        }
    }

    /**
     * Verifies bracket-free recursion is bounded consistently across expression and pattern entry points.
     */
    @Test
    @DisplayName("all bracket-free chains accept eight entries and reject the ninth")
    void boundsEveryOpenChainKind() {
        assertChainBoundary("|a| ".repeat(8) + "x", "|a| ".repeat(9) + "x");
        assertChainBoundary("return ".repeat(8) + "x", "return ".repeat(9) + "x");
        assertChainBoundary("if ".repeat(8) + "x " + "{ }".repeat(8),
                "if ".repeat(9) + "x " + "{ }".repeat(9));
        assertChainBoundary("|" + "a @ ".repeat(8) + "b| x", "|" + "a @ ".repeat(9) + "b| x");
    }

    /**
     * Verifies a malformed statement does not prevent the following tail expression from being parsed.
     */
    @Test
    @DisplayName("a malformed binary operand preserves the following statement")
    void malformedStatementPreservesFollowingTail() {
        final String text = "x = ${ a +; b }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).containsExactly("XINI2100@10..11");
        assertThat(parsed.dump()).contains("NAME_EXPR@12..14").contains("SCRIPT_CLOSE@").contains("ENTRY@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Verifies that parser depth refusal cannot consume the computed-value closer or following entry.
     */
    @Test
    @DisplayName("depth refusal owns one matched group and preserves the outer script closer")
    void depthRefusalPreservesCloser() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxNesting(1);
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ (a) }\nk = 1\n", limits);

        assertThat(parsed.diagnostics()).singleElement().asString().startsWith("XINI2118@");
        assertThat(parsed.dump()).contains("ERROR@7..11").contains("        SCRIPT_CLOSE@")
                .contains("    ENTRY@");
    }

    @Test
    @DisplayName("directly nested block statements stop at the parser depth limit")
    void boundsDirectBlockRecursion() {
        final String text = "x = ${ { { { x } } } }\nk = 1\n";
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxNesting(2);
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text, limits);

        assertThat(parsed.diagnostics()).containsExactly("XINI2118@11..12");
        assertThat(parsed.tree().text()).isEqualTo(text);
        assertThat(parsed.dump()).contains("        SCRIPT_CLOSE@").contains("    ENTRY@");
    }

    /**
     * Reports the nesting refusal when an item is also misplaced in a shallow block.
     */
    @Test
    @DisplayName("misplaced items at the nesting limit report the depth diagnostic")
    void misplacedItemsAtDepthLimitReportNesting() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxNesting(2);
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(
                "x = ${ { { fn f() = 1; 1 } } }\n", limits);

        assertThat(parsed.diagnostics()).containsExactly("XINI2118@11..13");
    }

    /**
     * Verifies depth refusal does not claim the separate bracket-free chain limit.
     */
    @Test
    @DisplayName("a depth-limited pattern at chain length eight reports the configured depth")
    void depthRefusalAtChainBoundaryReportsNestingLimit() {
        final String body = "|a| ".repeat(8) + "|(p,q)| x";
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxNesting(9);
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ " + body + " }\n", limits);

        assertThat(parsed.reported()).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2118"))
                .singleElement().satisfies(diagnostic -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("script nested deeper than 9"));
    }

    /**
     * Verifies the fixed bracket-free chain boundary on nested closures.
     */
    @Test
    @DisplayName("eight bracket-free closure entries pass and the ninth is bounded")
    void boundsOpenClosureChains() {
        final String eight = "|a| ".repeat(8) + "x";
        final String nine = "|a| ".repeat(9) + "x";
        final ScriptParseSupport.Parsed accepted = ScriptParseSupport.parse("x = ${ " + eight + " }\n");
        final ScriptParseSupport.Parsed refused = ScriptParseSupport.parse("x = ${ " + nine + " }\nk = 1\n");

        assertThat(accepted.diagnostics()).isEmpty();
        assertThat(refused.diagnostics()).singleElement().asString().startsWith("XINI2118@");
        assertThat(refused.dump()).contains("        SCRIPT_CLOSE@").contains("    ENTRY@");
    }

    /**
     * Verifies an unmatched block opener cannot leave the statement loop at its original cursor.
     */
    @Test
    @Timeout(60)
    @DisplayName("an unterminated unmatched block opener recovers without a parser loop")
    void unmatchedBlockOpenerAdvances() {
        final List<String> inputs = List.of(
                "x = ${ { a",
                "x = ${ { { }\nk = 1\n",
                "x = ${ match x { _ => {",
                "x = ${ if a { }");

        for (final String text : inputs) {
            final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);
            assertThat(parsed.tree().text()).as(text).isEqualTo(text);
            assertThat(parsed.diagnostics()).as(text).allSatisfy(code -> assertThat(code).startsWith("XINI"));
        }
    }

    /**
     * Verifies an unterminated block body of a function is reported once, by the lexer, and not again by the parser.
     */
    @Test
    @Timeout(60)
    @DisplayName("an unterminated function block body reports XINI2001 only")
    void unterminatedFunctionBodyReportsOnce() {
        final String text = "#xini 1\n#scripts allow\nfn f() -> int {\n    1\n\n";

        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.tree().text()).isEqualTo(text);
        assertThat(parsed.diagnostics()).singleElement().asString().startsWith("XINI2001@");
    }

    /**
     * Verifies method-call look-ahead cannot reach an argument-list rule without a matched opener.
     */
    @Test
    @DisplayName("malformed method type arguments recover as ordinary syntax")
    void malformedMethodTypeArgumentsRecover() {
        final List<String> bodies = List.of("a.f<b c>(1)", "a.f<fn(x)>(1)", "a.f<b.c>(1)");

        for (final String body : bodies) {
            final String text = "x = ${ " + body + " }\nk = 1\n";
            final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);
            assertThat(parsed.tree().text()).as(body).isEqualTo(text);
            assertThat(parsed.diagnostics()).as(body).allSatisfy(code -> assertThat(code).startsWith("XINI"));
        }
    }

    /**
     * Keeps dotted comparison operands out of method-call type-argument look-ahead.
     */
    @Test
    @DisplayName("dotted comparison arguments remain comparisons")
    void dottedComparisonArgumentsRemainComparisons() {
        final List<String> bodies = List.of(
                "f(a.m < b.c, d > (e))",
                "f(a.m < (b), d > (e))");
        for (final String body : bodies) {
            final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ " + body + " }\n");
            assertThat(parsed.diagnostics()).as(body).isEmpty();
            assertThat(parsed.dump()).as(body).contains("BINARY_EXPR@").doesNotContain("TYPE_ARGUMENTS@");
        }
    }

    /**
     * Verifies nested method type arguments stop at the configured nesting limit without escaping the parser.
     */
    @Test
    @Timeout(60)
    @DisplayName("depth-limited method type arguments remain recoverable")
    void depthLimitedMethodTypeArgumentsRemainRecoverable() {
        assertDepthLimitedMethodCall("a.f<List<List<u8>>>(1)", SyntaxLimits.defaults().withMaxNesting(2));
        assertDepthLimitedMethodCall("a.f<List<List<List<u8>>>>(1)", SyntaxLimits.defaults().withMaxNesting(3));
        assertDepthLimitedMethodCall("(".repeat(126) + "a.f<List<List<u8>>>(1)" + ")".repeat(126),
                SyntaxLimits.defaults());
    }

    /**
     * Verifies unmatched and stray delimiters recover without framework diagnostics.
     */
    @Test
    @DisplayName("unmatched delimiter runs report XINI diagnostics only")
    void unmatchedDelimitersRemainOwned() {
        final ScriptParseSupport.Parsed open = ScriptParseSupport.parse("x = ${ ((((a }\nk = 1\n");
        final ScriptParseSupport.Parsed stray = ScriptParseSupport.parse("x = ${ a) }\nk = 1\n");

        assertThat(open.diagnostics()).hasSize(1).allSatisfy(code -> assertThat(code).startsWith("XINI2100@"));
        assertThat(stray.diagnostics()).hasSize(1).allSatisfy(code -> assertThat(code).startsWith("XINI2100@"));
        assertThat(open.tree().text()).isEqualTo("x = ${ ((((a }\nk = 1\n");
        assertThat(stray.tree().text()).isEqualTo("x = ${ a) }\nk = 1\n");
    }

    /**
     * Verifies that a depth-refused implementation method preserves its enclosing script boundary and suffix.
     */
    @Test
    @DisplayName("a deeply nested implementation method recovers once at the configured depth")
    void deepImplementationMethodRecoversOnce() {
        final String text = "script { impl X { fn f(self) { " + "{ ".repeat(128) + "x"
                + " }".repeat(128) + " } } }\nk = 1\n";
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxNesting(128);
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text, limits);
        final SyntaxLimits lowFuel = limits.withMaxParserFuel(16).withMaxRepeatedErrors(2);
        final ScriptParseSupport.Parsed bounded = ScriptParseSupport.parse(text, lowFuel);
        final int scriptCloser = text.lastIndexOf("}\nk = 1");

        assertThat(parsed.diagnostics()).singleElement().asString().startsWith("XINI2118@");
        assertThat(parsed.tree().text()).isEqualTo(text);
        assertThat(parsed.dump()).contains("FN_DECL@").contains("ENTRY@");
        assertThat(parsed.tree().root().descendants())
                .filteredOn(node -> node.kind().equals(XiniKind.ERROR.kind()))
                .filteredOn(node -> contains(node, scriptCloser))
                .isEmpty();
        assertThat(bounded.dump()).isEqualTo(parsed.dump());
        assertThat(bounded.diagnostics()).isEqualTo(parsed.diagnostics());
    }

    /**
     * Verifies malformed item prefixes and a large stray-token run always advance under tight recovery limits.
     */
    @Test
    @Timeout(60)
    @DisplayName("script item recovery consumes every malformed round")
    void malformedItemRoundsAlwaysAdvance() {
        final List<String> texts = List.of(
                "script { ) ] } }\nk = 1\n",
                "script { @ @ @ }\nk = 1\n",
                "script { pub pub pub }\nk = 1\n",
                "script { impl X { pub pub } }\nk = 1\n",
                "script { " + ") ".repeat(100_000) + "}\nk = 1\n");

        for (final String text : texts) {
            final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);
            assertThat(parsed.tree().text()).as(text.substring(0, Math.min(40, text.length()))).isEqualTo(text);
            assertThat(parsed.reported()).as(text.substring(0, Math.min(40, text.length())))
                    .allSatisfy(diagnostic -> assertThat(diagnostic.code().id()).startsWith("XINI"));
            final SyntaxLimits lowFuel = SyntaxLimits.defaults().withMaxParserFuel(16).withMaxRepeatedErrors(2);
            final ScriptParseSupport.Parsed bounded = ScriptParseSupport.parse(text, lowFuel);
            assertThat(bounded.dump()).isEqualTo(parsed.dump());
            assertThat(bounded.diagnostics()).isEqualTo(parsed.diagnostics());
        }
    }

    /**
     * Reports whether a node range contains one source offset.
     *
     * @param node candidate syntax node
     * @param offset source offset
     * @return whether the offset lies within the half-open node range
     */
    private static boolean contains(@NotNull final SyntaxNode node, final int offset) {
        return node.range().start() <= offset && offset < node.range().end();
    }

    /**
     * Asserts that refusing nested type arguments returns a lossless result with the script depth diagnostic.
     *
     * @param body method-call body containing nested type arguments
     * @param limits parser limits that refuse one nested type argument
     */
    private static void assertDepthLimitedMethodCall(@NotNull final String body, @NotNull final SyntaxLimits limits) {
        final String text = "x = ${ " + body + " }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text, limits);

        assertThat(parsed.tree().text()).as(body).isEqualTo(text);
        assertThat(parsed.diagnostics()).as(body).anySatisfy(code -> assertThat(code).startsWith("XINI2118@"));
        assertThat(parsed.diagnostics()).as(body).allSatisfy(code -> assertThat(code).startsWith("XINI"));
    }

    /**
     * Compares a recovery shape under default and minimum parser fuel.
     *
     * @param body script body to parse
     */
    private static void assertFuelStable(@NotNull final String body) {
        final String text = "x = ${ " + body + " }\nk = 1\n";
        final ScriptParseSupport.Parsed defaultResult = ScriptParseSupport.parse(text);
        final SyntaxLimits lowFuel = SyntaxLimits.defaults().withMaxParserFuel(16).withMaxRepeatedErrors(2);
        final ScriptParseSupport.Parsed boundedResult = ScriptParseSupport.parse(text, lowFuel);

        assertThat(boundedResult.dump()).as(body).isEqualTo(defaultResult.dump());
        assertThat(boundedResult.diagnostics()).as(body).isEqualTo(defaultResult.diagnostics());
    }

    /**
     * Asserts the fixed bracket-free boundary without assuming unrelated diagnostics are absent.
     *
     * @param accepted body with eight nested entries
     * @param refused body with nine nested entries
     */
    private static void assertChainBoundary(@NotNull final String accepted, @NotNull final String refused) {
        final ScriptParseSupport.Parsed acceptedResult = ScriptParseSupport.parse("x = ${ " + accepted + " }\n");
        final ScriptParseSupport.Parsed refusedResult = ScriptParseSupport.parse("x = ${ " + refused + " }\n");

        assertThat(acceptedResult.diagnostics()).as(accepted)
                .noneSatisfy(code -> assertThat(code).startsWith("XINI2118@"));
        assertThat(refusedResult.diagnostics()).as(refused)
                .anySatisfy(code -> assertThat(code).startsWith("XINI2118@"));
    }
}
