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

package de.splatgames.aether.xini.store.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Holds a checked literal spelling or an unrepresentable outcome.
 *
 * <p>The literal may contain a secret value. Descriptions expose its length only, and the unrepresentable access
 * failure carries no literal text. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiteralRespeller
 */
@ApiStatus.Internal
public final class Spelling {

    /**
     * Selection category.
     */
    @NotNull
    private final SpellingStyle style;

    /**
     * Exact checked literal, absent only for an unrepresentable result.
     */
    @Nullable
    private final String text;

    /**
     * Stores one validated spelling result.
     *
     * @param style selection category
     * @param text exact literal, or {@code null} exactly for {@link SpellingStyle#UNREPRESENTABLE}
     * @throws NullPointerException if {@code style} is {@code null}
     * @throws IllegalArgumentException if text presence does not match the category
     */
    Spelling(@NotNull final SpellingStyle style, @Nullable final String text) {
        this.style = Objects.requireNonNull(style, "style");
        if ((style == SpellingStyle.UNREPRESENTABLE) != (text == null)) {
            throw new IllegalArgumentException("text is absent exactly for UNREPRESENTABLE");
        }
        this.text = text;
    }

    /**
     * Returns how the checked literal was selected.
     *
     * @return kept, canonical or unrepresentable
     */
    @NotNull
    @Contract(pure = true)
    public SpellingStyle style() {
        return this.style;
    }

    /**
     * Reports whether exact literal text is available.
     *
     * @return {@code true} unless the style is {@link SpellingStyle#UNREPRESENTABLE}
     */
    @Contract(pure = true)
    public boolean isRepresentable() {
        return this.text != null;
    }

    /**
     * Returns exact checked literal text.
     *
     * @return literal spelling, possibly empty and possibly confidential
     * @throws IllegalStateException if no literal represents the requested value
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        if (this.text == null) {
            throw new IllegalStateException("the value has no representable literal at this language level");
        }
        return this.text;
    }

    /**
     * Compares category and exact text without object identity.
     *
     * @param other candidate value
     * @return {@code true} when both result properties are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof Spelling spelling && this.style == spelling.style
                && Objects.equals(this.text, spelling.text));
    }

    /**
     * Returns the deterministic result hash.
     *
     * @return hash of style and exact text
     */
    @Override
    public int hashCode() {
        return 31 * this.style.name().hashCode() + Objects.hashCode(this.text);
    }

    /**
     * Returns style and literal length without literal text.
     *
     * @return a bounded description safe for confidential values
     */
    @NotNull
    @Override
    public String toString() {
        return "Spelling[style=" + this.style + ", length=" + (this.text == null ? 0 : this.text.length()) + ']';
    }
}
