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

package de.splatgames.aether.xini.internal.failure;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Bounds caller-controlled text to the same sixty-unit excerpts used by model diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Bounded {

    /**
     * Maximum retained UTF-16 units.
     */
    private static final int LIMIT = 60;

    /**
     * Prevents construction of the static text utility.
     *
     * @throws AssertionError always
     */
    private Bounded() {
        throw new AssertionError("no instances");
    }

    /**
     * Retains the beginning of text without splitting a surrogate pair.
     *
     * @param text text to bound
     * @return the original text or its bounded head followed by an ellipsis
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static String head(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.length() <= LIMIT) {
            return text;
        }
        final int end = Character.isHighSurrogate(text.charAt(LIMIT - 1)) ? LIMIT - 1 : LIMIT;
        return text.substring(0, end) + "...";
    }

    /**
     * Retains the end of text without splitting a surrogate pair.
     *
     * @param text text to bound
     * @return the original text or an ellipsis followed by its bounded tail
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static String tail(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.length() <= LIMIT) {
            return text;
        }
        final int candidate = text.length() - LIMIT;
        final int start = Character.isLowSurrogate(text.charAt(candidate)) ? candidate + 1 : candidate;
        return "..." + text.substring(start);
    }

    /**
     * Escapes line terminators for text embedded in a one-line representation.
     *
     * @param text text to make single-line
     * @return text with line terminators escaped
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static String oneLine(@NotNull final String text) {
        return Objects.requireNonNull(text, "text")
                .replace("\r", "\\r")
                .replace("\n", "\\n")
                .replace("\u0085", "\\u0085")
                .replace(" ", "\\u2028")
                .replace(" ", "\\u2029");
    }
}
