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

package de.splatgames.aether.xini.script.hir;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies every operator and operand shape of the types with units.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnitArithmeticTest {

    /**
     * Columns are {@code M,M}, {@code M,B} and {@code B,M}; {@code -} marks a use that does not exist.
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "ADD, M, -, -, M, -, -",
            "SUBTRACT, M, -, -, M, -, -",
            "MULTIPLY, -, M, M, -, M, M",
            "DIVIDE, long, M, -, long, M, -",
            "REMAINDER, M, -, -, M, -, -",
            "ADD_WRAPPING, M, -, -, -, -, -",
            "SUBTRACT_WRAPPING, M, -, -, -, -, -",
            "MULTIPLY_WRAPPING, -, M, M, -, -, -",
            "ADD_SATURATING, M, -, -, M, -, -",
            "SUBTRACT_SATURATING, M, -, -, M, -, -",
            "MULTIPLY_SATURATING, -, M, M, -, M, M",
            "BIT_AND, -, -, -, -, -, -",
            "BIT_OR, -, -, -, -, -, -",
            "BIT_XOR, -, -, -, -, -, -",
            "SHIFT_LEFT, -, -, -, -, -, -",
            "SHIFT_RIGHT, -, -, -, -, -, -",
            "EQUAL, boolean, -, -, boolean, -, -",
            "NOT_EQUAL, boolean, -, -, boolean, -, -",
            "LESS, boolean, -, -, boolean, -, -",
            "LESS_EQUAL, boolean, -, -, boolean, -, -",
            "GREATER, boolean, -, -, boolean, -, -",
            "GREATER_EQUAL, boolean, -, -, boolean, -, -",
            "AND, -, -, -, -, -, -",
            "OR, -, -, -, -, -, -"
    })
    @DisplayName("an operator gives the type of its table cell for duration and size")
    void followsTheTable(@NotNull final BinaryOperator operator, @NotNull final String durations,
                         @NotNull final String durationScaled, @NotNull final String scaledDuration,
                         @NotNull final String sizes, @NotNull final String sizeScaled,
                         @NotNull final String scaledSize) {
        final CheckType duration = CheckType.DURATION;
        final CheckType size = CheckType.SIZE;
        final CheckType base = CheckType.LONG;

        assertThat(List.of(show(operator, duration, duration, duration), show(operator, duration, duration, base),
                show(operator, duration, base, duration), show(operator, size, size, size),
                show(operator, size, size, base), show(operator, size, base, size)))
                .containsExactly(durations, durationScaled, scaledDuration, sizes, sizeScaled, scaledSize);
        assertThat(List.of(show(operator, duration, base, base), show(operator, duration, duration, size),
                show(operator, duration, size, duration), show(operator, duration, duration, CheckType.INT),
                show(operator, duration, CheckType.INT, duration), show(operator, size, duration, duration)))
                .containsOnly("-");
    }

    @Test
    @DisplayName("every operator has a row in the table")
    void coversEveryOperator() {
        assertThat(BinaryOperator.values()).hasSize(24);
    }

    @Test
    @DisplayName("only a duration can be negated and only types with units have an arithmetic")
    void definesNegationAndTypes() {
        final UnitArithmetic duration = UnitArithmetic.of(CheckType.DURATION);
        final UnitArithmetic size = UnitArithmetic.of(CheckType.SIZE);

        assertThat(duration).isEqualTo(new UnitArithmetic(CheckType.DURATION, CheckType.LONG, true, true));
        assertThat(size).isEqualTo(new UnitArithmetic(CheckType.SIZE, CheckType.LONG, false, false));
        assertThat(duration.allows(UnaryOperator.NEGATE)).isTrue();
        assertThat(size.allows(UnaryOperator.NEGATE)).isFalse();
        assertThat(duration.allows(UnaryOperator.NOT)).isFalse();
        assertThat(UnitArithmetic.of(CheckType.LONG)).isNull();
        assertThat(UnitArithmetic.of(CheckType.listOf(CheckType.DURATION))).isNull();
        assertThat(UnitArithmetic.of(CheckType.ERROR)).isNull();
    }

    @Test
    @DisplayName("a quantity type counts in its base type, is negatable when that is signed and always wraps")
    void quantityTypes() {
        final CheckType ticks = CheckType.of(XiniType.quantity("Ticks", XiniType.LONG, List.of(XiniUnit.of("t", 1))));
        final XiniType u16 = Objects.requireNonNull(XiniType.builtIn("u16"), "u16");
        final CheckType px = CheckType.of(XiniType.quantity("Px", u16, List.of(XiniUnit.of("px", 1))));

        assertThat(UnitArithmetic.of(ticks)).isEqualTo(new UnitArithmetic(ticks, CheckType.LONG, true, true));
        assertThat(UnitArithmetic.of(px)).isEqualTo(new UnitArithmetic(px, CheckType.of(u16), false, true));
        assertThat(UnitArithmetic.of(CheckType.optionalOf(ticks))).isNull();
    }

    @Test
    @DisplayName("a missing argument is named")
    void rejectsNulls() {
        final UnitArithmetic duration = UnitArithmetic.of(CheckType.DURATION);

        assertThatNullPointerException().isThrownBy(() -> UnitArithmetic.of(null)).withMessage("type");
        assertThatNullPointerException().isThrownBy(() -> duration.result(null, CheckType.LONG, CheckType.LONG))
                .withMessage("operator");
        assertThatNullPointerException()
                .isThrownBy(() -> duration.result(BinaryOperator.ADD, null, CheckType.LONG)).withMessage("left");
        assertThatNullPointerException()
                .isThrownBy(() -> duration.result(BinaryOperator.ADD, CheckType.LONG, null)).withMessage("right");
        assertThatNullPointerException().isThrownBy(() -> duration.allows(null)).withMessage("operator");
    }

    /**
     * Renders a result as the table writes it.
     *
     * @param operator the operator
     * @param unit the type whose arithmetic is asked
     * @param left the left operand type
     * @param right the right operand type
     * @return {@code M} for the type itself, {@code -} for no result, otherwise the type name
     */
    @NotNull
    private static String show(@NotNull final BinaryOperator operator, @NotNull final CheckType unit,
                               @NotNull final CheckType left, @NotNull final CheckType right) {
        final CheckType result = UnitArithmetic.of(unit).result(operator, left, right);
        return result == null ? "-" : result.equals(unit) ? "M" : result.name();
    }
}
