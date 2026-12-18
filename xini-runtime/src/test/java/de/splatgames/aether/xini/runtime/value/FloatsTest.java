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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies width-rounded floating arithmetic and script equality semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FloatsTest {

    @Test
    @DisplayName("literal operations retain IEEE division remainder and overflow")
    void computesLiteralCases() {
        final double left = (double) 0.1f;
        final double right = (double) 0.2f;
        assertAll(
                () -> assertThat(Double.doubleToLongBits(Floats.add(FloatKind.F32, left, right)))
                        .isEqualTo(Double.doubleToLongBits((double) (0.1f + 0.2f))),
                () -> assertThat(Floats.multiply(FloatKind.F32, (double) 3.4e38f, 10.0d)).isPositive()
                        .isInfinite(),
                () -> assertThat(Floats.divide(FloatKind.F64, 1.0d, 0.0d)).isEqualTo(Double.POSITIVE_INFINITY),
                () -> assertThat(Floats.divide(FloatKind.F64, 0.0d, 0.0d)).isNaN(),
                () -> assertThat(Floats.remainder(FloatKind.F64, -7.5d, 2.0d)).isEqualTo(-1.5d),
                () -> assertThat(Floats.negate(FloatKind.F64, -0.0d)).isEqualTo(0.0d));
    }

    @Test
    @DisplayName("script floating equality differs from Java object equality at NaN and signed zero")
    void appliesScriptEquality() {
        assertAll(
                () -> assertThat(Floats.equal(Double.NaN, Double.NaN)).isFalse(),
                () -> assertThat(Floats.equal(-0.0d, 0.0d)).isTrue(),
                () -> assertThat(Floats.equal(1.0d, 1.0d)).isTrue());
    }

    @Test
    @DisplayName("binary32 operations reject non-canonical double carriers")
    void rejectsNonCanonicalOperands() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        Floats.add(FloatKind.F32, 0.1d, (double) 0.2f)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        Floats.negate(FloatKind.F32, 0.1d)));
    }

    @Test
    @DisplayName("seeded binary32 operations match Java float arithmetic bit for bit")
    void f32MatchesFloatArithmetic() {
        final Random random = new Random(0xF32A_17E5L);
        for (int sample = 0; sample < 200_000; sample++) {
            final float left = Float.intBitsToFloat(random.nextInt());
            final float right = Float.intBitsToFloat(random.nextInt());
            final double leftCarrier = left;
            final double rightCarrier = right;
            assertAll(
                    () -> assertThat(bits(Floats.add(FloatKind.F32, leftCarrier, rightCarrier)))
                            .isEqualTo(Float.floatToIntBits(left + right)),
                    () -> assertThat(bits(Floats.subtract(FloatKind.F32, leftCarrier, rightCarrier)))
                            .isEqualTo(Float.floatToIntBits(left - right)),
                    () -> assertThat(bits(Floats.multiply(FloatKind.F32, leftCarrier, rightCarrier)))
                            .isEqualTo(Float.floatToIntBits(left * right)),
                    () -> assertThat(bits(Floats.divide(FloatKind.F32, leftCarrier, rightCarrier)))
                            .isEqualTo(Float.floatToIntBits(left / right)),
                    () -> assertThat(bits(Floats.remainder(FloatKind.F32, leftCarrier, rightCarrier)))
                            .isEqualTo(Float.floatToIntBits(left % right)));
        }
    }

    /**
     * Returns the binary32 bits carried by a canonical double.
     *
     * @param value canonical binary32 carrier
     * @return canonicalized float bits
     */
    private static int bits(final double value) {
        return Float.floatToIntBits((float) value);
    }
}
