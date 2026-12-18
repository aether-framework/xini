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

package de.splatgames.aether.xini.syntax.internal;

import de.splatgames.aether.nodes.lex.CharClass;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Recognizes the complete spelling of one bare key or section segment.
 *
 * <p>The production matches the name classes used by the configuration lexer: the first code point is Unicode
 * {@code ID_Start}, underscore or an ASCII digit; later code points are Unicode {@code ID_Continue} or hyphen. An
 * unpaired surrogate is rejected. The scan is linear in the supplied UTF-16 sequence and allocates nothing.
 *
 * <p>The type is internal implementation API. It is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class NameShape {

    /**
     * Starts the bare-name production shared with the configuration lexer.
     */
    @NotNull
    private static final CharClass NAME_START = CharClass.UNICODE_ID_START
            .or(CharClass.of("_"))
            .or(CharClass.ASCII_DIGIT);

    /**
     * Continues the bare-name production shared with the configuration lexer.
     */
    @NotNull
    private static final CharClass NAME_PART = CharClass.UNICODE_ID_CONTINUE.or(CharClass.of("-"));

    /**
     * Prevents instantiation of the stateless recognizer.
     */
    private NameShape() {
    }

    /**
     * Reports whether the complete sequence is one non-empty bare name.
     *
     * @param text text to classify without normalization
     * @return {@code true} when every code point follows the bare-name production
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isBareName(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            return false;
        }
        int offset = 0;
        int codePoint = Character.codePointAt(text, offset);
        if (isUnpairedSurrogate(text, offset, codePoint) || !NAME_START.contains(codePoint)) {
            return false;
        }
        offset += Character.charCount(codePoint);
        while (offset < text.length()) {
            codePoint = Character.codePointAt(text, offset);
            if (isUnpairedSurrogate(text, offset, codePoint) || !NAME_PART.contains(codePoint)) {
                return false;
            }
            offset += Character.charCount(codePoint);
        }
        return true;
    }

    /**
     * Tests whether a decoded code point is a single unmatched surrogate unit.
     *
     * @param text complete sequence
     * @param offset current UTF-16 offset
     * @param codePoint value decoded at the offset
     * @return {@code true} for an unmatched high or low surrogate
     */
    @Contract(pure = true)
    private static boolean isUnpairedSurrogate(@NotNull final CharSequence text,
                                                final int offset,
                                                final int codePoint) {
        final char unit = text.charAt(offset);
        return Character.isSurrogate(unit) && (codePoint == unit || Character.charCount(codePoint) == 1);
    }
}
