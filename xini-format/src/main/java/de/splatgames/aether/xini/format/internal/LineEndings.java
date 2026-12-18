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

package de.splatgames.aether.xini.format.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Selects one deterministic output separator from a line-ending policy and source text.
 *
 * <p>Preservation means the first CRLF, LF or lone CR terminator in document order. LF is used when the input has no
 * terminator. Operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LineEndings {

    /**
     * Prevents construction of the stateless operation container.
     *
     * @throws AssertionError always
     */
    private LineEndings() {
        throw new AssertionError("no instances");
    }

    /**
     * Chooses the exact separator emitted by the document printer.
     *
     * @param explicitSeparator LF, CRLF or lone CR, or {@code null} to preserve the first input terminator
     * @param input complete input text
     * @return LF, CRLF or lone CR
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws IllegalArgumentException if {@code explicitSeparator} is not a supported separator
     */
    @NotNull
    @Contract(pure = true)
    public static String choose(@Nullable final String explicitSeparator, @NotNull final String input) {
        return choose(explicitSeparator, input, Cancellation.NONE);
    }

    /**
     * Chooses the exact separator while polling a preservation scan.
     *
     * @param explicitSeparator LF, CRLF or lone CR, or {@code null} to preserve the first input terminator
     * @param input complete input text
     * @param cancellation token checked during a first-terminator scan
     * @return LF, CRLF or lone CR
     * @throws NullPointerException if {@code input} or {@code cancellation} is {@code null}
     * @throws IllegalArgumentException if {@code explicitSeparator} is not a supported separator
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public static String choose(@Nullable final String explicitSeparator, @NotNull final String input,
                                @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(cancellation, "cancellation");
        if (explicitSeparator == null) {
            return first(input, cancellation);
        }
        if (!explicitSeparator.equals("\n") && !explicitSeparator.equals("\r\n")
                && !explicitSeparator.equals("\r")) {
            throw new IllegalArgumentException("unsupported line separator");
        }
        return explicitSeparator;
    }

    /**
     * Finds the first physical source terminator.
     *
     * @param input complete source text
     * @return first CRLF, LF or lone CR, or LF when absent
     * @throws NullPointerException if {@code input} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String first(@NotNull final String input) {
        return first(input, Cancellation.NONE);
    }

    /**
     * Finds the first physical terminator while polling proportional work.
     *
     * @param input complete source text
     * @param cancellation token checked during the scan
     * @return first CRLF, LF or lone CR, or LF when absent
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public static String first(@NotNull final String input, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(cancellation, "cancellation");
        for (int index = 0; index < input.length(); index++) {
            cancellation.checkCancelled();
            final char character = input.charAt(index);
            if (character == '\n') {
                return "\n";
            }
            if (character == '\r') {
                return index + 1 < input.length() && input.charAt(index + 1) == '\n' ? "\r\n" : "\r";
            }
        }
        return "\n";
    }
}
