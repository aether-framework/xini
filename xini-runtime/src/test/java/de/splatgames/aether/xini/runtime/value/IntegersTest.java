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
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.LongSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies checked, wrapping and saturating integer operations at every width boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IntegersTest {

    @Test
    @DisplayName("narrow addition and subtraction follow all three overflow policies")
    void computesNarrowArithmetic() {
        final ExecutionContext context = ExecutionContext.create();
        final IntegerType u8 = IntegerType.of(IntegerKind.U8);
        final IntegerType i8 = IntegerType.of(IntegerKind.I8);
        final XiniTrap addition = trap(() -> Integers.add(context, u8, OverflowPolicy.TRAP, 250L, 10L));
        final XiniTrap subtraction = trap(() -> Integers.subtract(context, u8, OverflowPolicy.TRAP, 0L, 1L));

        assertAll(
                () -> assertThat(addition.code()).isSameAs(XiniRuntimeCodes.INTEGER_OVERFLOW),
                () -> assertThat(addition.trapMessage().toPlainString()).isEqualTo("`u8` overflow in `+`"),
                () -> assertThat(subtraction.code()).isSameAs(XiniRuntimeCodes.INTEGER_OVERFLOW),
                () -> assertThat(Integers.add(context, u8, OverflowPolicy.WRAP, 250L, 10L)).isEqualTo(4L),
                () -> assertThat(Integers.add(context, u8, OverflowPolicy.SATURATE, 250L, 10L)).isEqualTo(255L),
                () -> assertThat(Integers.subtract(context, u8, OverflowPolicy.WRAP, 0L, 1L)).isEqualTo(255L),
                () -> assertThat(Integers.subtract(context, u8, OverflowPolicy.SATURATE, 0L, 1L)).isZero(),
                () -> assertThat(Integers.add(context, i8, OverflowPolicy.WRAP, 127L, 1L)).isEqualTo(-128L),
                () -> assertThat(Integers.subtract(context, i8, OverflowPolicy.WRAP, -128L, 1L)).isEqualTo(127L));
    }

    @Test
    @DisplayName("wide multiplication detects signed and unsigned high bits")
    void computesWideMultiplication() {
        final ExecutionContext context = ExecutionContext.create();
        final IntegerType u32 = IntegerType.of(IntegerKind.U32);
        final IntegerType i64 = IntegerType.of(IntegerKind.I64);
        final IntegerType u64 = IntegerType.of(IntegerKind.U64);

        assertAll(
                () -> assertThat(trap(() -> Integers.multiply(context, u32, OverflowPolicy.TRAP,
                        0xFFFF_FFFFL, 0xFFFF_FFFFL)).code()).isSameAs(XiniRuntimeCodes.INTEGER_OVERFLOW),
                () -> assertThat(Integers.multiply(context, u32, OverflowPolicy.WRAP,
                        0xFFFF_FFFFL, 0xFFFF_FFFFL)).isEqualTo(1L),
                () -> assertThat(Integers.multiply(context, u32, OverflowPolicy.SATURATE,
                        0xFFFF_FFFFL, 0xFFFF_FFFFL)).isEqualTo(0xFFFF_FFFFL),
                () -> assertThat(Integers.multiply(context, i64, OverflowPolicy.WRAP,
                        Long.MIN_VALUE, -1L)).isEqualTo(Long.MIN_VALUE),
                () -> assertThat(Integers.multiply(context, i64, OverflowPolicy.SATURATE,
                        Long.MIN_VALUE, -1L)).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(Integers.multiply(context, u64, OverflowPolicy.WRAP,
                        1L << 32, 1L << 32)).isZero(),
                () -> assertThat(Integers.multiply(context, u64, OverflowPolicy.WRAP, -1L, -1L)).isEqualTo(1L));
    }

    @Test
    @DisplayName("unsigned 64-bit addition and subtraction use carries and borrows")
    void computesUnsignedWideAddSubtract() {
        final ExecutionContext context = ExecutionContext.create();
        final IntegerType u64 = IntegerType.of(IntegerKind.U64);

        assertAll(
                () -> assertThat(trap(() -> Integers.add(context, u64, OverflowPolicy.TRAP, -1L, 1L)).code())
                        .isSameAs(XiniRuntimeCodes.INTEGER_OVERFLOW),
                () -> assertThat(Integers.add(context, u64, OverflowPolicy.WRAP, -1L, 1L)).isZero(),
                () -> assertThat(Integers.add(context, u64, OverflowPolicy.SATURATE, -1L, 1L)).isEqualTo(-1L),
                () -> assertThat(Integers.subtract(context, u64, OverflowPolicy.WRAP, 0L, 1L)).isEqualTo(-1L),
                () -> assertThat(Integers.subtract(context, u64, OverflowPolicy.SATURATE, 0L, 1L)).isZero());
    }

    @Test
    @DisplayName("size arithmetic clamps at zero and rejects wrapping and negation")
    void enforcesSizeDomain() {
        final ExecutionContext context = ExecutionContext.create();

        assertAll(
                () -> assertThat(trap(() -> Integers.subtract(context, IntegerType.SIZE, OverflowPolicy.TRAP,
                        1_000L, 2_000L)).trapMessage().toPlainString()).isEqualTo("`size` overflow in `-`"),
                () -> assertThat(Integers.subtract(context, IntegerType.SIZE, OverflowPolicy.SATURATE,
                        1_000L, 2_000L)).isZero(),
                () -> assertThat(trap(() -> Integers.multiply(context, IntegerType.SIZE, OverflowPolicy.TRAP,
                        5L, -1L)).code()).isSameAs(XiniRuntimeCodes.INTEGER_OVERFLOW),
                () -> assertThat(Integers.multiply(context, IntegerType.SIZE, OverflowPolicy.SATURATE,
                        5L, -1L)).isZero(),
                () -> assertThat(Integers.multiplyFits(IntegerType.SIZE, 5L, -1L)).isFalse(),
                () -> assertThat(Integers.add(context, IntegerType.SIZE, OverflowPolicy.SATURATE,
                        Long.MAX_VALUE, 1L)).isEqualTo(Long.MAX_VALUE),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Integers.add(
                        context, IntegerType.SIZE, OverflowPolicy.WRAP, 1L, 1L)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Integers.negate(
                        context, IntegerType.SIZE, OverflowPolicy.TRAP, 1L)));
    }

    @Test
    @DisplayName("division remainder and fit predicates share exact edge conditions")
    void computesDivisionAndRemainder() {
        final ExecutionContext context = ExecutionContext.create();
        final IntegerType i8 = IntegerType.of(IntegerKind.I8);
        final IntegerType i64 = IntegerType.of(IntegerKind.I64);
        final IntegerType u64 = IntegerType.of(IntegerKind.U64);

        assertAll(
                () -> assertThat(trap(() -> Integers.divide(context, i64, 7L, 0L)).code())
                        .isSameAs(XiniRuntimeCodes.DIVISION_BY_ZERO),
                () -> assertThat(trap(() -> Integers.remainder(context, i64, 7L, 0L))
                        .trapMessage().toPlainString()).isEqualTo("division by zero"),
                () -> assertThat(trap(() -> Integers.divide(context, i8, -128L, -1L)).code())
                        .isSameAs(XiniRuntimeCodes.INTEGER_OVERFLOW),
                () -> assertThat(Integers.remainder(context, i64, Long.MIN_VALUE, -1L)).isZero(),
                () -> assertThat(Integers.divide(context, i64, -7L, 2L)).isEqualTo(-3L),
                () -> assertThat(Integers.remainder(context, i64, -7L, 2L)).isEqualTo(-1L),
                () -> assertThat(Integers.divide(context, u64, -1L, 2L)).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(Integers.remainder(context, u64, -1L, 10L)).isEqualTo(5L),
                () -> assertThat(Integers.divide(context, IntegerType.SIZE, 0L, -1L)).isZero(),
                () -> assertThat(Integers.divideFits(IntegerType.SIZE, 0L, -1L)).isTrue(),
                () -> assertThat(Integers.divideFits(i8, -128L, -1L)).isFalse(),
                () -> assertThat(Integers.remainderFits(i64, Long.MIN_VALUE, -1L)).isTrue());
    }

    @Test
    @DisplayName("shifts reject counts instead of masking and preserve signedness")
    void computesShifts() {
        final ExecutionContext context = ExecutionContext.create();

        assertAll(
                () -> assertThat(Integers.shiftLeft(context, IntegerKind.I32, 1L, IntegerKind.I32, 31L))
                        .isEqualTo(Integer.MIN_VALUE),
                () -> assertThat(trap(() -> Integers.shiftLeft(
                        context, IntegerKind.I32, 1L, IntegerKind.I32, 40L)).code())
                        .isSameAs(XiniRuntimeCodes.SHIFT_OUT_OF_RANGE),
                () -> assertThat(Integers.shiftLeft(context, IntegerKind.U8, 255L, IntegerKind.I32, 1L))
                        .isEqualTo(254L),
                () -> assertThat(Integers.shiftRight(context, IntegerKind.I8, -128L, IntegerKind.I32, 7L))
                        .isEqualTo(-1L),
                () -> assertThat(Integers.shiftRight(context, IntegerKind.U8, 128L, IntegerKind.I32, 7L))
                        .isEqualTo(1L),
                () -> assertThat(Integers.shiftRight(context, IntegerKind.U64, -1L, IntegerKind.I32, 63L))
                        .isEqualTo(1L),
                () -> assertThat(trap(() -> Integers.shiftLeft(
                        context, IntegerKind.I8, 1L, IntegerKind.U64, -1L)).trapMessage().toPlainString())
                        .isEqualTo("shift count 18446744073709551615 out of range for `i8`"));
    }

    @Test
    @DisplayName("bitwise and comparison operations retain canonical carriers")
    void computesBitwiseOperations() {
        assertAll(
                () -> assertThat(Integers.not(IntegerKind.U8, 0L)).isEqualTo(255L),
                () -> assertThat(Integers.not(IntegerKind.I8, 0L)).isEqualTo(-1L),
                () -> assertThat(Integers.not(IntegerKind.U32, 0L)).isEqualTo(0xFFFF_FFFFL),
                () -> assertThat(Integers.not(IntegerKind.U64, 0L)).isEqualTo(-1L),
                () -> assertThat(Integers.and(IntegerKind.U8, 0xF0L, 0x0FL)).isZero(),
                () -> assertThat(Integers.or(IntegerKind.U8, 0xF0L, 0x0FL)).isEqualTo(255L),
                () -> assertThat(Integers.xor(IntegerKind.U8, 0xF0L, 0x0FL)).isEqualTo(255L),
                () -> assertThat(Integers.compare(IntegerKind.U64, -1L, 1L)).isPositive(),
                () -> assertThat(Integers.compare(IntegerKind.I64, -1L, 1L)).isNegative());
    }

    @Test
    @DisplayName("non-canonical operands are API misuse")
    void rejectsNonCanonicalOperands() {
        final ExecutionContext context = ExecutionContext.create();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Integers.add(context,
                        IntegerType.of(IntegerKind.U8), OverflowPolicy.TRAP, 256L, 0L)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Integers.not(IntegerKind.I8, 128L)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Integers.compare(
                        IntegerKind.U32, -1L, 0L)));
    }

    @Test
    @DisplayName("reference arguments reject null and arithmetic traps retain the active guest frame")
    void validatesReferencesAndCapturesGuestStack() {
        final ExecutionContext context = ExecutionContext.create();
        final IntegerType type = IntegerType.of(IntegerKind.I32);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                        Integers.add(null, type, OverflowPolicy.TRAP, 1L, 2L)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        Integers.add(context, null, OverflowPolicy.TRAP, 1L, 2L)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        Integers.add(context, type, null, 1L, 2L)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        Integers.shiftLeft(context, null, 1L, IntegerKind.I32, 1L)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        Integers.shiftLeft(context, IntegerKind.I32, 1L, null, 1L)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        Integers.overflow(context, type, null)));

        final XiniTrap trapped = trap(() -> Integers.add(
                context, type, OverflowPolicy.TRAP, Integer.MAX_VALUE, 1L));
        assertThat(trapped.guestStack().frames())
                .extracting(frame -> frame.functionName())
                .containsExactly("<main>");
    }

    @Test
    @DisplayName("seeded arithmetic for every integer domain agrees with an exact BigInteger oracle")
    void matchesBigIntegerOracle() {
        final Random random = new Random(0x58A1_0D2EL);
        final ExecutionContext context = ExecutionContext.create();
        final IntegerKind[] countKinds = IntegerKind.values();
        for (final IntegerType type : arithmeticTypes()) {
            for (int sample = 0; sample < 20_000; sample++) {
                final long left = randomCarrier(type, random, sample);
                final long right = randomCarrier(type, random, sample + 3);
                final BigInteger leftExact = exact(type.kind(), left);
                final BigInteger rightExact = exact(type.kind(), right);
                checkBinaryPolicies(context, type, left, right, leftExact.add(rightExact), "+");
                checkBinaryPolicies(context, type, left, right, leftExact.subtract(rightExact), "-");
                checkBinaryPolicies(context, type, left, right, leftExact.multiply(rightExact), "*");
                assertThat(Integers.addFits(type, left, right))
                        .as(type.name() + " add fits sample " + sample)
                        .isEqualTo(inRange(type, leftExact.add(rightExact)));
                assertThat(Integers.subtractFits(type, left, right))
                        .as(type.name() + " subtract fits sample " + sample)
                        .isEqualTo(inRange(type, leftExact.subtract(rightExact)));
                assertThat(Integers.multiplyFits(type, left, right))
                        .as(type.name() + " multiply fits sample " + sample)
                        .isEqualTo(inRange(type, leftExact.multiply(rightExact)));
                checkDivision(context, type, left, right, leftExact, rightExact, sample);
                if (type.isSigned()) {
                    final BigInteger negated = leftExact.negate();
                    for (final OverflowPolicy policy : OverflowPolicy.values()) {
                        checkPolicy(type, policy, negated,
                                () -> Integers.negate(context, type, policy, left),
                                type.name() + " negate " + policy + " sample " + sample);
                    }
                    assertThat(Integers.negateFits(type, left))
                            .as(type.name() + " negate fits sample " + sample)
                            .isEqualTo(inRange(type, negated));
                }
                final IntegerKind countKind = countKinds[sample % countKinds.length];
                checkShift(context, type.kind(), left, countKind, shiftCount(type.kind(), countKind, random, sample),
                        sample);
            }
        }
    }

    /**
     * Returns every integer arithmetic domain exercised by the oracle.
     *
     * @return the eight sized types, size, duration and quantities over every arithmetic implementation path
     */
    @NotNull
    private static List<IntegerType> arithmeticTypes() {
        final List<IntegerType> result = new ArrayList<>();
        for (final IntegerKind kind : IntegerKind.values()) {
            result.add(IntegerType.of(kind));
        }
        result.add(IntegerType.SIZE);
        result.add(IntegerType.DURATION);
        result.add(quantityType("SignedByte", IntegerKind.I8));
        result.add(quantityType("SignedCount", IntegerKind.I32));
        result.add(quantityType("Ticks", IntegerKind.I64));
        result.add(quantityType("Packets", IntegerKind.U16));
        result.add(quantityType("UnsignedCount", IntegerKind.U32));
        result.add(quantityType("UnsignedWide", IntegerKind.U64));
        return List.copyOf(result);
    }

    /**
     * Creates one nominal quantity arithmetic domain for the selected carrier width.
     *
     * @param name nominal quantity name
     * @param kind base integer width
     * @return the corresponding integer arithmetic type
     */
    @NotNull
    private static IntegerType quantityType(@NotNull final String name, @NotNull final IntegerKind kind) {
        final XiniType quantity = XiniType.quantity(name, kind.type(), List.of(XiniUnit.of("unit", 1L)));
        return IntegerType.of(quantity);
    }

    /**
     * Checks addition, subtraction or multiplication under every legal overflow policy.
     *
     * @param context active execution context
     * @param type arithmetic domain
     * @param left left carrier
     * @param right right carrier
     * @param exact exact mathematical result
     * @param operator operator under test
     */
    private static void checkBinaryPolicies(@NotNull final ExecutionContext context,
                                            @NotNull final IntegerType type, final long left, final long right,
                                            @NotNull final BigInteger exact, @NotNull final String operator) {
        for (final OverflowPolicy policy : OverflowPolicy.values()) {
            if (policy == OverflowPolicy.WRAP && !type.allowsWrapping()) {
                continue;
            }
            final LongSupplier operation = switch (operator) {
                case "+" -> () -> Integers.add(context, type, policy, left, right);
                case "-" -> () -> Integers.subtract(context, type, policy, left, right);
                case "*" -> () -> Integers.multiply(context, type, policy, left, right);
                default -> throw new AssertionError("unknown test operator");
            };
            checkPolicy(type, policy, exact, operation,
                    type.name() + ' ' + operator + ' ' + policy);
        }
    }

    /**
     * Checks one arithmetic result under one overflow policy.
     *
     * @param type arithmetic domain
     * @param policy overflow policy
     * @param exact exact mathematical result
     * @param operation operation under test
     * @param label assertion label
     */
    private static void checkPolicy(@NotNull final IntegerType type, @NotNull final OverflowPolicy policy,
                                    @NotNull final BigInteger exact, @NotNull final LongSupplier operation,
                                    @NotNull final String label) {
        if (!inRange(type, exact) && policy == OverflowPolicy.TRAP) {
            assertThat(trap(() -> assertThat(operation.getAsLong()).isZero()).code())
                    .as(label)
                    .isSameAs(XiniRuntimeCodes.INTEGER_OVERFLOW);
            return;
        }
        assertThat(operation.getAsLong())
                .as(label)
                .isEqualTo(expected(type, exact, policy));
    }

    /**
     * Checks division, remainder and their fit predicates against exact integer operations.
     *
     * @param context active execution context
     * @param type arithmetic domain
     * @param left left carrier
     * @param right right carrier
     * @param leftExact exact left value
     * @param rightExact exact right value
     * @param sample sample number for assertion labels
     */
    private static void checkDivision(@NotNull final ExecutionContext context, @NotNull final IntegerType type,
                                      final long left, final long right, @NotNull final BigInteger leftExact,
                                      @NotNull final BigInteger rightExact, final int sample) {
        final String label = type.name() + " division sample " + sample;
        if (rightExact.signum() == 0) {
            assertAll(
                    () -> assertThat(trap(() -> Integers.divide(context, type, left, right)).code())
                            .as(label).isSameAs(XiniRuntimeCodes.DIVISION_BY_ZERO),
                    () -> assertThat(trap(() -> Integers.remainder(context, type, left, right)).code())
                            .as(label).isSameAs(XiniRuntimeCodes.DIVISION_BY_ZERO),
                    () -> assertThat(Integers.divideFits(type, left, right)).as(label).isFalse(),
                    () -> assertThat(Integers.remainderFits(type, left, right)).as(label).isFalse());
            return;
        }
        final BigInteger quotient = leftExact.divide(rightExact);
        final BigInteger remainder = leftExact.remainder(rightExact);
        if (inRange(type, quotient)) {
            assertThat(Integers.divide(context, type, left, right)).as(label)
                    .isEqualTo(quotient.longValue());
        } else {
            assertThat(trap(() -> Integers.divide(context, type, left, right)).code())
                    .as(label).isSameAs(XiniRuntimeCodes.INTEGER_OVERFLOW);
        }
        assertAll(
                () -> assertThat(Integers.divideFits(type, left, right)).as(label)
                        .isEqualTo(inRange(type, quotient)),
                () -> assertThat(Integers.remainder(context, type, left, right)).as(label)
                        .isEqualTo(remainder.longValue()),
                () -> assertThat(Integers.remainderFits(type, left, right)).as(label).isTrue());
    }

    /**
     * Checks left and right shifts for one generated count.
     *
     * @param context active execution context
     * @param kind shifted value kind
     * @param value shifted carrier
     * @param countKind shift-count carrier kind
     * @param count generated shift count
     * @param sample sample number for assertion labels
     */
    private static void checkShift(@NotNull final ExecutionContext context, @NotNull final IntegerKind kind,
                                   final long value, @NotNull final IntegerKind countKind, final long count,
                                   final int sample) {
        final boolean fits = (!countKind.isSigned() || count >= 0L)
                && Long.compareUnsigned(count, kind.bits()) < 0;
        final String label = kind.name() + " shift with " + countKind.name() + " sample " + sample;
        assertThat(Integers.shiftFits(kind, countKind, count)).as(label).isEqualTo(fits);
        if (!fits) {
            assertAll(
                    () -> assertThat(trap(() -> Integers.shiftLeft(
                            context, kind, value, countKind, count)).code())
                            .as(label).isSameAs(XiniRuntimeCodes.SHIFT_OUT_OF_RANGE),
                    () -> assertThat(trap(() -> Integers.shiftRight(
                            context, kind, value, countKind, count)).code())
                            .as(label).isSameAs(XiniRuntimeCodes.SHIFT_OUT_OF_RANGE));
            return;
        }
        final BigInteger exact = exact(kind, value);
        final long expectedLeft = kind.canonical(exact.shiftLeft((int) count).longValue());
        final long expectedRight = kind.canonical(exact.shiftRight((int) count).longValue());
        assertAll(
                () -> assertThat(Integers.shiftLeft(context, kind, value, countKind, count))
                        .as(label).isEqualTo(expectedLeft),
                () -> assertThat(Integers.shiftRight(context, kind, value, countKind, count))
                        .as(label).isEqualTo(expectedRight));
    }

    /**
     * Returns a deterministic mixture of domain boundaries and random carriers.
     *
     * @param type arithmetic domain
     * @param random seeded random source
     * @param sample sample index
     * @return one carrier inside the domain
     */
    private static long randomCarrier(@NotNull final IntegerType type, @NotNull final Random random,
                                      final int sample) {
        if ((sample & 1) == 0) {
            return switch (Math.floorMod(sample / 2, 7)) {
                case 0 -> type.minCarrier();
                case 1 -> type.minCarrier() + 1L;
                case 2 -> type.contains(-1L) ? -1L : type.minCarrier();
                case 3 -> 0L;
                case 4 -> type.contains(1L) ? 1L : type.minCarrier();
                case 5 -> type.maxCarrier() - 1L;
                default -> type.maxCarrier();
            };
        }
        if (type.equals(IntegerType.SIZE)) {
            return random.nextLong() & Long.MAX_VALUE;
        }
        return type.kind().canonical(random.nextLong());
    }

    /**
     * Returns a deterministic mixture of valid and invalid shift counts in a selected carrier kind.
     *
     * @param kind shifted value kind
     * @param countKind shift-count carrier kind
     * @param random seeded random source
     * @param sample sample index
     * @return canonical shift-count carrier
     */
    private static long shiftCount(@NotNull final IntegerKind kind, @NotNull final IntegerKind countKind,
                                   @NotNull final Random random, final int sample) {
        return switch (Math.floorMod(sample, 7)) {
            case 0 -> countKind.isSigned() ? -1L : countKind.maxCarrier();
            case 1 -> 0L;
            case 2 -> kind.bits() - 1L;
            case 3 -> kind.bits();
            case 4 -> kind.bits() + 1L;
            default -> countKind.canonical(random.nextLong());
        };
    }

    /**
     * Converts a canonical carrier to its exact mathematical integer.
     *
     * @param kind carrier kind
     * @param carrier canonical carrier
     * @return exact signed or unsigned value
     */
    @NotNull
    private static BigInteger exact(@NotNull final IntegerKind kind, final long carrier) {
        return kind.toBigInteger(carrier);
    }

    /**
     * Reports whether an exact result is inside an arithmetic domain.
     *
     * @param type arithmetic domain
     * @param exact exact result
     * @return whether the result lies between the domain boundaries
     */
    private static boolean inRange(@NotNull final IntegerType type, @NotNull final BigInteger exact) {
        return exact.compareTo(exact(type.kind(), type.minCarrier())) >= 0
                && exact.compareTo(exact(type.kind(), type.maxCarrier())) <= 0;
    }

    /**
     * Applies one overflow policy to an exact result.
     *
     * @param type arithmetic domain
     * @param exact exact result
     * @param policy overflow policy
     * @return expected carrier
     */
    private static long expected(@NotNull final IntegerType type, @NotNull final BigInteger exact,
                                 @NotNull final OverflowPolicy policy) {
        if (inRange(type, exact)) {
            return exact.longValue();
        }
        if (policy == OverflowPolicy.WRAP) {
            return type.kind().canonical(exact.longValue());
        }
        final BigInteger minimum = exact(type.kind(), type.minCarrier());
        return exact.compareTo(minimum) < 0 ? type.minCarrier() : type.maxCarrier();
    }

    /**
     * Executes an operation expected to raise a language trap.
     *
     * @param operation operation to execute
     * @return captured trap
     */
    @NotNull
    private static XiniTrap trap(@NotNull final Runnable operation) {
        return catchThrowableOfType(XiniTrap.class, operation::run);
    }
}
