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

import de.splatgames.aether.xini.syntax.SyntaxLimits;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies structured script statements and their recovery boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptStatementsParseTest {

    /**
     * Parses local bindings, assignments, empty statements and a tail expression in order.
     */
    @Test
    @DisplayName("computed bodies structure every statement form and retain a tail")
    void parsesStatementForms() {
        final String text = "x = ${ let mut value: int = 1; value += 2; ; value }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.dump()).containsSubsequence(
                "LET_STMT@", "ASSIGN_STMT@", "EMPTY_STMT@", "NAME_EXPR@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Parses every compound operator and verifies that a glued right shift stays one syntax token.
     */
    @Test
    @DisplayName("all assignment operators are statements and right-shift-equals is glued")
    void parsesEveryAssignmentOperator() {
        final String text = "x = ${ a = 1; a += 1; a -= 1; a *= 1; a /= 1; a %= 1; "
                + "a &= 1; a |= 1; a ^= 1; a <<= 1; a >>= 1; a }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).as(parsed.dump()).isEmpty();
        assertThat(parsed.dump()).contains("SHR_EQ@");
        assertThat(parsed.dump().split("ASSIGN_STMT@", -1)).hasSize(12);
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Leaves semantic assignability to the checker while retaining complete place expressions.
     */
    @Test
    @DisplayName("assignment places retain closure, binary and prefix syntax")
    void parsesCheckerOwnedAssignmentPlaces() {
        final String text = "x = ${ |x| y = 2; a == b = c; -x = 1; z }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.dump().split("ASSIGN_STMT@", -1)).hasSize(4);
        assertThat(parsed.dump()).containsSubsequence("CLOSURE_EXPR@", "BINARY_EXPR@", "PREFIX_EXPR@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Accepts a block-like statement without a semicolon when another expression follows it.
     */
    @Test
    @DisplayName("block-like statements end at their closing brace")
    void blockLikeStatementNeedsNoSemicolon() {
        final String text = "x = ${ if true { 1 } 2 }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.dump()).containsSubsequence("EXPR_STMT@", "IF_EXPR@", "LITERAL_EXPR@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Accepts every statement directly after every expression that ends in a block.
     *
     * @param form expression that ends in a block
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "if c { }", "if c { 1 } else { 2 }", "if c { } else if d { }", "if let Some(v) = o { }",
            "match n { _ => 1 }", "match n { 1 => { } _ => { } }", "loop { }", "while c { }",
            "while let Some(v) = o { }", "for i in 0..3 { }", "{ }", "{ let a = 1; a }"
    })
    @DisplayName("every statement may follow a closing brace without a semicolon")
    void everyStatementFollowsABlock(@NotNull final String form) {
        final List<String> following = List.of("let a = 1;", "let mut a = 1;", "let (a, b): (int, int) = p;",
                "return;", "return 1;", "break;", "continue;", "a = 1;", "a[0].b += 1;", "f(1);", "-a;", "(a, b);",
                "[a];", "|y| y;", "\"t\";", "self.k;", ";", "{ }", "{ 1 }", "if c { }", "match n { _ => 1 }",
                "loop { }", "while c { }", "for j in 0..3 { }");
        for (final String separator : List.of("", " ", "\n")) {
            for (final String statement : following) {
                final String text = "fn f() -> int {\nfor q in 0..1 {" + separator + form + separator + statement
                        + separator + form + separator + "let z = 1; }\n1\n}\n";
                final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

                assertThat(parsed.diagnostics()).as(text).isEmpty();
                assertThat(parsed.dump()).as(text).contains("LET_STMT@").doesNotContain("ERROR");
                assertThat(parsed.tree().text()).isEqualTo(text);
            }
        }
    }

    /**
     * Reports a token that begins no statement behind a block and resumes at the next statement.
     */
    @Test
    @DisplayName("a token that begins no statement is still reported after a block")
    void rejectsWhatBeginsNoStatementAfterABlock() {
        final String text = "x = ${ if c { } => 1; let a = 2; a }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).singleElement().asString().startsWith("XINI2100@");
        assertThat(parsed.dump()).containsSubsequence("IF_EXPR@", "ERROR@", "LET_STMT@", "NAME_EXPR@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Recovers an ordinary expression without a required terminator through its following text.
     */
    @Test
    @DisplayName("ordinary adjacent expressions require a semicolon")
    void ordinaryExpressionNeedsSemicolon() {
        final String text = "x = ${ 1 2; 3 }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).singleElement().satisfies(
                diagnostic -> assertThat(diagnostic).startsWith("XINI2100@"));
        assertThat(parsed.dump()).containsSubsequence("EXPR_STMT@", "ERROR@", "LITERAL_EXPR@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Reports a declaration in statement position and resumes at the following tail expression.
     */
    @Test
    @DisplayName("items outside script blocks are retained under recovery")
    void rejectsMisplacedItem() {
        final String text = "x = ${ fn f() = 1; 2 }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).singleElement().satisfies(
                diagnostic -> assertThat(diagnostic).startsWith("XINI2115@"));
        assertThat(parsed.dump()).containsSubsequence("ERROR@", "FN_DECL@", "LITERAL_EXPR@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Distinguishes computed-value and function return contexts.
     */
    @Test
    @DisplayName("return is accepted only in function bodies")
    void validatesReturnContext() {
        final ScriptParseSupport.Parsed computed = ScriptParseSupport.parse("x = ${ return 1 }\n");
        final ScriptParseSupport.Parsed function = ScriptParseSupport.parse("fn f() = return 1\n");

        assertThat(computed.diagnostics()).singleElement().satisfies(
                diagnostic -> assertThat(diagnostic).startsWith("XINI2112@"));
        assertThat(function.diagnostics()).isEmpty();
        assertThat(function.dump()).contains("RETURN_EXPR@");
    }

    /**
     * Reports a statement-only body that has no final value.
     */
    @Test
    @DisplayName("computed bodies require a tail expression")
    void requiresTailExpression() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ let x = 1; x; }\n");

        assertThat(parsed.diagnostics()).singleElement().satisfies(
                diagnostic -> assertThat(diagnostic).startsWith("XINI2111@"));
        assertThat(parsed.dump()).containsSubsequence("LET_STMT@", "EXPR_STMT@");
    }

    /**
     * Parses destructuring and typed bindings together with index and field assignment places.
     */
    @Test
    @DisplayName("binding and assignment statements retain their complete direct syntax")
    void parsesBindingAndAssignmentShapes() {
        final String text = "x = ${ let (a, b) = p; let c: int = 1; xs[0] = 1; p.f = 2; a }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.dump().split("LET_STMT@", -1)).hasSize(3);
        assertThat(parsed.dump().split("ASSIGN_STMT@", -1)).hasSize(3);
        assertThat(parsed.dump()).contains("TUPLE_PATTERN@", "INDEX_EXPR@", "FIELD_EXPR@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Reports each required binding or assignment component without consuming the tail.
     */
    @Test
    @DisplayName("statement recovery reports missing terminators and binding components")
    void reportsMissingStatementComponents() {
        final ScriptParseSupport.Parsed missingLetTerminator = ScriptParseSupport.parse("x = ${ let x = 1 }\n");
        final ScriptParseSupport.Parsed missingAssignTerminator = ScriptParseSupport.parse("x = ${ a = 1 }\n");
        final ScriptParseSupport.Parsed missingEquals = ScriptParseSupport.parse("x = ${ let x; x }\n");
        final ScriptParseSupport.Parsed invalidMutable = ScriptParseSupport.parse(
                "x = ${ let mut (a, b) = p; a }\n");

        assertThat(missingLetTerminator.diagnostics()).singleElement().asString().startsWith("XINI2100@");
        assertThat(missingAssignTerminator.diagnostics()).singleElement().asString().startsWith("XINI2100@");
        assertThat(missingEquals.diagnostics()).singleElement().asString().startsWith("XINI2100@");
        assertThat(invalidMutable.diagnostics()).singleElement().asString().startsWith("XINI2100@");
    }

    /**
     * Distinguishes comparisons, nested equals signs and level-zero assignment operators.
     */
    @Test
    @DisplayName("assignment scanning considers only the first level-zero assignment operator")
    void scansAssignmentsAtLevelZero() {
        final String text = "x = ${ a >= b; a > = b; a + if let Some(v) = o { v } else { 0 }; "
                + "x = if let Some(v) = o { v } else { 0 }; f(|x| x = 1); tail }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).hasSize(2).allSatisfy(
                diagnostic -> assertThat(diagnostic).startsWith("XINI2100@"));
        assertThat(parsed.dump().split("ASSIGN_STMT@", -1)).hasSize(3);
        assertThat(parsed.dump()).contains("BINARY_EXPR@", "IF_EXPR@", "CALL_EXPR@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Wraps every declaration-shaped statement-position form in the item diagnostic's recovery node.
     */
    @Test
    @DisplayName("all item starts are rejected in statement position")
    void rejectsEveryMisplacedItemStart() {
        final String text = "x = ${ struct S { a: int } use app::T; pub 1 }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).extracting(value -> value.substring(0, 8)).containsExactly(
                "XINI2115", "XINI2115", "XINI2115", "XINI2100");
        assertThat(parsed.dump()).contains("STRUCT_DECL@", "USE_DECL@", "ERROR@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Guards the assignment-shape scan against repeated rescans of a long statement sequence.
     */
    @Test
    @Timeout(60)
    @DisplayName("one hundred thousand assignments scan linearly")
    void scansManyAssignmentsLinearly() {
        final String text = "x = ${ " + "a = a + 1; ".repeat(100_000) + "a }\n";
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxTokens(2_000_000);
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text, limits);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.dump().split("ASSIGN_STMT@", -1)).hasSize(100_001);
        assertThat(parsed.tree().text()).isEqualTo(text);
    }
}
