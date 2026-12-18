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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies structured section heads and script item declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptItemsParseTest {

    /**
     * Parses every supported item kind in document order without evaluating it.
     */
    @Test
    @DisplayName("a script item block structures every declaration kind")
    void parsesEveryItemKind() {
        final String text = """
                script {
                  enum E { A, B(int), C { value: string } }
                  const C: int = 1;
                  fn f(x: int) -> int = x;
                  @volatile extern fn host(x: int) -> int;
                  extern env("HOME",);
                  pub struct S { pair: (int, string), callback: fn(int) -> int, value: never, unit: () }
                  impl S { fn get(self) -> int = self.value; }
                  use app.base::Env as E2;
                  type Pair = (int, string);
                }
                k = 1
                """;
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.dump()).containsSubsequence(
                "SCRIPT_BODY@9..358",
                "ENUM_DECL@9..53",
                "CONST_DECL@53..73",
                "FN_DECL@73..100",
                "EXTERN_FN_DECL@100..143",
                "EXTERN_CAPABILITY_DECL@143..166",
                "STRUCT_DECL@166..255",
                "IMPL_DECL@255..302",
                "USE_DECL@302..329",
                "TYPE_ALIAS_DECL@329..358");
        assertThat(parsed.dump()).contains("ENTRY@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Keeps parameters, return syntax and a line expression below the existing script-body node.
     */
    @Test
    @DisplayName("section functions keep their structured head inside SCRIPT_BODY")
    void parsesSectionFunctionBody() {
        final String text = "fn f(a: int, b: List<int>) -> int = a + b.len()\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.dump()).containsSubsequence(
                "FN_ITEM@0..48",
                "SCRIPT_BODY@4..48",
                "PARAM_LIST@4..27",
                "TYPE_REFERENCE@30..34",
                "BINARY_EXPR@36..48",
                "ENTRY@48..54");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Reports data declarations in item blocks and resumes at the following item and entry.
     */
    @Test
    @DisplayName("unit declarations remain outside script item blocks")
    void rejectsUnitDeclarationAndResumes() {
        final String text = "script { unit Ticks: long { t = 1 } fn ok() = 1; }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).containsExactly("XINI2117@9..13");
        assertThat(parsed.dump()).containsSubsequence("ERROR@9..36", "FN_DECL@36..49", "ENTRY@51..57");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Inserts a recovery child for a missing terminator and preserves the following declaration.
     */
    @Test
    @DisplayName("item terminator recovery does not consume the next declaration")
    void recoversMissingTerminators() {
        final String text = "script { const C: int = 1 const D: int = 2; }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).singleElement().satisfies(
                diagnostic -> assertThat(diagnostic).startsWith("XINI2100@"));
        assertThat(parsed.dump().split("CONST_DECL@", -1)).hasSize(3);
        assertThat(parsed.dump()).contains("ERROR@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Reports each reserved declaration-head form at its own source position.
     */
    @Test
    @DisplayName("reserved generic, trait and receiver syntax receives precise diagnostics")
    void reportsReservedItemSyntax() {
        final String text = "script { trait X { } "
                + "impl A for B { fn m(mut self) -> Self = self; } "
                + "fn first<T>(xs: List<T>) -> T where T: X { xs } "
                + "struct S<T> { a: T } type U<T> = T; impl<T> X { } }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).extracting(value -> value.substring(0, 8)).containsExactly(
                "XINI2105", "XINI2105", "XINI2105", "XINI2105", "XINI2108", "XINI2105",
                "XINI2108", "XINI2108", "XINI2108");
        assertThat(parsed.dump()).contains("FN_DECL@").contains("STRUCT_DECL@").contains("TYPE_ALIAS_DECL@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Parses the closed attribute set and reports unknown or malformed attributes without losing the item.
     */
    @Test
    @DisplayName("attributes are plain-string syntax attached to their declaration")
    void parsesAttributes() {
        final String text = "script { @deprecated(\"x\") @allow('y') fn g() = 1; "
                + "@volatil extern fn f(); @ fn h() = 2; }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).extracting(value -> value.substring(0, 8)).containsExactly(
                "XINI2100", "XINI2116", "XINI2100");
        assertThat(parsed.dump().split("ATTRIBUTE@", -1)).hasSize(4);
        assertThat(parsed.dump()).contains("EXTERN_FN_DECL@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Accepts visibility only on the five public declaration forms.
     */
    @Test
    @DisplayName("pub is retained as recovery on private-only declarations")
    void validatesVisibility() {
        final String text = "script { pub fn f() = 1; pub struct S { } pub enum E { A } "
                + "pub const C: int = 1; pub type T = int; pub impl T { } "
                + "pub use app::T; pub extern fn host(); }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).hasSize(3).allSatisfy(
                diagnostic -> assertThat(diagnostic).startsWith("XINI2100@"));
        assertThat(parsed.dump()).contains("IMPL_DECL@").contains("USE_DECL@").contains("EXTERN_FN_DECL@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Enforces the closed host-capability list and the distinct argument contracts.
     */
    @Test
    @DisplayName("extern capabilities accept only clock, random and string-named env access")
    void parsesExternCapabilities() {
        final String accepted = "script { extern clock; extern random; extern env(\"A\", \"B\",); }\n";
        final ScriptParseSupport.Parsed acceptedParse = ScriptParseSupport.parse(accepted);
        assertThat(acceptedParse.diagnostics()).isEmpty();
        assertThat(acceptedParse.dump().split("EXTERN_CAPABILITY_DECL@", -1)).hasSize(4);

        final String rejected = "script { extern env; extern env(); extern clock(\"x\"); extern foo; "
                + "extern fn f() -> int { 1 } }\n";
        final ScriptParseSupport.Parsed rejectedParse = ScriptParseSupport.parse(rejected);
        assertThat(rejectedParse.diagnostics()).hasSize(5).allSatisfy(
                diagnostic -> assertThat(diagnostic).startsWith("XINI2100@"));
        assertThat(rejectedParse.tree().text()).isEqualTo(rejected);
    }

    /**
     * Anchors an unknown external capability at its capability name.
     */
    @Test
    @DisplayName("unknown extern capabilities are diagnosed at the capability name")
    void reportsUnknownExternCapabilityAtName() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("script { extern foo; }\n");

        assertThat(parsed.diagnostics()).containsExactly("XINI2100@16..19");
        assertThat(parsed.reported()).singleElement().satisfies(diagnostic -> assertThat(diagnostic.message()
                .toPlainString()).isEqualTo("expected `fn`, `clock`, `random` or `env`, found identifier"));
    }

    /**
     * Parses one named import and recovers every disallowed import shape precisely.
     */
    @Test
    @DisplayName("use declarations import one named item from a module path")
    void parsesUseDeclarations() {
        final String accepted = "script { use app.base::Env; use app.base::Env as E; }\n";
        final ScriptParseSupport.Parsed acceptedParse = ScriptParseSupport.parse(accepted);
        assertThat(acceptedParse.diagnostics()).isEmpty();
        assertThat(acceptedParse.dump().split("USE_DECL@", -1)).hasSize(3);

        final String rejected = "script { use Env; use app::*; use app::A::B; use app::A as; }\n";
        final ScriptParseSupport.Parsed rejectedParse = ScriptParseSupport.parse(rejected);
        assertThat(rejectedParse.diagnostics()).extracting(value -> value.substring(0, 8)).containsExactly(
                "XINI2100", "XINI2100", "XINI2100", "XINI2100");
        assertThat(rejectedParse.reported()).extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsExactly(
                        "expected a module path, found identifier",
                        "expected a name, found `*`",
                        "expected `;`, found `::`",
                        "expected a name, found `;`");
        assertThat(rejectedParse.reported().get(1).notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("there are no glob imports");
        assertThat(rejectedParse.reported().get(2).notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("`use` imports one item of a module");
        assertThat(rejectedParse.tree().text()).isEqualTo(rejected);
    }

    /**
     * Preserves structural punctuation when a declaration name is missing.
     */
    @Test
    @DisplayName("missing declaration names do not consume their following structure")
    void recoversMissingNamesWithoutConsumingStructure() {
        final String text = "script { use app::A as; const : int = 1; fn (x: int) = 1; }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).extracting(value -> value.substring(0, 8)).containsExactly(
                "XINI2100", "XINI2100", "XINI2100");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Keeps lexer-owned script bounds from swallowing a following section.
     */
    @Test
    @DisplayName("script block recovery leaves the following configuration section untouched")
    void preservesRegionBounds() {
        final String text = "script {\n fn f() -> int = 1;\n}\n[sec]\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.dump()).containsSubsequence("SCRIPT_BLOCK@", "SECTION@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Parses block-bodied functions, line block expressions and checks within lexer-owned bounds.
     */
    @Test
    @DisplayName("section functions and checks expose every structured body form")
    void parsesEverySectionBodyForm() {
        final String text = """
                fn block() {
                 let x = 1;
                 x
                }
                fn line() -> int = { 1 }
                check positive = self.a > 0
                k = 1
                """;
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.dump()).containsSubsequence(
                "FN_ITEM@", "SCRIPT_BODY@", "BLOCK_EXPR@", "LET_STMT@", "NAME_EXPR@",
                "FN_ITEM@", "SCRIPT_BODY@", "BLOCK_EXPR@", "CHECK_ITEM@", "BINARY_EXPR@", "ENTRY@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Reports one missing body component while preserving the next physical line.
     */
    @Test
    @DisplayName("section head recovery remains inside the lexer-owned line")
    void reportsMissingSectionBodyComponents() {
        final ScriptParseSupport.Parsed missingExpression = ScriptParseSupport.parse(
                "fn g() -> int =\nk = 1\n");
        final ScriptParseSupport.Parsed missingBody = ScriptParseSupport.parse("fn f(x: int)\nk = 1\n");

        assertThat(missingExpression.diagnostics()).singleElement().asString().startsWith("XINI2100@");
        assertThat(missingExpression.dump()).contains("ENTRY@");
        assertThat(missingBody.diagnostics()).singleElement().asString().startsWith("XINI2100@");
        assertThat(missingBody.dump()).contains("ENTRY@");
    }

    /**
     * Leaves lexer-diagnosed trailing semicolon text free of duplicate parser reports.
     */
    @Test
    @DisplayName("flagged line tails remain owned by the lexer")
    void leavesFlaggedLineTailsToLexer() {
        final ScriptParseSupport.Parsed function = ScriptParseSupport.parse("fn f() = 1 ; 2\n");
        final ScriptParseSupport.Parsed check = ScriptParseSupport.parse("check c = x; y\n");

        assertThat(function.diagnostics()).singleElement().asString().startsWith("XINI2005@");
        assertThat(check.diagnostics()).singleElement().asString().startsWith("XINI2005@");
    }

    /**
     * Distinguishes function and check return-expression contexts.
     */
    @Test
    @DisplayName("return is valid in a section function and invalid in a check")
    void validatesSectionReturnContext() {
        final ScriptParseSupport.Parsed function = ScriptParseSupport.parse("fn f() = return 1\n");
        final ScriptParseSupport.Parsed check = ScriptParseSupport.parse("check c = return 1\n");

        assertThat(function.diagnostics()).isEmpty();
        assertThat(check.diagnostics()).singleElement().asString().startsWith("XINI2112@");
    }

    /**
     * Keeps the next line separate when it resembles a call after a line function body.
     */
    @Test
    @DisplayName("a line function body cannot absorb an expression-shaped next entry")
    void preservesFunctionLineBoundary() {
        final String text = "fn f() -> int = g\n(x) = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.dump()).containsSubsequence("NAME_EXPR@", "ENTRY@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Reserves data-layer units only when their declaration shape is unambiguous.
     */
    @Test
    @DisplayName("unit declarations are distinguished from ordinary item names")
    void distinguishesUnitDeclarationShapes() {
        final String text = "script { pub unit T { t = 1 } fn unit(a: int) = a; "
                + "fn f() { let unit = 1; self.unit } unit: int = 1; fn after() = 2; }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).as(parsed.dump()).extracting(value -> value.substring(0, 8)).containsExactly(
                "XINI2117", "XINI2100");
        assertThat(parsed.dump()).contains("FN_DECL@", "LET_STMT@", "FIELD_EXPR@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Retains an incomplete visibility marker as the one malformed item.
     */
    @Test
    @DisplayName("a trailing pub reports only the missing item")
    void recoversTrailingVisibilityMarkerAsOneItem() {
        final String text = "script { pub }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).singleElement().asString().startsWith("XINI2100@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }
}
