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

package de.splatgames.aether.xini.audit;

import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.model.XiniFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Validates the components of the audit rows and spells their one-line text.
 *
 * <p>The text of a row names files, keys and positions only, each bounded and with its line terminators escaped, so
 * that a row can be logged whatever its file contains. A value never appears in it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AuditRowText {

    /**
     * Prevents instantiation of this utility class.
     */
    private AuditRowText() {
        throw new AssertionError("no instances");
    }

    /**
     * Refuses a position below one.
     *
     * @param value the one-based position
     * @param name the component name for the message
     * @return {@code value}
     * @throws IllegalArgumentException if {@code value} is below one
     */
    static int position(final int value, @NotNull final String name) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " must be at least 1: " + value);
        }
        return value;
    }

    /**
     * Copies a list and refuses {@code null} in it.
     *
     * @param <T> the element type
     * @param list the list to copy
     * @param name the component name for the message
     * @return an unmodifiable copy
     * @throws NullPointerException if {@code list} or an element is {@code null}
     */
    @NotNull
    static <T> List<T> copy(@NotNull final List<T> list, @NotNull final String name) {
        return List.copyOf(Objects.requireNonNull(list, name));
    }

    /**
     * Spells text bounded to its end and on one line.
     *
     * @param text the text, possibly long and with line terminators
     * @return the bounded one-line text
     */
    @NotNull
    static String bounded(@NotNull final String text) {
        return Bounded.oneLine(Bounded.tail(text));
    }

    /**
     * Spells a file by its bounded name.
     *
     * @param file the file
     * @return the bounded one-line name
     */
    @NotNull
    static String file(@NotNull final XiniFile file) {
        return bounded(file.name());
    }

    /**
     * Spells an optional object by its bounded text.
     *
     * @param value the object, or {@code null}
     * @return the bounded one-line text, or {@code -} for {@code null}
     */
    @NotNull
    static String optional(@Nullable final Object value) {
        return value == null ? "-" : bounded(value.toString());
    }

    /**
     * Returns the ordinal of an optional enum constant for a stable hash code.
     *
     * @param value the constant, or {@code null}
     * @return the ordinal, or {@code -1} for {@code null}
     */
    @SuppressWarnings("EnumOrdinal")
    static int ordinal(@Nullable final Enum<?> value) {
        return value == null ? -1 : value.ordinal();
    }
}
