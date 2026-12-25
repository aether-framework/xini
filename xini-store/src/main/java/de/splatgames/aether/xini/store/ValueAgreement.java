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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.internal.DecimalText;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Applies the shared semantic value comparison used while planning and verifying a save.
 *
 * <p>Source spellings do not participate. A declared type first converts both values into its carrier. INI-level
 * numeric values are adapted to the unsuffixed text that an INI reader observes. Secret wrappers are revealed only
 * inside the comparison and never retained or rendered.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueAgreement {

    /**
     * Prevents construction of the stateless namespace.
     */
    private ValueAgreement() {
        throw new AssertionError("no instances");
    }

    /**
     * Compares two values under one file's level and optional declared type.
     *
     * <p>Two values that both do not conform to the type, such as a script or a literal the load has reported, are
     * compared as if there were no type. A key that a save does not touch can hold such a value.
     *
     * @param intended intended value, possibly secret-wrapped
     * @param actual value produced by a fresh load, possibly secret-wrapped
     * @param type common declared type, or {@code null}
     * @param level language level of the winning file
     * @return whether both values describe the same saved model value
     * @throws NullPointerException if a required argument is {@code null}
     */
    static boolean same(@NotNull final XiniValue intended, @NotNull final XiniValue actual,
                        @Nullable final XiniType type, @NotNull final XiniLevel level) {
        Objects.requireNonNull(level, "level");
        final XiniValue left = iniTextValue(level, reveal(Objects.requireNonNull(intended, "intended")));
        final XiniValue right = iniTextValue(level, reveal(Objects.requireNonNull(actual, "actual")));
        if (level == XiniLevel.INI) {
            return left.kind() == right.kind() && left.type().equals(right.type())
                    && left.toJava().equals(right.toJava());
        }
        if (type != null) {
            final XiniConversion.Outcome convertedLeft = SecretPayloads.convert(left, type);
            final XiniConversion.Outcome convertedRight = SecretPayloads.convert(right, type);
            if (convertedLeft instanceof XiniConversion.Converted
                    || convertedRight instanceof XiniConversion.Converted) {
                return convertedLeft instanceof final XiniConversion.Converted successLeft
                        && convertedRight instanceof final XiniConversion.Converted successRight
                        && successLeft.value().equals(successRight.value());
            }
        }
        return sameUntyped(left, right);
    }

    /**
     * Compares two values by kind, own type and content.
     *
     * <p>Scripts are compared by their source alone: their location moves when a line before them is added or removed.
     *
     * @param left one revealed value
     * @param right other revealed value
     * @return whether both have the same content
     */
    private static boolean sameUntyped(@NotNull final XiniValue left, @NotNull final XiniValue right) {
        if (left instanceof final XiniValue.Script leftScript && right instanceof final XiniValue.Script rightScript) {
            return leftScript.script().source().equals(rightScript.script().source());
        }
        return left.kind() == right.kind() && left.type().equals(right.type())
                && left.toJava().equals(right.toJava());
    }

    /**
     * Adapts numeric values to their unsuffixed INI text representation.
     *
     * @param level target file language level
     * @param value revealed value
     * @return text-wrapped number at INI level, or the original value
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static XiniValue iniTextValue(@NotNull final XiniLevel level, @NotNull final XiniValue value) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(value, "value");
        if (level != XiniLevel.INI) {
            return value;
        }
        return switch (value) {
            case XiniValue.Int integer -> new XiniValue.Text(
                    integer.value().toString(), XiniType.STRING, null);
            case XiniValue.Real real -> new XiniValue.Text(real.type().equals(XiniType.FLOAT)
                    ? Float.toString((float) real.value()) : Double.toString(real.value()), XiniType.STRING, null);
            case XiniValue.Decimal decimal -> new XiniValue.Text(
                    DecimalText.readable(decimal.value()), XiniType.STRING, null);
            default -> value;
        };
    }

    /**
     * Reveals a secret wrapper for typed internal comparison.
     *
     * @param value possibly secret-wrapped value
     * @return revealed payload or the original value
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    static XiniValue reveal(@NotNull final XiniValue value) {
        Objects.requireNonNull(value, "value");
        return SecretPayloads.unmask(value);
    }
}
