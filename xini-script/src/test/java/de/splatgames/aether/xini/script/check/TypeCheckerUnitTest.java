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

import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the operators of durations and sizes, negative literals with a unit, and equality of composite types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerUnitTest {

    /**
     * Parameters of every checked expression.
     */
    private static final String PARAMETERS = "d: duration, e: duration, s: size, t: size, n: int, m: long, x: double";

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = ';', value = {
            "d + e; duration", "d - e; duration", "d % e; duration", "d +% e; duration", "d -| e; duration",
            "d / e; long", "d < e; boolean", "d == e; boolean",
            "d * 2; duration", "2 * d; duration", "d / 2; duration", "d * m; duration", "m * d; duration",
            "d *% 2; duration", "2 *| d; duration", "d * 2 + e; duration", "1h / 1min; long",
            "s + t; size", "s / t; long", "s * 2; size", "2 *| s; size", "s / m; size", "s % t; size",
            "-d; duration", "-30s; duration", "-(30s); duration", "- -30s; duration", "-(1KB / 1B); long"
    })
    @DisplayName("durations and sizes add, scale, divide and compare")
    void typesValidOperations(@NotNull final String expression, @NotNull final String result) {
        final CheckSupport.Outcome outcome = CheckSupport.body(PARAMETERS, result, expression);

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.tail(outcome).type().name()).isEqualTo(result);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = ';', value = {
            "d + 2; XINI2302", "2 + d; XINI2302", "d - 1.5; XINI2302", "d % 2L; XINI2302", "d +% 2; XINI2302",
            "d < 2; XINI2302", "2 == d; XINI2302", "d * n; XINI2302", "n * d; XINI2302", "d / n; XINI2302",
            "d * 1.5; XINI2302", "1.5 * d; XINI2302", "d / x; XINI2302", "d + s; XINI2302", "s * d; XINI2302",
            "d & s; XINI2302", "s * 2.0; XINI2302", "s + 5; XINI2302",
            "d * d; XINI2307", "d *| e; XINI2307", "5 / d; XINI2307", "n / d; XINI2307", "m / d; XINI2307",
            "x / d; XINI2307", "d & e; XINI2307", "d & 2; XINI2307", "d << 1; XINI2307", "s *% 2; XINI2307",
            "2 *% s; XINI2307", "s +% t; XINI2307", "s -% 2; XINI2307",
            "d + \"a\"; XINI2307", "!d; XINI2307", "-s; XINI2314", "-(1KB); XINI2314", "- -1KB; XINI2303",
            "-1KB; XINI2303", "-0B; XINI2303", "-(9223372036854775808ns); XINI2303",
            "9223372036854775808ns; XINI2303", "-9223372036854775809ns; XINI2303"
    })
    @DisplayName("an operation that does not exist is one report")
    void reportsInvalidOperations(@NotNull final String expression, @NotNull final String code) {
        assertThat(CheckSupport.body(PARAMETERS, "duration", expression).codes()).containsExactly(code);
        assertThat(CheckSupport.body(PARAMETERS, "long", expression).codes()).containsExactly(code);
    }

    @Test
    @DisplayName("the reports say what to write instead")
    void helps() {
        assertThat(help("d + 2", "XINI2302")).isEqualTo("give the number a unit, as in `5s`");
        assertThat(help("s < 2", "XINI2302")).isEqualTo("give the number a unit, as in `5KB`");
        assertThat(help("d * n", "XINI2302"))
                .isEqualTo("the factor of a `duration` is a `long`; convert it with `.to<long>()`");
        assertThat(help("d * 1.5", "XINI2302")).isEqualTo("the factor of a `duration` is a `long`");
        assertThat(help("d + s", "XINI2302")).isEqualTo("convert one side with a function");
        assertThat(help("d * d", "XINI2307")).isEqualTo("the factor of a `duration` is a `long`");
        assertThat(CheckSupport.body(PARAMETERS, "duration", "n * d").first("XINI2302").message())
                .isEqualTo("`int` and `duration` do not mix in `*`; convert one side explicitly");
    }

    @Test
    @DisplayName("a minus before a literal with a unit belongs to the literal")
    void foldsNegativeLiterals() {
        assertThat(CheckSupport.show(CheckSupport.tail(CheckSupport.body("", "duration", "-30s"))))
                .isEqualTo("duration:PT-30S");
        final CheckSupport.Outcome smallest = CheckSupport.body("", "duration", "-9223372036854775808ns");
        assertThat(smallest.codes()).isEmpty();
        assertThat(CheckSupport.show(CheckSupport.tail(smallest))).isEqualTo("duration:PT-2562047H-47M-16.854775808S");
        assertThat(CheckSupport.body("", "size", "-1KB").first("XINI2303").message())
                .isEqualTo("literal `-1KB` does not fit `size`");
        assertThat(CheckSupport.tail(CheckSupport.body("", "duration", "- -30s")))
                .isInstanceOfSatisfying(HirExpr.Unary.class, negation ->
                        assertThat(CheckSupport.show(negation.operand())).isEqualTo("duration:PT-30S"));
    }

    @Test
    @DisplayName("a member access binds tighter than the minus before it, and leaves one report")
    void accessesMembersBeforeNegation() {
        final CheckSupport.Outcome bare = CheckSupport.body("", "long", "-30s.missing");
        final CheckSupport.Outcome grouped = CheckSupport.body("", "long", "(-30s).missing");

        assertThat(bare.codes()).containsExactly("XINI2209");
        assertThat(grouped.codes()).containsExactly("XINI2209");
        assertThat(CheckSupport.body("", "long", "-30s.missing()").codes()).containsExactly("XINI2209");
        assertThat(CheckSupport.body("", "long", "(-30s).missing()").codes()).containsExactly("XINI2209");
    }

    @Test
    @DisplayName("a method call binds tighter than the minus before it")
    void callsMethodsBeforeNegation() {
        final CheckSupport.Outcome bare = CheckSupport.body("", "long", "-30s.as_nanos()");
        final CheckSupport.Outcome grouped = CheckSupport.body("", "long", "(-30s).as_nanos()");

        assertThat(bare.codes()).isEmpty();
        assertThat(grouped.codes()).isEmpty();
        assertThat(CheckSupport.tail(bare)).isInstanceOfSatisfying(HirExpr.Unary.class, negation ->
                assertThat(CheckSupport.data(negation.operand())).isEqualTo("as_nanos(duration:PT30S)"));
        assertThat(CheckSupport.data(CheckSupport.tail(grouped))).isEqualTo("as_nanos(duration:PT-30S)");
    }

    @Test
    @DisplayName("compound assignment follows the same table")
    void typesCompoundAssignment() {
        assertThat(CheckSupport.body("d: duration", "duration", "let mut a = d; a *= 2; a += 5s; a /= 3; a").codes())
                .isEmpty();
        assertThat(CheckSupport.body("d: duration", "duration", "let mut a = d; a /= d; a").codes())
                .containsExactly("XINI2301");
        assertThat(CheckSupport.body("d: duration", "duration", "let mut a = d; a += 5; a").codes())
                .containsExactly("XINI2302");
    }

    @Test
    @DisplayName("an open closure parameter takes the only type that fits")
    void infersOpenOperands() {
        assertThat(CheckSupport.body("d: duration", "duration", "let f = |k| d * k; f(2L)").codes()).isEmpty();
        assertThat(CheckSupport.body("d: duration", "duration", "let f = |k| d + k; f(2s)").codes()).isEmpty();
        assertThat(CheckSupport.body("d: duration", "duration", "let f = |a, b| a + b; f(d, d)").codes()).isEmpty();

        final CheckSupport.Outcome late = CheckSupport.body("d: duration", "duration",
                "let f = |a, b| a / b; f(d, d)");
        assertThat(late.codes()).containsExactly("XINI2307");
        assertThat(late.first("XINI2307").helps()).contains("write the type of the operands where they are declared");
    }

    @Test
    @DisplayName("an operand that never yields adds no report of its own")
    void acceptsNever() {
        assertThat(CheckSupport.body("d: duration", "duration", "d * (return d)").codes())
                .doesNotContain("XINI2302", "XINI2307", "XINI2301");
        assertThat(CheckSupport.body("d: duration", "boolean", "d < (return true)").codes())
                .doesNotContain("XINI2302", "XINI2307", "XINI2301");
        assertThat(CheckSupport.body("d: duration", "duration", "d & (return d)").codes()).contains("XINI2307");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = ';', value = {
            "d / (return 1L); duration", "s / (return 1L); size", "(return 1L) / d; long", "d * (return 1L); duration",
            "(return 1L) * s; size", "d + (return 1L); duration", "d % (return 1L); duration",
            "d == (return 1L); boolean", "d / fail(`a`); duration"
    })
    @DisplayName("an operation with an operand that never yields has the type of the other side")
    void typesOperationsThatNeverYield(@NotNull final String expression, @NotNull final String type) {
        final CheckSupport.Outcome outcome = CheckSupport.body("d: duration, s: size", "long",
                "let v = " + expression.replace('`', '"') + "; 0L");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo(type);
        assertThat(CheckSupport.body("d: duration, s: size", "string", expression.replace('`', '"')).codes())
                .contains("XINI2301");
    }

    @Test
    @DisplayName("composite values compare when no part is a function")
    void comparesComposites() {
        final String types = "struct P { x: int, y: int }\nenum C { A, B(string) }";
        assertThat(CheckSupport.body("", "boolean", "[1] == [2]").codes()).isEmpty();
        assertThat(CheckSupport.body("a: List<int>, b: List<int>", "boolean", "a != b").codes()).isEmpty();
        assertThat(CheckSupport.body("a: Result<int, string>", "boolean", "a == a").codes()).isEmpty();
        assertThat(CheckSupport.body("a: (int, string)?", "boolean", "a == a").codes()).isEmpty();
        assertThat(CheckSupport.bodyWith(types, "a: P, b: Map<string, C>", "boolean", "a == a && b == b").codes())
                .isEmpty();
        assertThat(CheckSupport.body("", "boolean", "[] == []").codes()).containsOnly("XINI2304");
        assertThat(CheckSupport.body("", "boolean", "let mut a = []; let b = a == []; a = [1]; b").codes()).isEmpty();
        assertThat(CheckSupport.body("a: List<int>", "boolean", "a < a").codes()).containsExactly("XINI2307");
        assertThat(CheckSupport.body("", "boolean", "let f = |k: int| k; f == f").codes())
                .containsExactly("XINI2307");
        assertThat(CheckSupport.body("a: duration", "boolean", "[a] == [2]").codes()).containsExactly("XINI2302");
    }

    /**
     * Returns the help of a report.
     *
     * @param expression the wrong expression
     * @param code the code of the report
     * @return the only help
     */
    @NotNull
    private static String help(@NotNull final String expression, @NotNull final String code) {
        return CheckSupport.body(PARAMETERS, CheckType.DURATION.name(), expression).first(code).helps().getFirst();
    }
}
