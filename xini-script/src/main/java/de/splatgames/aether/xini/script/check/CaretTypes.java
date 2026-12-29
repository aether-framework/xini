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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.CapabilityFunction;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Tells what the type checker knew at a caret.
 *
 * <p>No component holds a position, because the text that was checked differs from the text of the file: an unfinished
 * expression is completed before the check. A type may contain the error type where the body does not settle it, for
 * example the element type of a list that is still empty; such a type still has its form.
 *
 * <h2>Thread safety</h2>
 * Values are immutable.
 *
 * @param receiver type of the value before the dot, {@link CheckType#SECTION} for a section, or {@code null} when the
 *        caret is behind no dot or the type is unknown
 * @param section path of the section before the dot, or {@code null} when no path names one there
 * @param changeable whether a method may change the value before the dot in place
 * @param expected type that the position asks for, the tested type for a pattern, or {@code null} when any type fits
 * @param locals visible locals and parameters, the innermost and latest first; a shadowed one is left out
 * @param call innermost call whose arguments contain the caret, or {@code null}
 * @param mutating whether keys may be assigned and a {@code mut fn} may be called there
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public record CaretTypes(@Nullable CheckType receiver, @Nullable XiniPath section, boolean changeable,
                         @Nullable CheckType expected, @NotNull @Unmodifiable List<Local> locals,
                         @Nullable Call call, boolean mutating) {

    /**
     * Answer for a caret in no checked body.
     */
    @NotNull public static final CaretTypes NONE = new CaretTypes(null, null, false, null, List.of(), null,
            false);

    /**
     * Copies the locals.
     *
     * @throws NullPointerException if {@code locals} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CaretTypes {
        locals = List.copyOf(Objects.requireNonNull(locals, "locals"));
    }

    /**
     * Names one visible local.
     *
     * @param name the normalized name
     * @param type its type, the error type when the body does not settle it
     * @param parameter whether it is a parameter of the function or of a closure
     * @param assignable whether an assignment may give it another value at the caret
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public record Local(@NotNull String name, @NotNull CheckType type, boolean parameter, boolean assignable) {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if {@code name} or {@code type} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Local {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(type, "type");
        }
    }

    /**
     * Describes the call around the caret.
     *
     * @param callee what is called
     * @param argument index of the argument that the caret is in, from 0; it may exceed the number of parameters
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public record Call(@NotNull Callee callee, int argument) {

        /**
         * Rejects a missing callee.
         *
         * @throws NullPointerException if {@code callee} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Call {
            Objects.requireNonNull(callee, "callee");
        }
    }

    /**
     * Names what a call calls.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public sealed interface Callee {

        /**
         * Names a function of a {@code script} block or of the host.
         *
         * @param item the declaration
         * @author Erik Pförtner
         * @since 0.2.0
         */
        @ApiStatus.Experimental
        record Item(@NotNull XiniSymbol.Item item) implements Callee {
        }

        /**
         * Names a declared method or associated function.
         *
         * @param owner the struct or enum
         * @param name the normalized name of the method
         * @author Erik Pförtner
         * @since 0.2.0
         */
        @ApiStatus.Experimental
        record Method(@NotNull XiniSymbol.Item owner, @NotNull String name) implements Callee {
        }

        /**
         * Names a built-in function or method.
         *
         * @param signature its signature
         * @param types what the type parameters of the signature stand for in this call, among them those of the
         *        receiver; one that is not known yet is missing
         * @author Erik Pförtner
         * @since 0.2.0
         */
        @ApiStatus.Experimental
        record Builtin(@NotNull BuiltinSignature signature, @NotNull @Unmodifiable Map<String, CheckType> types)
                implements Callee {

            /**
             * Copies the types.
             *
             * @throws NullPointerException if a component is {@code null}
             */
            @SuppressWarnings("RequireJavadocComplete")
            public Builtin {
                Objects.requireNonNull(signature, "signature");
                types = Map.copyOf(Objects.requireNonNull(types, "types"));
            }
        }

        /**
         * Names a function of a capability.
         *
         * @param function the function
         * @author Erik Pförtner
         * @since 0.2.0
         */
        @ApiStatus.Experimental
        record Capability(@NotNull CapabilityFunction function) implements Callee {
        }

        /**
         * Names a function in a section.
         *
         * @param key the path and the file of the function
         * @param type the function type, or another type when a key without a function is called
         * @author Erik Pförtner
         * @since 0.2.0
         */
        @ApiStatus.Experimental
        record Key(@NotNull ConfigurationTarget.Key key, @NotNull CheckType type) implements Callee {
        }

        /**
         * Names an enum variant whose fields have no names.
         *
         * @param owner declaration of the enum
         * @param name name of the variant
         * @author Erik Pförtner
         * @since 0.2.0
         */
        @ApiStatus.Experimental
        record Variant(@NotNull XiniSymbol.Item owner, @NotNull String name) implements Callee {
        }

        /**
         * Names a constructor of an optional value or of a result.
         *
         * @param name {@code Some}, {@code Ok} or {@code Err}
         * @param type the type of its argument, the error type when nothing settles it
         * @author Erik Pförtner
         * @since 0.2.0
         */
        @ApiStatus.Experimental
        record Constructor(@NotNull String name, @NotNull CheckType type) implements Callee {
        }

        /**
         * Names anything else of a function type, such as a local.
         *
         * @param name the name as reports show it
         * @param type the function type
         * @author Erik Pförtner
         * @since 0.2.0
         */
        @ApiStatus.Experimental
        record Value(@NotNull String name, @NotNull CheckType type) implements Callee {
        }
    }
}
