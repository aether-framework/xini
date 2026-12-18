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

package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.nodes.runtime.code.BooleanCode;
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Holds the compiled code of one built-in call in the form of its result.
 *
 * <p>The form says which primitive the code returns. The compiler takes the code out once, while it compiles the
 * script, so a running script never looks at this wrapper.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuiltinBody
 */
@ApiStatus.Experimental
public sealed interface BuiltinCode {

    /**
     * Holds code that returns a canonical integer carrier.
     *
     * @param code code of the call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OfLong(@NotNull LongCode code) implements BuiltinCode {

        /**
         * Rejects missing code.
         *
         * @throws NullPointerException if {@code code} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OfLong {
            Objects.requireNonNull(code, "code");
        }
    }

    /**
     * Holds code that returns a floating-point number.
     *
     * @param code code of the call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OfDouble(@NotNull DoubleCode code) implements BuiltinCode {

        /**
         * Rejects missing code.
         *
         * @throws NullPointerException if {@code code} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OfDouble {
            Objects.requireNonNull(code, "code");
        }
    }

    /**
     * Holds code that returns a truth value.
     *
     * @param code code of the call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OfBoolean(@NotNull BooleanCode code) implements BuiltinCode {

        /**
         * Rejects missing code.
         *
         * @throws NullPointerException if {@code code} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OfBoolean {
            Objects.requireNonNull(code, "code");
        }
    }

    /**
     * Holds code that returns an object.
     *
     * <p>That includes the value {@code ()}. The code of a function that never returns has this form as well and always
     * throws.
     *
     * @param code code of the call, which never returns {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OfObject(@NotNull ObjectCode code) implements BuiltinCode {

        /**
         * Rejects missing code.
         *
         * @throws NullPointerException if {@code code} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OfObject {
            Objects.requireNonNull(code, "code");
        }
    }

    /**
     * Holds the change of a method that changes its receiver, such as {@code List.push}.
     *
     * <p>The compiler evaluates the arguments of such a call itself and runs the change in the order
     * {@link ContainerChange} describes. The call has the value {@code ()}.
     *
     * @param change the change
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OfChange(@NotNull ContainerChange change) implements BuiltinCode {

        /**
         * Rejects a missing change.
         *
         * @throws NullPointerException if {@code change} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OfChange {
            Objects.requireNonNull(change, "change");
        }
    }
}
