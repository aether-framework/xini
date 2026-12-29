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

import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Lists the variants of {@code Value}, the type of a configuration value whose type is known at run time only.
 *
 * <p>The constants stand in the order in which the language declares the variants. Every variant holds one value.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HirPattern.DynamicValue
 */
@ApiStatus.Experimental
public enum ValueVariant {
    /**
     * A truth value.
     */
    BOOL("Bool", CheckType.BOOLEAN),
    /**
     * A signed integer of up to 64 bits.
     */
    INT("Int", CheckType.LONG),
    /**
     * An integer that only {@code u64} holds.
     */
    UINT("UInt", Objects.requireNonNull(CheckType.builtIn("u64"), "u64")),
    /**
     * A floating-point number.
     */
    FLOAT("Float", CheckType.DOUBLE),
    /**
     * A character.
     */
    CHAR("Char", CheckType.CHAR),
    /**
     * A string.
     */
    TEXT("Text", CheckType.STRING),
    /**
     * A duration.
     */
    DURATION("Duration", CheckType.DURATION),
    /**
     * A size in bytes.
     */
    SIZE("Size", CheckType.SIZE),
    /**
     * A list of values.
     */
    LIST("List", CheckType.listOf(CheckType.VALUE)),
    /**
     * A map from strings to values.
     */
    MAP("Map", CheckType.mapOf(CheckType.STRING, CheckType.VALUE)),
    /**
     * A value of any other type in its written form.
     */
    OTHER("Other", CheckType.STRING);

    /**
     * Name in the source.
     */
    @NotNull private final String text;
    /**
     * Type of the value inside.
     */
    @NotNull private final CheckType payload;

    /**
     * Describes a variant.
     *
     * @param text name in the source
     * @param payload type of the value inside
     */
    ValueVariant(@NotNull final String text, @NotNull final CheckType payload) {
        this.text = text;
        this.payload = payload;
    }

    /**
     * Returns the name of the variant in the source.
     *
     * @return the name without {@code Value::}
     */
    @NotNull
    public String text() {
        return this.text;
    }

    /**
     * Returns the type of the value inside.
     *
     * @return the type that a pattern in the parentheses is tested against
     */
    @NotNull
    public CheckType payload() {
        return this.payload;
    }

    /**
     * Finds a variant by its name.
     *
     * @param text the name without {@code Value::}
     * @return the variant, or {@code null} if {@code Value} has none of this name
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    public static ValueVariant find(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        for (final ValueVariant variant : values()) {
            if (variant.text.equals(text)) {
                return variant;
            }
        }
        return null;
    }
}
