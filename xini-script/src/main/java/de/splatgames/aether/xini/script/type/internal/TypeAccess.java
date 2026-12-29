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
package de.splatgames.aether.xini.script.type.internal;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.ExternBindings;
import de.splatgames.aether.xini.script.type.ExternDeclarations;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Gives the script implementation the construction of the type facts, which the public API does not show.
 *
 * <p>The package {@code type} keeps the factories of its tables to itself. It registers its own implementation of
 * {@link Calls} when {@link TypeTable} is initialized, which the first call here makes sure of by asking for
 * {@link TypeTable#empty()}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class TypeAccess {

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private TypeAccess() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link TypeTable} is accepted, and only once. TypeTable registers
     * it while it is initialized; an implementation from another package is refused and changes nothing, so it can
     * neither replace the implementation nor keep TypeTable from initializing.
     *
     * <p>The check tells packages apart by name, which is all the class path offers: a class that another jar declares
     * in the same package passes it. It keeps a mistaken caller out and is no defence against code that shares the
     * class path.
     *
     * @param implementation implementation inside the public package
     * @throws NullPointerException if {@code implementation} is {@code null}
     * @throws IllegalArgumentException if {@code implementation} lies in another package
     * @throws IllegalStateException if an implementation is registered already
     */
    public static synchronized void register(@NotNull final Calls implementation) {
        if (!Objects.requireNonNull(implementation, "implementation").getClass().getPackageName()
                .equals(TypeTable.class.getPackageName())) {
            throw new IllegalArgumentException("only TypeTable registers this access");
        }
        if (TypeAccess.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        TypeAccess.calls = implementation;
    }

    /**
     * Returns the registered implementation, after initializing the public package if necessary.
     *
     * @return registered implementation
     */
    @NotNull
    private static Calls calls() {
        final Calls registered = TypeAccess.calls;
        if (registered != null) {
            return registered;
        }
        // Asking for the empty instance initializes TypeTable, which registers its implementation. The module reaches
        // no reflection API, so java.lang.invoke cannot do it.
        Objects.requireNonNull(TypeTable.empty(), "empty");
        return Objects.requireNonNull(TypeAccess.calls, "TypeTable registers no implementation");
    }

    /**
     * Creates the type table of an analysed graph.
     *
     * @param structs struct types per item
     * @param enums enum types per item
     * @param aliases alias targets per item
     * @param constants constant types per item
     * @param signatures function signatures per item
     * @param methods methods per owner
     * @param fileTypes types per file
     * @param resolvers type resolvers per file
     * @param quantities quantity declarations per item
     * @return a new immutable table
     * @throws NullPointerException if a map, key or value is {@code null}
     */
    @NotNull
    public static TypeTable table(@NotNull final Map<XiniSymbol.Item, TypeTable.StructType> structs,
            @NotNull final Map<XiniSymbol.Item, TypeTable.EnumType> enums,
            @NotNull final Map<XiniSymbol.Item, CheckType> aliases,
            @NotNull final Map<XiniSymbol.Item, CheckType> constants,
            @NotNull final Map<XiniSymbol.Item, FunctionSignature> signatures,
            @NotNull final Map<XiniSymbol.Item, List<TypeTable.MethodType>> methods,
            @NotNull final Map<ResourceId, List<XiniSymbol.Item>> fileTypes,
            @NotNull final Map<ResourceId, TypeResolver> resolvers,
            @NotNull final Map<XiniSymbol.Item, QuantityDeclaration> quantities) {
        return calls().table(structs, enums, aliases, constants, signatures, methods, fileTypes, resolvers, quantities);
    }

    /**
     * Creates the bindings of the extern declarations.
     *
     * @param functions bound functions
     * @param clocks files that bind the clock
     * @param randoms files that bind the random source
     * @param variables bound variables per file
     * @return new immutable bindings
     * @throws IllegalArgumentException if one declaration is bound twice
     * @throws NullPointerException if a collection, a key, a value or an element is {@code null}
     */
    @NotNull
    public static ExternBindings bindings(@NotNull final Collection<ExternBindings.Function> functions,
            @NotNull final Set<ResourceId> clocks, @NotNull final Set<ResourceId> randoms,
            @NotNull final Map<ResourceId, ? extends Collection<String>> variables) {
        return calls().bindings(functions, clocks, randoms, variables);
    }

    /**
     * Creates the extern declarations of one file.
     *
     * @param volatileFunctions functions declared volatile
     * @param rejectedFunctions functions that were rejected
     * @param clock the clock request, or {@code null}
     * @param random the random request, or {@code null}
     * @param variables requested variables
     * @return new immutable declarations
     * @throws IllegalArgumentException if two requests name one variable
     * @throws NullPointerException if a collection or an element is {@code null}
     */
    @NotNull
    public static ExternDeclarations declarations(@NotNull final Set<String> volatileFunctions,
            @NotNull final Set<String> rejectedFunctions, @Nullable final Span clock, @Nullable final Span random,
            @NotNull final List<ExternDeclarations.Variable> variables) {
        return calls().declarations(volatileFunctions, rejectedFunctions, clock, random, variables);
    }

    /**
     * Members of the public package that the bridge reaches.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public interface Calls {
        /**
         * Creates the type table of an analysed graph.
         *
         * @param structs struct types per item
         * @param enums enum types per item
         * @param aliases alias targets per item
         * @param constants constant types per item
         * @param signatures function signatures per item
         * @param methods methods per owner
         * @param fileTypes types per file
         * @param resolvers type resolvers per file
         * @param quantities quantity declarations per item
         * @return a new immutable table
         * @throws NullPointerException if a map, key or value is {@code null}
         */
        @NotNull
        TypeTable table(@NotNull final Map<XiniSymbol.Item, TypeTable.StructType> structs,
                @NotNull final Map<XiniSymbol.Item, TypeTable.EnumType> enums,
                @NotNull final Map<XiniSymbol.Item, CheckType> aliases,
                @NotNull final Map<XiniSymbol.Item, CheckType> constants,
                @NotNull final Map<XiniSymbol.Item, FunctionSignature> signatures,
                @NotNull final Map<XiniSymbol.Item, List<TypeTable.MethodType>> methods,
                @NotNull final Map<ResourceId, List<XiniSymbol.Item>> fileTypes,
                @NotNull final Map<ResourceId, TypeResolver> resolvers,
                @NotNull final Map<XiniSymbol.Item, QuantityDeclaration> quantities);

        /**
         * Creates the bindings of the extern declarations.
         *
         * @param functions bound functions
         * @param clocks files that bind the clock
         * @param randoms files that bind the random source
         * @param variables bound variables per file
         * @return new immutable bindings
         * @throws IllegalArgumentException if one declaration is bound twice
         * @throws NullPointerException if a collection, a key, a value or an element is {@code null}
         */
        @NotNull
        ExternBindings bindings(@NotNull final Collection<ExternBindings.Function> functions,
                @NotNull final Set<ResourceId> clocks, @NotNull final Set<ResourceId> randoms,
                @NotNull final Map<ResourceId, ? extends Collection<String>> variables);

        /**
         * Creates the extern declarations of one file.
         *
         * @param volatileFunctions functions declared volatile
         * @param rejectedFunctions functions that were rejected
         * @param clock the clock request, or {@code null}
         * @param random the random request, or {@code null}
         * @param variables requested variables
         * @return new immutable declarations
         * @throws IllegalArgumentException if two requests name one variable
         * @throws NullPointerException if a collection or an element is {@code null}
         */
        @NotNull
        ExternDeclarations declarations(@NotNull final Set<String> volatileFunctions,
                @NotNull final Set<String> rejectedFunctions, @Nullable final Span clock, @Nullable final Span random,
                @NotNull final List<ExternDeclarations.Variable> variables);
    }
}
