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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.determinism.OverflowPolicy;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.UnaryOperator;
import de.splatgames.aether.xini.script.hir.UnitArithmetic;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;
import java.util.function.LongSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Verifies that the arithmetic of duration and size at run time has exactly the operators the checker admits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnitArithmeticAgreementTest {

    /**
     * Number of carriers in a ring of the width of the count.
     */
    private static final BigInteger RING = BigInteger.ONE.shiftLeft(64);

    /**
     * Context of all operations.
     */
    private final ExecutionContext context = ExecutionContext.create();

    @Test
    @DisplayName("the checker and the run time agree on sign and wrapping of every type with units")
    void agreesOnOperators() {
        this.agreesOnOperators(CheckType.DURATION, IntegerType.DURATION);
        this.agreesOnOperators(CheckType.SIZE, IntegerType.SIZE);
    }

    @Test
    @DisplayName("sums, differences and products of the bounds match exact arithmetic under every policy")
    void matchesExactArithmetic() {
        for (final IntegerType type : List.of(IntegerType.DURATION, IntegerType.SIZE)) {
            for (final long left : carriers(type)) {
                for (final long right : carriers(type)) {
                    final BigInteger first = BigInteger.valueOf(left);
                    final BigInteger second = BigInteger.valueOf(right);
                    for (final OverflowPolicy policy : OverflowPolicy.values()) {
                        if (policy == OverflowPolicy.WRAP && !type.allowsWrapping()) {
                            continue;
                        }
                        check(type, policy, first.add(second),
                                () -> Integers.add(this.context, type, policy, left, right));
                        check(type, policy, first.subtract(second),
                                () -> Integers.subtract(this.context, type, policy, left, right));
                        check(type, policy, first.multiply(second),
                                () -> Integers.multiply(this.context, type, policy, left, right));
                    }
                    if (right == 0L) {
                        assertThat(trap(() -> Integers.divide(this.context, type, left, right)).code())
                                .isSameAs(XiniRuntimeCodes.DIVISION_BY_ZERO);
                        assertThat(trap(() -> Integers.remainder(this.context, type, left, right)).code())
                                .isSameAs(XiniRuntimeCodes.DIVISION_BY_ZERO);
                    } else {
                        check(type, OverflowPolicy.TRAP, first.divide(second),
                                () -> Integers.divide(this.context, type, left, right));
                    }
                }
            }
        }
    }

    /**
     * Compares the operators of one type.
     *
     * @param checked the type as the checker knows it
     * @param type the type as the run time knows it
     */
    private void agreesOnOperators(@NotNull final CheckType checked, @NotNull final IntegerType type) {
        final UnitArithmetic units = UnitArithmetic.of(checked);

        assertThat(units.allows(UnaryOperator.NEGATE)).isEqualTo(type.isSigned());
        assertThat(units.wrapping()).isEqualTo(type.allowsWrapping());
        assertThat(units.result(BinaryOperator.ADD_WRAPPING, checked, checked) != null)
                .isEqualTo(type.allowsWrapping());
        assertThat(units.result(BinaryOperator.MULTIPLY_WRAPPING, checked, units.base()) != null)
                .isEqualTo(type.allowsWrapping());
        if (type.allowsWrapping()) {
            assertThat(Integers.add(this.context, type, OverflowPolicy.WRAP, 1L, 2L)).isEqualTo(3L);
        } else {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> Integers.add(this.context, type, OverflowPolicy.WRAP, 1L, 2L));
        }
        if (type.isSigned()) {
            assertThat(Integers.negate(this.context, type, OverflowPolicy.TRAP, 5L)).isEqualTo(-5L);
        } else {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> Integers.negate(this.context, type, OverflowPolicy.TRAP, 5L));
        }
    }

    /**
     * Returns the interesting carriers of a type.
     *
     * @param type the type
     * @return zero, the neighbours of zero and both bounds, as far as the type holds them
     */
    @NotNull
    private static List<Long> carriers(@NotNull final IntegerType type) {
        return List.of(0L, 1L, 2L, -1L, type.minCarrier(), type.minCarrier() + 1L, type.maxCarrier(),
                type.maxCarrier() - 1L).stream().filter(type::contains).distinct().toList();
    }

    /**
     * Compares one operation with its exact result.
     *
     * @param type the type
     * @param policy the overflow policy
     * @param exact the result without bounds
     * @param operation the operation
     */
    private static void check(@NotNull final IntegerType type, @NotNull final OverflowPolicy policy,
                              @NotNull final BigInteger exact, @NotNull final LongSupplier operation) {
        final BigInteger smallest = BigInteger.valueOf(type.minCarrier());
        final BigInteger largest = BigInteger.valueOf(type.maxCarrier());
        if (exact.compareTo(smallest) >= 0 && exact.compareTo(largest) <= 0) {
            assertThat(operation.getAsLong()).isEqualTo(exact.longValueExact());
            return;
        }
        switch (policy) {
            case TRAP -> assertThat(trap(operation).code()).isSameAs(XiniRuntimeCodes.INTEGER_OVERFLOW);
            case SATURATE -> assertThat(operation.getAsLong())
                    .isEqualTo(exact.signum() < 0 ? type.minCarrier() : type.maxCarrier());
            case WRAP -> assertThat(BigInteger.valueOf(operation.getAsLong()).subtract(exact).mod(RING))
                    .isEqualTo(BigInteger.ZERO);
        }
    }

    /**
     * Runs an operation that must trap.
     *
     * @param operation the operation
     * @return the trap
     */
    @NotNull
    private static XiniTrap trap(@NotNull final LongSupplier operation) {
        return catchThrowableOfType(XiniTrap.class, operation::getAsLong);
    }
}
