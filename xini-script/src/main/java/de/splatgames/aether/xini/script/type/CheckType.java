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

import de.splatgames.aether.nodes.analysis.unify.InferenceVar;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Represents every type term used by script checking and unification.
 *
 * <p>Key types are decomposed into checker-owned list, map and optional forms so inference variables can occur at any
 * position. Construction is total with respect to depth and size. Operations over a held type are iterative and
 * bounded; callers test {@link #withinLimits()} before retaining a type in a query result.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=checkTypeBasics :
 * final boolean alias = CheckType.builtIn("i32").equals(CheckType.INT);
 * final String list = CheckType.listOf(CheckType.INT).name();
 * final String optional = CheckType.optionalOf(CheckType.INT).name();
 * final String function = CheckType.functionOf(List.of(CheckType.INT), CheckType.STRING).name();
 * return List.of(alias, list, optional, function);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Equality and limits</h2>
 * Types within the limits compare structurally. A type beyond either limit compares equal only to itself, preventing an
 * exponential walk over a shared resolved DAG. The cached hash remains deterministic for every type.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Returned child lists are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniTypeStructure
 */
@SuppressWarnings({"EnumOrdinal", "ReferenceEquality"})
public final class CheckType {

    /**
     * Identifies the closed set of checker term constructors.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Form {
        /**
         * A scalar, quantity or declared key type.
         */
        ATOM,
        /**
         * The no-value function result.
         */
        UNIT,
        /**
         * The bottom type of a non-returning expression.
         */
        NEVER,
        /**
         * A section reference.
         */
        SECTION,
        /**
         * A dynamically typed configuration value.
         */
        VALUE,
        /**
         * A homogeneous list.
         */
        LIST,
        /**
         * A homogeneous map.
         */
        MAP,
        /**
         * An optional value.
         */
        OPTIONAL,
        /**
         * A success or error result.
         */
        RESULT,
        /**
         * An ordered product of at least two elements.
         */
        TUPLE,
        /**
         * A function's parameter and result types.
         */
        FUNCTION,
        /**
         * A unification variable.
         */
        VARIABLE,
        /**
         * A poison term that suppresses secondary findings.
         */
        ERROR
    }

    /**
     * Maximum supported structural depth.
     */
    public static final int MAX_DEPTH = 1_025;
    /**
     * Maximum supported tree node count.
     */
    public static final int MAX_SIZE = 65_536;
    /**
     * Maximum number of nodes expanded by {@link #name()}.
     */
    public static final int MAX_NAME_NODES = 1_024;
    /**
     * Cached hash multiplier.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * Unit type.
     */
    @NotNull public static final CheckType UNIT = leaf(Form.UNIT, null, null);
    /**
     * Bottom type.
     */
    @NotNull public static final CheckType NEVER = leaf(Form.NEVER, null, null);
    /**
     * Section-reference type.
     */
    @NotNull public static final CheckType SECTION = leaf(Form.SECTION, null, null);
    /**
     * Dynamic-value type.
     */
    @NotNull public static final CheckType VALUE = leaf(Form.VALUE, null, null);
    /**
     * Poison type.
     */
    @NotNull public static final CheckType ERROR = leaf(Form.ERROR, null, null);
    /**
     * Boolean key type.
     */
    @NotNull public static final CheckType BOOLEAN = atom(XiniType.BOOLEAN);
    /**
     * Character key type.
     */
    @NotNull public static final CheckType CHAR = atom(XiniType.CHAR);
    /**
     * String key type.
     */
    @NotNull public static final CheckType STRING = atom(XiniType.STRING);
    /**
     * Signed 32-bit key type.
     */
    @NotNull public static final CheckType INT = atom(XiniType.INT);
    /**
     * Signed 64-bit key type.
     */
    @NotNull public static final CheckType LONG = atom(XiniType.LONG);
    /**
     * Binary32 key type.
     */
    @NotNull public static final CheckType FLOAT = atom(XiniType.FLOAT);
    /**
     * Binary64 key type.
     */
    @NotNull public static final CheckType DOUBLE = atom(XiniType.DOUBLE);
    /**
     * Duration key type.
     */
    @NotNull public static final CheckType DURATION = atom(XiniType.DURATION);
    /**
     * Size key type.
     */
    @NotNull public static final CheckType SIZE = atom(XiniType.SIZE);

    /**
     * Term constructor.
     */
    @NotNull private final Form form;
    /**
     * Atom payload.
     */
    @Nullable private final XiniType atom;
    /**
     * Nominal declaration identity of a structure or enumeration atom.
     */
    @Nullable private final XiniSymbol.Item declaration;
    /**
     * Declaring file of a quantity atom, which makes two quantity types of one spelling two types.
     */
    @Nullable private final ResourceId origin;
    /**
     * Variable payload.
     */
    @Nullable private final InferenceVar variable;
    /**
     * Ordered structural children.
     */
    @NotNull private final @Unmodifiable List<CheckType> arguments;
    /**
     * Whether the term contains a variable.
     */
    private final boolean unresolved;
    /**
     * Whether the term contains poison.
     */
    private final boolean error;
    /**
     * Cached structural depth.
     */
    private final int depth;
    /**
     * Cached saturated tree size.
     */
    private final int size;
    /**
     * Cached deterministic structural hash.
     */
    private final int hash;

    /**
     * Stores one immutable term and derives all bounded properties from its direct children.
     *
     * @param form term constructor
     * @param atom atom payload
     * @param declaration nominal declaration identity
     * @param variable variable payload
     * @param arguments ordered children
     * @throws NullPointerException if {@code form}, {@code arguments}, or one of its elements is {@code null}
     */
    private CheckType(@NotNull final Form form, @Nullable final XiniType atom,
                      @Nullable final XiniSymbol.Item declaration, @Nullable final InferenceVar variable,
                      @NotNull final List<CheckType> arguments) {
        this(form, atom, declaration, null, variable, arguments);
    }

    /**
     * Stores one immutable term with an optional quantity origin and derives all bounded properties from its direct
     * children.
     *
     * @param form term constructor
     * @param atom atom payload
     * @param declaration nominal declaration identity
     * @param origin declaring file of a quantity atom
     * @param variable variable payload
     * @param arguments ordered children
     * @throws NullPointerException if {@code form}, {@code arguments}, or one of its elements is {@code null}
     */
    private CheckType(@NotNull final Form form, @Nullable final XiniType atom,
                      @Nullable final XiniSymbol.Item declaration, @Nullable final ResourceId origin,
                      @Nullable final InferenceVar variable, @NotNull final List<CheckType> arguments) {
        this.form = Objects.requireNonNull(form, "form");
        this.atom = atom;
        this.declaration = declaration;
        this.origin = origin;
        this.variable = variable;
        this.arguments = List.copyOf(arguments);
        boolean foundVariable = form == Form.VARIABLE;
        boolean foundError = form == Form.ERROR;
        int foundDepth = 0;
        long foundSize = 1L;
        int foundHash = mix(form.ordinal() + 1, atom == null ? 0 : atom.hashCode());
        if (declaration != null) {
            foundHash = mix(foundHash, declaration.hashCode());
        }
        if (origin != null) {
            foundHash = mix(foundHash, origin.hashCode());
        }
        foundHash = mix(foundHash, variable == null ? 0 : variable.index());
        for (final CheckType argument : this.arguments) {
            foundVariable |= argument.unresolved;
            foundError |= argument.error;
            foundDepth = Math.max(foundDepth, saturatedIncrement(argument.depth));
            foundSize = Math.min(Integer.MAX_VALUE, foundSize + argument.size);
            foundHash = mix(foundHash, argument.hash);
        }
        this.unresolved = foundVariable;
        this.error = foundError;
        this.depth = foundDepth;
        this.size = (int) foundSize;
        this.hash = finish(foundHash);
    }

    /**
     * Converts a key type into its checker representation without recursion.
     *
     * <p>Named types remain atoms, even when their names spell checker-only built-ins. This preserves unresolved names
     * for later declaration lookup and preserves a quantity type's identity independently of its display name.
     *
     * @param type the key type
     * @return an equal checker type
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalStateException if an internal wrapper is not a key-type wrapper
     */
    @NotNull
    public static CheckType of(@NotNull final XiniType type) {
        Objects.requireNonNull(type, "type");
        final List<Form> wrappers = new ArrayList<>();
        XiniType current = type;
        while (true) {
            if (current.isOptional()) {
                wrappers.add(Form.OPTIONAL);
                current = current.nonOptional();
                continue;
            }
            final XiniType element = current.elementType();
            if (element != null) {
                wrappers.add(Form.LIST);
                current = element;
                continue;
            }
            final XiniType value = current.valueType();
            if (value != null) {
                wrappers.add(Form.MAP);
                current = value;
                continue;
            }
            break;
        }
        CheckType result = atom(current);
        for (int index = wrappers.size() - 1; index >= 0; index--) {
            result = switch (wrappers.get(index)) {
                case OPTIONAL -> optionalOf(result);
                case LIST -> listOf(result);
                case MAP -> mapOf(STRING, result);
                default -> throw new IllegalStateException("unexpected key-type wrapper");
            };
        }
        return result;
    }

    /**
     * Creates a nominal atom for one accepted structure or enumeration declaration.
     *
     * <p>The declaration remains part of equality and unification shape. Equal names declared by different files are
     * therefore distinct checker types even though both convert to the same name-only model type.
     *
     * @param declaration structure or enumeration declaration
     * @return a new nominal atom
     * @throws NullPointerException if {@code declaration} is {@code null}
     * @throws IllegalArgumentException if the declaration is neither a structure nor an enumeration
     */
    @NotNull
    public static CheckType declared(@NotNull final XiniSymbol.Item declaration) {
        Objects.requireNonNull(declaration, "declaration");
        if (declaration.kind() != ItemKind.STRUCT && declaration.kind() != ItemKind.ENUM) {
            throw new IllegalArgumentException("a declared checker type needs a struct or enum declaration");
        }
        return new CheckType(Form.ATOM, XiniType.named(declaration.name().text()), declaration, null, List.of());
    }

    /**
     * Creates the nominal atom of a quantity type.
     *
     * <p>The atom is the declaration's model type, and the declaring file is its identity: two unit declarations
     * with the same name, base type and units in two files are two types, and neither unifies with the other. The
     * atom is no {@linkplain #declaration() declaration} of a struct or enum, so display, ordering and members treat
     * it like the built-in atom it converts to. {@link #toKeyType()} drops the origin.
     *
     * @param declaration the unit declaration
     * @return a new quantity atom whose {@link #origin()} is the declaring file
     * @throws NullPointerException if {@code declaration} is {@code null}
     * @throws IllegalArgumentException if the declaration is poisoned and has no type
     */
    @NotNull
    public static CheckType quantity(@NotNull final QuantityDeclaration declaration) {
        Objects.requireNonNull(declaration, "declaration");
        final XiniType type = declaration.type();
        if (type == null) {
            throw new IllegalArgumentException("a poisoned unit declaration has no type");
        }
        return new CheckType(Form.ATOM, type, null, declaration.resource(), null, List.of());
    }

    /**
     * Looks up a case-sensitive built-in spelling or {@code never}.
     *
     * @param name spelling to look up
     * @return the canonical checker type, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public static CheckType builtIn(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if ("never".equals(name)) {
            return NEVER;
        }
        final XiniType type = XiniType.builtIn(name);
        return type == null ? null : of(type);
    }

    /**
     * Reports whether a name denotes a type the language defines without a declaration.
     *
     * <p>These are the built-in scalar spellings and their aliases, {@code never}, and the type constructors
     * {@code List}, {@code Map}, {@code Result}, {@code Section} and {@code Value}. The lookup is case-sensitive. A
     * file may take the five constructors for types of its own from minor version 1 on, but never a name for which
     * {@link #isPrimitiveName(String)} answers {@code true}.
     *
     * @param name normalised spelling to look up
     * @return {@code true} for a built-in type name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public static boolean isBuiltInName(@NotNull final String name) {
        return BuiltinRows.isReserved(Objects.requireNonNull(name, "name"));
    }

    /**
     * Reports whether a name denotes a built-in type that no file can take for a type of its own.
     *
     * @param name normalised spelling to look up
     * @return {@code true} for a scalar spelling, an alias of one and {@code never}
     * @throws NullPointerException if {@code name} is {@code null}
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public static boolean isPrimitiveName(@NotNull final String name) {
        return builtIn(name) != null;
    }

    /**
     * Creates a list type.
     *
     * @param element element type
     * @return a new type
     * @throws NullPointerException if {@code element} is {@code null}
     */
    @NotNull
    public static CheckType listOf(@NotNull final CheckType element) {
        return composite(Form.LIST, List.of(Objects.requireNonNull(element, "element")));
    }

    /**
     * Creates a map type.
     *
     * @param key key type
     * @param value value type
     * @return a new type
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    public static CheckType mapOf(@NotNull final CheckType key, @NotNull final CheckType value) {
        return composite(Form.MAP, List.of(Objects.requireNonNull(key, "key"), Objects.requireNonNull(value, "value")));
    }

    /**
     * Creates an optional type, including a nested optional when requested.
     *
     * @param inner inner type
     * @return a new type
     * @throws NullPointerException if {@code inner} is {@code null}
     */
    @NotNull
    public static CheckType optionalOf(@NotNull final CheckType inner) {
        return composite(Form.OPTIONAL, List.of(Objects.requireNonNull(inner, "inner")));
    }

    /**
     * Creates a result type.
     *
     * @param value success type
     * @param error error type
     * @return a new type
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    public static CheckType resultOf(@NotNull final CheckType value, @NotNull final CheckType error) {
        return composite(Form.RESULT, List.of(Objects.requireNonNull(value, "value"),
                Objects.requireNonNull(error, "error")));
    }

    /**
     * Creates a tuple of at least two elements.
     * @param elements ordered element types
     * @return a new tuple type
     * @throws NullPointerException if the list or an element is null
     * @throws IllegalArgumentException if fewer than two elements are supplied
     */
    @NotNull
    public static CheckType tupleOf(@NotNull final List<CheckType> elements) {
        final List<CheckType> copied = checkedCopy(elements, "elements");
        if (copied.size() < 2) {
            throw new IllegalArgumentException("a tuple needs at least two elements");
        }
        return composite(Form.TUPLE, copied);
    }

    /**
     * Creates a function type.
     * @param parameters ordered parameter types
     * @param result result type
     * @return a new function type
     * @throws NullPointerException if an argument or element is null
     */
    @NotNull
    public static CheckType functionOf(@NotNull final List<CheckType> parameters, @NotNull final CheckType result) {
        final List<CheckType> copied = new ArrayList<>(checkedCopy(parameters, "parameters"));
        copied.add(Objects.requireNonNull(result, "result"));
        return composite(Form.FUNCTION, copied);
    }

    /**
     * Creates a variable term.
     *
     * @param variable handle
     * @return a new term
     * @throws NullPointerException if {@code variable} is {@code null}
     */
    @NotNull
    public static CheckType variable(@NotNull final InferenceVar variable) {
        return leaf(Form.VARIABLE, null, Objects.requireNonNull(variable, "variable"));
    }

    /**
     * Returns the term constructor.
     *
     * @return term form
     */
    @NotNull
    public Form form() {
        return this.form;
    }

    /**
     * Returns the atom payload.
     *
     * @return atom exactly for {@link Form#ATOM}, otherwise {@code null}
     */
    @Nullable
    public XiniType atom() {
        return this.atom;
    }

    /**
     * Returns the nominal declaration identity of a structure or enumeration atom.
     *
     * @return declaration supplied to {@link #declared(XiniSymbol.Item)}, otherwise {@code null}
     */
    @Nullable
    public XiniSymbol.Item declaration() {
        return this.declaration;
    }

    /**
     * Returns the declaring file of a quantity atom.
     *
     * @return file supplied through {@link #quantity(QuantityDeclaration)}, otherwise {@code null}
     */
    @Nullable
    public ResourceId origin() {
        return this.origin;
    }

    /**
     * Returns the variable payload.
     *
     * @return variable exactly for {@link Form#VARIABLE}, otherwise {@code null}
     */
    @Nullable
    public InferenceVar variable() {
        return this.variable;
    }

    /**
     * Returns immutable ordered structural children.
     *
     * @return child list, empty for leaves
     */
    @NotNull
    public @Unmodifiable List<CheckType> arguments() {
        return this.arguments;
    }

    /**
     * Rebuilds the same constructor with replacement children.
     * @param arguments replacement children
     * @return this instance when every child is identical, otherwise a rebuilt term
     * @throws NullPointerException if the list or an element is null
     * @throws IllegalArgumentException if the count differs
     */
    @NotNull
    public CheckType withArguments(@NotNull final List<CheckType> arguments) {
        final List<CheckType> copied = checkedCopy(arguments, "arguments");
        if (copied.size() != this.arguments.size()) {
            throw new IllegalArgumentException("expected " + this.arguments.size()
                    + " arguments, got " + copied.size());
        }
        boolean identical = true;
        for (int index = 0; index < copied.size(); index++) {
            identical &= copied.get(index) == this.arguments.get(index);
        }
        return identical ? this : new CheckType(this.form, this.atom, this.declaration, this.variable, copied);
    }

    /**
     * Reports a declaration-backed atom.
     *
     * @return whether the atom denotes a struct, enum or unresolved name
     */
    public boolean isDeclared() {
        return this.form == Form.ATOM && this.atom.kind() == XiniValueKind.TYPED
                && !this.atom.equals(XiniType.PATH) && !this.atom.equals(XiniType.URI);
    }

    /**
     * Reports absence of inference variables anywhere in the term.
     *
     * @return whether the complete term is resolved
     */
    public boolean isResolved() {
        return !this.unresolved;
    }

    /**
     * Reports poison anywhere in the term.
     *
     * @return whether the complete term contains {@link #ERROR}
     */
    public boolean hasError() {
        return this.error;
    }

    /**
     * Returns cached structural depth.
     *
     * @return zero for a leaf, otherwise one plus greatest child depth
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int depth() {
        return this.depth;
    }

    /**
     * Returns cached saturated tree size.
     *
     * @return at least one
     */
    public @Range(from = 1, to = Integer.MAX_VALUE) int size() {
        return this.size;
    }

    /**
     * Reports whether both checker limits hold.
     *
     * @return whether the type is safe for structural operations
     */
    public boolean withinLimits() {
        return this.depth <= MAX_DEPTH && this.size <= MAX_SIZE;
    }

    /**
     * Converts the term to an equal key type when that representation exists.
     *
     * @return the key type, or {@code null} for an inexpressible term or a term beyond a limit
     */
    @Nullable
    public XiniType toKeyType() {
        if (!withinLimits()) {
            return null;
        }
        final List<CheckType> order = new ArrayList<>();
        final ArrayDeque<CheckType> pending = new ArrayDeque<>();
        pending.push(this);
        while (!pending.isEmpty()) {
            final CheckType current = pending.pop();
            if (current.form != Form.ATOM && current.form != Form.LIST && current.form != Form.MAP
                    && current.form != Form.OPTIONAL) {
                return null;
            }
            order.add(current);
            for (int index = current.arguments.size() - 1; index >= 0; index--) {
                pending.push(current.arguments.get(index));
            }
        }
        final IdentityHashMap<CheckType, XiniType> converted = new IdentityHashMap<>();
        try {
            for (int index = order.size() - 1; index >= 0; index--) {
                final CheckType current = order.get(index);
                final XiniType value = switch (current.form) {
                    case ATOM -> current.atom;
                    case LIST -> {
                        final XiniType element = converted.get(current.arguments.getFirst());
                        yield element == null ? null : XiniType.listOf(element);
                    }
                    case MAP -> {
                        final XiniType mapValue = converted.get(current.arguments.get(1));
                        yield current.arguments.getFirst().equals(STRING) && mapValue != null
                                ? XiniType.mapOf(mapValue) : null;
                    }
                    case OPTIONAL -> {
                        final XiniType inner = converted.get(current.arguments.getFirst());
                        yield inner == null || inner.isOptional() ? null : inner.optional();
                    }
                    default -> null;
                };
                if (value == null) {
                    return null;
                }
                converted.put(current, value);
            }
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
        return converted.get(this);
    }

    /**
     * Returns the canonical, bounded diagnostic spelling.
     *
     * <p>At most {@value #MAX_NAME_NODES} term nodes are expanded. A larger shape ends in an ellipsis. The truth type
     * is written {@code bool}, the name that scripts write.
     *
     * @return canonical type name
     */
    @NotNull
    public String name() {
        return this.name(type -> Objects.requireNonNull(type.atom, "atom").name());
    }

    /**
     * Returns the bounded spelling of {@link #name()} with other texts for the types that a file declares.
     *
     * <p>The function is asked for every struct or enum and for every quantity type that a file declares, once per
     * occurrence. All other parts, the built-in quantity types among them, are written as {@code name()} writes
     * them.
     *
     * @param names text for a term that is a declared type or a quantity type
     * @return type name with the supplied texts
     * @throws NullPointerException if {@code names} is {@code null} or returns {@code null}
     * @since 0.2.0
     */
    @NotNull
    public String name(@NotNull final Function<? super CheckType, String> names) {
        return this.name(names, _ -> false);
    }

    /**
     * Returns the bounded spelling of {@link #name(Function)} for a file that may give the name of a built-in type
     * another meaning.
     *
     * @param names text for a term that is a declared type or a quantity type
     * @param hidden tells whether {@code List}, {@code Map}, {@code Result}, {@code Section} or {@code Value} means
     *               another type in the file; the built-in type is then written by its path
     * @return type name, for example {@code xini.prelude::List<int>}
     * @throws NullPointerException if an argument is {@code null} or {@code names} returns {@code null}
     * @since 0.2.0
     */
    @NotNull
    @ApiStatus.Experimental
    public String name(@NotNull final Function<? super CheckType, String> names,
                       @NotNull final Predicate<? super String> hidden) {
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(hidden, "hidden");
        final StringBuilder result = new StringBuilder();
        final ArrayDeque<Object> pending = new ArrayDeque<>();
        pending.push(this);
        int nodes = 0;
        while (!pending.isEmpty()) {
            final Object item = pending.pop();
            if (item instanceof String text) {
                result.append(text);
                continue;
            }
            final CheckType current = (CheckType) item;
            if (nodes >= MAX_NAME_NODES) {
                result.append("...");
                break;
            }
            nodes++;
            appendNameTask(current, pending, result, names, hidden);
        }
        return result.toString();
    }

    /**
     * Compares bounded terms structurally and over-limit terms by identity only.
     *
     * @param other value to compare
     * @return whether both values represent the same bounded term
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CheckType that) || !withinLimits() || !that.withinLimits()
                || this.hash != that.hash || this.size != that.size || this.depth != that.depth) {
            return false;
        }
        final ArrayDeque<CheckType> pending = new ArrayDeque<>();
        pending.push(that);
        pending.push(this);
        while (!pending.isEmpty()) {
            final CheckType left = pending.pop();
            final CheckType right = pending.pop();
            if (left == right) {
                continue;
            }
            if (left.form != right.form || !Objects.equals(left.atom, right.atom)
                    || !Objects.equals(left.declaration, right.declaration)
                    || !Objects.equals(left.origin, right.origin)
                    || !Objects.equals(left.variable, right.variable)
                    || left.arguments.size() != right.arguments.size()) {
                return false;
            }
            for (int index = left.arguments.size() - 1; index >= 0; index--) {
                pending.push(right.arguments.get(index));
                pending.push(left.arguments.get(index));
            }
        }
        return true;
    }

    /**
     * Returns the cached deterministic structural hash.
     *
     * @return structural hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns the canonical bounded diagnostic spelling.
     *
     * @return {@link #name()}
     */
    @NotNull
    @Override
    public String toString() {
        return name();
    }

    /**
     * Creates an atom term.
     *
     * @param type non-optional non-composite key type
     * @return atom term
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    private static CheckType atom(@NotNull final XiniType type) {
        return leaf(Form.ATOM, Objects.requireNonNull(type, "type"), null);
    }

    /**
     * Creates a child-bearing term.
     *
     * @param form constructor
     * @param arguments ordered children
     * @return new term
     */
    @NotNull
    private static CheckType composite(@NotNull final Form form, @NotNull final List<CheckType> arguments) {
        return new CheckType(form, null, null, null, arguments);
    }

    /**
     * Creates a leaf term.
     *
     * @param form constructor
     * @param atom atom payload
     * @param variable variable payload
     * @return new term
     */
    @NotNull
    private static CheckType leaf(@NotNull final Form form, @Nullable final XiniType atom,
                                  @Nullable final InferenceVar variable) {
        return new CheckType(form, atom, null, variable, List.of());
    }

    /**
     * Copies and null-checks a child list with indexed failure names.
     *
     * @param values source list
     * @param name parameter name
     * @return immutable checked copy
     * @throws NullPointerException if the list or an element is null
     */
    @NotNull
    private static List<CheckType> checkedCopy(@NotNull final List<CheckType> values,
                                               @NotNull final String name) {
        Objects.requireNonNull(values, name);
        final List<CheckType> copied = new ArrayList<>(values.size());
        for (int index = 0; index < values.size(); index++) {
            copied.add(Objects.requireNonNull(values.get(index), name + "[" + index + "]"));
        }
        return List.copyOf(copied);
    }

    /**
     * Emits one node or adds its children and punctuation to the iterative printer.
     *
     * @param type node to emit
     * @param pending remaining output tasks
     * @param result output buffer
     * @param names text for declared and quantity types
     * @param hidden tells whether the name of a built-in type means another type
     */
    private static void appendNameTask(@NotNull final CheckType type, @NotNull final ArrayDeque<Object> pending,
                                       @NotNull final StringBuilder result,
                                       @NotNull final Function<? super CheckType, String> names,
                                       @NotNull final Predicate<? super String> hidden) {
        switch (type.form) {
            case ATOM -> result.append(type.declaration != null || type.origin != null
                    ? Objects.requireNonNull(names.apply(type), "name")
                    : type.atom == XiniType.BOOLEAN ? "bool" : type.atom.name());
            case UNIT -> result.append("()");
            case NEVER -> result.append("never");
            case SECTION -> result.append(path("Section", hidden));
            case VALUE -> result.append(path("Value", hidden));
            case VARIABLE -> result.append('_');
            case ERROR -> result.append("{error}");
            case LIST -> wrap(pending, path("List", hidden) + "<", type.arguments, ", ", ">");
            case MAP -> wrap(pending, path("Map", hidden) + "<", type.arguments, ", ", ">");
            case RESULT -> wrap(pending, path("Result", hidden) + "<", type.arguments, ", ", ">");
            case TUPLE -> wrap(pending, "(", type.arguments, ", ", ")");
            case OPTIONAL -> {
                final CheckType inner = type.arguments.getFirst();
                if (inner.form == Form.OPTIONAL || inner.form == Form.FUNCTION) {
                    pending.push(")?");
                    pending.push(inner);
                    pending.push("(");
                } else {
                    pending.push("?");
                    pending.push(inner);
                }
            }
            case FUNCTION -> {
                final int resultIndex = type.arguments.size() - 1;
                final CheckType functionResult = type.arguments.get(resultIndex);
                if (functionResult.form != Form.UNIT) {
                    pending.push(functionResult);
                    pending.push(" -> ");
                }
                pending.push(")");
                for (int index = resultIndex - 1; index >= 0; index--) {
                    pending.push(type.arguments.get(index));
                    if (index > 0) {
                        pending.push(", ");
                    }
                }
                pending.push("fn(");
            }
        }
    }

    /**
     * Writes the name of a built-in type, with the path of the library where the plain name means another type.
     *
     * @param name name of the type
     * @param hidden tells whether the name means another type
     * @return the name or its path
     * @since 0.2.0
     */
    @NotNull
    private static String path(@NotNull final String name, @NotNull final Predicate<? super String> hidden) {
        return hidden.test(name) ? PreludeNames.path(name) : name;
    }

    /**
     * Adds a delimited child list to the iterative printer.
     *
     * @param pending remaining output tasks
     * @param prefix opening text
     * @param children ordered children
     * @param separator separator text
     * @param suffix closing text
     */
    private static void wrap(@NotNull final ArrayDeque<Object> pending, @NotNull final String prefix,
                             @NotNull final List<CheckType> children, @NotNull final String separator,
                             @NotNull final String suffix) {
        pending.push(suffix);
        for (int index = children.size() - 1; index >= 0; index--) {
            pending.push(children.get(index));
            if (index > 0) {
                pending.push(separator);
            }
        }
        pending.push(prefix);
    }

    /**
     * Increments a non-negative value without overflow.
     *
     * @param value source value
     * @return incremented or saturated value
     */
    private static int saturatedIncrement(final int value) {
        return value == Integer.MAX_VALUE ? Integer.MAX_VALUE : value + 1;
    }

    /**
     * Mixes one structural hash component.
     *
     * @param hash accumulated hash
     * @param component next component
     * @return mixed hash
     */
    private static int mix(final int hash, final int component) {
        return Integer.rotateLeft(hash * HASH_MULTIPLIER, 7) ^ component;
    }

    /**
     * Avalanches the structural hash.
     *
     * @param hash accumulated hash
     * @return final hash
     */
    private static int finish(final int hash) {
        int result = hash;
        result ^= result >>> 16;
        result *= 0x85EBCA6B;
        result ^= result >>> 13;
        return result;
    }
}
