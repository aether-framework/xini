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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies the operators of {@code duration} and {@code size} in running scripts.
 *
 * <p>The results are counts: nanoseconds of a duration and bytes of a size.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnitOperatorsTest {

    /**
     * Bindings in front of every expression. They are no literals at the place of use.
     */
    @NotNull
    private static final String BINDINGS = "let d = 30s; let low = duration::MIN; let high = duration::MAX;"
            + " let k = 1KB; let most = size::MAX; let zero: long = 0; let minus: long = -1; ";

    @ParameterizedTest(name = "{1}")
    @DisplayName("a duration is added, scaled, divided and bounded by its count of nanoseconds")
    @CsvSource(delimiter = '~', textBlock = """
            45000000000          ~ d + 15s
            -15000000000         ~ d - 45s
            -30000000000         ~ -d
            0                    ~ -duration::ZERO
            60000000000          ~ 2 * d
            60000000000          ~ d * 2
            30000000000          ~ minus * -d
            4285714285           ~ d / 7
            -4285714285          ~ -d / 7
            -4285714285          ~ d / -7
            2000000000           ~ d % 7s
            -2000000000          ~ -d % 7s
            2000000000           ~ d % -7s
            0                    ~ low % -1ns
            9223372036854775807  ~ high
            -9223372036854775808 ~ low
            -9223372036854775807 ~ -high
            -9223372036854775808 ~ high +% 1ns
            9223372036854775807  ~ low -% 1ns
            -2                   ~ high *% 2
            -9223372036854775808 ~ low *% minus
            -2                   ~ 2 *% high
            9223372036854775807  ~ high +| 1ns
            -9223372036854775808 ~ low -| 1ns
            9223372036854775807  ~ high *| 2
            -9223372036854775808 ~ high *| -2
            9223372036854775807  ~ low *| minus
            9223372036854775806  ~ high -| 1ns
            """)
    void computesDurations(@NotNull final String expected, @NotNull final String expression) {
        assertThat(run("long", "(" + expression + ").as_nanos()")).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a size is added, scaled, divided and bounded by its count of bytes, and never negative")
    @CsvSource(delimiter = '~', textBlock = """
            1001                ~ k + 1B
            999                 ~ k - 1B
            0                   ~ k - k
            3000                ~ 3 * k
            3000                ~ k * 3
            0                   ~ size::ZERO * minus
            333                 ~ k / 3
            0                   ~ k / -2000
            1                   ~ k % 3B
            0                   ~ size::MIN
            9223372036854775807 ~ most
            9223372036854775807 ~ most +| 1B
            0                   ~ k -| 2KB
            9223372036854775807 ~ most *| 2
            0                   ~ k *| minus
            999                 ~ k -| 1B
            """)
    void computesSizes(@NotNull final String expected, @NotNull final String expression) {
        assertThat(run("long", "(" + expression + ").as_bytes()")).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a quotient of two durations or sizes is a truncated number, and they are ordered by their counts")
    @CsvSource(delimiter = '~', textBlock = """
            long    ~ 3  ~ 90s / d
            long    ~ -4 ~ -d / 7s
            long    ~ 0  ~ 7s / d
            long    ~ 9223372036854775807 ~ high / 1ns
            long    ~ -9223372036854775807 ~ high / -1ns
            long    ~ 2  ~ 2KB / k
            long    ~ 0  ~ k / most
            boolean ~ true  ~ d == 30000ms
            boolean ~ false ~ d != 30000ms
            boolean ~ true  ~ low < d
            boolean ~ false ~ d < d
            boolean ~ true  ~ d <= d
            boolean ~ false ~ -d > d
            boolean ~ true  ~ high >= d
            boolean ~ true  ~ k == 1000B
            boolean ~ false ~ k != 1000B
            boolean ~ true  ~ size::ZERO < k
            boolean ~ true  ~ k <= most
            boolean ~ false ~ k > most
            boolean ~ true  ~ k >= k
            """)
    void relatesCounts(@NotNull final String type, @NotNull final String expected, @NotNull final String expression) {
        assertThat(run(type, expression)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a count outside its range and a divisor of zero trap at the operator")
    @CsvSource(delimiter = '~', textBlock = """
            XINI3001 ~ high + 1ns
            XINI3001 ~ low - 1ns
            XINI3001 ~ -low
            XINI3001 ~ high * 2
            XINI3001 ~ 2 * high
            XINI3001 ~ low * minus
            XINI3001 ~ low / -1
            XINI3001 ~ low / minus
            XINI3001 ~ low / -1ns
            XINI3002 ~ d / zero
            XINI3002 ~ d / duration::ZERO
            XINI3002 ~ d % duration::ZERO
            XINI3002 ~ low / zero
            XINI3001 ~ most + 1B
            XINI3001 ~ k - 2KB
            XINI3001 ~ most * 2
            XINI3001 ~ k * minus
            XINI3001 ~ k / minus
            XINI3002 ~ k / zero
            XINI3002 ~ k / size::ZERO
            XINI3002 ~ k % size::ZERO
            """)
    void trapsOutsideTheRange(@NotNull final String code, @NotNull final String expression) {
        final Program program = Program.of("fn t() -> int { " + BINDINGS + "let v = " + expression + "; 1 }");
        final XiniTrap trap = assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> program.run(ExecutionContext.create())).actual();

        assertThat(trap.code().id()).isEqualTo(code);
        assertThat(program.at(trap.location())).isEqualTo(expression);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("an assignment with an operator changes a variable, an element and a field")
    @CsvSource(delimiter = '~', textBlock = """
            15000000000 ~ let mut v = 10s; v += 5s; v.as_nanos()
            5000000000  ~ let mut v = 10s; v -= 5s; v.as_nanos()
            20000000000 ~ let mut v = 10s; v *= 2; v.as_nanos()
            3333333333  ~ let mut v = 10s; v /= 3; v.as_nanos()
            1000000000  ~ let mut v = 10s; v %= 3s; v.as_nanos()
            1500        ~ let mut v = 1KB; v += 500B; v.as_bytes()
            500         ~ let mut v = 1KB; v -= 500B; v.as_bytes()
            2000        ~ let mut v = 1KB; v *= 2; v.as_bytes()
            333         ~ let mut v = 1KB; v /= 3; v.as_bytes()
            100         ~ let mut v = 1KB; v %= 300B; v.as_bytes()
            12000000000 ~ let mut v = [1s, 2s]; v[1] += 10s; v[1].as_nanos()
            6000000000  ~ let mut v = Rule { every: 2s }; v.every *= 3; v.every.as_nanos()
            """)
    void assignsWithOperators(@NotNull final String expected, @NotNull final String body) {
        assertThat(run("long", body)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("an operand that returns or traps ends the operation, and the left operand comes first")
    @CsvSource(delimiter = '~', textBlock = """
            7        ~ let v = d + { return 7 }; 1
            7        ~ let v = { return 7 } * d; 1
            7        ~ let v = k / { return 7 }; 1
            7        ~ let v = d < { return 7 }; 1
            7        ~ let mut v = 1s; v += { return 7 }; 1
            7        ~ let v = d * { if d > 1s { return 7 } 2 }; 1
            """)
    void leavesFromOperands(@NotNull final String expected, @NotNull final String body) {
        assertThat(run("long", body)).isEqualTo(expected);
    }

    /**
     * Runs a body behind the {@link #BINDINGS}.
     *
     * @param type result type as written in source
     * @param body text of the body
     * @return text of the result
     */
    @NotNull
    private static String run(@NotNull final String type, @NotNull final String body) {
        return Program.of("struct Rule { every: duration } fn t() -> " + type + " { " + BINDINGS + body + " }")
                .run(ExecutionContext.create());
    }
}
