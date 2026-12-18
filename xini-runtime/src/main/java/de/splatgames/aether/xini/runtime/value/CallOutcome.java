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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Represents the three outcomes a compiled or host function can return to the runtime.
 *
 * <p>A function returning a value produces {@link Value}; unit and an absent optional produce {@link Nothing}; the
 * error branch of a declared result produces {@link ErrorValue}. An error value is not a successful value and is not a
 * trap.
 * A result value is always revealed: secrecy belongs to the function declaration and the receiving key, not to a slot
 * value. Unevaluated script values cannot cross this boundary.
 *
 * <p>The permitted set is closed permanently so runtime dispatch may use an exhaustive type-pattern switch. Instances
 * are immutable and thread-safe when their model value is safe to share. String representations name only value kinds
 * and never render payloads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface CallOutcome permits CallOutcome.Value, CallOutcome.Nothing, CallOutcome.ErrorValue {

    /**
     * Creates a successful outcome carrying one revealed model value.
     *
     * @param value result value
     * @return a new value outcome
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is secret or unevaluated script source
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static CallOutcome value(@NotNull final XiniValue value) {
        return new Value(value);
    }

    /**
     * Returns the shared successful outcome without a value.
     *
     * @return the shared nothing outcome
     */
    @NotNull
    @Contract(pure = true)
    static CallOutcome nothing() {
        return Nothing.INSTANCE;
    }

    /**
     * Creates the error branch of a declared result.
     *
     * @param error revealed error value
     * @return a new error-value outcome
     * @throws NullPointerException if {@code error} is {@code null}
     * @throws IllegalArgumentException if {@code error} is secret or unevaluated script source
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static CallOutcome error(@NotNull final XiniValue error) {
        return new ErrorValue(error);
    }

    /**
     * Rejects values that carry secrecy or unevaluated code across the internal call boundary.
     *
     * @param name record-component name used by failures
     * @param value candidate model value
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is secret or script source
     */
    private static void requirePlain(@NotNull final String name, @NotNull final XiniValue value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, name);
        if (value instanceof XiniValue.Secret) {
            throw new IllegalArgumentException(name + " must be revealed before crossing the call boundary");
        }
        if (value instanceof XiniValue.Script) {
            throw new IllegalArgumentException(name + " must not be unevaluated script source");
        }
    }

    /**
     * Carries a successful function result.
     *
     * @param value revealed result value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Value(@NotNull XiniValue value) implements CallOutcome {

        /**
         * Rejects a null, secret or unevaluated script value.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code value} is secret or unevaluated script source
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Value {
            requirePlain("value", value);
        }

        /**
         * Returns the value category without rendering its payload.
         *
         * @return a payload-free value summary
         */
        @NotNull
        @Override
        public String toString() {
            return "CallOutcome.Value[kind=" + this.value.kind() + ']';
        }
    }

    /**
     * Represents successful completion with no value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Nothing() implements CallOutcome {

        /**
         * Shared successful outcome without a value.
         */
        @NotNull
        private static final Nothing INSTANCE = new Nothing();

        /**
         * Returns a stable success-without-value summary.
         *
         * @return the payload-free outcome name
         */
        @NotNull
        @Override
        public String toString() {
            return "CallOutcome.Nothing";
        }
    }

    /**
     * Carries the error branch of a function's declared result.
     *
     * @param error revealed error value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ErrorValue(@NotNull XiniValue error) implements CallOutcome {

        /**
         * Rejects a null, secret or unevaluated script error value.
         *
         * @throws NullPointerException if {@code error} is {@code null}
         * @throws IllegalArgumentException if {@code error} is secret or unevaluated script source
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ErrorValue {
            requirePlain("error", error);
        }

        /**
         * Returns the error category without rendering its payload.
         *
         * @return a payload-free error summary
         */
        @NotNull
        @Override
        public String toString() {
            return "CallOutcome.ErrorValue[kind=" + this.error.kind() + ']';
        }
    }
}
