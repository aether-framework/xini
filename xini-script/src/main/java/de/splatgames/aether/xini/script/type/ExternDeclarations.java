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

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Holds what the {@code extern} items of one file ask for.
 *
 * <p>A declaration is a request. Whether the host granted it is the business of {@link ExternBindings}. A capability
 * whose own declaration is in error still counts as declared here, so that its uses are not reported as well.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExternBindings
 */
@ApiStatus.Experimental
public final class ExternDeclarations {

    /**
     * Declares nothing, as a file whose script is not analysed.
     */
    @NotNull
    public static final ExternDeclarations EMPTY =
            new ExternDeclarations(Set.of(), Set.of(), null, null, Map.of());

    /**
     * Names of the functions marked {@code @volatile}.
     */
    @NotNull
    private final Set<String> volatileFunctions;
    /**
     * Names of the functions without a usable declaration.
     */
    @NotNull
    private final Set<String> rejectedFunctions;
    /**
     * First request of the clock, or {@code null}.
     */
    @Nullable
    private final Span clock;
    /**
     * First request of random numbers, or {@code null}.
     */
    @Nullable
    private final Span random;
    /**
     * First requests of environment variables by exact name, in source order.
     */
    @NotNull
    private final Map<String, Variable> byName;
    /**
     * The same requests as a list.
     */
    @NotNull
    private final @Unmodifiable List<Variable> variables;

    /**
     * Stores immutable parts.
     *
     * @param volatileFunctions names of volatile functions
     * @param rejectedFunctions names of functions without a usable declaration
     * @param clock first request of the clock, or {@code null}
     * @param random first request of random numbers, or {@code null}
     * @param byName variable requests in source order
     */
    private ExternDeclarations(@NotNull final Set<String> volatileFunctions,
                               @NotNull final Set<String> rejectedFunctions, @Nullable final Span clock,
                               @Nullable final Span random, @NotNull final Map<String, Variable> byName) {
        this.volatileFunctions = volatileFunctions;
        this.rejectedFunctions = rejectedFunctions;
        this.clock = clock;
        this.random = random;
        this.byName = byName;
        this.variables = List.copyOf(byName.values());
    }

    /**
     * Creates the declarations of one file.
     *
     * <p>This factory is public only so the implementation package can construct the public result. Callers normally
     * read it from {@code XiniScriptQueries.EXTERN_DECLARATIONS}.
     *
     * @param volatileFunctions normalized names of accepted functions marked {@code @volatile}
     * @param rejectedFunctions normalized names of functions without a usable declaration
     * @param clock first request of the clock, or {@code null}
     * @param random first request of random numbers, or {@code null}
     * @param variables first request of each variable in source order
     * @return immutable declarations
     * @throws NullPointerException if a collection or an element is {@code null}
     * @throws IllegalArgumentException if two requests name one variable
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    public static ExternDeclarations create(@NotNull final Set<String> volatileFunctions,
                                            @NotNull final Set<String> rejectedFunctions, @Nullable final Span clock,
                                            @Nullable final Span random, @NotNull final List<Variable> variables) {
        Objects.requireNonNull(variables, "variables");
        final Map<String, Variable> byName = new LinkedHashMap<>();
        for (final Variable variable : new ArrayList<>(variables)) {
            if (byName.putIfAbsent(Objects.requireNonNull(variable, "variables element").name(), variable) != null) {
                throw new IllegalArgumentException("a variable is requested twice");
            }
        }
        return new ExternDeclarations(Set.copyOf(Objects.requireNonNull(volatileFunctions, "volatileFunctions")),
                Set.copyOf(Objects.requireNonNull(rejectedFunctions, "rejectedFunctions")), clock, random,
                Collections.unmodifiableMap(byName));
    }

    /**
     * Reports whether a declared host function is marked {@code @volatile}.
     *
     * @param function function name
     * @return whether an accepted declaration of that name carries the attribute
     * @throws NullPointerException if {@code function} is {@code null}
     */
    public boolean isVolatile(@NotNull final String function) {
        return this.volatileFunctions.contains(
                ScriptIdentifiers.normalize(Objects.requireNonNull(function, "function")));
    }

    /**
     * Reports whether a host function is declared, but no declaration of it can be used.
     *
     * <p>Its name belongs to a symbol, or its signature is damaged: a parameter name stands twice, or a parameter list,
     * a name, a type or a result is missing. The declaration has its own report, so a call of it needs none. A type
     * that is written but means nothing is no such damage; the signature holds an error type for it.
     *
     * @param function function name
     * @return whether the file declares the name without a usable declaration
     * @throws NullPointerException if {@code function} is {@code null}
     */
    public boolean isRejected(@NotNull final String function) {
        return this.rejectedFunctions.contains(
                ScriptIdentifiers.normalize(Objects.requireNonNull(function, "function")));
    }

    /**
     * Returns the first {@code extern clock}.
     *
     * @return span of the capability name, or {@code null} when the clock is not declared
     */
    @Nullable
    public Span clock() {
        return this.clock;
    }

    /**
     * Returns the first {@code extern random}.
     *
     * @return span of the capability name, or {@code null} when random numbers are not declared
     */
    @Nullable
    public Span random() {
        return this.random;
    }

    /**
     * Returns the declared environment variables.
     *
     * @return first request of each name in source order
     */
    @NotNull
    public @Unmodifiable List<Variable> variables() {
        return this.variables;
    }

    /**
     * Finds a declared environment variable.
     *
     * @param name exact decoded name
     * @return first request, or {@code null} when the name is not declared
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public Variable variable(@NotNull final String name) {
        return this.byName.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Compares every declaration and its place.
     *
     * @param other value to compare
     * @return whether both values declare the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ExternDeclarations that
                && this.volatileFunctions.equals(that.volatileFunctions)
                && this.rejectedFunctions.equals(that.rejectedFunctions) && Objects.equals(this.clock, that.clock)
                && Objects.equals(this.random, that.random) && this.variables.equals(that.variables));
    }

    /**
     * Returns a structural hash.
     *
     * @return hash of every declaration
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.volatileFunctions, this.rejectedFunctions, this.clock, this.random, this.variables);
    }

    /**
     * Describes the declarations without the names of variables.
     *
     * @return bounded description
     */
    @NotNull
    @Override
    public String toString() {
        return "ExternDeclarations[" + (this.clock == null ? "" : "clock, ")
                + (this.random == null ? "" : "random, ") + this.variables.size() + " variables]";
    }

    /**
     * Describes the request of one environment variable.
     *
     * @param name decoded name
     * @param written source text of the literal, quotes included
     * @param span span of the literal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Variable(@NotNull String name, @NotNull String written, @NotNull Span span) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Variable {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(written, "written");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Describes the request without its name.
         *
         * @return bounded description
         */
        @NotNull
        @Override
        public String toString() {
            return "Variable[" + this.name.length() + " characters]";
        }
    }
}
