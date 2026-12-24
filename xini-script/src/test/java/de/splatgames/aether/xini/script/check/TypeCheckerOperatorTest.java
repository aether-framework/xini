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

import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies operator typing: same type on both sides, adaptable literals, the definition table per type and the
 * messages of the failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerOperatorTest {

    /**
     * Types the table covers.
     */
    private static final List<String> TYPES = List.of("int", "u8", "long", "double", "float", "boolean", "char",
            "string", "duration", "size", "()");

    /**
     * The types for which an operator is defined, written out.
     */
    private static final Map<BinaryOperator, Set<String>> DEFINED = Map.ofEntries(
            Map.entry(BinaryOperator.ADD, Set.of("int", "u8", "long", "double", "float", "string", "duration", "size")),
            Map.entry(BinaryOperator.SUBTRACT, Set.of("int", "u8", "long", "double", "float", "duration", "size")),
            Map.entry(BinaryOperator.MULTIPLY, Set.of("int", "u8", "long", "double", "float")),
            Map.entry(BinaryOperator.DIVIDE, Set.of("int", "u8", "long", "double", "float", "duration", "size")),
            Map.entry(BinaryOperator.REMAINDER, Set.of("int", "u8", "long", "double", "float", "duration", "size")),
            Map.entry(BinaryOperator.ADD_WRAPPING, Set.of("int", "u8", "long", "duration")),
            Map.entry(BinaryOperator.SUBTRACT_WRAPPING, Set.of("int", "u8", "long", "duration")),
            Map.entry(BinaryOperator.MULTIPLY_WRAPPING, Set.of("int", "u8", "long")),
            Map.entry(BinaryOperator.ADD_SATURATING, Set.of("int", "u8", "long", "duration", "size")),
            Map.entry(BinaryOperator.SUBTRACT_SATURATING, Set.of("int", "u8", "long", "duration", "size")),
            Map.entry(BinaryOperator.MULTIPLY_SATURATING, Set.of("int", "u8", "long")),
            Map.entry(BinaryOperator.BIT_AND, Set.of("int", "u8", "long")),
            Map.entry(BinaryOperator.BIT_OR, Set.of("int", "u8", "long")),
            Map.entry(BinaryOperator.BIT_XOR, Set.of("int", "u8", "long")),
            Map.entry(BinaryOperator.SHIFT_LEFT, Set.of("int", "u8", "long")),
            Map.entry(BinaryOperator.SHIFT_RIGHT, Set.of("int", "u8", "long")),
            Map.entry(BinaryOperator.EQUAL, Set.of("int", "u8", "long", "double", "float", "boolean", "char",
                    "string", "duration", "size", "()")),
            Map.entry(BinaryOperator.NOT_EQUAL, Set.of("int", "u8", "long", "double", "float", "boolean", "char",
                    "string", "duration", "size", "()")),
            Map.entry(BinaryOperator.LESS, Set.of("int", "u8", "long", "double", "float", "char", "string",
                    "duration", "size")),
            Map.entry(BinaryOperator.LESS_EQUAL, Set.of("int", "u8", "long", "double", "float", "char", "string",
                    "duration", "size")),
            Map.entry(BinaryOperator.GREATER, Set.of("int", "u8", "long", "double", "float", "char", "string",
                    "duration", "size")),
            Map.entry(BinaryOperator.GREATER_EQUAL, Set.of("int", "u8", "long", "double", "float", "char",
                    "string", "duration", "size")));

    /**
     * One cell of the operator table.
     *
     * @param operator the operator
     * @param type the operand type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Cell(@NotNull BinaryOperator operator, @NotNull String type) {
    }

    @NotNull
    static Stream<Cell> cells() {
        final List<Cell> cells = new ArrayList<>();
        for (final BinaryOperator operator : BinaryOperator.values()) {
            if (!operator.isShortCircuit()) {
                for (final String type : TYPES) {
                    cells.add(new Cell(operator, type));
                }
            }
        }
        return cells.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cells")
    @DisplayName("an operator is defined exactly for the types of its table row")
    void followsTheTable(@NotNull final Cell cell) {
        final boolean quotient = cell.operator() == BinaryOperator.DIVIDE
                && (cell.type().equals("duration") || cell.type().equals("size"));
        final String result = cell.operator().isComparison() ? "boolean" : quotient ? "long" : cell.type();
        final CheckSupport.Outcome outcome = CheckSupport.body("a: " + cell.type() + ", b: " + cell.type(), result,
                "a " + cell.operator().symbol() + " b");
        final boolean defined = DEFINED.get(cell.operator()).contains(cell.type());
        final boolean floatEquality = (cell.operator() == BinaryOperator.EQUAL
                || cell.operator() == BinaryOperator.NOT_EQUAL)
                && (cell.type().equals("double") || cell.type().equals("float"));

        if (!defined) {
            assertThat(outcome.codes()).containsExactly("XINI2307");
            assertThat(outcome.first("XINI2307").message()).isEqualTo("operator `" + cell.operator().symbol()
                    + "` is not defined for `" + cell.type() + "`");
        } else if (floatEquality) {
            assertThat(outcome.codes()).containsExactly("XINI2806");
        } else {
            assertThat(outcome.codes()).isEmpty();
            final HirExpr.Binary node = (HirExpr.Binary) CheckSupport.tail(outcome);
            assertThat(node.operator()).isEqualTo(cell.operator());
            assertThat(node.type().name()).isEqualTo(result);
        }
    }

    @Test
    @DisplayName("an adaptable literal takes the type of the other operand and nothing widens")
    void adaptsLiteralsToTheOtherOperand() {
        final CheckSupport.Outcome long64 = CheckSupport.body("m: long", "long", "m * 2");
        final CheckSupport.Outcome real = CheckSupport.body("x: double", "double", "x * 2");
        final CheckSupport.Outcome mixed = CheckSupport.body("n: int, m: long", "long", "n * m");
        final CheckSupport.Outcome fixed = CheckSupport.body("n: int", "int", "500L * n");
        final CheckSupport.Outcome order = CheckSupport.body("n: int, m: long", "boolean", "n < m");

        assertThat(long64.codes()).isEmpty();
        assertThat(CheckSupport.show(((HirExpr.Binary) CheckSupport.tail(long64)).right())).isEqualTo("long:2");
        assertThat(real.codes()).isEmpty();
        assertThat(CheckSupport.show(((HirExpr.Binary) CheckSupport.tail(real)).right())).isEqualTo("double:2.0");
        assertThat(mixed.codes()).containsExactly("XINI2302");
        assertThat(mixed.first("XINI2302").message())
                .isEqualTo("`int` and `long` do not mix in `*`; convert one side explicitly");
        assertThat(fixed.codes()).containsExactly("XINI2302");
        assertThat(fixed.first("XINI2302").message())
                .isEqualTo("`long` and `int` do not mix in `*`; convert one side explicitly");
        assertThat(order.codes()).containsExactly("XINI2302");
    }

    @Test
    @DisplayName("an expectation reaches both literal operands of a sum")
    void bindsBothLiterals() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "u16", "let p: u16 = 8000 + 80; p");
        final HirExpr.Binary sum = (HirExpr.Binary) CheckSupport.letValue(outcome, 0);

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.show(sum.left())).isEqualTo("u16:8000");
        assertThat(CheckSupport.show(sum.right())).isEqualTo("u16:80");
        assertThat(sum.type().name()).isEqualTo("u16");
    }

    @Test
    @DisplayName("an overflow is a run-time matter and the sum of two literals type-checks")
    void leavesOverflowToTheRuntime() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "u8", "let p: u8 = 200 + 100; p");

        assertThat(outcome.codes()).isEmpty();
    }

    @Test
    @DisplayName("a literal that does not fit the partner type is reported at the literal")
    void reportsLiteralBeyondThePartner() {
        final CheckSupport.Outcome outcome = CheckSupport.body("b: u8", "u8", "b + 300");

        assertThat(outcome.codes()).containsExactly("XINI2303");
        assertThat(outcome.first("XINI2303").message()).isEqualTo("literal `300` does not fit `u8`");
        assertThat(outcome.first("XINI2303").column()).isEqualTo(6);
    }

    @Test
    @DisplayName("adding a number to a string is XINI2307 with a hint, not XINI2302")
    void explainsStringPlusNumber() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "string", "\"a\" + 1");
        final CheckSupport.Outcome joined = CheckSupport.body("", "string", "\"a\" + \"b\"");

        assertThat(outcome.codes()).containsExactly("XINI2307");
        assertThat(outcome.first("XINI2307").message()).isEqualTo("operator `+` is not defined for `int`");
        assertThat(joined.codes()).isEmpty();
        assertThat(CheckSupport.tail(joined).type().name()).isEqualTo("string");
    }

    @Test
    @DisplayName("a bitwise operator on literals that default to double is reported after defaulting")
    void defersOperatorChecksOfLiterals() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "double", "1.5 & 2.5");

        assertThat(outcome.codes()).containsExactly("XINI2307");
        assertThat(outcome.first("XINI2307").message()).isEqualTo("operator `&` is not defined for `double`");
    }

    @Test
    @DisplayName("a shift keeps the type of its left operand and accepts any integer count")
    void typesShifts() {
        final CheckSupport.Outcome overwide = CheckSupport.body("", "int", "1 << 40");
        final CheckSupport.Outcome long64 = CheckSupport.body("", "long", "let s: long = 1 << 2L; s");
        final CheckSupport.Outcome mixed = CheckSupport.body("n: u8", "int", "1 << n");
        final CheckSupport.Outcome real = CheckSupport.body("", "int", "1 << 2.0");
        final CheckSupport.Outcome floating = CheckSupport.body("x: double", "double", "x << 2");

        assertThat(overwide.codes()).isEmpty();
        assertThat(CheckSupport.tail(overwide).type().name()).isEqualTo("int");
        assertThat(long64.codes()).isEmpty();
        assertThat(CheckSupport.show(((HirExpr.Binary) CheckSupport.letValue(long64, 0)).left()))
                .isEqualTo("long:1");
        assertThat(mixed.codes()).isEmpty();
        assertThat(real.codes()).containsExactly("XINI2307");
        assertThat(real.first("XINI2307").message()).isEqualTo("operator `<<` is not defined for `double`");
        assertThat(floating.codes()).containsExactly("XINI2307");
    }

    @Test
    @DisplayName("a floating-point equality is linted, also between literals")
    void lintsFloatEquality() {
        final CheckSupport.Outcome variable = CheckSupport.body("x: double", "boolean", "x == 1.0");
        final CheckSupport.Outcome literals = CheckSupport.body("", "boolean", "1.5 != 2.5");
        final CheckSupport.Outcome ordering = CheckSupport.body("x: double", "boolean", "x < 1.0");

        assertThat(variable.codes()).containsExactly("XINI2806");
        assertThat(variable.first("XINI2806").severity()).isEqualTo("WARNING");
        assertThat(variable.first("XINI2806").message()).isEqualTo("`==` between floating-point values");
        assertThat(literals.codes()).containsExactly("XINI2806");
        assertThat(ordering.codes()).isEmpty();
    }

    @Test
    @DisplayName("&& and || need booleans and report XINI2313 with the found type")
    void typesLogicalOperators() {
        final CheckSupport.Outcome valid = CheckSupport.body("a: boolean, b: boolean", "boolean", "a && b || !a");
        final CheckSupport.Outcome invalid = CheckSupport.body("n: int, b: boolean", "boolean", "n || b");
        final CheckSupport.Outcome literal = CheckSupport.body("b: boolean", "boolean", "b && 1");

        assertThat(valid.codes()).isEmpty();
        assertThat(CheckSupport.tail(valid).type().name()).isEqualTo("boolean");
        assertThat(invalid.codes()).containsExactly("XINI2313");
        assertThat(invalid.first("XINI2313").message()).isEqualTo("expected `boolean`, but this is `int`");
        assertThat(literal.codes()).containsExactly("XINI2313");
        assertThat(literal.first("XINI2313").message()).isEqualTo("expected `boolean`, but this is `int`");
    }

    @Test
    @DisplayName("negation needs a signed number and a negated unsigned type is XINI2314")
    void typesNegation() {
        final CheckSupport.Outcome signed = CheckSupport.body("n: int", "int", "-n");
        final CheckSupport.Outcome real = CheckSupport.body("x: float", "float", "-x");
        final CheckSupport.Outcome unsigned = CheckSupport.body("u: u16", "u16", "-u");
        final CheckSupport.Outcome literalUnsigned = CheckSupport.body("", "u8", "let b: u8 = 3; -b");
        final CheckSupport.Outcome text = CheckSupport.body("s: string", "string", "-s");
        final CheckSupport.Outcome parenthesised = CheckSupport.body("", "u8", "let c: u8 = -(3); c");

        assertThat(signed.codes()).isEmpty();
        assertThat(real.codes()).isEmpty();
        assertThat(unsigned.codes()).containsExactly("XINI2314");
        assertThat(unsigned.first("XINI2314").message()).isEqualTo("cannot negate a value of unsigned type `u16`");
        assertThat(literalUnsigned.codes()).containsExactly("XINI2314");
        assertThat(text.codes()).containsExactly("XINI2307");
        assertThat(text.first("XINI2307").message()).isEqualTo("operator `-` is not defined for `string`");
        assertThat(parenthesised.codes()).containsExactly("XINI2314");
    }

    @Test
    @DisplayName("not is logical on booleans and bitwise on integers and nothing else")
    void typesNot() {
        final CheckSupport.Outcome logical = CheckSupport.body("b: boolean", "boolean", "!b");
        final CheckSupport.Outcome bitwise = CheckSupport.body("", "long", "!5");
        final CheckSupport.Outcome real = CheckSupport.body("", "double", "!1.5");
        final CheckSupport.Outcome text = CheckSupport.body("s: string", "string", "!s");

        assertThat(logical.codes()).isEmpty();
        assertThat(bitwise.codes()).isEmpty();
        assertThat(CheckSupport.tail(bitwise).type().name()).isEqualTo("long");
        assertThat(real.codes()).containsExactly("XINI2307");
        assertThat(real.first("XINI2307").message()).isEqualTo("operator `!` is not defined for `double`");
        assertThat(text.codes()).containsExactly("XINI2307");
    }

    @Test
    @DisplayName("a comparison of different types is XINI2302 and a chained comparison is the parser's finding")
    void reportsComparisonMixes() {
        final CheckSupport.Outcome outcome = CheckSupport.body("n: int, x: double", "boolean", "n == x");

        assertThat(outcome.codes()).containsExactly("XINI2302");
        assertThat(outcome.first("XINI2302").message())
                .isEqualTo("`int` and `double` do not mix in `==`; convert one side explicitly");
    }

    @Test
    @DisplayName("compound assignment applies the operator and checks the result against the local")
    void typesCompoundAssignment() {
        final CheckSupport.Outcome plain = CheckSupport.body("", "int", "let mut x = 1; x += 2; x");
        final CheckSupport.Outcome mixed = CheckSupport.body("", "int", "let mut x = 1; x += 2L; x");
        final CheckSupport.Outcome shift = CheckSupport.body("", "u8", "let mut f: u8 = 1; f <<= 3; f");
        final CheckSupport.Outcome bitwise = CheckSupport.body("", "u8",
                "let mut f: u8 = 1; f |= 4; f &= 6; f ^= 1; f");
        final CheckSupport.Outcome other = CheckSupport.body("", "int",
                "let mut x = 10; x -= 1; x *= 2; x /= 3; x %= 4; x");

        assertThat(plain.codes()).isEmpty();
        assertThat(mixed.codes()).containsExactly("XINI2302");
        assertThat(shift.codes()).isEmpty();
        assertThat(bitwise.codes()).isEmpty();
        assertThat(other.codes()).isEmpty();
    }
}
