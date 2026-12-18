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
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Defines the carrier kind, range and diagnostic name of one integer arithmetic domain.
 *
 * <p>The eight sized integer domains are shared. Duration uses the signed 64-bit range, size uses zero through
 * {@link Long#MAX_VALUE}, and a quantity uses the complete range of its sized base type while retaining its nominal
 * name. Size is the only domain that forbids wrapping arithmetic.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Integers
 */
public final class IntegerType {

    /**
     * Shared sized domains in {@link IntegerKind} declaration order.
     */
    @NotNull
    private static final IntegerType[] SIZED = createSized();

    /**
     * Signed nanosecond duration arithmetic.
     */
    @NotNull
    public static final IntegerType DURATION = new IntegerType(
            IntegerKind.I64, "duration", Long.MIN_VALUE, Long.MAX_VALUE, true);

    /**
     * Non-negative byte-size arithmetic.
     */
    @NotNull
    public static final IntegerType SIZE = new IntegerType(IntegerKind.I64, "size", 0L, Long.MAX_VALUE, false);

    /**
     * Canonical primitive carrier kind.
     */
    @NotNull
    private final IntegerKind kind;

    /**
     * Bounded diagnostic name.
     */
    @NotNull
    private final String name;

    /**
     * Inclusive minimum carrier.
     */
    private final long minimum;

    /**
     * Inclusive maximum carrier.
     */
    private final long maximum;

    /**
     * Whether wrapping arithmetic is legal.
     */
    private final boolean wrapping;

    /**
     * Cached deterministic structural hash.
     */
    private final int hash;

    /**
     * Stores one validated arithmetic domain.
     *
     * @param kind carrier kind
     * @param name diagnostic name
     * @param minimum inclusive minimum carrier
     * @param maximum inclusive maximum carrier
     * @param wrapping whether wrapping operations are legal
     * @throws NullPointerException if {@code kind} or {@code name} is {@code null}
     * @throws IllegalArgumentException if a bound is not canonical or the range is empty
     */
    private IntegerType(@NotNull final IntegerKind kind, @NotNull final String name, final long minimum,
                        final long maximum, final boolean wrapping) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.name = Objects.requireNonNull(name, "name");
        if (!kind.isCanonical(minimum) || !kind.isCanonical(maximum)
                || compareCarriers(kind, minimum, maximum) > 0) {
            throw new IllegalArgumentException("invalid carrier range for " + preview(name));
        }
        this.minimum = minimum;
        this.maximum = maximum;
        this.wrapping = wrapping;
        int accumulated = (kind.name().hashCode() ^ name.hashCode()) * 0x9E3779B1;
        accumulated = (accumulated ^ Long.hashCode(minimum)) * 0x9E3779B1;
        accumulated = (accumulated ^ Long.hashCode(maximum)) * 0x9E3779B1;
        this.hash = accumulated ^ (accumulated >>> 15);
    }

    /**
     * Returns the shared arithmetic domain of a sized integer kind.
     *
     * @param kind the sized kind
     * @return the shared domain
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static IntegerType of(@NotNull final IntegerKind kind) {
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case I8 -> SIZED[0];
            case I16 -> SIZED[1];
            case I32 -> SIZED[2];
            case I64 -> SIZED[3];
            case U8 -> SIZED[4];
            case U16 -> SIZED[5];
            case U32 -> SIZED[6];
            case U64 -> SIZED[7];
        };
    }

    /**
     * Resolves the integer arithmetic domain of a model type.
     *
     * <p>Sized integers return shared domains. Duration and size return their dedicated domains. A non-optional
     * quantity returns a nominal domain over its base integer kind.
     *
     * @param type the non-optional model type
     * @return the arithmetic domain
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if the type has no integer arithmetic domain
     */
    @NotNull
    @Contract(pure = true)
    public static IntegerType of(@NotNull final XiniType type) {
        Objects.requireNonNull(type, "type");
        final IntegerKind sized = IntegerKind.of(type);
        if (sized != null) {
            return of(sized);
        }
        if (XiniType.DURATION.equals(type)) {
            return DURATION;
        }
        if (XiniType.SIZE.equals(type)) {
            return SIZE;
        }
        if (!type.isOptional() && type.kind() == XiniValueKind.QUANTITY) {
            final XiniType baseType = Objects.requireNonNull(type.baseType(), "type.baseType");
            final IntegerKind baseKind = Objects.requireNonNull(IntegerKind.of(baseType), "quantity base kind");
            return new IntegerType(baseKind, type.name(), baseKind.minCarrier(), baseKind.maxCarrier(), true);
        }
        throw new IllegalArgumentException("no integer arithmetic for " + preview(type.name()));
    }

    /**
     * Returns the canonical primitive carrier kind.
     *
     * @return the sized integer kind
     */
    @NotNull
    @Contract(pure = true)
    public IntegerKind kind() {
        return this.kind;
    }

    /**
     * Returns the diagnostic type name used by arithmetic traps.
     *
     * @return the canonical built-in or nominal quantity name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the inclusive minimum carrier.
     *
     * @return the lower range boundary
     */
    @Contract(pure = true)
    public long minCarrier() {
        return this.minimum;
    }

    /**
     * Returns the inclusive maximum carrier.
     *
     * @return the upper range boundary; all one bits for an unsigned 64-bit domain
     */
    @Contract(pure = true)
    public long maxCarrier() {
        return this.maximum;
    }

    /**
     * Reports whether unary negation is defined for the domain.
     *
     * @return {@code true} exactly when the carrier kind is signed and the range includes negative values
     */
    @Contract(pure = true)
    public boolean isSigned() {
        return this.kind.isSigned() && this.minimum < 0L;
    }

    /**
     * Reports whether wrapping operators are legal for the domain.
     *
     * @return {@code false} exactly for {@link #SIZE}
     */
    @Contract(pure = true)
    public boolean allowsWrapping() {
        return this.wrapping;
    }

    /**
     * Reports whether a carrier is canonical and inside the arithmetic range.
     *
     * @param carrier the carrier to inspect
     * @return {@code true} for a legal operand or result
     */
    @Contract(pure = true)
    public boolean contains(final long carrier) {
        return this.kind.isCanonical(carrier)
                && compareCarriers(this.kind, carrier, this.minimum) >= 0
                && compareCarriers(this.kind, carrier, this.maximum) <= 0;
    }

    /**
     * Compares the complete arithmetic-domain identity.
     *
     * @param other the value to compare
     * @return {@code true} for equal kind, name and range
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final IntegerType that
                && this.kind == that.kind && this.minimum == that.minimum && this.maximum == that.maximum
                && this.name.equals(that.name));
    }

    /**
     * Returns the cached deterministic structural hash.
     *
     * @return the domain hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns a bounded summary without an operand value.
     *
     * @return the arithmetic-domain summary
     */
    @NotNull
    @Override
    public String toString() {
        return "IntegerType[" + this.name + ']';
    }

    /**
     * Creates the shared sized domains.
     *
     * @return one domain per integer kind
     */
    @NotNull
    private static IntegerType[] createSized() {
        final IntegerKind[] kinds = IntegerKind.values();
        final IntegerType[] result = new IntegerType[kinds.length];
        for (int index = 0; index < kinds.length; index++) {
            final IntegerKind kind = kinds[index];
            result[index] = new IntegerType(kind, kind.type().name(), kind.minCarrier(), kind.maxCarrier(), true);
        }
        return result;
    }

    /**
     * Compares two canonical carriers under one kind.
     *
     * @param kind interpretation of both carriers
     * @param left left carrier
     * @param right right carrier
     * @return the comparison result
     */
    private static int compareCarriers(@NotNull final IntegerKind kind, final long left, final long right) {
        return kind == IntegerKind.U64 ? Long.compareUnsigned(left, right) : Long.compare(left, right);
    }

    /**
     * Abbreviates a diagnostic name without splitting a surrogate pair.
     *
     * @param text text to abbreviate
     * @return at most 64 UTF-16 units plus an ellipsis
     */
    @NotNull
    private static String preview(@NotNull final String text) {
        if (text.length() <= 64) {
            return text;
        }
        int end = 64;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }
}
