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

import java.util.Objects;

/**
 * Applies the one syntax-only include-path quote rewrite that cannot require string decoding.
 *
 * <p>A complete double-quoted token can become a raw single-quoted token only when its interior contains neither a
 * backslash nor a single quote. Operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class IncludeQuotes {

    /**
     * Prevents construction of the stateless operation container.
     *
     * @throws AssertionError always
     */
    private IncludeQuotes() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether exact double-quoted token text can be represented by raw single quotes without decoding.
     *
     * @param text complete token text
     * @return {@code true} when {@link #requote(String)} is a meaning-preserving rewrite
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean canRequote(@NotNull final String text) {
        return canRequote(text, Cancellation.NONE);
    }

    /**
     * Reports whether token text can be requoted while polling proportional work.
     *
     * @param text complete token text
     * @param cancellation token checked during the interior scan
     * @return {@code true} when {@link #requote(String, Cancellation)} is a meaning-preserving rewrite
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    public static boolean canRequote(@NotNull final String text, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(cancellation, "cancellation");
        if (text.length() < 2 || text.charAt(0) != '"' || text.charAt(text.length() - 1) != '"') {
            return false;
        }
        for (int index = 1; index < text.length() - 1; index++) {
            cancellation.checkCancelled();
            final char character = text.charAt(index);
            if (character == '\\' || character == '\'') {
                return false;
            }
        }
        return true;
    }

    /**
     * Replaces a verified pair of double quotes with raw single quotes.
     *
     * @param text complete eligible double-quoted token text
     * @return a newly quoted token spelling
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is not eligible
     */
    @NotNull
    @Contract(pure = true)
    public static String requote(@NotNull final String text) {
        return requote(text, Cancellation.NONE);
    }

    /**
     * Replaces verified double quotes while polling the eligibility scan.
     *
     * @param text complete eligible double-quoted token text
     * @param cancellation token checked during validation
     * @return a newly quoted token spelling
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code text} is not eligible
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public static String requote(@NotNull final String text, @NotNull final Cancellation cancellation) {
        if (!canRequote(text, cancellation)) {
            throw new IllegalArgumentException("include path cannot be requoted");
        }
        return '\'' + text.substring(1, text.length() - 1) + '\'';
    }
}
