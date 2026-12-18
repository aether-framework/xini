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

package de.splatgames.aether.xini.model.type;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Describes one case-sensitive unit of a quantity type and its positive base-unit factor.
 *
 * <p>A unit name consists only of ASCII letters. The factor is the number of base units represented by one unit and is
 * at least one. Whether a name conflicts with a built-in literal unit is a declaration-level concern.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=quantityType :
 * final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
 *         List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200)));
 * final XiniType reordered = XiniType.quantity("Ticks", XiniType.LONG,
 *         List.of(XiniUnit.of("minute", 1_200), XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
 * return List.of(ticks.findUnit("sec").factor(), ticks.baseType(), ticks.equals(reordered));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Every operation is constant-time apart from operations on the factor's
 * {@link BigInteger} representation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniType#quantity(String, XiniType, java.util.List)
 */
public final class XiniUnit {

    /**
     * Multiplicative constant used by deterministic hashes in the model.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * The case-sensitive ASCII unit name.
     */
    @NotNull
    private final String name;

    /**
     * The positive number of base units represented by this unit.
     */
    @NotNull
    private final BigInteger factor;

    /**
     * Cached deterministic hash.
     */
    private final int hash;

    /**
     * Stores a checked name and factor.
     *
     * @param name the checked unit name
     * @param factor the checked positive factor
     */
    private XiniUnit(@NotNull final String name, @NotNull final BigInteger factor) {
        this.name = name;
        this.factor = factor;
        this.hash = finish(mix(mix(1, name.hashCode()), factor.hashCode()));
    }

    /**
     * Creates a unit with a primitive factor.
     *
     * @param name one or more ASCII letters, compared case-exactly
     * @param factor the positive number of base units
     * @return a new unit
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is empty, contains a non-letter or the factor is not positive
     */
    @NotNull
    @Contract(value = "null, _ -> fail; _, _ -> new", pure = true)
    public static XiniUnit of(@NotNull final String name, final long factor) {
        return of(name, BigInteger.valueOf(factor));
    }

    /**
     * Creates a unit with an arbitrary-precision factor.
     *
     * @param name one or more ASCII letters, compared case-exactly
     * @param factor the positive number of base units
     * @return a new unit
     * @throws NullPointerException if {@code name} or {@code factor} is {@code null}
     * @throws IllegalArgumentException if the name is empty, contains a non-letter or the factor is not positive
     */
    @NotNull
    @Contract(value = "null, _ -> fail; _, null -> fail; _, _ -> new", pure = true)
    public static XiniUnit of(@NotNull final String name, @NotNull final BigInteger factor) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(factor, "factor");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("unit name is empty");
        }
        for (int index = 0; index < name.length(); index++) {
            final char character = name.charAt(index);
            if (!((character >= 'A' && character <= 'Z') || (character >= 'a' && character <= 'z'))) {
                throw new IllegalArgumentException("unit name must consist of ASCII letters, got " + preview(name));
            }
        }
        if (factor.signum() <= 0) {
            throw new IllegalArgumentException("factor of unit " + preview(name) + " must be positive, got "
                    + preview(factor.toString()));
        }
        return new XiniUnit(name, factor);
    }

    /**
     * Returns the case-sensitive unit name.
     *
     * @return the ASCII name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the positive number of base units represented by one unit.
     *
     * @return the immutable positive factor
     */
    @NotNull
    @Contract(pure = true)
    public BigInteger factor() {
        return this.factor;
    }

    /**
     * Reports whether one unit represents exactly one base unit.
     *
     * @return {@code true} when the factor is one
     */
    @Contract(pure = true)
    public boolean isBase() {
        return BigInteger.ONE.equals(this.factor);
    }

    /**
     * Compares the exact unit name and factor.
     *
     * @param other the value to compare
     * @return {@code true} for another unit with the same name and factor
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof XiniUnit unit
                && this.name.equals(unit.name) && this.factor.equals(unit.factor));
    }

    /**
     * Returns a deterministic hash of the name and factor.
     *
     * @return the cached structural hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns the unit declaration fragment {@code name = factor}.
     *
     * @return the declaration fragment
     */
    @NotNull
    @Override
    public String toString() {
        return preview(this.name) + " = " + preview(this.factor.toString());
    }

    /**
     * Produces a bounded argument rendering without splitting a surrogate pair.
     *
     * @param text the text to abbreviate
     * @return at most 64 UTF-16 units, followed by an ellipsis when abbreviated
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

    /**
     * Adds one field hash to the deterministic fold.
     *
     * @param hash the accumulated hash
     * @param value the field hash
     * @return the mixed value
     */
    private static int mix(final int hash, final int value) {
        return (hash ^ value) * HASH_MULTIPLIER;
    }

    /**
     * Avalanches the deterministic fold.
     *
     * @param hash the accumulated hash
     * @return the final hash
     */
    private static int finish(final int hash) {
        return hash ^ (hash >>> 15);
    }
}
