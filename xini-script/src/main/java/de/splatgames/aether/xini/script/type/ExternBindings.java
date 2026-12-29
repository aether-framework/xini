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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Holds what each file of a load both declared and was granted.
 *
 * <p>A binding exists only where an {@code extern} item of a file meets a grant of the host with an equal signature. A
 * declaration without a grant and a grant without a declaration give nothing, and a file never gets what another file
 * declared.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExternDeclarations
 * @see HostGrants
 */
@ApiStatus.Experimental
public final class ExternBindings {

    /**
     * Bound functions by declaration, in file and source order.
     */
    @NotNull
    private final Map<XiniSymbol.Item, Function> byItem;
    /**
     * Bound functions by declaring file.
     */
    @NotNull
    private final Map<ResourceId, List<Function>> byFile;
    /**
     * Files that may read the clock.
     */
    @NotNull
    private final Set<ResourceId> clocks;
    /**
     * Files that may draw random numbers.
     */
    @NotNull
    private final Set<ResourceId> randoms;
    /**
     * Sorted names of the readable variables by file.
     */
    @NotNull
    private final Map<ResourceId, Set<String>> variables;

    /**
     * Stores immutable parts.
     *
     * @param byItem functions by declaration
     * @param byFile functions by file
     * @param clocks files with the clock
     * @param randoms files with random numbers
     * @param variables variable names by file
     */
    private ExternBindings(@NotNull final Map<XiniSymbol.Item, Function> byItem,
                           @NotNull final Map<ResourceId, List<Function>> byFile,
                           @NotNull final Set<ResourceId> clocks, @NotNull final Set<ResourceId> randoms,
                           @NotNull final Map<ResourceId, Set<String>> variables) {
        this.byItem = byItem;
        this.byFile = byFile;
        this.clocks = clocks;
        this.randoms = randoms;
        this.variables = variables;
    }

    /**
     * Creates the bindings of one load.
     *
     * <p>This factory is public only so the implementation package can construct the public result. Callers normally
     * read it from {@code XiniScriptQueries.EXTERN_BINDINGS}.
     *
     * @param functions bound functions in file and source order
     * @param clocks files that declared and were granted the clock
     * @param randoms files that declared and were granted random numbers
     * @param variables declared and granted variable names by file
     * @return immutable bindings
     * @throws NullPointerException if a collection, a key, a value or an element is {@code null}
     * @throws IllegalArgumentException if one declaration is bound twice
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    public static ExternBindings create(@NotNull final Collection<Function> functions,
                                        @NotNull final Set<ResourceId> clocks, @NotNull final Set<ResourceId> randoms,
                                        @NotNull final Map<ResourceId, ? extends Collection<String>> variables) {
        final Map<XiniSymbol.Item, Function> byItem = new LinkedHashMap<>();
        final Map<ResourceId, List<Function>> byFile = new LinkedHashMap<>();
        for (final Function function : Objects.requireNonNull(functions, "functions")) {
            if (byItem.putIfAbsent(Objects.requireNonNull(function, "functions element").item(), function) != null) {
                throw new IllegalArgumentException("a declaration is bound twice");
            }
            byFile.computeIfAbsent(function.item().file(), file -> new ArrayList<>()).add(function);
        }
        byFile.replaceAll((file, bound) -> List.copyOf(bound));
        final Map<ResourceId, Set<String>> names = new LinkedHashMap<>();
        for (final Map.Entry<ResourceId, ? extends Collection<String>> entry
                : Objects.requireNonNull(variables, "variables").entrySet()) {
            final TreeSet<String> sorted = new TreeSet<>();
            for (final String name : Objects.requireNonNull(entry.getValue(), "variables value")) {
                sorted.add(Objects.requireNonNull(name, "variables element"));
            }
            if (!sorted.isEmpty()) {
                names.put(Objects.requireNonNull(entry.getKey(), "variables key"),
                        Collections.unmodifiableSortedSet(sorted));
            }
        }
        return new ExternBindings(byItem, byFile, Set.copyOf(Objects.requireNonNull(clocks, "clocks")),
                Set.copyOf(Objects.requireNonNull(randoms, "randoms")), names);
    }

    /**
     * Finds the binding of one declaration.
     *
     * @param item symbol of an {@code extern fn}
     * @return binding, or {@code null} when the function is not bound
     * @throws NullPointerException if {@code item} is {@code null}
     */
    @Nullable
    public Function function(@NotNull final XiniSymbol.Item item) {
        return this.byItem.get(Objects.requireNonNull(item, "item"));
    }

    /**
     * Returns the bound functions of one file.
     *
     * @param file file identity
     * @return functions in source order; empty for a file without bindings
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    public @Unmodifiable List<Function> functions(@NotNull final ResourceId file) {
        return this.byFile.getOrDefault(Objects.requireNonNull(file, "file"), List.of());
    }

    /**
     * Reports whether a file may read the clock.
     *
     * @param file file identity
     * @return whether the file declared the clock and the host granted it
     * @throws NullPointerException if {@code file} is {@code null}
     */
    public boolean hasClock(@NotNull final ResourceId file) {
        return this.clocks.contains(Objects.requireNonNull(file, "file"));
    }

    /**
     * Reports whether a file may draw random numbers.
     *
     * @param file file identity
     * @return whether the file declared random numbers and the host granted them
     * @throws NullPointerException if {@code file} is {@code null}
     */
    public boolean hasRandom(@NotNull final ResourceId file) {
        return this.randoms.contains(Objects.requireNonNull(file, "file"));
    }

    /**
     * Returns the environment variables that a file may read.
     *
     * @param file file identity
     * @return declared and granted names in ascending order
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    public @Unmodifiable Set<String> variables(@NotNull final ResourceId file) {
        return this.variables.getOrDefault(Objects.requireNonNull(file, "file"), Set.of());
    }

    /**
     * Compares every binding.
     *
     * @param other value to compare
     * @return whether both values bind the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ExternBindings that && this.byFile.equals(that.byFile)
                && this.clocks.equals(that.clocks) && this.randoms.equals(that.randoms)
                && this.variables.equals(that.variables));
    }

    /**
     * Returns a structural hash.
     *
     * @return hash of every binding
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.byFile, this.clocks, this.randoms, this.variables);
    }

    /**
     * Describes the bindings without the names of variables.
     *
     * @return bounded description
     */
    @NotNull
    @Override
    public String toString() {
        int names = 0;
        for (final Set<String> granted : this.variables.values()) {
            names += granted.size();
        }
        return "ExternBindings[" + this.byItem.size() + " functions, " + names + " variables]";
    }

    /**
     * Couples a declared host function with its registration.
     *
     * @param item symbol of the declaration
     * @param declared signature as the file wrote it
     * @param registered equal signature of the host
     * @param isVolatile whether the declaration is marked {@code @volatile}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Function(@NotNull XiniSymbol.Item item, @NotNull FunctionSignature declared,
                           @NotNull HostSignature registered, boolean isVolatile) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Function {
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(declared, "declared");
            Objects.requireNonNull(registered, "registered");
        }
    }
}
