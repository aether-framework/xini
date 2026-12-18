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

package de.splatgames.aether.xini.model.condition;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies typed symbol constants and their redacted object view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SymbolValueTest {

    @Test
    @DisplayName("factories preserve exactly one typed payload")
    void factoriesPreserveTypedPayloads() {
        final SymbolValue.Constant bool = SymbolValue.ofBool(true);
        final SymbolValue.Constant number = SymbolValue.ofLong(-64L);
        final SymbolValue.Constant string = SymbolValue.ofString("a\"b\n");

        assertAll(
                () -> assertThat(bool.type()).isEqualTo(SymbolType.BOOL),
                () -> assertThat(bool.booleanValue()).isTrue(),
                () -> assertThat(bool.literal()).isEqualTo("true"),
                () -> assertThat(number.type()).isEqualTo(SymbolType.LONG),
                () -> assertThat(number.longValue()).isEqualTo(-64L),
                () -> assertThat(number.literal()).isEqualTo("-64"),
                () -> assertThat(string.type()).isEqualTo(SymbolType.STRING),
                () -> assertThat(string.stringValue()).isEqualTo("a\"b\n"),
                () -> assertThat(string.literal()).isEqualTo("\"a\\\"b\\n\""));
    }

    @Test
    @DisplayName("typed accessors reject every mismatched payload")
    void typedAccessorsRejectMismatches() {
        final SymbolValue.Constant bool = SymbolValue.ofBool(false);
        final SymbolValue.Constant number = SymbolValue.ofLong(1L);
        final SymbolValue.Constant string = SymbolValue.ofString("x");

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(bool::longValue),
                () -> assertThatIllegalStateException().isThrownBy(number::stringValue),
                () -> assertThatIllegalStateException().isThrownBy(string::booleanValue));
    }

    @Test
    @DisplayName("string validation rejects null and unpaired surrogates")
    void stringValidationRejectsMalformedUtf16() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> SymbolValue.ofString(null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SymbolValue.ofString("a\uD800b")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SymbolValue.ofString("a\uDC00b")));
    }

    @Test
    @DisplayName("string object views never reveal the payload")
    void stringObjectViewsNeverRevealPayload() {
        final String marker = "secret-marker";
        final SymbolValue.Constant value = SymbolValue.ofString(marker);

        assertAll(
                () -> assertThat(value.toString()).isEqualTo("string(13 units)"),
                () -> assertThat(value.toString()).doesNotContain(marker.substring(0, 4)),
                () -> assertThat(value.literal()).contains(marker.substring(0, 4)),
                () -> assertThat(value).isEqualTo(SymbolValue.ofString(marker)),
                () -> assertThat(value.hashCode()).isEqualTo(SymbolValue.ofString(marker).hashCode()),
                () -> assertThat(value).isNotEqualTo(SymbolValue.ofString(marker + "x")));
    }
}
