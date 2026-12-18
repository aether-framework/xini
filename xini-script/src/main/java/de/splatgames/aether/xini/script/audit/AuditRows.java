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

package de.splatgames.aether.xini.script.audit;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Validates and copies the components of audit rows.
 *
 * <p>The rows share one rule for positions and one for lists, kept here so that every row refuses the same input in
 * the same words.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AuditRows {

    /**
     * Prevents construction of the helper.
     */
    private AuditRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks a position.
     *
     * @param offset UTF-16 offset, at least zero
     * @param line one-based line
     * @param column one-based column
     * @throws IllegalArgumentException if the offset is negative or the line or the column is below one
     */
    static void requirePosition(final int offset, final int line, final int column) {
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative: " + offset);
        }
        if (line < 1 || column < 1) {
            throw new IllegalArgumentException("line and column count from one: " + line + ":" + column);
        }
    }

    /**
     * Copies a list and refuses {@code null} elements.
     *
     * @param <T> the element type
     * @param values the values
     * @param name the name of the component, for the message
     * @return an unmodifiable copy
     * @throws NullPointerException if the list or an element is {@code null}
     */
    @NotNull
    static <T> @Unmodifiable List<T> copy(@NotNull final Collection<? extends T> values, @NotNull final String name) {
        Objects.requireNonNull(values, name);
        final List<T> copy = new ArrayList<>(values.size());
        for (final T value : values) {
            copy.add(Objects.requireNonNull(value, () -> name + " contains null"));
        }
        return Collections.unmodifiableList(copy);
    }
}
