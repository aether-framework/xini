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

package de.splatgames.aether.xini.runtime.host;

import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes what one call of a host function hands back: a value, nothing, or an error value.
 *
 * <p>Which outcome fits depends on the result type the file declares for the function:
 * <ul>
 *   <li>{@link Kind#VALUE} is the result of {@code -> T}, {@code Some(v)} of {@code -> T?}, or {@code Ok(v)} of
 *   {@code -> Result<T, E>}.</li>
 *   <li>{@link Kind#NONE} is the result of a function without {@code -> T}, {@code None} of {@code -> T?},
 *   {@code Ok(())} of {@code -> Result<(), E>}, or {@code Ok(None)} of {@code -> Result<T?, E>}.</li>
 *   <li>{@link Kind#ERROR} is the {@code Err(e)} of {@code -> Result<T, E>} and fits nothing else.</li>
 * </ul>
 * An outcome that does not fit, and a value whose type is not exactly the declared one, end the calling script with
 * the trap {@code XINI3018}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=hostResult :
 * final HostFunction lookUp = call -> {
 *     final String name = call.getString(0);
 *     return name.isEmpty()
 *             ? HostResult.error(XiniValue.of("empty name"))
 *             : HostResult.of(XiniValue.of(name.length()));
 * };
 * return lookUp;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * A value or an error value is never a {@code secret} and never an unevaluated script: a host hands only plain data
 * to a script. Equality compares the kind and the value. {@link #toString()} names the kind only, never the value.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe; {@link #none()} is one shared instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostFunction
 */
@ApiStatus.Experimental
public final class HostResult {

    /**
     * Shared outcome "success without a value".
     */
    @NotNull
    private static final HostResult NONE = new HostResult(Kind.NONE, null);

    /**
     * Kind of this outcome.
     */
    @NotNull
    private final Kind kind;

    /**
     * Value of a {@link Kind#VALUE} or error value of a {@link Kind#ERROR}; {@code null} for {@link Kind#NONE}.
     */
    @Nullable
    private final XiniValue payload;

    /**
     * Stores a validated outcome.
     *
     * @param kind kind of the outcome
     * @param payload value or error value, {@code null} for {@link Kind#NONE}
     */
    private HostResult(@NotNull final Kind kind, @Nullable final XiniValue payload) {
        this.kind = kind;
        this.payload = payload;
    }

    /**
     * Returns the outcome "success with this value".
     *
     * @param value the value, of exactly the declared result type
     * @return an outcome of kind {@link Kind#VALUE}
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is a {@code secret} or an unevaluated script
     */
    @NotNull
    @Contract("_ -> new")
    public static HostResult of(@NotNull final XiniValue value) {
        return new HostResult(Kind.VALUE, plain(Objects.requireNonNull(value, "value"), "value"));
    }

    /**
     * Returns the outcome "success without a value".
     *
     * @return the shared outcome of kind {@link Kind#NONE}
     */
    @NotNull
    @Contract(pure = true)
    public static HostResult none() {
        return NONE;
    }

    /**
     * Returns the outcome "failed with this error value", the {@code Err(e)} of a declared {@code Result<T, E>}.
     *
     * @param error the error value, of exactly the declared error type
     * @return an outcome of kind {@link Kind#ERROR}
     * @throws NullPointerException if {@code error} is {@code null}
     * @throws IllegalArgumentException if {@code error} is a {@code secret} or an unevaluated script
     */
    @NotNull
    @Contract("_ -> new")
    public static HostResult error(@NotNull final XiniValue error) {
        return new HostResult(Kind.ERROR, plain(Objects.requireNonNull(error, "error"), "error"));
    }

    /**
     * Returns the kind of this outcome.
     *
     * @return the kind
     */
    @NotNull
    @Contract(pure = true)
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns the value of a {@link Kind#VALUE}.
     *
     * @return the value, or {@code null} for {@link Kind#NONE} and {@link Kind#ERROR}
     */
    @Nullable
    @Contract(pure = true)
    public XiniValue valueOrNull() {
        return this.kind == Kind.VALUE ? this.payload : null;
    }

    /**
     * Returns the error value of a {@link Kind#ERROR}.
     *
     * @return the error value, or {@code null} for {@link Kind#VALUE} and {@link Kind#NONE}
     */
    @Nullable
    @Contract(pure = true)
    public XiniValue errorOrNull() {
        return this.kind == Kind.ERROR ? this.payload : null;
    }

    /**
     * Compares kind and value.
     *
     * @param other the object to compare with
     * @return {@code true} when {@code other} is an outcome of the same kind with an equal value
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final HostResult that && this.kind == that.kind
                && Objects.equals(this.payload, that.payload));
    }

    /**
     * Hashes kind and value.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    public int hashCode() {
        return 31 * Objects.hashCode(this.payload) + this.kind.ordinal();
    }

    /**
     * Names the kind of this outcome and never its value.
     *
     * @return {@code HostResult[VALUE]}, {@code HostResult[NONE]} or {@code HostResult[ERROR]}
     */
    @NotNull
    @Override
    public String toString() {
        return "HostResult[" + this.kind.name() + "]";
    }

    /**
     * Refuses the two values a host may not hand to a script.
     *
     * @param value the value to check
     * @param role {@code value} or {@code error}, for the message
     * @return {@code value}
     * @throws IllegalArgumentException if {@code value} is a {@code secret} or an unevaluated script
     */
    @NotNull
    private static XiniValue plain(@NotNull final XiniValue value, @NotNull final String role) {
        if (value instanceof XiniValue.Secret) {
            throw new IllegalArgumentException("a host function cannot return a secret " + role);
        }
        if (value instanceof XiniValue.Script) {
            throw new IllegalArgumentException("a host function cannot return an unevaluated script as " + role);
        }
        return value;
    }

    /**
     * Names the three outcomes of a host function.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * Success with a value: the result of {@code -> T}, or {@code Ok(v)} under a declared {@code Result<T, E>}.
         */
        VALUE,

        /**
         * Success without a value: the result of a function without {@code -> T}, {@code Ok(())}, or {@code None} of
         * an optional type.
         */
        NONE,

        /**
         * An error value: {@code Err(e)}; fits a declared {@code Result<T, E>} only.
         */
        ERROR
    }
}
