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

package de.splatgames.aether.xini.script.type;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Holds the rows of the standard library, read once.
 *
 * <p>{@link CheckType} takes the names of the built-in types from here, and the signature table is made of check types.
 * So nothing here mentions a check type; otherwise the order of initialisation would decide whether one side sees
 * {@code null}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class BuiltinRows {

    /**
     * Declared types that are no reserved names: a file may declare a type of its own with such a name.
     */
    @NotNull private static final @Unmodifiable Set<String> NOT_RESERVED = Set.of("Any", "Option");

    /**
     * Every row in the order of the library files.
     */
    @NotNull private static final @Unmodifiable List<BuiltinRow> ROWS = BuiltinRow.read(LibraryRows.text());

    /**
     * Sorted names of the declared types, aliases and enums.
     */
    @NotNull private static final @Unmodifiable Set<String> TYPE_NAMES = readTypeNames();

    /**
     * Names of the enums that later versions extend.
     */
    @NotNull private static final @Unmodifiable Set<String> NON_EXHAUSTIVE = Set.copyOf(
            of(BuiltinRow.Kind.NON_EXHAUSTIVE_ENUM).stream().map(BuiltinRow::name).toList());

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private BuiltinRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Collects the type names.
     *
     * @return the sorted names
     */
    @NotNull
    private static @Unmodifiable Set<String> readTypeNames() {
        final Set<String> names = new TreeSet<>();
        for (final BuiltinRow row : ROWS) {
            switch (row.kind()) {
                case TYPE, ALIAS, ENUM, NON_EXHAUSTIVE_ENUM -> names.add(row.name());
                default -> {
                }
            }
        }
        return Collections.unmodifiableSet(names);
    }

    /**
     * Returns the names of all declared types.
     *
     * @return the immutable, sorted names, those of aliases and enums included
     */
    @NotNull
    static @Unmodifiable Set<String> typeNames() {
        return TYPE_NAMES;
    }

    /**
     * Reports whether a file can use a name as a type without declaring it.
     *
     * @param name the name
     * @return {@code true} for a declared type other than {@code Any} and {@code Option}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    static boolean isReserved(@NotNull final String name) {
        return TYPE_NAMES.contains(Objects.requireNonNull(name, "name")) && !NOT_RESERVED.contains(name);
    }

    /**
     * Reports whether later versions add variants to an enum of the library.
     *
     * @param name the name of the enum
     * @return {@code true} for an enum that its declaration marks {@code #[non_exhaustive]}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    static boolean isNonExhaustive(@NotNull final String name) {
        return NON_EXHAUSTIVE.contains(Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns every row.
     *
     * @return the immutable rows in the order of the library files
     */
    @NotNull
    static @Unmodifiable List<BuiltinRow> all() {
        return ROWS;
    }

    /**
     * Returns the rows of one kind.
     *
     * @param kind the kind
     * @return the immutable rows in the order of the library files
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    static @Unmodifiable List<BuiltinRow> of(@NotNull final BuiltinRow.Kind kind) {
        Objects.requireNonNull(kind, "kind");
        return ROWS.stream().filter(row -> row.kind() == kind).toList();
    }
}
