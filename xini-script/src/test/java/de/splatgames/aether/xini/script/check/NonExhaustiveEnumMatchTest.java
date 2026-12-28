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
    @DisplayName("the warning offers an arm `_` that stops with `todo()`")
    void offersCatchAllArm() {
        final CheckSupport.Outcome outcome = CheckSupport.body("v: Value?", "int",
                "match v { " + EVERY_VARIANT + ", None => 0 }");

        assertThat(outcome.first("XINI2409").suggestions())
                .extracting(suggestion -> suggestion.message().toPlainString())
                .containsExactly("Add a `_` arm with `todo()`");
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
