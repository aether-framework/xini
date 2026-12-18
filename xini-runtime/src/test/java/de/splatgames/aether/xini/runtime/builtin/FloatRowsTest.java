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

package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Verifies the floating-point functions at halves, at the bounds and for the values that are no numbers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FloatRowsTest {

    /**
     * Functions that take one number and return one.
     */
    private static final List<String> UNARY = List.of("abs", "signum", "floor", "ceil", "round", "round_even",
            "trunc", "sqrt", "exp", "ln", "log2", "log10", "sin", "cos", "tan", "asin", "acos", "atan");

    @Test
    @DisplayName("the logarithm of every power of two is exactly its exponent")
    void findsEveryPowerOfTwo() {
        for (int exponent = -1074; exponent <= 1023; exponent++) {
            assertThat(run("log2", Math.scalb(1.0, exponent))).as("2^" + exponent).isEqualTo((double) exponent);
        }
    }

    @Test
    @DisplayName("the logarithm to the base two is precise beside one and ordered across its halves")
    void computesOtherLogarithms() {
        // the exact logarithms, rounded once; the function may miss them by two units in the last place
        assertThat(run("log2", 10.0)).isCloseTo(3.321928094887362, within(2.0 * Math.ulp(3.321928094887362)));
        // 2^-52 and -2^-53, each divided by the natural logarithm of two
        assertThat(run("log2", Math.nextUp(1.0))).isCloseTo(3.203426503814917E-16,
                within(2.0 * Math.ulp(3.203426503814917E-16)));
        assertThat(run("log2", Math.nextDown(1.0))).isCloseTo(-1.6017132519074588E-16,
                within(2.0 * Math.ulp(1.6017132519074588E-16)));
        assertThat(run("log2", 0.0)).isEqualTo(Double.NEGATIVE_INFINITY);
        assertThat(run("log2", -0.0)).isEqualTo(Double.NEGATIVE_INFINITY);
        assertThat(run("log2", Double.POSITIVE_INFINITY)).isEqualTo(Double.POSITIVE_INFINITY);
        assertThat(run("log2", -1.0)).isNaN();
        assertThat(run("log2", Double.NEGATIVE_INFINITY)).isNaN();
        final Random random = new Random(7L);
        for (int sample = 0; sample < 10_000; sample++) {
            final double value = Double.longBitsToDouble(random.nextLong() & Long.MAX_VALUE);
            if (Double.isFinite(value) && value > 0.0) {
                final double expected = StrictMath.log(value) / StrictMath.log(2.0);
                assertThat(Math.abs(run("log2", value) - expected)).as("log2 " + value)
                        .isLessThanOrEqualTo(2.0 * Math.ulp(expected));
            }
        }
    }

    @Test
    @DisplayName("rounding agrees with exact decimal rounding")
    void roundsExactly() {
        final Random random = new Random(11L);
        for (int sample = 0; sample < 20_000; sample++) {
            // every second number is a half
            final double value = sample % 2 == 0 ? random.nextInt(2_000_000) - 1_000_000 + 0.5
                    : (random.nextDouble() - 0.5) * Math.scalb(1.0, random.nextInt(60));
            checkRounding(value);
            checkRounding(Math.nextUp(value));
            checkRounding(Math.nextDown(value));
        }
        for (final double value : new double[]{0.49999999999999994, 0.5, -0.5, 4503599627370495.5, 4503599627370497.0,
                9007199254740991.0, Double.MIN_VALUE, -Double.MIN_VALUE, Double.MAX_VALUE}) {
            checkRounding(value);
        }
    }

    @Test
    @DisplayName("rounding keeps the sign of zero, the infinities and NaN")
    void keepsSpecialValues() {
        for (final String name : List.of("round", "round_even", "trunc")) {
            assertThat(run(name, -0.0)).as(name).isEqualTo(-0.0);
            assertThat(run(name, -0.25)).as(name).isEqualTo(-0.0);
            assertThat(run(name, 0.25)).as(name).isEqualTo(0.0);
            assertThat(run(name, Double.POSITIVE_INFINITY)).as(name).isEqualTo(Double.POSITIVE_INFINITY);
            assertThat(run(name, Double.NEGATIVE_INFINITY)).as(name).isEqualTo(Double.NEGATIVE_INFINITY);
        }
        assertThat(run("ceil", -0.5)).isEqualTo(-0.0);
        assertThat(run("signum", -0.0)).isEqualTo(-0.0);
        assertThat(run("sqrt", -0.0)).isEqualTo(-0.0);
        assertThat(run("sqrt", -1.0)).isNaN();
        assertThat(run("ln", -1.0)).isNaN();
        assertThat(run("ln", 0.0)).isEqualTo(Double.NEGATIVE_INFINITY);
        assertThat(run("exp", Double.NEGATIVE_INFINITY)).isEqualTo(0.0);
        assertThat(run("exp", 1000.0)).isEqualTo(Double.POSITIVE_INFINITY);
        assertThat(run("sin", Double.POSITIVE_INFINITY)).isNaN();
        assertThat(run("asin", 1.5)).isNaN();
        assertThat(run("acos", -1.5)).isNaN();
        for (final String name : UNARY) {
            assertThat(run(name, Double.NaN)).as(name).isNaN();
        }
    }

    @Test
    @DisplayName("every result of a float is a float")
    void roundsToTheType() {
        final Random random = new Random(13L);
        for (final String name : UNARY) {
            for (int sample = 0; sample < 500; sample++) {
                final double value = (float) ((random.nextDouble() - 0.5) * 100.0);
                final double result = (Double) TestCall.run("float." + name, TestCall.of(CheckType.FLOAT, value));
                final double wide = run(name, value);
                assertThat(result).as(name + " " + value).isEqualTo(Double.valueOf((float) wide));
            }
        }
        assertThat(TestCall.run("float.pow", TestCall.of(CheckType.FLOAT, 2.0, 200.0)))
                .isEqualTo(Double.POSITIVE_INFINITY);
        assertThat(TestCall.run("float.pow", TestCall.of(CheckType.DOUBLE, 2.0, 200.0)))
                .isEqualTo(0x1.0p200);
        assertThat(TestCall.run("float.exp", TestCall.of(CheckType.FLOAT, 100.0)))
                .isEqualTo(Double.POSITIVE_INFINITY);
    }

    /**
     * Compares the three rounding functions with decimal arithmetic for one finite number.
     *
     * @param value finite number
     */
    private static void checkRounding(final double value) {
        final BigDecimal exact = new BigDecimal(value);
        assertThat(run("round", value)).as("round " + value)
                .isEqualTo(Math.copySign(exact.setScale(0, RoundingMode.HALF_UP).doubleValue(), value));
        assertThat(run("round_even", value)).as("round_even " + value)
                .isEqualTo(Math.copySign(exact.setScale(0, RoundingMode.HALF_EVEN).doubleValue(), value));
        assertThat(run("trunc", value)).as("trunc " + value)
                .isEqualTo(Math.copySign(exact.setScale(0, RoundingMode.DOWN).doubleValue(), value));
    }

    /**
     * Runs one function of a {@code double}.
     *
     * @param name name without the receiver
     * @param value receiver
     * @return the result
     */
    private static double run(@NotNull final String name, final double value) {
        return (Double) TestCall.run("float." + name, TestCall.of(CheckType.DOUBLE, value));
    }
}
