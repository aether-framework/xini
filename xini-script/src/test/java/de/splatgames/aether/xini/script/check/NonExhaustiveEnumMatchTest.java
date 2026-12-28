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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.library.LibraryModules;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a {@code match} over an enum of the library that gains variants needs a catch-all arm.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class NonExhaustiveEnumMatchTest {

    /**
     * The arms for every variant of {@code Value} that 0.2.0 has, inside {@code Some}.
     */
    private static final String EVERY_VARIANT = "Some(Value::Bool(_)) => 1, Some(Value::Int(_)) => 2,"
            + " Some(Value::UInt(_)) => 3, Some(Value::Float(_)) => 4, Some(Value::Char(_)) => 5,"
            + " Some(Value::Text(_)) => 6, Some(Value::Duration(_)) => 7, Some(Value::Size(_)) => 8,"
            + " Some(Value::List(_)) => 9, Some(Value::Map(_)) => 10, Some(Value::Other(_)) => 11";

    /**
     * The arms for every variant of {@code Value} that 0.2.0 has, on a plain {@code Value}.
     */
    private static final String PLAIN = "Value::Bool(_) => 1, Value::Int(_) => 2, Value::UInt(_) => 3,"
            + " Value::Float(_) => 4, Value::Char(_) => 5, Value::Text(_) => 6, Value::Duration(_) => 7,"
            + " Value::Size(_) => 8, Value::List(_) => 9, Value::Map(_) => 10, Value::Other(_) => 11";

    /**
     * One pattern with an alternative for every variant of {@code Value} that 0.2.0 has.
     */
    private static final String EVERY_ALTERNATIVE = "Value::Bool(_) | Value::Int(_) | Value::UInt(_)"
            + " | Value::Float(_) | Value::Char(_) | Value::Text(_) | Value::Duration(_) | Value::Size(_)"
            + " | Value::List(_) | Value::Map(_) | Value::Other(_)";

    /**
     * The message of the warning on a pattern of a {@code let} or a {@code for}.
     */
    private static final String PATTERN_MESSAGE = "this pattern has no case for the variants that later versions add"
            + " to `Value`; take the value apart with a `match` that has an arm for `_`";

    @Test
    @DisplayName("a match over every variant of Value without a catch-all is the warning XINI2409")
    void warnsWithoutCatchAll() {
        final CheckSupport.Outcome outcome = CheckSupport.body("v: Value?", "int",
                "match v { " + EVERY_VARIANT + ", None => 0 }");

        assertThat(outcome.codes()).containsExactly("XINI2409");
        final CheckSupport.Reported warning = outcome.first("XINI2409");
        assertThat(warning.severity()).isEqualTo("WARNING");
        assertThat(warning.message()).isEqualTo("this `match` has no arm for the variants that later versions add to "
                + "`Value`; add an arm for `Some(_)`");
        assertThat(warning.line()).isEqualTo(7);
        assertThat(warning.column()).isEqualTo(8);
    }

    @Test
    @DisplayName("the warning offers an arm `_` that says it panics, as a change that is never certain")
    void offersCatchAllArm() {
        final CheckSupport.Outcome outcome = CheckSupport.body("v: Value?", "int",
                "match v { " + EVERY_VARIANT + ", None => 0 }");

        assertThat(outcome.first("XINI2409").suggestions())
                .extracting(suggestion -> suggestion.message().toPlainString())
                .containsExactly("Add a `_` arm that panics (todo())");
        assertThat(outcome.first("XINI2409").suggestions())
                .extracting(Suggestion::applicability)
                .containsExactly(Applicability.MAYBE_INCORRECT);
    }

    @Test
    @DisplayName("a guarded catch-all arm covers nothing, so the warning stays")
    void guardedCatchAllWarns() {
        final CheckSupport.Outcome outcome = CheckSupport.body("v: Value, c: bool", "int",
                "match v { " + PLAIN + ", _x if c => 0 }");

        assertThat(outcome.codes()).containsExactly("XINI2409");
        assertThat(outcome.first("XINI2409").message()).endsWith("add an arm for `_`");
    }

    @Test
    @DisplayName("a match over a Result of Value names the catch-all inside Ok")
    void warnsInsideResult() {
        final CheckSupport.Outcome outcome = CheckSupport.body("r: Result<Value, string>", "int",
                "match r { " + PLAIN.replaceAll("(Value::\\w+\\(_\\))", "Ok($1)") + ", Err(_) => 0 }");

        assertThat(outcome.codes()).containsExactly("XINI2409");
        assertThat(outcome.first("XINI2409").message()).endsWith("add an arm for `Ok(_)`");
    }

    @Test
    @DisplayName("a Value inside a tuple needs the catch-all as well")
    void warnsInsideTuple() {
        final CheckSupport.Outcome outcome = CheckSupport.body("v: Value", "int",
                "match (v, 1) { " + PLAIN.replaceAll("(Value::\\w+\\(_\\))", "($1, _)") + " }");

        assertThat(outcome.codes()).containsExactly("XINI2409");
        assertThat(outcome.first("XINI2409").line()).isEqualTo(7);
    }

    @Test
    @DisplayName("a Value inside a struct of the file needs the catch-all as well")
    void warnsInsideStruct() {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith("struct Holder { v: Value }", "h: Holder", "int",
                "match h { " + PLAIN.replaceAll("(Value::\\w+\\(_\\))", "Holder { v: $1 }") + " }");

        assertThat(outcome.codes()).containsExactly("XINI2409");
        assertThat(outcome.first("XINI2409").line()).isEqualTo(7);
    }

    @Test
    @DisplayName("a let that takes every variant of Value apart in one pattern is the warning XINI2409")
    void warnsOnLetPattern() {
        final CheckSupport.Outcome outcome = CheckSupport.body("v: Value", "int",
                "let " + EVERY_ALTERNATIVE + " = v;\n    1");

        assertThat(outcome.codes()).containsExactly("XINI2409");
        final CheckSupport.Reported warning = outcome.first("XINI2409");
        assertThat(warning.message()).isEqualTo(PATTERN_MESSAGE);
        assertThat(warning.line()).isEqualTo(7);
        assertThat(warning.column()).isEqualTo(6);
    }

    @Test
    @DisplayName("a for that takes every variant of Value apart in one pattern is the warning XINI2409")
    void warnsOnForPattern() {
        final CheckSupport.Outcome outcome = CheckSupport.body("v: Value", "int",
                "for " + EVERY_ALTERNATIVE + " in [v] { }\n    1");

        assertThat(outcome.codes()).containsExactly("XINI2409");
        final CheckSupport.Reported warning = outcome.first("XINI2409");
        assertThat(warning.message()).isEqualTo(PATTERN_MESSAGE);
        assertThat(warning.line()).isEqualTo(7);
        assertThat(warning.column()).isEqualTo(6);
    }

    @Test
    @DisplayName("@allow(\"missing-catch-all\") on the function silences the warning on a let pattern")
    void allowSilencesLetPattern() {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith("@allow(\"missing-catch-all\")", "v: Value", "int",
                "let " + EVERY_ALTERNATIVE + " = v;\n    1");

        assertThat(outcome.codes()).isEmpty();
    }

    @Test
    @DisplayName("only a file under the scheme xini: counts as the standard library")
    void libraryIsTheSchemeXini() {
        assertThat(TypeChecker.isLibrary(LibraryModules.resource("checks"))).isTrue();
        assertThat(TypeChecker.isLibrary(ResourceId.parse("mem:/input.xini"))).isFalse();
        assertThat(TypeChecker.isLibrary(ResourceId.parse("file:/srv/xini/checks.xini"))).isFalse();
    }

    @Test
    @DisplayName("a match directly over a Value names the catch-all `_`")
    void warnsOnPlainValue() {
        final CheckSupport.Outcome outcome = CheckSupport.body("v: Value", "int", "match v { "
                + EVERY_VARIANT.replace("Some(", "").replace(")) =>", ") =>") + " }");

        assertThat(outcome.codes()).containsExactly("XINI2409");
        assertThat(outcome.first("XINI2409").message()).endsWith("add an arm for `_`");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a catch-all arm, at the top or inside Some, keeps the match quiet and is no unreachable arm")
    @ValueSource(strings = {"_ => 0", "Some(_) => 12, None => 0", "_other => 0", "Some(_other) => 12, None => 0"})
    void acceptsCatchAll(@NotNull final String rest) {
        final CheckSupport.Outcome outcome = CheckSupport.body("v: Value?", "int",
                "match v { " + EVERY_VARIANT + ", " + rest + " }");

        assertThat(outcome.codes()).isEmpty();
    }

    @Test
    @DisplayName("a missing variant stays the error XINI2401 and brings no warning beside it")
    void missingVariantStaysAnError() {
        final CheckSupport.Outcome outcome = CheckSupport.body("v: Value?", "int",
                "match v { " + EVERY_VARIANT.replace(", Some(Value::Other(_)) => 11", "") + ", None => 0 }");

        assertThat(outcome.codes()).containsExactly("XINI2401");
        assertThat(outcome.first("XINI2401").message())
                .isEqualTo("this `match` has no arm for `Some(Value::Other(_))`");
    }

    @Test
    @DisplayName("@allow(\"missing-catch-all\") on the function silences the warning")
    void allowSilences() {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith("@allow(\"missing-catch-all\")", "v: Value?", "int",
                "match v { " + EVERY_VARIANT + ", None => 0 }");

        assertThat(outcome.codes()).isEmpty();
    }

    @Test
    @DisplayName("an enum of the file is closed: listing every variant is enough")
    void ownEnumIsClosed() {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith("enum Mode { Fast, Slow }", "m: Mode?", "int",
                "match m { Some(Mode::Fast) => 1, Some(Mode::Slow) => 2, None => 0 }");

        assertThat(outcome.codes()).isEmpty();
    }
}
