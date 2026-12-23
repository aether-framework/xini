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

package de.splatgames.aether.xini.model.internal.quantity;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Answers which quantity types one file can write in a type annotation.
 *
 * <p>A file names a quantity type by the bare name of a type of its own, or as {@code module::Name} for a {@code pub}
 * type of a named file that it includes, directly or transitively. This value holds the file's own table and, for
 * every uniquely named file of its visible set, that file's table, so that the annotation resolver, the lint for an
 * untyped unit literal and the unit note of a mismatch read one memoized answer and never walk the include graph per
 * key. The visible set and the module table decide membership; the script mode of a file never does, because a
 * quantity type is data in every mode.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NameableQuantities {

    /**
     * Quantity declarations of the file itself.
     */
    @NotNull
    private final QuantityTypes own;

    /**
     * Uniquely named files of the visible set by module name, in visible-set order.
     */
    @NotNull
    private final Map<ModuleName, Module> modules;

    /**
     * Own types with a complete type followed by the public types of the named files, in lookup order.
     */
    @NotNull
    private final List<Candidate> candidates;

    /**
     * Stores the file's own table and the module entries, and derives the candidate list.
     *
     * @param own quantity declarations of the file itself
     * @param modules module entries in visible-set order
     */
    private NameableQuantities(@NotNull final QuantityTypes own, @NotNull final List<Module> modules) {
        this.own = own;
        final Map<ModuleName, Module> byName = new LinkedHashMap<>();
        for (final Module module : modules) {
            byName.putIfAbsent(module.name(), module);
        }
        this.modules = Collections.unmodifiableMap(byName);
        final List<Candidate> found = new ArrayList<>();
        for (final QuantityDeclaration declaration : own.declarations()) {
            if (declaration.type() != null) {
                found.add(new Candidate(declaration, declaration.name()));
            }
        }
        for (final Module module : byName.values()) {
            if (module.resource().equals(own.resource())) {
                continue;
            }
            for (final QuantityDeclaration declaration : module.types().declarations()) {
                if (declaration.isPublic() && declaration.type() != null) {
                    found.add(new Candidate(declaration, module.name().text() + "::" + declaration.name()));
                }
            }
        }
        this.candidates = List.copyOf(found);
    }

    /**
     * Creates the answer of a file that includes no named file.
     *
     * @param own quantity declarations of the file itself
     * @return an answer with no module entry
     * @throws NullPointerException if {@code own} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static NameableQuantities empty(@NotNull final QuantityTypes own) {
        return new NameableQuantities(Objects.requireNonNull(own, "own"), List.of());
    }

    /**
     * Creates the answer of a file with its visible named files.
     *
     * @param own quantity declarations of the file itself
     * @param modules uniquely named files of the visible set in visible-set order; a repeated name keeps the first
     * @return the answer
     * @throws NullPointerException if an argument or element is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static NameableQuantities of(@NotNull final QuantityTypes own, @NotNull final List<Module> modules) {
        return new NameableQuantities(Objects.requireNonNull(own, "own"),
                List.copyOf(Objects.requireNonNull(modules, "modules")));
    }

    /**
     * Returns the quantity declarations of the file itself.
     *
     * @return the file's own table
     */
    @NotNull
    @Contract(pure = true)
    public QuantityTypes own() {
        return this.own;
    }

    /**
     * Finds the entry of a uniquely named file of the visible set.
     *
     * @param name module name
     * @return the entry, or {@code null} when no visible file is uniquely named so
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Module module(@NotNull final ModuleName name) {
        return this.modules.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Lists the entries of the uniquely named files of the visible set.
     *
     * @return entries in visible-set order, the file itself included when it has a name
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Module> modules() {
        return List.copyOf(this.modules.values());
    }

    /**
     * Looks up the qualified form {@code module::name}.
     *
     * <p>Only the {@code pub} declarations of the named file answer; a declaration without {@code pub} is reported as
     * private so the caller can say so. The own table is consulted only when the file names itself.
     *
     * @param module module name written before the separator
     * @param name type name in NFC
     * @return the outcome of the lookup
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Lookup qualified(@NotNull final ModuleName module, @NotNull final String name) {
        Objects.requireNonNull(name, "name");
        final Module entry = this.module(module);
        if (entry == null) {
            return Lookup.NoModule.INSTANCE;
        }
        final QuantityDeclaration declaration = entry.types().find(name);
        if (declaration == null) {
            return new Lookup.NoType(entry);
        }
        return declaration.isPublic() ? new Lookup.Found(declaration) : new Lookup.Private(declaration, entry);
    }

    /**
     * Lists the types the file can name that have a complete type.
     *
     * @return own types in file order, then public types of each named file in visible-set order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Candidate> candidates() {
        return this.candidates;
    }

    /**
     * Compares the own table and the module entries.
     *
     * @param other value to compare
     * @return whether both answers hold equal tables in equal order
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final NameableQuantities that && this.own.equals(that.own)
                && List.copyOf(this.modules.values()).equals(List.copyOf(that.modules.values())));
    }

    /**
     * Hashes the own table and the module names.
     *
     * @return deterministic hash
     */
    @Override
    public int hashCode() {
        int hash = this.own.hashCode();
        for (final ModuleName name : this.modules.keySet()) {
            hash = 31 * hash + name.hashCode();
        }
        return hash;
    }

    /**
     * Returns a bounded summary with counts and no declaration text.
     *
     * @return bounded summary
     */
    @NotNull
    @Override
    public String toString() {
        return "NameableQuantities[own=" + this.own.declarations().size() + ", modules=" + this.modules.size() + ']';
    }

    /**
     * Carries one uniquely named file of the visible set.
     *
     * @param resource canonical file identity
     * @param name module name the file declares
     * @param types quantity declarations of the file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Module(@NotNull ResourceId resource, @NotNull ModuleName name, @NotNull QuantityTypes types) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Module {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(types, "types");
        }

        /**
         * Lists the names of the public declarations that have a complete type.
         *
         * @return names in file order
         */
        @NotNull
        public List<String> publicNames() {
            final List<String> names = new ArrayList<>();
            for (final QuantityDeclaration declaration : this.types.declarations()) {
                if (declaration.isPublic() && declaration.type() != null) {
                    names.add(declaration.name());
                }
            }
            return names;
        }
    }

    /**
     * Carries one type the file can name and the spelling that names it.
     *
     * @param declaration declaration with a complete type
     * @param written bare name for an own type, {@code module::Name} for a type of a named file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Candidate(@NotNull QuantityDeclaration declaration, @NotNull String written) {
    }

    /**
     * Outcome of a qualified lookup.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Lookup {

        /**
         * A public declaration; it may be poisoned, in which case its type is {@code null}.
         *
         * @param declaration found declaration
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Found(@NotNull QuantityDeclaration declaration) implements Lookup {
        }

        /**
         * A declaration without {@code pub}.
         *
         * @param declaration found declaration
         * @param module file that declares it
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Private(@NotNull QuantityDeclaration declaration, @NotNull Module module) implements Lookup {
        }

        /**
         * No visible file carries the module name, or more than one does.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record NoModule() implements Lookup {

            /**
             * The one value, as the outcome carries no data.
             */
            @NotNull
            public static final NoModule INSTANCE = new NoModule();
        }

        /**
         * The file exists and declares no such type.
         *
         * @param module file that was searched
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record NoType(@NotNull Module module) implements Lookup {
        }
    }
}
