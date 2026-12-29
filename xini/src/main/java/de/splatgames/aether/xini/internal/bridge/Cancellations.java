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
