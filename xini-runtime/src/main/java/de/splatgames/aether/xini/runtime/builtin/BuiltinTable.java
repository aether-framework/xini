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

package de.splatgames.aether.xini.runtime.builtin;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Stores the closed reviewed built-in function table in deterministic name order.
 *
 * <p>The table accepts at most 4,096 unique names. It owns a sorted immutable list for review and output and a private
 * hash index for constant-time lookup. The standard table is shared. It holds the functions the runtime implements, and
 * the compiler refuses a call of any other.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and safe to share between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BuiltinTable {

    /**
     * Maximum reviewed function count.
     */
    public static final int MAX_FUNCTIONS = 4_096;

    /**
     * Function rows registered by this runtime version.
     */
    @NotNull
    private static final List<BuiltinFunction> STANDARD_ROWS = Stream.of(
            PreludeRows.rows(), IntegerRows.rows(), FloatRows.rows(), ConversionRows.rows(), CharRows.rows(),
            UnitRows.rows(), TemporalRows.rows(), StringRows.rows(), TextRows.rows(), AnyRows.rows(), ListRows.rows(),
            OutcomeRows.rows(), MapRows.rows(), ChangeRows.rows(), FunctionRows.rows(), SectionRows.rows())
            .flatMap(List::stream).toList();

    /**
     * Shared empty table.
     */
    @NotNull
    private static final BuiltinTable EMPTY = new BuiltinTable(List.of());

    /**
     * Shared standard table.
     */
    @NotNull
    private static final BuiltinTable STANDARD = of(STANDARD_ROWS);

    /**
     * Functions in ascending ASCII name order.
     */
    @NotNull
    private final List<BuiltinFunction> functions;

    /**
     * Private constant-time lookup index.
     */
    @NotNull
    private final Map<String, BuiltinFunction> byName;

    /**
     * Stores sorted unique rows and builds the lookup index.
     *
     * @param functions immutable sorted unique rows
     */
    private BuiltinTable(@NotNull final List<BuiltinFunction> functions) {
        this.functions = functions;
        final Map<String, BuiltinFunction> index = new HashMap<>(hashCapacity(functions.size()));
        for (final BuiltinFunction function : functions) {
            index.put(function.name(), function);
        }
        this.byName = Collections.unmodifiableMap(index);
    }

    /**
     * Returns the shared reviewed table registered by the runtime.
     *
     * @return the standard immutable table
     */
    @NotNull
    @Contract(pure = true)
    public static BuiltinTable standard() {
        return STANDARD;
    }

    /**
     * Returns the shared empty table.
     *
     * @return the empty immutable table
     */
    @NotNull
    @Contract(pure = true)
    public static BuiltinTable empty() {
        return EMPTY;
    }

    /**
     * Validates, sorts and copies a collection of reviewed functions.
     *
     * @param functions source function rows
     * @return an immutable table, or the shared empty table for an empty source
     * @throws NullPointerException if the collection or an element is {@code null}
     * @throws IllegalArgumentException if the collection is too large, changes size while copied or repeats a name
     */
    @NotNull
    public static BuiltinTable of(@NotNull final Collection<BuiltinFunction> functions) {
        Objects.requireNonNull(functions, "functions");
        final int size = functions.size();
        if (size > MAX_FUNCTIONS) {
            throw new IllegalArgumentException("built-in function count must not exceed " + MAX_FUNCTIONS);
        }
        final List<BuiltinFunction> copied = new ArrayList<>(size);
        int index = 0;
        for (final BuiltinFunction function : functions) {
            if (index >= size) {
                throw new IllegalArgumentException("functions changed while copied");
            }
            copied.add(Objects.requireNonNull(function, "functions[" + index + "]"));
            index++;
        }
        if (index != size) {
            throw new IllegalArgumentException("functions changed while copied");
        }
        copied.sort(Comparator.comparing(BuiltinFunction::name));
        for (int position = 1; position < copied.size(); position++) {
            if (copied.get(position - 1).name().equals(copied.get(position).name())) {
                throw new IllegalArgumentException("duplicate built-in function " + copied.get(position).name());
            }
        }
        return copied.isEmpty() ? EMPTY : new BuiltinTable(List.copyOf(copied));
    }

    /**
     * Returns all functions in ascending name order.
     *
     * @return immutable sorted function rows
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<BuiltinFunction> functions() {
        return this.functions;
    }

    /**
     * Finds a built-in function by its exact reviewed name.
     *
     * @param name exact built-in name
     * @return matching declaration, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public BuiltinFunction find(@NotNull final String name) {
        return this.byName.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns the reviewed function count.
     *
     * @return table size
     */
    @Contract(pure = true)
    public int size() {
        return this.functions.size();
    }

    /**
     * Compares sorted function rows.
     *
     * @param other value to compare
     * @return {@code true} for an equal reviewed table
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final BuiltinTable that
                && this.functions.equals(that.functions));
    }

    /**
     * Returns the sorted rows' structural hash.
     *
     * @return table hash
     */
    @Override
    public int hashCode() {
        return this.functions.hashCode();
    }

    /**
     * Returns a row-free table summary.
     *
     * @return the exact form {@code BuiltinTable[size=n]}
     */
    @NotNull
    @Override
    public String toString() {
        return "BuiltinTable[size=" + this.functions.size() + ']';
    }

    /**
     * Computes a non-overflowing hash-map capacity.
     *
     * @param entries expected entries
     * @return suitable initial capacity
     */
    private static int hashCapacity(final int entries) {
        if (entries < 3) {
            return entries + 1;
        }
        return (int) ((long) entries * 4L / 3L + 1L);
    }
}
