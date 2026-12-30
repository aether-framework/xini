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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Describes one built-in function, method or constant of the script language.
 *
 * <p>The {@link #id()} names the signature everywhere: the checker finds it by its receiver and name, and the run time
 * registers the implementation under the same id. Its part before the dot is the {@link Receiver}, the part behind it
 * the name a script writes.
 *
 * <p>Signatures exist only in {@link BuiltinSignatures#standard()}, so two of them are equal exactly when they are the
 * same object. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuiltinSignatures
 */
@ApiStatus.Experimental
public final class BuiltinSignature {

    /**
     * Kind of the built-in.
     */
    @NotNull private final Form form;
    /**
     * Types the built-in belongs to.
     */
    @NotNull private final Receiver receiver;
    /**
     * Name a script writes.
     */
    @NotNull private final String name;
    /**
     * Declared type parameters.
     */
    @NotNull private final @Unmodifiable List<TypeParameter> typeParameters;
    /**
     * Parameters without the receiver.
     */
    @NotNull private final @Unmodifiable List<Parameter> parameters;
    /**
     * Result type, or the type of a constant.
     */
    @NotNull private final SignatureType result;
    /**
     * Bound on an argument of the receiver type, or {@code null}.
     */
    @Nullable
    private final TypeParameter constraint;
    /**
     * Whether a call changes the receiver.
     */
    private final boolean mutating;
    /**
     * Written form.
     */
    @NotNull private final String text;
    /**
     * Place of the declaration.
     *
     * @since 0.2.0
     */
    @NotNull private final BuiltinDeclaration declaration;
    /**
     * Minor version of the language that introduced the built-in.
     *
     * @since 0.2.0
     */
    private final int minor;

    /**
     * Stores one parsed row.
     *
     * @param form kind of the built-in
     * @param receiver types the built-in belongs to
     * @param name name a script writes
     * @param typeParameters declared type parameters
     * @param parameters parameters without the receiver
     * @param result result type, or the type of a constant
     * @param constraint bound on an argument of the receiver type, or {@code null}
     * @param mutating whether a call changes the receiver
     * @param text written form
     * @param declaration place of the declaration
     * @param minor minor version of the language that introduced the built-in
     * @throws NullPointerException if an argument other than {@code constraint} or an element is {@code null}
     */
    BuiltinSignature(@NotNull final Form form, @NotNull final Receiver receiver, @NotNull final String name,
                     @NotNull final List<TypeParameter> typeParameters, @NotNull final List<Parameter> parameters,
                     @NotNull final SignatureType result, @Nullable final TypeParameter constraint,
                     final boolean mutating, @NotNull final String text,
                     @NotNull final BuiltinDeclaration declaration, final int minor) {
        this.form = Objects.requireNonNull(form, "form");
        this.receiver = Objects.requireNonNull(receiver, "receiver");
        this.name = Objects.requireNonNull(name, "name");
        this.typeParameters = List.copyOf(Objects.requireNonNull(typeParameters, "typeParameters"));
        this.parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        this.result = Objects.requireNonNull(result, "result");
        this.constraint = constraint;
        this.mutating = mutating;
        this.text = Objects.requireNonNull(text, "text");
        this.declaration = Objects.requireNonNull(declaration, "declaration");
        this.minor = minor;
    }

    /**
     * Returns the id, such as {@code string.len} or {@code prelude.min}.
     *
     * @return the receiver key, a dot and the name
     */
    @NotNull
    public String id() {
        return this.receiver.key() + '.' + this.name;
    }

    /**
     * Returns the types the built-in belongs to.
     *
     * @return the receiver; {@link Receiver#PRELUDE} exactly for a free function
     */
    @NotNull
    public Receiver receiver() {
        return this.receiver;
    }

    /**
     * Returns the name a script writes.
     *
     * @return the name
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns how a script uses the built-in.
     *
     * @return the form
     */
    @NotNull
    public Form form() {
        return this.form;
    }

    /**
     * Returns the type parameters that the built-in declares itself.
     *
     * <p>The arguments of the receiver type, such as the {@code T} of a list, are not among them.
     *
     * @return the immutable type parameters in order
     */
    @NotNull
    public @Unmodifiable List<TypeParameter> typeParameters() {
        return this.typeParameters;
    }

    /**
     * Returns the parameters of a call.
     *
     * @return the immutable parameters in order, without the receiver; empty for a constant
     */
    @NotNull
    public @Unmodifiable List<Parameter> parameters() {
        return this.parameters;
    }

    /**
     * Returns the type of a call, or of the constant.
     *
     * @return the result type
     */
    @NotNull
    public SignatureType result() {
        return this.result;
    }

    /**
     * Returns the bound that an argument of the receiver type must satisfy, written behind {@code where}.
     *
     * <p>{@code List.sum} has one: the {@code T} of its receiver is numeric.
     *
     * @return the name and the bound, or {@code null} when every receiver type will do; never explicit
     */
    @Nullable
    public TypeParameter constraint() {
        return this.constraint;
    }

    /**
     * Reports whether a call changes its receiver, which therefore must be a place that can be assigned.
     *
     * @return {@code true} for a method such as {@code List.push}
     */
    public boolean isMutating() {
        return this.mutating;
    }

    /**
     * Returns the written form, for example {@code List.get(i: int) -> T?} or {@code duration: const ZERO: Self}.
     *
     * @return the signature on one line
     */
    @NotNull
    public String text() {
        return this.text;
    }

    /**
     * Returns where the standard library declares the built-in.
     *
     * @return the library file and the ranges in it
     * @since 0.2.0
     */
    @NotNull
    public BuiltinDeclaration declaration() {
        return this.declaration;
    }

    /**
     * Returns the version of the language that introduced the built-in.
     *
     * <p>A file that starts with {@code #xini 1.N} can use the built-ins up to the minor version {@code N}.
     *
     * @return the minor version behind {@code 1.}, 0 for everything that version 1.0 has
     * @since 0.2.0
     */
    public int minor() {
        return this.minor;
    }

    /**
     * Returns the written form.
     *
     * @return {@link #text()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.text;
    }

    /**
     * Tells how a script uses a built-in.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Form {
        /**
         * A free function, called by its name.
         */
        FUNCTION,
        /**
         * A method, called on a value.
         */
        METHOD,
        /**
         * A constant of a type, read as {@code type::NAME}.
         */
        CONSTANT
    }

    /**
     * Names the types that a built-in belongs to.
     *
     * <p>A type can belong to several receivers: an {@code int} has the methods of {@link #INTEGER}, {@link #NUMERIC}
     * and {@link #DISPLAYABLE}. No name occurs twice for one type, except that a built-in of a nearer receiver hides
     * the one that {@link #ANY} has under the same name.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Receiver {
        /**
         * No type: the free functions.
         */
        PRELUDE("prelude"),
        /**
         * The eight bounded integer types.
         */
        INTEGER("integer"),
        /**
         * {@code float} and {@code double}.
         */
        FLOAT("float"),
        /**
         * Every integer and floating-point type.
         */
        NUMERIC("numeric"),
        /**
         * Every type whose values have a text form.
         */
        DISPLAYABLE("displayable"),
        /**
         * {@code char}.
         */
        CHAR("char"),
        /**
         * {@code string}.
         */
        STRING("string"),
        /**
         * {@code List<T>}.
         */
        LIST("List", "T"),
        /**
         * {@code Map<K, V>}.
         */
        MAP("Map", "K", "V"),
        /**
         * {@code T?}.
         */
        OPTION("Option", "T"),
        /**
         * {@code Result<T, E>}.
         */
        RESULT("Result", "T", "E"),
        /**
         * {@code duration}.
         */
        DURATION("duration"),
        /**
         * {@code size}.
         */
        SIZE("size"),
        /**
         * {@code date}.
         */
        DATE("date"),
        /**
         * {@code time}.
         */
        TIME("time"),
        /**
         * {@code datetime}.
         */
        DATETIME("datetime"),
        /**
         * {@code offsetdatetime}.
         */
        OFFSETDATETIME("offsetdatetime"),
        /**
         * {@code period}.
         */
        PERIOD("period"),
        /**
         * {@code Section}.
         */
        SECTION("Section"),
        /**
         * Every type that has values.
         *
         * @since 0.2.0
         */
        ANY("Any");

        /**
         * Part of an id before the dot.
         */
        @NotNull private final String key;
        /**
         * Names of the arguments of the receiver type.
         */
        @NotNull private final @Unmodifiable List<String> variables;

        /**
         * Stores the key and the argument names.
         *
         * @param key part of an id before the dot
         * @param variables names of the arguments of the receiver type
         */
        Receiver(@NotNull final String key, @NotNull final String... variables) {
            this.key = key;
            this.variables = List.of(variables);
        }

        /**
         * Returns the part of an id before the dot.
         *
         * @return the key
         */
        @NotNull
        public String key() {
            return this.key;
        }

        /**
         * Reports whether the built-ins of this receiver belong to a type.
         *
         * @param type the type to test
         * @return whether values of the type have these built-ins; {@code false} for the error type, {@code never} and
         *         a type variable
         * @throws NullPointerException if {@code type} is {@code null}
         */
        public boolean accepts(@NotNull final CheckType type) {
            Objects.requireNonNull(type, "type");
            return switch (this) {
                case PRELUDE -> false;
                case INTEGER -> TypeRules.isInteger(type);
                case FLOAT -> TypeRules.isFloat(type);
                case NUMERIC -> TypeRules.isInteger(type) || TypeRules.isFloat(type);
                case DISPLAYABLE -> TypeRules.isDisplayable(type);
                case CHAR -> CheckType.CHAR.equals(type);
                case STRING -> CheckType.STRING.equals(type);
                case LIST -> type.form() == CheckType.Form.LIST;
                case MAP -> type.form() == CheckType.Form.MAP;
                case OPTION -> type.form() == CheckType.Form.OPTIONAL;
                case RESULT -> type.form() == CheckType.Form.RESULT;
                case DURATION -> CheckType.DURATION.equals(type);
                case SIZE -> CheckType.SIZE.equals(type);
                case DATE -> isAtom(type, XiniType.DATE);
                case TIME -> isAtom(type, XiniType.TIME);
                case DATETIME -> isAtom(type, XiniType.DATETIME);
                case OFFSETDATETIME -> isAtom(type, XiniType.OFFSET_DATETIME);
                case PERIOD -> isAtom(type, XiniType.PERIOD);
                case SECTION -> type.form() == CheckType.Form.SECTION;
                case ANY -> type.form() != CheckType.Form.ERROR && type.form() != CheckType.Form.NEVER
                        && type.form() != CheckType.Form.VARIABLE;
            };
        }

        /**
         * Gives the names that the receiver type settles their types.
         *
         * <p>For a {@code List<int>} that is {@code T} with {@code int}; for a type without arguments it is
         * {@code Self} with the type itself.
         *
         * @param type a type this receiver {@linkplain #accepts(CheckType) accepts}
         * @return the immutable types by name, to be completed with the declared type parameters
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if this receiver does not accept the type
         */
        @NotNull
        public @Unmodifiable Map<String, CheckType> bind(@NotNull final CheckType type) {
            if (!this.accepts(type)) {
                throw new IllegalArgumentException(type.name() + " is no receiver of " + this.key);
            }
            final List<CheckType> arguments = type.arguments();
            return switch (this.variables.size()) {
                case 0 -> Map.of("Self", type);
                case 1 -> Map.of(this.variables.getFirst(), arguments.getFirst());
                default -> Map.of(this.variables.get(0), arguments.get(0), this.variables.get(1), arguments.get(1));
            };
        }

        /**
         * Returns the names a signature of this receiver may use without declaring them.
         *
         * @return the argument names, or {@code Self} for a type without arguments; empty for free functions
         */
        @NotNull
        @Unmodifiable List<String> names() {
            if (this == PRELUDE) {
                return List.of();
            }
            return this.variables.isEmpty() ? List.of("Self") : this.variables;
        }

        /**
         * Compares a type with a built-in atom.
         *
         * @param type the type
         * @param atom the atom
         * @return whether the type is that undeclared atom
         */
        private static boolean isAtom(@NotNull final CheckType type, @NotNull final XiniType atom) {
            return !type.isDeclared() && atom.equals(type.atom());
        }
    }

    /**
     * Is a parameter of a built-in.
     *
     * @param name name shown in messages and documentation
     * @param type type of the argument
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Parameter(@NotNull String name, @NotNull SignatureType type) {

        /**
         * Rejects missing parts.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Parameter {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(type, "type");
        }
    }

    /**
     * Is a type parameter of a built-in, or an argument of its receiver type with a bound.
     *
     * @param name the name
     * @param bound the types it can stand for
     * @param explicit whether no parameter mentions it, so that the caller has to write it, as in
     *        {@code n.to<long>()}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TypeParameter(@NotNull String name, @NotNull Bound bound, boolean explicit) {

        /**
         * Rejects missing parts.
         *
         * @throws NullPointerException if {@code name} or {@code bound} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TypeParameter {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(bound, "bound");
        }
    }

    /**
     * Limits the types that a type parameter can stand for.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Bound {
        /**
         * Every type.
         */
        ANY("any", "any type"),
        /**
         * The integer and floating-point types.
         */
        NUMERIC("numeric", "a numeric type"),
        /**
         * The eight bounded integer types.
         */
        INTEGER("integer", "an integer type"),
        /**
         * {@code float} and {@code double}.
         */
        FLOAT("float", "a floating-point type"),
        /**
         * The types that have {@code <}.
         */
        ORD("ord", "a type with an order"),
        /**
         * The types whose values are data.
         */
        DATA("data", "a data type"),
        /**
         * The types that have {@code ==}.
         */
        EQUAL("equal", "a type with an equality"),
        /**
         * The targets of a conversion between numbers. {@code char} is among them, although only a {@code u32}
         * converts to it, because the bound does not know the receiver.
         */
        CAST("cast", "a numeric type or char"),
        /**
         * The types that can be read from a text.
         */
        PARSABLE("parsable", "a type that can be parsed"),
        /**
         * {@code u32} only.
         */
        U32("u32", "u32"),
        /**
         * {@code string} only.
         */
        STRING("string", "string");

        /**
         * Word that names the bound in a written signature.
         */
        @NotNull private final String key;
        /**
         * Description for messages.
         */
        @NotNull private final String phrase;

        /**
         * Stores the two spellings.
         *
         * @param key word that names the bound in a written signature
         * @param phrase description for messages
         */
        Bound(@NotNull final String key, @NotNull final String phrase) {
            this.key = key;
            this.phrase = phrase;
        }

        /**
         * Returns the word that names the bound in a written signature.
         *
         * @return the word behind the colon
         */
        @NotNull
        public String key() {
            return this.key;
        }

        /**
         * Describes the accepted types for a message.
         *
         * @return a phrase such as {@code a type with an order}
         */
        @NotNull
        public String phrase() {
            return this.phrase;
        }

        /**
         * Reports whether a type satisfies the bound.
         *
         * @param type the resolved type
         * @param members members of the declared types
         * @return whether the type is accepted; {@code true} as well when it contains an error that was reported
         *         already, and {@code false} for a type variable unless the bound is {@link #ANY}
         * @throws NullPointerException if an argument is {@code null}
         */
        public boolean accepts(@NotNull final CheckType type, @NotNull final TypeMembers members) {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(members, "members");
            if (this == ANY || type.hasError()) {
                return true;
            }
            final boolean numeric = TypeRules.isInteger(type) || TypeRules.isFloat(type);
            return switch (this) {
                case ANY -> true;
                case NUMERIC -> numeric;
                case INTEGER -> TypeRules.isInteger(type);
                case FLOAT -> TypeRules.isFloat(type);
                case ORD -> TypeRules.isOrdered(type);
                case DATA -> !TypeRules.data(type, members).isReportable();
                case EQUAL -> !TypeRules.equatable(type, members).isReportable();
                case CAST -> numeric || CheckType.CHAR.equals(type);
                case PARSABLE -> numeric || CheckType.BOOLEAN.equals(type) || CheckType.CHAR.equals(type)
                        || CheckType.DURATION.equals(type) || CheckType.SIZE.equals(type)
                        || TypeRules.isDisplayable(type) && Objects.requireNonNull(type.atom(), "atom").kind()
                        == XiniValueKind.QUANTITY;
                case U32 -> type.equals(CheckType.builtIn("u32"));
                case STRING -> CheckType.STRING.equals(type);
            };
        }
    }
}
