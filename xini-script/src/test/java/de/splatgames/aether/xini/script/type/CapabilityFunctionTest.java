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


package de.splatgames.aether.xini.script.type;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the functions that the capabilities of a file offer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CapabilityFunctionTest {

    @Test
    @DisplayName("every function has its reviewed signature")
    void pinsSignatures() {
        assertThat(CapabilityFunction.values()).extracting(function -> function.module() + "::"
                        + function.functionName() + " "
                        + CheckType.functionOf(function.parameterTypes(), function.result()).name()
                        + (function.isVolatile() ? " volatile" : ""))
                .containsExactly(
                        "clock::now fn() -> offsetdatetime volatile",
                        "clock::unix_millis fn() -> long volatile",
                        "random::next_long fn() -> long volatile",
                        "random::next_int fn(int) -> int volatile",
                        "random::next_double fn() -> double volatile",
                        "env::get fn(string) -> string?");
        assertThat(CapabilityFunction.RANDOM_NEXT_INT.parameterTypes()).isUnmodifiable();
    }

    @Test
    @DisplayName("the library declares exactly these functions, each in the file of its module")
    void equalsTheDeclaredFunctions() {
        assertThat(BuiltinRows.of(BuiltinRow.Kind.CAPABILITY))
                .extracting(row -> row.text().substring(0, row.text().indexOf('(')))
                .containsExactlyInAnyOrder("clock::now", "clock::unix_millis", "random::next_long",
                        "random::next_int", "random::next_double", "env::get");
        for (final CapabilityFunction function : CapabilityFunction.values()) {
            assertThat(function.declaration().source().canonical()).startsWith("xini:" + function.module() + "/");
            assertThat(function.declaration().name().length()).isEqualTo(function.functionName().length());
        }
    }

    @Test
    @DisplayName("a function is found by its module and its exact name only")
    void findsExactNames() {
        for (final CapabilityFunction function : CapabilityFunction.values()) {
            assertThat(CapabilityFunction.find(function.module(), function.functionName())).isSameAs(function);
        }
        assertThat(CapabilityFunction.find("clock", "next_long")).isNull();
        assertThat(CapabilityFunction.find("Clock", "now")).isNull();
        assertThat(CapabilityFunction.find("clock", "Now")).isNull();
        assertThat(CapabilityFunction.find("env", "set")).isNull();
        assertThat(CapabilityFunction.find("", "")).isNull();
    }

    @Test
    @DisplayName("null names are refused")
    void refusesNull() {
        assertThatNullPointerException().isThrownBy(() -> CapabilityFunction.find(null, "now"));
        assertThatNullPointerException().isThrownBy(() -> CapabilityFunction.find("clock", null));
    }
}
