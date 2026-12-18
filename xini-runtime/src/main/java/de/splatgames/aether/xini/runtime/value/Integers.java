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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.determinism.GuestMath;
import de.splatgames.aether.nodes.runtime.determinism.OverflowPolicy;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements deterministic integer arithmetic for sized integers, duration, size and quantity counts.
 *
 * <p>Operands are canonical {@code long} carriers of the supplied type. Checked operations trap with {@code XINI3001},
 * wrapping operations retain the low bits, and saturating operations clamp to the nearest boundary. Size rejects every
 * wrapping operation. Division truncates toward zero, remainder has the dividend's sign, and shifts reject rather than
 * mask an out-of-range count.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=integerFamilies :
 * final IntegerType u8 = IntegerType.of(IntegerKind.U8);
 * final boolean fits = Integers.addFits(u8, 250L, 10L);
 * final long complemented = Integers.not(IntegerKind.U8, 0L);
 * final int unsignedOrder = Integers.compare(IntegerKind.U64, -1L, 1L);
 * return fits + " " + complemented + " " + unsignedOrder;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Operations are stateless and thread-safe. An execution context remains confined according to its own contract.
 * Arithmetic itself consumes no guest step and allocates no language unit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IntegerType
 */
public final class Integers {

    /**
     * Prevents construction of the operation container.
     *
     * @throws AssertionError always
     */
    private Integers() {
        throw new AssertionError("no instances");
    }

    /**
     * Adds two canonical carriers under an overflow policy.
     *
     * @param context active context used to capture a trap stack
     * @param type arithmetic domain
     * @param policy checked, wrapping or saturating policy
     * @param left left carrier
     * @param right right carrier
     * @return a canonical in-range result
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical or wrapping is forbidden
     * @throws XiniTrap with {@code XINI3001} when a checked sum is out of range
     */
    public static long add(@NotNull final ExecutionContext context, @NotNull final IntegerType type,
                           @NotNull final OverflowPolicy policy, final long left, final long right) {
        requireOperation(context, type, policy, left, right);
        requireWrapping(type, policy);
        if (type.kind() == IntegerKind.U64) {
            final long result = left + right;
            final boolean overflow = Long.compareUnsigned(result, left) < 0;
            return finishOverflow(context, type, policy, result, overflow, 1, "+");
        }
        if (type.kind().bits() < 64) {
            return finishExact(context, type, policy, left + right, "+");
        }
        final long result = left + right;
        final boolean machineOverflow = ((left ^ result) & (right ^ result)) < 0L;
        if (machineOverflow) {
            return finishSignedMachineOverflow(context, type, policy, left, right, result, "+", false);
        }
        return finishExact(context, type, policy, result, "+");
    }

    /**
     * Subtracts two canonical carriers under an overflow policy.
     *
     * @param context active context used to capture a trap stack
     * @param type arithmetic domain
     * @param policy checked, wrapping or saturating policy
     * @param left left carrier
     * @param right right carrier
     * @return a canonical in-range result
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical or wrapping is forbidden
     * @throws XiniTrap with {@code XINI3001} when a checked difference is out of range
     */
    public static long subtract(@NotNull final ExecutionContext context, @NotNull final IntegerType type,
                                @NotNull final OverflowPolicy policy, final long left, final long right) {
        requireOperation(context, type, policy, left, right);
        requireWrapping(type, policy);
        if (type.kind() == IntegerKind.U64) {
            final long result = left - right;
            final boolean overflow = Long.compareUnsigned(left, right) < 0;
            return finishOverflow(context, type, policy, result, overflow, -1, "-");
        }
        if (type.kind().bits() < 64) {
            return finishExact(context, type, policy, left - right, "-");
        }
        final long result = left - right;
        final boolean machineOverflow = ((left ^ right) & (left ^ result)) < 0L;
        if (machineOverflow) {
            return finishSignedMachineOverflow(context, type, policy, left, right, result, "-", true);
        }
        return finishExact(context, type, policy, result, "-");
    }

    /**
     * Multiplies two canonical carriers under an overflow policy.
     *
     * <p>For size and quantity multiplication the right carrier is the scalar multiplier and may be negative when its
     * kind is signed. A negative size result is outside the size domain.
     *
     * @param context active context used to capture a trap stack
     * @param type arithmetic domain
     * @param policy checked, wrapping or saturating policy
     * @param left left carrier
     * @param right right carrier
     * @return a canonical in-range result
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical or wrapping is forbidden
     * @throws XiniTrap with {@code XINI3001} when a checked product is out of range
     */
    public static long multiply(@NotNull final ExecutionContext context, @NotNull final IntegerType type,
                                @NotNull final OverflowPolicy policy, final long left, final long right) {
        requireOperation(context, type, policy, left, right);
        requireWrapping(type, policy);
        final IntegerKind kind = type.kind();
        if (kind == IntegerKind.U64) {
            final long result = left * right;
            final boolean overflow = Math.unsignedMultiplyHigh(left, right) != 0L;
            return finishOverflow(context, type, policy, result, overflow, 1, "*");
        }
        if (kind == IntegerKind.U32) {
            final long result = left * right;
            final boolean overflow = Long.compareUnsigned(result, type.maxCarrier()) > 0;
            return finishOverflow(context, type, policy, result, overflow, 1, "*");
        }
        if (kind.bits() < 64) {
            return finishExact(context, type, policy, left * right, "*");
        }
        final long result = left * right;
        final boolean machineOverflow = Math.multiplyHigh(left, right) != result >> 63;
        if (machineOverflow) {
            if (policy == OverflowPolicy.TRAP) {
                throw overflow(context, type, "*");
            }
            if (policy == OverflowPolicy.WRAP) {
                return result;
            }
            final long saturated = GuestMath.multiply(left, right, OverflowPolicy.SATURATE);
            return finishExact(context, type, OverflowPolicy.SATURATE, saturated, "*");
        }
        return finishExact(context, type, policy, result, "*");
    }

    /**
     * Negates a canonical carrier under an overflow policy.
     *
     * @param context active context used to capture a trap stack
     * @param type signed arithmetic domain
     * @param policy checked, wrapping or saturating policy
     * @param value carrier to negate
     * @return the canonical negation
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if the domain is unsigned, the carrier is not canonical or wrapping is forbidden
     * @throws XiniTrap with {@code XINI3001} when checked negation overflows
     */
    public static long negate(@NotNull final ExecutionContext context, @NotNull final IntegerType type,
                              @NotNull final OverflowPolicy policy, final long value) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(policy, "policy");
        requireCanonical(type.kind(), value, "value", type.name());
        requireSigned(type);
        requireWrapping(type, policy);
        if (value != type.minCarrier()) {
            return -value;
        }
        return switch (policy) {
            case TRAP -> throw overflow(context, type, "-");
            case WRAP -> type.minCarrier();
            case SATURATE -> type.maxCarrier();
        };
    }

    /**
     * Divides two canonical carriers with truncation toward zero.
     *
     * @param context active context used to capture a trap stack
     * @param type arithmetic domain
     * @param left dividend carrier
     * @param right divisor carrier
     * @return the canonical quotient
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     * @throws XiniTrap with {@code XINI3002} when {@code right} is zero, or {@code XINI3001} when the quotient is out
     *                  of range
     */
    public static long divide(@NotNull final ExecutionContext context, @NotNull final IntegerType type,
                              final long left, final long right) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(type, "type");
        requireCanonical(type.kind(), left, "left", type.name());
        requireCanonical(type.kind(), right, "right", type.name());
        if (right == 0L) {
            throw divisionByZero(context);
        }
        if (type.kind() == IntegerKind.U64) {
            return Long.divideUnsigned(left, right);
        }
        if (type.isSigned() && left == type.minCarrier() && right == -1L) {
            throw overflow(context, type, "/");
        }
        final long result = left / right;
        if (!type.contains(result)) {
            throw overflow(context, type, "/");
        }
        return result;
    }

    /**
     * Computes a truncating remainder of two canonical carriers.
     *
     * @param context active context used to capture a trap stack
     * @param type arithmetic domain
     * @param left dividend carrier
     * @param right divisor carrier
     * @return the canonical remainder
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     * @throws XiniTrap with {@code XINI3002} when {@code right} is zero
     */
    public static long remainder(@NotNull final ExecutionContext context, @NotNull final IntegerType type,
                                 final long left, final long right) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(type, "type");
        requireCanonical(type.kind(), left, "left", type.name());
        requireCanonical(type.kind(), right, "right", type.name());
        if (right == 0L) {
            throw divisionByZero(context);
        }
        return type.kind() == IntegerKind.U64
                ? Long.remainderUnsigned(left, right)
                : left % right;
    }

    /**
     * Shifts a canonical carrier left and discards bits beyond its width.
     *
     * @param context active context used to capture a trap stack
     * @param kind value kind
     * @param value canonical value carrier
     * @param countKind shift-count kind
     * @param count canonical shift-count carrier
     * @return the canonical shifted value
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if a carrier is not canonical
     * @throws XiniTrap with {@code XINI3003} when the count is negative or at least the value width
     */
    public static long shiftLeft(@NotNull final ExecutionContext context, @NotNull final IntegerKind kind,
                                 final long value, @NotNull final IntegerKind countKind, final long count) {
        requireShift(context, kind, value, countKind, count);
        return kind.canonical(value << (int) count);
    }

    /**
     * Shifts a canonical carrier right, extending the sign of signed kinds and zero-extending unsigned kinds.
     *
     * @param context active context used to capture a trap stack
     * @param kind value kind
     * @param value canonical value carrier
     * @param countKind shift-count kind
     * @param count canonical shift-count carrier
     * @return the canonical shifted value
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if a carrier is not canonical
     * @throws XiniTrap with {@code XINI3003} when the count is negative or at least the value width
     */
    public static long shiftRight(@NotNull final ExecutionContext context, @NotNull final IntegerKind kind,
                                  final long value, @NotNull final IntegerKind countKind, final long count) {
        requireShift(context, kind, value, countKind, count);
        final long result = kind.isSigned() ? value >> (int) count : value >>> (int) count;
        return kind.canonical(result);
    }

    /**
     * Computes bitwise conjunction on canonical carriers.
     *
     * @param kind operand kind
     * @param left left carrier
     * @param right right carrier
     * @return the canonical conjunction
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static long and(@NotNull final IntegerKind kind, final long left, final long right) {
        requirePair(kind, left, right);
        return left & right;
    }

    /**
     * Computes bitwise disjunction on canonical carriers.
     *
     * @param kind operand kind
     * @param left left carrier
     * @param right right carrier
     * @return the canonical disjunction
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static long or(@NotNull final IntegerKind kind, final long left, final long right) {
        requirePair(kind, left, right);
        return left | right;
    }

    /**
     * Computes bitwise exclusive disjunction on canonical carriers.
     *
     * @param kind operand kind
     * @param left left carrier
     * @param right right carrier
     * @return the canonical exclusive disjunction
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static long xor(@NotNull final IntegerKind kind, final long left, final long right) {
        requirePair(kind, left, right);
        return left ^ right;
    }

    /**
     * Computes bitwise complement on a canonical carrier.
     *
     * @param kind operand kind
     * @param value carrier
     * @return the canonical complement
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical
     */
    public static long not(@NotNull final IntegerKind kind, final long value) {
        Objects.requireNonNull(kind, "kind");
        requireCanonical(kind, value, "value", kind.type().name());
        return kind.canonical(~value);
    }

    /**
     * Compares canonical carriers under signed or unsigned semantics.
     *
     * @param kind operand kind
     * @param left left carrier
     * @param right right carrier
     * @return a negative integer, zero or a positive integer
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static int compare(@NotNull final IntegerKind kind, final long left, final long right) {
        requirePair(kind, left, right);
        return kind == IntegerKind.U64 ? Long.compareUnsigned(left, right) : Long.compare(left, right);
    }

    /**
     * Reports whether checked addition can return a value.
     *
     * @param type arithmetic domain
     * @param left left carrier
     * @param right right carrier
     * @return {@code true} when the exact sum is in range
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static boolean addFits(@NotNull final IntegerType type, final long left, final long right) {
        requireFitOperands(type, left, right);
        if (type.kind() == IntegerKind.U64) {
            final long result = left + right;
            return Long.compareUnsigned(result, left) >= 0;
        }
        if (type.kind().bits() < 64) {
            return type.contains(left + right);
        }
        final long result = left + right;
        return ((left ^ result) & (right ^ result)) >= 0L && type.contains(result);
    }

    /**
     * Reports whether checked subtraction can return a value.
     *
     * @param type arithmetic domain
     * @param left left carrier
     * @param right right carrier
     * @return {@code true} when the exact difference is in range
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static boolean subtractFits(@NotNull final IntegerType type, final long left, final long right) {
        requireFitOperands(type, left, right);
        if (type.kind() == IntegerKind.U64) {
            return Long.compareUnsigned(left, right) >= 0;
        }
        if (type.kind().bits() < 64) {
            return type.contains(left - right);
        }
        final long result = left - right;
        return ((left ^ right) & (left ^ result)) >= 0L && type.contains(result);
    }

    /**
     * Reports whether checked multiplication can return a value.
     *
     * @param type arithmetic domain
     * @param left left carrier
     * @param right right carrier
     * @return {@code true} when the exact product is in range
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static boolean multiplyFits(@NotNull final IntegerType type, final long left, final long right) {
        requireFitOperands(type, left, right);
        final IntegerKind kind = type.kind();
        if (kind == IntegerKind.U64) {
            return Math.unsignedMultiplyHigh(left, right) == 0L;
        }
        final long result = left * right;
        if (kind == IntegerKind.U32) {
            return Long.compareUnsigned(result, type.maxCarrier()) <= 0;
        }
        if (kind.bits() < 64) {
            return type.contains(result);
        }
        return Math.multiplyHigh(left, right) == result >> 63 && type.contains(result);
    }

    /**
     * Reports whether checked negation can return a value.
     *
     * @param type signed arithmetic domain
     * @param value carrier to negate
     * @return {@code true} unless the value is the domain minimum
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if the domain is unsigned or the carrier is not canonical
     */
    public static boolean negateFits(@NotNull final IntegerType type, final long value) {
        Objects.requireNonNull(type, "type");
        requireCanonical(type.kind(), value, "value", type.name());
        requireSigned(type);
        return value != type.minCarrier();
    }

    /**
     * Reports whether checked division can return a value.
     *
     * @param type arithmetic domain
     * @param left dividend carrier
     * @param right divisor carrier
     * @return {@code true} when the divisor is nonzero and the quotient is in range
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static boolean divideFits(@NotNull final IntegerType type, final long left, final long right) {
        requireFitOperands(type, left, right);
        if (right == 0L) {
            return false;
        }
        if (type.kind() == IntegerKind.U64) {
            return true;
        }
        if (type.isSigned() && left == type.minCarrier() && right == -1L) {
            return false;
        }
        return type.contains(left / right);
    }

    /**
     * Reports whether remainder can return a value.
     *
     * @param type arithmetic domain
     * @param left dividend carrier
     * @param right divisor carrier
     * @return {@code true} exactly when the divisor is nonzero
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static boolean remainderFits(@NotNull final IntegerType type, final long left, final long right) {
        requireFitOperands(type, left, right);
        return right != 0L;
    }

    /**
     * Reports whether a canonical shift count lies inside a value width.
     *
     * @param kind value kind
     * @param countKind shift-count kind
     * @param count canonical shift-count carrier
     * @return {@code true} for counts from zero through width minus one
     * @throws NullPointerException if a kind is {@code null}
     * @throws IllegalArgumentException if {@code count} is not canonical
     */
    public static boolean shiftFits(@NotNull final IntegerKind kind, @NotNull final IntegerKind countKind,
                                    final long count) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(countKind, "countKind");
        requireCanonical(countKind, count, "count", countKind.type().name());
        if (countKind.isSigned() && count < 0L) {
            return false;
        }
        return Long.compareUnsigned(count, kind.bits()) < 0;
    }

    /**
     * Builds an integer-overflow trap without throwing it.
     *
     * @param context active context whose guest stack is captured
     * @param type arithmetic domain named by the trap
     * @param operator operator or built-in name
     * @return a new stackless {@code XINI3001} trap
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static XiniTrap overflow(@NotNull final ExecutionContext context, @NotNull final IntegerType type,
                                    @NotNull final String operator) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(operator, "operator");
        return XiniTrap.of(context, XiniRuntimeCodes.INTEGER_OVERFLOW,
                Arg.type("type", type.name()), Arg.code("op", operator));
    }

    /**
     * Builds a division-by-zero trap without throwing it.
     *
     * @param context active context whose guest stack is captured
     * @return a new stackless {@code XINI3002} trap
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static XiniTrap divisionByZero(@NotNull final ExecutionContext context) {
        Objects.requireNonNull(context, "context");
        return XiniTrap.of(context, XiniRuntimeCodes.DIVISION_BY_ZERO);
    }

    /**
     * Validates references and two canonical operands.
     *
     * @param context active context
     * @param type arithmetic domain
     * @param policy overflow policy
     * @param left left operand
     * @param right right operand
     * @throws NullPointerException if a reference is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    private static void requireOperation(@NotNull final ExecutionContext context, @NotNull final IntegerType type,
                                         @NotNull final OverflowPolicy policy, final long left, final long right) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(policy, "policy");
        requireFitOperands(type, left, right);
    }

    /**
     * Validates two canonical operands for a predicate.
     *
     * @param type arithmetic domain
     * @param left left operand
     * @param right right operand
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    private static void requireFitOperands(@NotNull final IntegerType type, final long left, final long right) {
        Objects.requireNonNull(type, "type");
        requireCanonical(type.kind(), left, "left", type.name());
        requireCanonical(type.kind(), right, "right", type.name());
    }

    /**
     * Rejects a non-canonical operand without printing the value.
     *
     * @param kind required carrier kind
     * @param value candidate carrier
     * @param parameter parameter name
     * @param typeName diagnostic type name
     * @throws IllegalArgumentException if {@code value} is not canonical
     */
    private static void requireCanonical(@NotNull final IntegerKind kind, final long value,
                                         @NotNull final String parameter, @NotNull final String typeName) {
        if (!kind.isCanonical(value)) {
            throw new IllegalArgumentException(parameter + " is not a canonical carrier for " + typeName);
        }
    }

    /**
     * Rejects wrapping on domains that do not define it.
     *
     * @param type arithmetic domain
     * @param policy requested policy
     * @throws IllegalArgumentException if wrapping is requested for size
     */
    private static void requireWrapping(@NotNull final IntegerType type, @NotNull final OverflowPolicy policy) {
        if (policy == OverflowPolicy.WRAP && !type.allowsWrapping()) {
            throw new IllegalArgumentException("wrapping arithmetic is not defined for " + type.name());
        }
    }

    /**
     * Rejects unary negation on an unsigned domain.
     *
     * @param type arithmetic domain
     * @throws IllegalArgumentException if unary negation is not defined
     */
    private static void requireSigned(@NotNull final IntegerType type) {
        if (!type.isSigned()) {
            throw new IllegalArgumentException("unary negation is not defined for " + type.name());
        }
    }

    /**
     * Applies policy to a mathematically exact signed-long result.
     *
     * @param context active context
     * @param type arithmetic domain
     * @param policy overflow policy
     * @param result exact result
     * @param operator diagnostic operator
     * @return the accepted, wrapped or saturated result
     * @throws XiniTrap when checked arithmetic is out of range
     */
    private static long finishExact(@NotNull final ExecutionContext context, @NotNull final IntegerType type,
                                    @NotNull final OverflowPolicy policy, final long result,
                                    @NotNull final String operator) {
        if (type.contains(result)) {
            return result;
        }
        if (policy == OverflowPolicy.TRAP) {
            throw overflow(context, type, operator);
        }
        if (policy == OverflowPolicy.WRAP) {
            return type.kind().canonical(result);
        }
        return compareCarrier(type.kind(), result, type.minCarrier()) < 0
                ? type.minCarrier() : type.maxCarrier();
    }

    /**
     * Applies policy to an unsigned operation with a separately detected overflow direction.
     *
     * @param context active context
     * @param type arithmetic domain
     * @param policy overflow policy
     * @param result wrapped result
     * @param overflow whether the mathematical result is out of range
     * @param direction negative for lower-bound overflow, positive for upper-bound overflow
     * @param operator diagnostic operator
     * @return the accepted, wrapped or saturated result
     * @throws XiniTrap when checked arithmetic overflows
     */
    private static long finishOverflow(@NotNull final ExecutionContext context, @NotNull final IntegerType type,
                                       @NotNull final OverflowPolicy policy, final long result, final boolean overflow,
                                       final int direction, @NotNull final String operator) {
        if (!overflow) {
            return type.kind().canonical(result);
        }
        return switch (policy) {
            case TRAP -> throw overflow(context, type, operator);
            case WRAP -> type.kind().canonical(result);
            case SATURATE -> direction < 0 ? type.minCarrier() : type.maxCarrier();
        };
    }

    /**
     * Applies policy to a signed 64-bit machine overflow.
     *
     * @param context active context
     * @param type arithmetic domain
     * @param policy overflow policy
     * @param left left operand
     * @param right right operand
     * @param wrapped wrapped result
     * @param operator diagnostic operator
     * @param subtraction whether the operation is subtraction rather than addition
     * @return the wrapped or saturated result
     * @throws XiniTrap under the checked policy
     */
    private static long finishSignedMachineOverflow(@NotNull final ExecutionContext context,
                                                    @NotNull final IntegerType type,
                                                    @NotNull final OverflowPolicy policy, final long left,
                                                    final long right, final long wrapped,
                                                    @NotNull final String operator, final boolean subtraction) {
        if (policy == OverflowPolicy.TRAP) {
            throw overflow(context, type, operator);
        }
        if (policy == OverflowPolicy.WRAP) {
            return wrapped;
        }
        final long saturated = subtraction
                ? GuestMath.subtract(left, right, OverflowPolicy.SATURATE)
                : GuestMath.add(left, right, OverflowPolicy.SATURATE);
        return finishExact(context, type, OverflowPolicy.SATURATE, saturated, operator);
    }

    /**
     * Validates operands and either accepts or traps a shift count.
     *
     * @param context active context
     * @param kind value kind
     * @param value value carrier
     * @param countKind count kind
     * @param count count carrier
     * @throws NullPointerException if a reference is {@code null}
     * @throws IllegalArgumentException if a carrier is not canonical
     * @throws XiniTrap if the count is outside the value width
     */
    private static void requireShift(@NotNull final ExecutionContext context, @NotNull final IntegerKind kind,
                                     final long value, @NotNull final IntegerKind countKind, final long count) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(countKind, "countKind");
        requireCanonical(kind, value, "value", kind.type().name());
        if (!shiftFits(kind, countKind, count)) {
            final Arg countArgument = countKind == IntegerKind.U64 && count < 0L
                    ? Arg.text("count", countKind.toText(count)) : Arg.number("count", count);
            throw XiniTrap.of(context, XiniRuntimeCodes.SHIFT_OUT_OF_RANGE,
                    countArgument, Arg.type("type", kind.type().name()));
        }
    }

    /**
     * Validates two canonical carriers of one kind.
     *
     * @param kind operand kind
     * @param left left carrier
     * @param right right carrier
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if a carrier is not canonical
     */
    private static void requirePair(@NotNull final IntegerKind kind, final long left, final long right) {
        Objects.requireNonNull(kind, "kind");
        requireCanonical(kind, left, "left", kind.type().name());
        requireCanonical(kind, right, "right", kind.type().name());
    }

    /**
     * Compares carriers under one signedness.
     *
     * @param kind carrier kind
     * @param left left carrier
     * @param right right carrier
     * @return comparison result
     */
    private static int compareCarrier(@NotNull final IntegerKind kind, final long left, final long right) {
        return kind == IntegerKind.U64 ? Long.compareUnsigned(left, right) : Long.compare(left, right);
    }
}
