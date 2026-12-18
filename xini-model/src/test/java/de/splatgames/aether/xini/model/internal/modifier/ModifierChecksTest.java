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
package de.splatgames.aether.xini.model.internal.modifier;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies modifier diagnostics that depend on declarations beyond one syntax item.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifierChecksTest {

    @Test
    @DisplayName("required help names the final key segment")
    void namesFinalKeySegmentInRequiredHelp() {
        final Diagnostic diagnostic = checks("required a.long_key\n").getFirst();

        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("XINI1319"),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("write the type behind the key: `required long_key: string`"));
    }

    @Test
    @DisplayName("a header pair written together is reported once")
    void reportsOwnHeaderPairOnceWhenOneMemberIsInherited() {
        final List<Diagnostic> diagnostics = checks("""
                read-only [a]
                read-only volatile [a.b]
                """);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1302")).hasSize(1);
    }

    @Test
    @DisplayName("a later same-path definition reports the protective exclusive pair")
    void reportsExclusivePairCompletedByAnotherDefinition() {
        final List<Diagnostic> diagnostics = checks("""
                read-only k = 1
                volatile k = 2
                """);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1302")).hasSize(1);
    }

    @Test
    @DisplayName("section conditions do not form pairs with modifiers on another header")
    void doesNotCombineSectionConditionsWithModifiersOnAnotherHeader() {
        final List<Diagnostic> localThenOverride = checks("""
                local [s]
                k = 1
                override [s]
                """);
        final List<Diagnostic> overrideThenLocal = checks("""
                override [s]
                k = 1
                local [s]
                """);
        final List<Diagnostic> finalThenRequired = checks("""
                final [s]
                k = 1
                required [s]
                """);
        final List<Diagnostic> requiredThenFinal = checks("""
                required [s]
                k = 1
                final [s]
                """);

        assertAll(
                () -> assertThat(localThenOverride).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1316"),
                () -> assertThat(overrideThenLocal).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1316"),
                () -> assertThat(finalThenRequired).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1316"),
                () -> assertThat(requiredThenFinal).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1316"));
    }

    @Test
    @DisplayName("a protective modifier and condition on separate definitions remain legal")
    void doesNotCombineAProtectiveModifierWithAConditionFromAnotherDefinition() {
        final List<Diagnostic> deprecatedThenRequired = checks("""
                deprecated("old") k: int = 1
                required k: int
                """);
        final List<Diagnostic> requiredThenDeprecated = checks("""
                required k: int
                deprecated("old") k: int = 1
                """);

        assertAll(
                () -> assertThat(deprecatedThenRequired).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1316"),
                () -> assertThat(requiredThenDeprecated).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1316"));
    }

    @Test
    @DisplayName("decoded deprecated arguments on functions report malformed modifier arguments")
    void reportsMalformedDeprecatedArgumentOnFunction() {
        final List<Diagnostic> diagnostics = checks("deprecated(\"\") fn f() = 1\n");

        assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id()).contains("XINI1305", "XINI2015");
    }

    @Test
    @DisplayName("script-item modifiers in an active conditional section are rejected")
    void rejectsScriptItemModifiersInActiveConditionalSection() {
        final List<Diagnostic> diagnostics = checks("""
                #scripts allow
                #if true
                [s]
                volatile fn f() = 1
                secret check valid = true
                secret script {
                }
                #endif
                """);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1304")).hasSize(3);
    }

    @Test
    @DisplayName("unit modifiers are rejected only in active conditional branches")
    void rejectsUnitModifiersInActiveConditionalBranch() {
        final List<Diagnostic> diagnostics = checks("""
                #if true
                secret unit Active { a = 1 }
                #else
                secret unit Inactive { i = 1 }
                #endif
                """);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1304"))
                .singleElement().satisfies(diagnostic -> assertThat(diagnostic.message().toPlainString())
                        .contains("a unit declaration"));
    }

    /**
     * Loads one XINI file and returns its model diagnostics.
     *
     * @param body XINI text after the mandatory marker
     * @return diagnostics in model accumulation order
     */
    @NotNull
    private static List<Diagnostic> checks(@NotNull final String body) {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\n" + body);
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }
}
