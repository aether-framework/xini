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

package de.splatgames.aether.xini.internal.bridge;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.XiniCancellation;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Converts between the cancellation token of XINI and the token of the framework.
 *
 * <p>Hosts hand XINI a {@link XiniCancellation}; the layers below the facade ask a framework {@link Cancellation}.
 * A conversion keeps the identity of a token that was converted before: converting a token back returns the object
 * the host gave, so a host that compares tokens by identity sees its own. The two empty tokens map onto each other.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class Cancellations {

    /**
     * How many causes below a failure are searched for what a token threw; no layer nests a failure this deep.
     */
    private static final int CAUSE_DEPTH = 64;

    /**
     * Prevents instances of this utility class.
     */
    private Cancellations() {
    }

    /**
     * Returns the framework token that asks the given token of XINI.
     *
     * @param token token of the host
     * @return {@link Cancellation#NONE} for {@link XiniCancellation#NONE}, the original framework token for one that
     *         {@link #toXini(Cancellation)} made, and otherwise a token that asks {@code token}
     * @throws NullPointerException if {@code token} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Cancellation toNodes(@NotNull final XiniCancellation token) {
        Objects.requireNonNull(token, "token");
        if (token == XiniCancellation.NONE) {
            return Cancellation.NONE;
        }
        if (token instanceof final FromNodes from) {
            return from.token();
        }
        return new FromXini(token);
    }

    /**
     * Returns the token of XINI that asks the given framework token.
     *
     * @param token framework token
     * @return {@link XiniCancellation#NONE} for {@link Cancellation#NONE}, the original token of XINI for one that
     *         {@link #toNodes(XiniCancellation)} made, and otherwise a token that asks {@code token}
     * @throws NullPointerException if {@code token} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static XiniCancellation toXini(@NotNull final Cancellation token) {
        Objects.requireNonNull(token, "token");
        if (token == Cancellation.NONE) {
            return XiniCancellation.NONE;
        }
        if (token instanceof final FromXini from) {
            return from.token();
        }
        return new FromNodes(token);
    }

    /**
     * Returns the framework token an operation of the facade asks while it runs.
     *
     * <p>It answers like {@link #toNodes(XiniCancellation)}, with one difference: what the token of the host throws is
     * carried through the layers below the facade in a private marker, so that no layer on the way can take it
     * for a failure of its own and wrap it for good. {@link #unchanged(RuntimeException)} takes it out again where the
     * operation ends. The token is for operations that end in {@link #unchanged(RuntimeException)}; a host is never
     * given it.
     *
     * @param token token of the host
     * @return {@link Cancellation#NONE} for {@link XiniCancellation#NONE}, the original framework token for one that
     *         {@link #toXini(Cancellation)} made, and otherwise a token that asks {@code token} and carries what it
     *         throws
     * @throws NullPointerException if {@code token} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Cancellation guarded(@NotNull final XiniCancellation token) {
        Objects.requireNonNull(token, "token");
        if (token == XiniCancellation.NONE) {
            return Cancellation.NONE;
        }
        if (token instanceof final FromNodes from) {
            return from.token();
        }
        return new Guarded(token);
    }

    /**
     * Returns what an operation that asked a {@linkplain #guarded(XiniCancellation) guarded} token has to throw.
     *
     * <p>When the token of the host threw, its exception or error is somewhere below {@code thrown}: a layer that ran
     * the question inside a computation of its own reports the failure of that computation and names the marker as its
     * cause. The call then throws what the token threw, the very object, and does not return. Otherwise it returns
     * {@code thrown} for the caller to throw.
     *
     * @param thrown what the operation threw
     * @return {@code thrown} when no token of the host caused it
     * @throws NullPointerException if {@code thrown} is {@code null}
     */
    @NotNull
    public static RuntimeException unchanged(@NotNull final RuntimeException thrown) {
        Objects.requireNonNull(thrown, "thrown");
        Throwable link = thrown;
        for (int depth = 0; link != null && depth < CAUSE_DEPTH; depth++) {
            if (link instanceof final TokenFault fault) {
                throw Cancellations.<RuntimeException>unchecked(fault.getCause());
            }
            link = link.getCause();
        }
        return thrown;
    }

    /**
     * Presents any throwable as an unchecked one, so that what a token threw is thrown again as it is.
     *
     * @param <E> type the compiler takes the throwable for
     * @param thrown throwable to throw
     * @return never
     * @throws E always, {@code thrown} itself
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> E unchecked(@NotNull final Throwable thrown) throws E {
        throw (E) thrown;
    }

    /**
     * Framework token that asks a token of XINI and carries what it throws in a {@link TokenFault}.
     *
     * @param token token of XINI that answers
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Guarded(@NotNull XiniCancellation token) implements Cancellation {

        /**
         * Asks the token of XINI.
         *
         * @return the answer of the token of XINI
         * @throws TokenFault if the token throws, with what it threw as the cause
         */
        @Override
        public boolean isCancelled() {
            try {
                return this.token.isCancelled();
            } catch (final Throwable fault) {
                throw new TokenFault(fault);
            }
        }
    }

    /**
     * Marker that carries what a token of the host threw to the end of the operation.
     *
     * <p>It has no message and no stack trace of its own: nothing of it is ever shown, because
     * {@link #unchanged(RuntimeException)} replaces it with its cause.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class TokenFault extends RuntimeException {

        /**
         * Serialization version for the initial representation.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Carries one throwable of a token.
         *
         * @param cause what the token threw
         */
        private TokenFault(@NotNull final Throwable cause) {
            super(null, cause, false, false);
        }
    }

    /**
     * Framework token that asks a token of XINI.
     *
     * @param token token of XINI that answers
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record FromXini(@NotNull XiniCancellation token) implements Cancellation {

        /**
         * Asks the token of XINI.
         *
         * @return the answer of the token of XINI
         */
        @Override
        public boolean isCancelled() {
            return this.token.isCancelled();
        }
    }

    /**
     * Token of XINI that asks a framework token.
     *
     * @param token framework token that answers
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record FromNodes(@NotNull Cancellation token) implements XiniCancellation {

        /**
         * Asks the framework token.
         *
         * @return the answer of the framework token
         */
        @Override
        public boolean isCancelled() {
            return this.token.isCancelled();
        }
    }
}
