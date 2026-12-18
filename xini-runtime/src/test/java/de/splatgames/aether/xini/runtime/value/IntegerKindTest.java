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

import java.math.BigInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies integer carrier widths, canonicalization and exact unsigned views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IntegerKindTest {

    @Test
    @DisplayName("all eight kinds expose their exact model type and signedness")
    void exposesKinds() {
        assertAll(
                () -> assertThat(IntegerKind.I8.bits()).isEqualTo(8),
                () -> assertThat(IntegerKind.I16.bits()).isEqualTo(16),
                () -> assertThat(IntegerKind.I32.bits()).isEqualTo(32),
                () -> assertThat(IntegerKind.I64.bits()).isEqualTo(64),
                () -> assertThat(IntegerKind.U8.bits()).isEqualTo(8),
                () -> assertThat(IntegerKind.U16.bits()).isEqualTo(16),
                () -> assertThat(IntegerKind.U32.bits()).isEqualTo(32),
                () -> assertThat(IntegerKind.U64.bits()).isEqualTo(64),
                () -> assertThat(IntegerKind.I8.isSigned()).isTrue(),
                () -> assertThat(IntegerKind.U64.isSigned()).isFalse(),
                () -> assertThat(IntegerKind.I32.type()).isEqualTo(XiniType.INT),
                () -> assertThat(IntegerKind.U64.type()).isEqualTo(XiniType.sized(64, false)));
    }

    @Test
    @DisplayName("model lookup accepts only exact non-optional sized types")
    void resolvesModelTypes() {
        for (final IntegerKind kind : IntegerKind.values()) {
            assertThat(IntegerKind.of(kind.type())).isSameAs(kind);
        }
        assertAll(
                () -> assertThat(IntegerKind.of(XiniType.INT.optional())).isNull(),
                () -> assertThat(IntegerKind.of(XiniType.BIGINT)).isNull(),
                () -> assertThat(IntegerKind.of(XiniType.DOUBLE)).isNull());
    }

    @Test
    @DisplayName("canonicalization applies each width's sign or zero extension")
    void canonicalizesBitPatterns() {
        assertAll(
                () -> assertThat(IntegerKind.I8.canonical(0x1FFL)).isEqualTo(-1L),
                () -> assertThat(IntegerKind.U8.canonical(0x1FFL)).isEqualTo(255L),
                () -> assertThat(IntegerKind.I16.canonical(0xFFFFL)).isEqualTo(-1L),
                () -> assertThat(IntegerKind.U16.canonical(-1L)).isEqualTo(65_535L),
                () -> assertThat(IntegerKind.I32.canonical(0x8000_0000L)).isEqualTo(Integer.MIN_VALUE),
                () -> assertThat(IntegerKind.U32.canonical(-1L)).isEqualTo(0xFFFF_FFFFL),
                () -> assertThat(IntegerKind.I64.canonical(-1L)).isEqualTo(-1L),
                () -> assertThat(IntegerKind.U64.canonical(-1L)).isEqualTo(-1L));
    }

    @Test
    @DisplayName("unsigned 64-bit text and big integer retain the complete bit pattern")
    void exposesUnsignedMaximum() {
        assertAll(
                () -> assertThat(IntegerKind.U64.toText(-1L)).isEqualTo("18446744073709551615"),
                () -> assertThat(IntegerKind.U64.toBigInteger(-1L))
                        .isEqualTo(new BigInteger("18446744073709551615")),
                () -> assertThat(IntegerKind.U8.minCarrier()).isZero(),
                () -> assertThat(IntegerKind.U64.maxCarrier()).isEqualTo(-1L),
                () -> assertThat(IntegerKind.I8.maxCarrier()).isEqualTo(127L));
    }

    @Test
    @DisplayName("text and mathematical conversion reject non-canonical carriers")
    void rejectsNonCanonicalCarriers() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> IntegerKind.U8.toText(256L)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> IntegerKind.I8.toBigInteger(128L)),
                () -> assertThat(IntegerKind.U8.isCanonical(256L)).isFalse());
    }
}
