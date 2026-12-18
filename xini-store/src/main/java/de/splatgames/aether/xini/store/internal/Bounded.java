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

package de.splatgames.aether.xini.store.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Bounds path spellings before they enter exception messages.
 *
 * <p>The type has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Bounded {

    /**
     * Maximum UTF-16 length of a rendered path including an ellipsis.
     */
    private static final int MAX_PATH_LENGTH = 100;

    /**
     * Number of UTF-16 units occupied by the ASCII ellipsis.
     */
    private static final int ELLIPSIS_LENGTH = 3;

    /**
     * Prevents construction of the stateless namespace.
     */
    private Bounded() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns a path spelling of at most 100 UTF-16 units.
     *
     * <p>A longer spelling is cut before an unpaired high-surrogate boundary and receives {@code ...}. The result is
     * suitable only for naming a path; it must never be used for a value or literal.
     *
     * @param text path spelling
     * @return {@code text} itself when short enough, otherwise its bounded prefix and an ellipsis
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String path(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.length() <= MAX_PATH_LENGTH) {
            return text;
        }
        int end = MAX_PATH_LENGTH - ELLIPSIS_LENGTH;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }
}
