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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Describes a parameter or result type of a built-in function, in which type parameters may occur.
 *
 * <p>A signature is written once for every element type a list can have, so its types are templates. A template becomes
 * a checker type when each name in it has a type. The names are {@code T}, {@code K}, {@code V} and {@code E} for the
 * arguments of the receiver type, {@code Self} for the receiver itself, and the names of the type parameters that the
 * signature declares.
 *
 * <p>A part without a name is always a {@link Fixed}: {@code List<string>} is one fixed type, not an application.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuiltinSignature
 */
@ApiStatus.Experimental
public sealed interface SignatureType {

    /**
     * Replaces every name by its type.
     *
     * @param types the type of each name that occurs; further entries are ignored
     * @return the checker type
     * @throws NullPointerException if {@code types} is {@code null}
     * @throws IllegalArgumentException if a name has no type
     */
    @NotNull
    CheckType instantiate(@NotNull final Map<String, CheckType> types);

    /**
     * Is a type without names.
     *
     * @param type the type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Fixed(@NotNull CheckType type) implements SignatureType {

        /**
         * Rejects a missing type.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Fixed {
            Objects.requireNonNull(type, "type");
        }

        /**
         * Returns the type itself.
         *
         * @param types ignored
         * @return {@link #type()}
         * @throws NullPointerException if {@code types} is {@code null}
         */
        @NotNull
        @Override
        public CheckType instantiate(@NotNull final Map<String, CheckType> types) {
            Objects.requireNonNull(types, "types");
            return this.type;
        }
    }

    /**
     * Is a name that stands for a type.
     *
     * @param name the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Variable(@NotNull String name) implements SignatureType {

        /**
         * Rejects a missing name.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Variable {
            Objects.requireNonNull(name, "name");
        }

        /**
         * Looks the name up.
         *
         * @param types the type of each name
         * @return the type of this name
         * @throws NullPointerException if {@code types} is {@code null}
         * @throws IllegalArgumentException if this name has no type
         */
        @NotNull
        @Override
        public CheckType instantiate(@NotNull final Map<String, CheckType> types) {
            final CheckType type = Objects.requireNonNull(types, "types").get(this.name);
            if (type == null) {
                throw new IllegalArgumentException("no type for " + this.name);
            }
            return type;
        }
    }

    /**
     * Is a composite type with a name somewhere inside.
     *
     * <p>The arguments have the order of {@link CheckType#arguments()}: a map has its key first, a result its value
     * first, and a function its parameters before its result.
     *
     * @param form {@code LIST}, {@code MAP}, {@code OPTIONAL}, {@code RESULT}, {@code TUPLE} or {@code FUNCTION}
     * @param arguments the parts in order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Applied(@NotNull CheckType.Form form, @NotNull @Unmodifiable List<SignatureType> arguments)
            implements SignatureType {

        /**
         * Copies the parts and checks that the form takes them.
         *
         * @throws NullPointerException if an argument or a part is {@code null}
         * @throws IllegalArgumentException if the form is no composite one or takes another number of parts
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Applied {
            Objects.requireNonNull(form, "form");
            arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
            final int count = arguments.size();
            final boolean fits = switch (form) {
                case LIST, OPTIONAL -> count == 1;
                case MAP, RESULT -> count == 2;
                case TUPLE -> count >= 2;
                case FUNCTION -> count >= 1;
                default -> false;
            };
            if (!fits) {
                throw new IllegalArgumentException(form + " does not take " + count + " arguments");
            }
        }

        /**
         * Builds the composite type from the instantiated parts.
         *
         * @param types the type of each name that occurs
         * @return the composite type
         * @throws NullPointerException if {@code types} is {@code null}
         * @throws IllegalArgumentException if a name has no type
         * @throws IllegalStateException if the form is no composite one, which the constructor rules out
         */
        @NotNull
        @Override
        public CheckType instantiate(@NotNull final Map<String, CheckType> types) {
            Objects.requireNonNull(types, "types");
            final List<CheckType> parts = new ArrayList<>(this.arguments.size());
            for (final SignatureType argument : this.arguments) {
                parts.add(argument.instantiate(types));
            }
            return switch (this.form) {
                case LIST -> CheckType.listOf(parts.getFirst());
                case OPTIONAL -> CheckType.optionalOf(parts.getFirst());
                case MAP -> CheckType.mapOf(parts.get(0), parts.get(1));
                case RESULT -> CheckType.resultOf(parts.get(0), parts.get(1));
                case TUPLE -> CheckType.tupleOf(parts);
                case FUNCTION -> CheckType.functionOf(parts.subList(0, parts.size() - 1), parts.getLast());
                default -> throw new IllegalStateException("no composite form: " + this.form);
            };
        }
    }
}
