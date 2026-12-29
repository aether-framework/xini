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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Identifies one sized integer carrier and defines its canonical {@code long} representation.
 *
 * <p>Signed carriers are sign-extended to 64 bits. Unsigned carriers narrower than 64 bits are zero-extended. A
 * {@link #U64} carrier stores the unsigned number as its 64-bit pattern, so negative Java values represent numbers from
 * 2<sup>63</sup> through 2<sup>64</sup> minus one. Conversion methods reject non-canonical carriers.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IntegerType
 */
public enum IntegerKind {
    /**
     * Signed 8-bit integers.
     */
    I8(8, true),
    /**
     * Signed 16-bit integers.
     */
    I16(16, true),
    /**
     * Signed 32-bit integers.
     */
    I32(32, true),
    /**
     * Signed 64-bit integers.
     */
    I64(64, true),
    /**
     * Unsigned 8-bit integers.
     */
    U8(8, false),
    /**
     * Unsigned 16-bit integers.
     */
    U16(16, false),
    /**
     * Unsigned 32-bit integers.
     */
    U32(32, false),
    /**
     * Unsigned 64-bit integers.
     */
    U64(64, false);

    /**
     * Width of the carrier in bits.
     */
    private final int bits;

    /**
     * Whether the represented integer is signed.
     */
    private final boolean signed;

    /**
     * Stores one fixed-width integer description.
     *
     * @param bits width in bits
     * @param signed whether the integer is signed
     */
    IntegerKind(final int bits, final boolean signed) {
        this.bits = bits;
        this.signed = signed;
    }

    /**
     * Returns the fixed width of the carrier.
     *
     * @return 8, 16, 32 or 64
     */
    @Contract(pure = true)
    public @Range(from = 8, to = 64) int bits() {
        return this.bits;
    }

    /**
     * Reports whether arithmetic and comparison use a signed interpretation.
     *
     * @return {@code true} for the four signed kinds
     */
    @Contract(pure = true)
    public boolean isSigned() {
        return this.signed;
    }

    /**
     * Returns the shared model type with the same width and signedness.
     *
     * @return the corresponding non-optional sized type
     */
    @NotNull
    @Contract(pure = true)
    public XiniType type() {
        return XiniType.sized(this.bits, this.signed);
    }

    /**
     * Finds the integer kind of a model type.
     *
     * <p>Only the eight exact, non-optional sized types match. Quantities, built-in duration and size, unbounded
     * integers and optional types return {@code null}.
     *
     * @param type the type to classify
     * @return the matching kind, or {@code null} when the type is not a sized integer
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static IntegerKind of(@NotNull final XiniType type) {
        Objects.requireNonNull(type, "type");
        for (final IntegerKind kind : values()) {
            if (kind.type().equals(type)) {
                return kind;
            }
        }
        return null;
    }

    /**
     * Returns the smallest canonical carrier.
     *
     * @return the signed minimum, or zero for an unsigned kind
     */
    @Contract(pure = true)
    public long minCarrier() {
        if (!this.signed) {
            return 0L;
        }
        return switch (this.bits) {
            case 8 -> Byte.MIN_VALUE;
            case 16 -> Short.MIN_VALUE;
            case 32 -> Integer.MIN_VALUE;
            default -> Long.MIN_VALUE;
        };
    }

    /**
     * Returns the largest canonical carrier.
     *
     * <p>{@link #U64} returns all one bits, represented by {@code -1L}.
     *
     * @return the inclusive carrier maximum
     */
    @Contract(pure = true)
    public long maxCarrier() {
        return switch (this) {
            case I8 -> Byte.MAX_VALUE;
            case I16 -> Short.MAX_VALUE;
            case I32 -> Integer.MAX_VALUE;
            case I64 -> Long.MAX_VALUE;
            case U8 -> 0xFFL;
            case U16 -> 0xFFFFL;
            case U32 -> 0xFFFF_FFFFL;
            case U64 -> -1L;
        };
    }

    /**
     * Converts a bit pattern to the kind's canonical carrier.
     *
     * <p>Narrow signed kinds sign-extend and narrow unsigned kinds zero-extend. Both 64-bit kinds preserve every bit.
     *
     * @param bits bit pattern whose low width bits are used
     * @return the canonical carrier
     */
    @Contract(pure = true)
    public long canonical(final long bits) {
        return switch (this) {
            case I8 -> (byte) bits;
            case I16 -> (short) bits;
            case I32 -> (int) bits;
            case I64, U64 -> bits;
            case U8 -> bits & 0xFFL;
            case U16 -> bits & 0xFFFFL;
            case U32 -> bits & 0xFFFF_FFFFL;
        };
    }

    /**
     * Reports whether a carrier already has the required extension.
     *
     * @param carrier the carrier to inspect
     * @return {@code true} when {@link #canonical(long)} leaves it unchanged
     */
    @Contract(pure = true)
    public boolean isCanonical(final long carrier) {
        return this.canonical(carrier) == carrier;
    }

    /**
     * Formats a canonical carrier as an exact decimal integer.
     *
     * @param carrier the canonical carrier
     * @return signed decimal text, or unsigned decimal text for {@link #U64}
     * @throws IllegalArgumentException if {@code carrier} is not canonical for the kind
     */
    @NotNull
    @Contract(pure = true)
    public String toText(final long carrier) {
        this.requireCanonical(carrier);
        return this == U64 ? Long.toUnsignedString(carrier) : Long.toString(carrier);
    }

    /**
     * Converts a canonical carrier to its exact mathematical integer.
     *
     * @param carrier the canonical carrier
     * @return the exact signed or unsigned value
     * @throws IllegalArgumentException if {@code carrier} is not canonical for the kind
     */
    @NotNull
    @Contract(pure = true)
    public BigInteger toBigInteger(final long carrier) {
        this.requireCanonical(carrier);
        if (this != U64 || carrier >= 0L) {
            return BigInteger.valueOf(carrier);
        }
        return BigInteger.valueOf(carrier & Long.MAX_VALUE).setBit(63);
    }

    /**
     * Rejects a non-canonical carrier without including its value in the exception.
     *
     * @param carrier the carrier to validate
     * @throws IllegalArgumentException if the carrier is not canonical
     */
    private void requireCanonical(final long carrier) {
        if (!this.isCanonical(carrier)) {
            throw new IllegalArgumentException("carrier is not canonical for " + this.type().name());
        }
    }
}
