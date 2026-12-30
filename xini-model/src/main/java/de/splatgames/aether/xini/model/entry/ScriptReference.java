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

package de.splatgames.aether.xini.model.entry;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * One thing that the script of a computed key names and that the file around it supplies.
 *
 * <p>The references of a script are what an export has to find again where it writes the script as source. A name
 * of the language, of a host function or of a host constant is no reference: the host supplies it again. Everything
 * the script takes from files is one of the variants below, so that a kind of reference nobody foresaw cannot be
 * mistaken for a harmless one: {@link Unsupported} names it, and an export refuses it.
 *
 * <h2>Thread safety</h2>
 * Every variant is an immutable record.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public sealed interface ScriptReference
        permits ScriptReference.Key, ScriptReference.Quantity, ScriptReference.Unit, ScriptReference.Item,
                ScriptReference.Minor, ScriptReference.BuiltInType, ScriptReference.Unsupported {

    /**
     * Describes the reference for a message.
     *
     * @return a short phrase that names the kind and the name of the thing
     */
    @NotNull
    String describe();

    /**
     * A configuration key that the script reads, in the definition that the key has when the script runs.
     *
     * @param path the absolute path of the key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Key(@NotNull XiniPath path) implements ScriptReference {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Key {
            Objects.requireNonNull(path, "path");
        }

        /**
         * Describes the reference for a message.
         *
         * @return the description of the reference
         */
        @NotNull
        @Override
        public String describe() {
            return "key " + this.path;
        }
    }

    /**
     * A quantity type or a unit of it, which the script names.
     *
     * @param type the quantity type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Quantity(@NotNull XiniType type) implements ScriptReference {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Quantity {
            Objects.requireNonNull(type, "type");
        }

        /**
         * Describes the reference for a message.
         *
         * @return the description of the reference
         */
        @NotNull
        @Override
        public String describe() {
            return "unit type " + this.type.nonOptional().name();
        }
    }

    /**
     * A unit that the script writes without the unit type, so that the checker found the type by the name of the
     * unit among the types in scope.
     *
     * <p>The flattened file holds every unit type in one scope, so the name stays unambiguous only if no second
     * type of the written file declares the same unit.
     *
     * @param name the name of the unit as the script writes it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Unit(@NotNull String name) implements ScriptReference {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Unit {
            Objects.requireNonNull(name, "name");
        }

        /**
         * Describes the reference for a message.
         *
         * @return the description of the reference
         */
        @NotNull
        @Override
        public String describe() {
            return "unit `" + this.name + "`, which the script writes without its type";
        }
    }

    /**
     * A declaration of a file that an export never carries, such as a function, a constant, a structure or an
     * enumeration.
     *
     * @param description the kind and the name of the declaration
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Item(@NotNull String description) implements ScriptReference {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code description} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Item {
            Objects.requireNonNull(description, "description");
        }

        /**
         * Describes the reference for a message.
         *
         * @return the description of the reference
         */
        @NotNull
        @Override
        public String describe() {
            return this.description;
        }
    }

    /**
     * The built-in symbol {@code xini.minor}, which tells the minor version of the file that the script is in.
     *
     * <p>A flattened export writes one header for all files, so the symbol keeps its value only where the written
     * minor version equals the one of the file.
     *
     * @param minor the minor version that the script read
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    record Minor(int minor) implements ScriptReference {

        /**
         * Describes the reference for a message.
         *
         * @return the description of the reference
         */
        @NotNull
        @Override
        public String describe() {
            return "built-in symbol `xini.minor`, which the file tells as " + this.minor;
        }
    }

    /**
     * A built-in type that the script writes by its plain name and that a file of its own could give another meaning
     * to: {@code List}, {@code Map}, {@code Result}, {@code Section} or {@code Value}.
     *
     * <p>The text of a script is copied by an export, never changed. A flattened file holds the unit types of all its
     * files in one scope, so the plain name keeps its meaning only if the written file declares no unit type of that
     * name. A name that the script writes with its path, {@code xini.prelude::List}, or that means a type of the file
     * is no such reference.
     *
     * @param name the name of the built-in type
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    record BuiltInType(@NotNull String name) implements ScriptReference {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public BuiltInType {
            Objects.requireNonNull(name, "name");
        }

        /**
         * Describes the reference for a message.
         *
         * @return the description of the reference
         */
        @NotNull
        @Override
        public String describe() {
            return "built-in type `" + this.name + "`, which the script writes without its path";
        }
    }

    /**
     * A reference of a kind that an export cannot carry, or that nobody can tell the kind of.
     *
     * @param description what the script names and why it cannot be carried
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Unsupported(@NotNull String description) implements ScriptReference {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code description} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Unsupported {
            Objects.requireNonNull(description, "description");
        }

        /**
         * Describes the reference for a message.
         *
         * @return the description of the reference
         */
        @NotNull
        @Override
        public String describe() {
            return this.description;
        }
    }
}
