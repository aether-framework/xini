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
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.internal.TypeAccess;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Stores lowered types and signatures for the script declarations of one load.
 *
 * <p>Nominal structures and enumerations are keyed by declaration identity rather than by text. Aliases are transparent
 * and therefore map directly to their lowered targets. A separate {@link TypeResolver} is retained for every analysed
 * file because model conversion resolves names in the scope of one file at a time.
 *
 * <h2>Thread safety</h2>
 * Instances and all returned collections are immutable and thread-safe. Resolver implementations supplied by the
 * internal builder are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class TypeTable implements TypeMembers {

    static {
        TypeAccess.register(new Calls());
    }
    /**
     * Empty table singleton.
     */
    @NotNull private static final TypeTable EMPTY = new TypeTable(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of());
    /**
     * Structure declarations.
     */
    @NotNull private final Map<XiniSymbol.Item, StructType> structs;
    /**
     * Enumeration declarations.
     */
    @NotNull private final Map<XiniSymbol.Item, EnumType> enums;
    /**
     * Lowered alias targets.
     */
    @NotNull private final Map<XiniSymbol.Item, CheckType> aliases;
    /**
     * Constant annotations.
     */
    @NotNull private final Map<XiniSymbol.Item, CheckType> constants;
    /**
     * Function signatures.
     */
    @NotNull private final Map<XiniSymbol.Item, FunctionSignature> signatures;
    /**
     * Methods by nominal target.
     */
    @NotNull private final Map<XiniSymbol.Item, List<MethodType>> methods;
    /**
     * Methods by nominal target and normalized name, derived from {@link #methods} and excluded from equality.
     */
    @NotNull private final Map<XiniSymbol.Item, Map<String, MethodType>> methodsByName;
    /**
     * Accepted own type declarations by file, used in equality and resolver construction.
     */
    @NotNull private final Map<ResourceId, List<XiniSymbol.Item>> fileTypes;
    /**
     * Derived per-file model resolvers, excluded from equality.
     */
    @NotNull private final Map<ResourceId, TypeResolver> resolvers;
    /**
     * Unit declarations by quantity item.
     */
    @NotNull private final Map<XiniSymbol.Item, QuantityDeclaration> quantities;

    /**
     * Stores immutable maps built by script analysis.
     *
     * @param structs structures by declaration identity
     * @param enums enumerations by declaration identity
     * @param aliases aliases by declaration identity
     * @param constants constants by declaration identity
     * @param signatures functions by declaration identity
     * @param methods methods by nominal target
     * @param fileTypes own accepted type declarations by file
     * @param resolvers derived model resolvers by file
     * @param quantities unit declarations by quantity item
     * @throws NullPointerException if a map, key, value, or nested list element is {@code null}
     */
    private TypeTable(@NotNull final Map<XiniSymbol.Item, StructType> structs,
                      @NotNull final Map<XiniSymbol.Item, EnumType> enums,
                      @NotNull final Map<XiniSymbol.Item, CheckType> aliases,
                      @NotNull final Map<XiniSymbol.Item, CheckType> constants,
                      @NotNull final Map<XiniSymbol.Item, FunctionSignature> signatures,
                      @NotNull final Map<XiniSymbol.Item, List<MethodType>> methods,
                      @NotNull final Map<ResourceId, List<XiniSymbol.Item>> fileTypes,
                      @NotNull final Map<ResourceId, TypeResolver> resolvers,
                      @NotNull final Map<XiniSymbol.Item, QuantityDeclaration> quantities) {
        this.structs = copyMap(structs, "structs");
        this.enums = copyMap(enums, "enums");
        this.aliases = copyMap(aliases, "aliases");
        this.constants = copyMap(constants, "constants");
        this.signatures = copyMap(signatures, "signatures");
        this.methods = copyListMap(methods, "methods");
        this.methodsByName = indexMethods(this.methods);
        this.fileTypes = copyListMap(fileTypes, "fileTypes");
        this.resolvers = copyMap(resolvers, "resolvers");
        this.quantities = copyMap(quantities, "quantities");
    }

    /**
     * Returns an empty type table.
     *
     * @return shared immutable empty table
     */
    @NotNull
    public static TypeTable empty() {
        return EMPTY;
    }

    /**
     * Creates a table from analysis-owned immutable data.
     *
     * <p>This factory is public only so the implementation package can construct the public result. Callers normally
     * obtain a table from {@link de.splatgames.aether.xini.script.XiniScriptQueries#TYPE_TABLE}.
     *
     * @param structs structures by declaration identity
     * @param enums enumerations by declaration identity
     * @param aliases aliases by declaration identity
     * @param constants constants by declaration identity
     * @param signatures functions by declaration identity
     * @param methods methods by nominal target
     * @param fileTypes own accepted type declarations by file
     * @param resolvers derived model resolvers by file
     * @return immutable type table
     * @throws NullPointerException if a map, key, value, or nested list element is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    public static TypeTable create(@NotNull final Map<XiniSymbol.Item, StructType> structs,
                                   @NotNull final Map<XiniSymbol.Item, EnumType> enums,
                                   @NotNull final Map<XiniSymbol.Item, CheckType> aliases,
                                   @NotNull final Map<XiniSymbol.Item, CheckType> constants,
                                   @NotNull final Map<XiniSymbol.Item, FunctionSignature> signatures,
                                   @NotNull final Map<XiniSymbol.Item, List<MethodType>> methods,
                                   @NotNull final Map<ResourceId, List<XiniSymbol.Item>> fileTypes,
                                   @NotNull final Map<ResourceId, TypeResolver> resolvers) {
        return create(structs, enums, aliases, constants, signatures, methods, fileTypes, resolvers, Map.of());
    }

    /**
     * Creates a table from provider-owned maps, with the unit declarations of the quantity items.
     *
     * @param structs lowered structs
     * @param enums lowered enums
     * @param aliases lowered aliases
     * @param constants lowered constant annotations
     * @param signatures lowered function signatures
     * @param methods accepted methods
     * @param fileTypes accepted type declarations per file
     * @param resolvers model type resolvers per file
     * @param quantities unit declarations by quantity item
     * @return immutable table
     * @throws NullPointerException if a map, key or value is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    public static TypeTable create(@NotNull final Map<XiniSymbol.Item, StructType> structs,
                                   @NotNull final Map<XiniSymbol.Item, EnumType> enums,
                                   @NotNull final Map<XiniSymbol.Item, CheckType> aliases,
                                   @NotNull final Map<XiniSymbol.Item, CheckType> constants,
                                   @NotNull final Map<XiniSymbol.Item, FunctionSignature> signatures,
                                   @NotNull final Map<XiniSymbol.Item, List<MethodType>> methods,
                                   @NotNull final Map<ResourceId, List<XiniSymbol.Item>> fileTypes,
                                   @NotNull final Map<ResourceId, TypeResolver> resolvers,
                                   @NotNull final Map<XiniSymbol.Item, QuantityDeclaration> quantities) {
        return new TypeTable(structs, enums, aliases, constants, signatures, methods, fileTypes, resolvers,
                quantities);
    }

    /**
     * Returns a structure description by nominal declaration identity.
     *
     * @param declaration structure declaration
     * @return structure description, or {@code null}
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @Nullable
    public StructType struct(@NotNull final XiniSymbol.Item declaration) {
        return this.structs.get(Objects.requireNonNull(declaration, "declaration"));
    }

    /**
     * Returns an enumeration description by nominal declaration identity.
     *
     * @param declaration enumeration declaration
     * @return enumeration description, or {@code null}
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @Nullable
    public EnumType enumType(@NotNull final XiniSymbol.Item declaration) {
        return this.enums.get(Objects.requireNonNull(declaration, "declaration"));
    }

    /**
     * Returns the transparent target of an alias.
     *
     * @param declaration alias declaration
     * @return lowered target, including {@link CheckType#ERROR} for a poisoned alias, or {@code null}
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @Nullable
    public CheckType alias(@NotNull final XiniSymbol.Item declaration) {
        return this.aliases.get(Objects.requireNonNull(declaration, "declaration"));
    }

    /**
     * Returns a constant's annotated type.
     *
     * @param declaration constant declaration
     * @return lowered annotation, or {@code null}
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @Nullable
    public CheckType constantType(@NotNull final XiniSymbol.Item declaration) {
        return this.constants.get(Objects.requireNonNull(declaration, "declaration"));
    }

    /**
     * Returns a function or external-function signature.
     *
     * @param declaration function declaration
     * @return lowered signature, or {@code null}
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @Nullable
    public FunctionSignature signature(@NotNull final XiniSymbol.Item declaration) {
        return this.signatures.get(Objects.requireNonNull(declaration, "declaration"));
    }

    /**
     * Returns implementation methods for a nominal type in source order.
     *
     * @param type nominal structure or enumeration declaration
     * @return immutable method list, empty when none were accepted
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<MethodType> methods(@NotNull final XiniSymbol.Item type) {
        return this.methods.getOrDefault(Objects.requireNonNull(type, "type"), List.of());
    }

    /**
     * Finds one implementation method by normalized name.
     *
     * @param type nominal structure or enumeration declaration
     * @param name source spelling to normalize to NFC
     * @return first accepted method, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public MethodType method(@NotNull final XiniSymbol.Item type, @NotNull final String name) {
        final String normalized = ScriptIdentifiers.normalize(Objects.requireNonNull(name, "name"));
        return this.methodsByName.getOrDefault(Objects.requireNonNull(type, "type"), Map.of()).get(normalized);
    }

    /**
     * Returns the unit declaration behind a quantity item.
     *
     * @param declaration quantity item
     * @return its unit declaration, poisoned or not, or {@code null} when the item is no quantity item of the load
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @Nullable
    public QuantityDeclaration quantity(@NotNull final XiniSymbol.Item declaration) {
        return this.quantities.get(Objects.requireNonNull(declaration, "declaration"));
    }

    /**
     * Returns the checker type represented by a type declaration.
     *
     * @param declaration structure, enumeration, quantity, or alias declaration
     * @return nominal declaration type, quantity atom, transparent alias target, or {@link CheckType#ERROR}, also
     *         for a poisoned unit declaration
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @NotNull
    public CheckType typeOf(@NotNull final XiniSymbol.Item declaration) {
        Objects.requireNonNull(declaration, "declaration");
        if (this.structs.containsKey(declaration) || this.enums.containsKey(declaration)) {
            return CheckType.declared(declaration);
        }
        final QuantityDeclaration quantity = this.quantities.get(declaration);
        if (quantity != null) {
            return quantity.isPoisoned() ? CheckType.ERROR : CheckType.quantity(quantity);
        }
        return this.aliases.getOrDefault(declaration, CheckType.ERROR);
    }

    /**
     * Returns the model type resolver configured for one file.
     *
     * @param file file identity
     * @return immutable resolver, or {@link TypeResolver#NONE} for an unanalysed file
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    public TypeResolver resolver(@NotNull final ResourceId file) {
        return this.resolvers.getOrDefault(Objects.requireNonNull(file, "file"), TypeResolver.NONE);
    }

    /**
     * Returns payload members of a nominal declaration in declaration order.
     *
     * @param declared nominal checker atom
     * @return immutable field and payload list, or {@code null} for an unknown or non-nominal type
     * @throws NullPointerException if {@code declared} is {@code null}
     */
    @Nullable
    @Unmodifiable
    @Override
    public List<CheckType> members(@NotNull final CheckType declared) {
        Objects.requireNonNull(declared, "declared");
        final XiniSymbol.Item declaration = declared.declaration();
        if (declaration == null) {
            return null;
        }
        final StructType struct = this.structs.get(declaration);
        if (struct != null) {
            return struct.fields().stream().map(Field::type).toList();
        }
        final EnumType enumType = this.enums.get(declaration);
        if (enumType == null) {
            return null;
        }
        return enumType.variants().stream().flatMap(variant -> variant.fields().stream()).map(Field::type).toList();
    }

    /**
     * Reports whether a nominal declaration is an enumeration with only unit variants.
     *
     * @param declared nominal checker atom
     * @return whether every variant has unit form
     * @throws NullPointerException if {@code declared} is {@code null}
     */
    @Override
    public boolean isPlainEnum(@NotNull final CheckType declared) {
        Objects.requireNonNull(declared, "declared");
        final EnumType enumType = this.enums.get(declared.declaration());
        return enumType != null && enumType.variants().stream().allMatch(variant -> variant.form() == Form.UNIT);
    }

    /**
     * Compares every stable map and excludes derived resolver instances.
     *
     * @param other candidate value
     * @return whether both tables describe equal declarations
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final TypeTable that && this.structs.equals(that.structs)
                && this.enums.equals(that.enums) && this.aliases.equals(that.aliases)
                && this.constants.equals(that.constants) && this.signatures.equals(that.signatures)
                && this.methods.equals(that.methods) && this.fileTypes.equals(that.fileTypes)
                && this.quantities.equals(that.quantities));
    }

    /**
     * Returns a deterministic structural hash of stable maps.
     *
     * @return complete content hash
     */
    @Override
    public int hashCode() {
        int result = this.structs.hashCode();
        result = 31 * result + this.enums.hashCode();
        result = 31 * result + this.aliases.hashCode();
        result = 31 * result + this.constants.hashCode();
        result = 31 * result + this.signatures.hashCode();
        result = 31 * result + this.methods.hashCode();
        result = 31 * result + this.fileTypes.hashCode();
        return 31 * result + this.quantities.hashCode();
    }

    /**
     * Returns a bounded declaration-count description.
     *
     * @return counts without source values or declaration names
     */
    @NotNull
    @Override
    public String toString() {
        final int declarationCount = this.structs.size() + this.enums.size() + this.aliases.size()
                + this.constants.size() + this.signatures.size();
        return "TypeTable[" + declarationCount + " declarations, " + this.methods.size() + " method targets]";
    }

    /**
     * Indexes methods by name, so that the search for one does not grow with their number.
     *
     * @param methods methods by nominal target
     * @return the first method of each name by nominal target
     */
    @NotNull
    private static Map<XiniSymbol.Item, Map<String, MethodType>> indexMethods(
            @NotNull final Map<XiniSymbol.Item, List<MethodType>> methods) {
        final Map<XiniSymbol.Item, Map<String, MethodType>> index = new HashMap<>();
        for (final Map.Entry<XiniSymbol.Item, List<MethodType>> entry : methods.entrySet()) {
            final Map<String, MethodType> names = new HashMap<>();
            for (final MethodType method : entry.getValue()) {
                names.putIfAbsent(method.name(), method);
            }
            index.put(entry.getKey(), Map.copyOf(names));
        }
        return Map.copyOf(index);
    }

    /**
     * Copies a map while preserving insertion order.
     *
     * @param <K> key type
     * @param <V> value type
     * @param source source map
     * @param parameter parameter name for failure messages
     * @return immutable insertion-order copy
     * @throws NullPointerException if the map, a key, or a value is {@code null}
     */
    @NotNull
    private static <K, V> Map<K, V> copyMap(@NotNull final Map<K, V> source,
                                            @NotNull final String parameter) {
        Objects.requireNonNull(source, parameter);
        final Map<K, V> copy = new LinkedHashMap<>();
        for (final Map.Entry<K, V> entry : source.entrySet()) {
            copy.put(Objects.requireNonNull(entry.getKey(), parameter + " key"),
                    Objects.requireNonNull(entry.getValue(), parameter + " value"));
        }
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Copies a map whose values are immutable lists.
     *
     * @param <K> key type
     * @param <V> list element type
     * @param source source map
     * @param parameter parameter name for failure messages
     * @return immutable map and list copy
     * @throws NullPointerException if the map, a key, a list, or a list element is {@code null}
     */
    @NotNull
    private static <K, V> Map<K, List<V>> copyListMap(@NotNull final Map<K, List<V>> source,
                                                      @NotNull final String parameter) {
        Objects.requireNonNull(source, parameter);
        final Map<K, List<V>> copy = new LinkedHashMap<>();
        for (final Map.Entry<K, List<V>> entry : source.entrySet()) {
            copy.put(Objects.requireNonNull(entry.getKey(), parameter + " key"),
                    List.copyOf(Objects.requireNonNull(entry.getValue(), parameter + " value")));
        }
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Describes a nominal structure and its fields.
     *
     * @param symbol structure declaration identity
     * @param fields immutable fields in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record StructType(@NotNull XiniSymbol.Item symbol, @NotNull @Unmodifiable List<Field> fields) {
        /**
         * Copies and validates structure components.
         *
         * @throws NullPointerException if a component or field is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public StructType {
            Objects.requireNonNull(symbol, "symbol");
            fields = List.copyOf(Objects.requireNonNull(fields, "fields"));
        }
    }

    /**
     * Describes a nominal enumeration and its variants.
     *
     * @param symbol enumeration declaration identity
     * @param variants immutable variants in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record EnumType(@NotNull XiniSymbol.Item symbol, @NotNull @Unmodifiable List<Variant> variants) {
        /**
         * Copies and validates enumeration components.
         *
         * @throws NullPointerException if a component or variant is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public EnumType {
            Objects.requireNonNull(symbol, "symbol");
            variants = List.copyOf(Objects.requireNonNull(variants, "variants"));
        }
    }

    /**
     * Describes one enumeration variant.
     *
     * @param name normalized variant name
     * @param form variant payload form
     * @param fields immutable payload fields in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Variant(@NotNull String name, @NotNull Form form, @NotNull @Unmodifiable List<Field> fields) {
        /**
         * Copies and validates variant components.
         *
         * @throws NullPointerException if a component or field is {@code null}
         * @throws IllegalArgumentException if {@code name} is not NFC
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Variant {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(form, "form");
            fields = List.copyOf(Objects.requireNonNull(fields, "fields"));
            if (!ScriptIdentifiers.isNormalized(name)) {
                throw new IllegalArgumentException("name must be NFC");
            }
        }

        /**
         * Compares the normalized name, payload form, and fields.
         *
         * @param other candidate value
         * @return whether all components are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Variant that && this.name.equals(that.name)
                    && this.form == that.form && this.fields.equals(that.fields));
        }

        /**
         * Hashes the payload form by its stable ordinal rather than enum identity.
         *
         * @return deterministic variant hash
         */
        @SuppressWarnings("EnumOrdinal")
        @Override
        public int hashCode() {
            int result = this.name.hashCode();
            result = 31 * result + this.form.ordinal();
            return 31 * result + this.fields.hashCode();
        }
    }

    /**
     * Identifies the syntax form of an enumeration variant.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Form {
        /**
         * Variant without payload.
         */
        UNIT,
        /**
         * Variant with positional payload fields.
         */
        TUPLE,
        /**
         * Variant with named payload fields.
         */
        STRUCT
    }

    /**
     * Describes one named or positional field.
     *
     * @param name normalized field name, or a decimal position for tuple payloads
     * @param type lowered field type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Field(@NotNull String name, @NotNull CheckType type) {
        /**
         * Validates field components.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code name} is not NFC
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Field {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(type, "type");
            if (!ScriptIdentifiers.isNormalized(name)) {
                throw new IllegalArgumentException("name must be NFC");
            }
        }
    }

    /**
     * Describes one accepted implementation method.
     *
     * @param name normalized method name
     * @param hasSelf whether the first parameter is the receiver
     * @param signature lowered method signature
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record MethodType(@NotNull String name, boolean hasSelf, @NotNull FunctionSignature signature) {
        /**
         * Validates method components.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code name} is not NFC
         */
        @SuppressWarnings("RequireJavadocComplete")
        public MethodType {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(signature, "signature");
            if (!ScriptIdentifiers.isNormalized(name)) {
                throw new IllegalArgumentException("name must be NFC");
            }
        }
    }

    /**
     * Gives the script implementation the members of the package {@code type} that the public API does not show.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @SuppressWarnings("removal")
    private static final class Calls implements TypeAccess.Calls {

        /**
         * Creates the implementation that {@link TypeAccess} holds.
         */
        Calls() {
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
        @Override
        @NotNull
        public TypeTable table(@NotNull final Map<XiniSymbol.Item, TypeTable.StructType> structs,
                @NotNull final Map<XiniSymbol.Item, TypeTable.EnumType> enums,
                @NotNull final Map<XiniSymbol.Item, CheckType> aliases,
                @NotNull final Map<XiniSymbol.Item, CheckType> constants,
                @NotNull final Map<XiniSymbol.Item, FunctionSignature> signatures,
                @NotNull final Map<XiniSymbol.Item, List<TypeTable.MethodType>> methods,
                @NotNull final Map<ResourceId, List<XiniSymbol.Item>> fileTypes,
                @NotNull final Map<ResourceId, TypeResolver> resolvers,
                @NotNull final Map<XiniSymbol.Item, QuantityDeclaration> quantities) {
            return TypeTable.create(structs, enums, aliases, constants, signatures, methods, fileTypes, resolvers,
                quantities);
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
        @Override
        @NotNull
        public ExternBindings bindings(@NotNull final Collection<ExternBindings.Function> functions,
                @NotNull final Set<ResourceId> clocks, @NotNull final Set<ResourceId> randoms,
                @NotNull final Map<ResourceId, ? extends Collection<String>> variables) {
            return ExternBindings.create(functions, clocks, randoms, variables);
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
        @Override
        @NotNull
        public ExternDeclarations declarations(@NotNull final Set<String> volatileFunctions,
                @NotNull final Set<String> rejectedFunctions, @Nullable final Span clock, @Nullable final Span random,
                @NotNull final List<ExternDeclarations.Variable> variables) {
            return ExternDeclarations.create(volatileFunctions, rejectedFunctions, clock, random, variables);
        }
    }
}
