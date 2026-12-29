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

import java.util.Objects;

/**
 * Identifies a binary floating-point width and its canonical {@code double} carrier.
 *
 * <p>An {@link #F32} carrier is a NaN or a value exactly representable as a Java {@code float}, stored in a
 * {@code double}. Every operation rounds back to the selected width before publishing its result. An {@link #F64}
 * carrier accepts every {@code double} value unchanged.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Floats
 */
public enum FloatKind {
    /**
     * IEEE 754 binary32 values.
     */
    F32,
    /**
     * IEEE 754 binary64 values.
     */
    F64;

    /**
     * Returns the corresponding non-optional model type.
     *
     * @return {@link XiniType#FLOAT} or {@link XiniType#DOUBLE}
     */
    @NotNull
    @Contract(pure = true)
    public XiniType type() {
        return this == F32 ? XiniType.FLOAT : XiniType.DOUBLE;
    }

    /**
     * Finds the floating-point kind of an exact model type.
     *
     * @param type the type to classify
     * @return the matching width, or {@code null} for every other or optional type
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static FloatKind of(@NotNull final XiniType type) {
        Objects.requireNonNull(type, "type");
        if (XiniType.FLOAT.equals(type)) {
            return F32;
        }
        if (XiniType.DOUBLE.equals(type)) {
            return F64;
        }
        return null;
    }

    /**
     * Returns the number of significant binary digits carried by the format.
     *
     * @return 24 for binary32 or 53 for binary64
     */
    @Contract(pure = true)
    public @Range(from = 24, to = 53) int significandBits() {
        return this == F32 ? 24 : 53;
    }

    /**
     * Rounds a {@code double} to the selected width.
     *
     * @param value the value to round
     * @return the binary32 value widened back to {@code double}, or the unchanged binary64 value
     */
    @Contract(pure = true)
    public double round(final double value) {
        return this == F32 ? (double) (float) value : value;
    }

    /**
     * Reports whether a value is a canonical carrier for the width.
     *
     * <p>Every NaN is canonical because payload identity is not part of script value semantics.
     *
     * @param value the carrier to inspect
     * @return {@code true} for a legal carrier
     */
    @Contract(pure = true)
    public boolean isCanonical(final double value) {
        return this == F64 || Double.isNaN(value) || (double) (float) value == value;
    }

    /**
     * Formats a canonical carrier using the selected Java width.
     *
     * @param value the canonical carrier
     * @return deterministic floating-point text
     * @throws IllegalArgumentException if {@code value} is not canonical for the width
     */
    @NotNull
    @Contract(pure = true)
    public String toText(final double value) {
        if (!this.isCanonical(value)) {
            throw new IllegalArgumentException("carrier is not canonical for " + this.type().name());
        }
        return this == F32 ? Float.toString((float) value) : Double.toString(value);
    }
}
