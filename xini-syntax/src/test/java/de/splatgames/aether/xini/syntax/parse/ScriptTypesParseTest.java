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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies script type forms, reserved forms and explicit depth bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptTypesParseTest {

    /**
     * Parses named, qualified, generic, optional, tuple, parenthesized and function types.
     */
    @Test
    @DisplayName("script declarations structure every supported type form")
    void parsesEveryTypeForm() {
        final String text = "script { "
                + "type Named = app.base::Value<int, string>?;"
                + "type Unit = (); type Parenthesized = (int); type Tuple = (int, string); "
                + "type Function = fn(int, string) -> bool?; }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.dump()).containsSubsequence(
                "TYPE_QUALIFIER@", "TYPE_ARGUMENTS@", "PAREN_TYPE@", "TUPLE_TYPE@", "FUNCTION_TYPE@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Rejects the foreign never spelling and reserves capitalized {@code Self} in a type position.
     */
    @Test
    @DisplayName("foreign and reserved type spellings receive XINI diagnostics")
    void rejectsForeignTypeSpellings() {
        final String text = "script { type Bottom = !; type This = Self; }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).hasSize(2);
        assertThat(parsed.diagnostics().get(0)).startsWith("XINI2100@");
        assertThat(parsed.diagnostics().get(1)).startsWith("XINI2105@");
        assertThat(parsed.dump()).contains("ERROR@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Retains generic parameters and a where clause in recovery nodes and resumes at the next item.
     */
    @Test
    @DisplayName("user-defined generic heads are reserved and recover to later items")
    void rejectsGenericParametersAndWhereClause() {
        final String text = "script { fn first<T>(value: T) where T = value; fn second() = 2; }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).hasSize(2);
        assertThat(parsed.diagnostics().get(0)).startsWith("XINI2108@");
        assertThat(parsed.diagnostics().get(1)).startsWith("XINI2105@");
        assertThat(parsed.dump().split("FN_DECL@", -1)).hasSize(3);
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Refuses the first generic nesting level beyond the configured parser ceiling without a framework overflow.
     */
    @Test
    @DisplayName("deep generic types report one script depth diagnostic")
    void boundsMatchedGenericNesting() {
        final int depth = 513;
        final String text = "script { type Deep = " + "List<".repeat(depth) + "int" + ">".repeat(depth)
                + "; fn after() = 1; }\n";
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxNesting(512);
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text, limits);

        assertThat(parsed.diagnostics()).singleElement().satisfies(
                diagnostic -> assertThat(diagnostic).startsWith("XINI2118@"));
        assertThat(parsed.diagnostics()).noneMatch(diagnostic -> diagnostic.startsWith("AN"));
        assertThat(parsed.dump()).contains("FN_DECL@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Refuses a tenth bracket-free function-return edge under the fixed chain bound.
     */
    @Test
    @DisplayName("function return chains have a fixed eight-edge bound")
    void boundsOpenFunctionChain() {
        final String text = "script { type Deep = " + "fn() -> ".repeat(10) + "int; fn after() = 1; }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).singleElement().satisfies(
                diagnostic -> assertThat(diagnostic).startsWith("XINI2118@"));
        assertThat(parsed.dump()).contains("FN_DECL@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Parses optional grouped functions and nested tuple or function type arguments.
     */
    @Test
    @DisplayName("grouped and nested function types retain their complete structure")
    void parsesNestedFunctionTypes() {
        final String text = "script { type Callback = (fn() -> bool)?; type MaybeFn = fn()?; "
                + "type Nested = Map<string, fn((int, string)) -> Result<(), string>>; }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).isEmpty();
        assertThat(parsed.dump()).contains("PAREN_TYPE@", "FUNCTION_TYPE@", "TUPLE_TYPE@", "TYPE_ARGUMENTS@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Distinguishes an unclosed function parameter opener from a missing opener.
     */
    @Test
    @DisplayName("unclosed function types ask for their closing parenthesis")
    void reportsClosingParenthesisForUnclosedFunctionType() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("script { const K: fn(int = 1; }\n");

        assertThat(parsed.reported()).anySatisfy(diagnostic -> assertThat(diagnostic.message()
                .toPlainString()).isEqualTo("expected a closing `)`, found `(`"));
    }

    /**
     * Rejects a one-element trailing-comma tuple without losing the following item.
     */
    @Test
    @DisplayName("a tuple type needs either zero or at least two elements")
    void rejectsOneElementTuple() {
        final String text = "script { type Bad = (int,); type Good = (int); }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).singleElement().asString().startsWith("XINI2100@");
        assertThat(parsed.dump()).contains("TUPLE_TYPE@", "PAREN_TYPE@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }
}
