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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents the non-throwing result of an internal typed read.
 *
 * @param <T> successful carrier type
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public sealed interface ReadOutcome<T>
        permits ReadOutcome.Value, ReadOutcome.Absent, ReadOutcome.Computed, ReadOutcome.Fault {

    /**
     * Carries a successful typed result without rendering its value.
     *
     * @param <T> carrier type
     * @param value converted carrier
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Value<T>(@NotNull T value) implements ReadOutcome<T> {
        /**
         * Rejects a null carrier.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Value {
            Objects.requireNonNull(value, "value");
        }

        /**
         * Returns only the carrier class so a secret result is not rendered.
         *
         * @return value-free result description
         */
        @NotNull
        @Override
        public String toString() {
            return "Value[" + this.value.getClass().getSimpleName() + ']';
        }
    }

    /**
     * Reports an absent value and whether the path names a section.
     *
     * @param <T> requested carrier type
     * @param section whether the path names a section
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Absent<T>(boolean section) implements ReadOutcome<T> {
    }

    /**
     * Reports an unevaluated script value.
     *
     * @param <T> requested carrier type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Computed<T>() implements ReadOutcome<T> {
    }

    /**
     * Carries only type names and fixed detail for a failed conversion.
     *
     * @param <T> requested carrier type
     * @param code access diagnostic code
     * @param expected requested type name at the failure
     * @param found stored type name at the failure
     * @param at element position, or empty for the top-level value
     * @param lenientReads whether the corresponding lenient rule succeeds
     * @param detail fixed explanatory note, or null
     * @param advice what a caller can do about a fault that involves a quantity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Fault<T>(@NotNull XiniAccessCodes code, @NotNull String expected, @NotNull String found,
                    @NotNull String at, boolean lenientReads, @Nullable String detail,
                    @NotNull QuantityAdvice advice) implements ReadOutcome<T> {
        /**
         * Rejects null required metadata.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Fault {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(expected, "expected");
            Objects.requireNonNull(found, "found");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(advice, "advice");
        }

        /**
         * Creates a fault that needs no advice about quantities.
         *
         * @param code access diagnostic code
         * @param expected requested type name at the failure
         * @param found stored type name at the failure
         * @param at element position, or empty for the top-level value
         * @param lenientReads whether the corresponding lenient rule succeeds
         * @param detail fixed explanatory note, or null
         * @throws NullPointerException if a required argument is {@code null}
         */
        public Fault(@NotNull final XiniAccessCodes code, @NotNull final String expected,
                     @NotNull final String found, @NotNull final String at, final boolean lenientReads,
                     @Nullable final String detail) {
            this(code, expected, found, at, lenientReads, detail, QuantityAdvice.NONE);
        }
    }

    /**
     * Names the help of a fault that involves a quantity, without carrying any text of the value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum QuantityAdvice {
        /**
         * The fault has nothing to do with a quantity.
         */
        NONE,
        /**
         * A number, duration or size was requested from a quantity, whose count is one call away.
         */
        COUNT,
        /**
         * A number, duration or size was requested from the quantities of a list or map, whose counts the elements
         * read as quantities give.
         */
        ELEMENT_COUNT,
        /**
         * A quantity was requested from text that is not secret; a declared type may be able to read it.
         */
        DECLARE
    }
}
