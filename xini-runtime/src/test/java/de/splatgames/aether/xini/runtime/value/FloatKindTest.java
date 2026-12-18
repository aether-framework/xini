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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.xini.model.type.XiniType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies floating-point width lookup, rounding and canonical carriers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FloatKindTest {

    @Test
    @DisplayName("kinds expose model types and significand widths")
    void exposesKinds() {
        assertAll(
                () -> assertThat(FloatKind.F32.type()).isSameAs(XiniType.FLOAT),
                () -> assertThat(FloatKind.F64.type()).isSameAs(XiniType.DOUBLE),
                () -> assertThat(FloatKind.F32.significandBits()).isEqualTo(24),
                () -> assertThat(FloatKind.F64.significandBits()).isEqualTo(53),
                () -> assertThat(FloatKind.of(XiniType.FLOAT)).isSameAs(FloatKind.F32),
                () -> assertThat(FloatKind.of(XiniType.DOUBLE)).isSameAs(FloatKind.F64),
                () -> assertThat(FloatKind.of(XiniType.FLOAT.optional())).isNull(),
                () -> assertThat(FloatKind.of(XiniType.INT)).isNull());
    }

    @Test
    @DisplayName("binary32 carriers are rounded through float and binary64 carriers are unchanged")
    void roundsWidths() {
        final double rounded = (double) 0.1f;
        assertAll(
                () -> assertThat(FloatKind.F32.round(0.1d)).isEqualTo(rounded),
                () -> assertThat(FloatKind.F64.round(0.1d)).isEqualTo(0.1d),
                () -> assertThat(FloatKind.F32.isCanonical(rounded)).isTrue(),
                () -> assertThat(FloatKind.F32.isCanonical(0.1d)).isFalse(),
                () -> assertThat(FloatKind.F32.isCanonical(Double.NaN)).isTrue(),
                () -> assertThat(FloatKind.F64.isCanonical(0.1d)).isTrue());
    }

    @Test
    @DisplayName("formatting uses the selected width and rejects non-canonical binary32")
    void formatsCarriers() {
        assertAll(
                () -> assertThat(FloatKind.F32.toText((double) 0.1f)).isEqualTo("0.1"),
                () -> assertThat(FloatKind.F64.toText(0.1d)).isEqualTo("0.1"),
                () -> assertThat(FloatKind.F32.toText(Double.NaN)).isEqualTo("NaN"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> FloatKind.F32.toText(0.1d)));
    }
}
