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

package de.splatgames.aether.xini.cli.internal;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Prepares text the user typed for a diagnostic message.
 *
 * <p>Arguments are echoed truncated and with control characters and lone surrogates replaced, so a command line can
 * neither flood nor restructure the output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CliText {

    /**
     * The most code points an echoed argument keeps.
     */
    private static final int LIMIT = 64;

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private CliText() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns a text with control, format, separator and surrogate characters replaced by U+FFFD, without truncation.
     *
     * @param text the text, such as a file name
     * @return the safe form, always on one line
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static String clean(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final StringBuilder shown = new StringBuilder();
        text.codePoints().forEach(point -> {
            final int type = Character.getType(point);
            final boolean unsafe = type == Character.CONTROL || type == Character.SURROGATE
                    || type == Character.FORMAT || type == Character.LINE_SEPARATOR
                    || type == Character.PARAGRAPH_SEPARATOR;
            shown.appendCodePoint(unsafe ? 0xFFFD : point);
        });
        return shown.toString();
    }

    /**
     * Returns an argument truncated to 64 code points, with control characters and surrogates replaced by U+FFFD.
     *
     * @param argument the typed argument
     * @return the safe form
     * @throws NullPointerException if {@code argument} is {@code null}
     */
    @NotNull
    public static String shown(@NotNull final String argument) {
        Objects.requireNonNull(argument, "argument");
        final StringBuilder shown = new StringBuilder();
        final int limit = Math.min(argument.codePointCount(0, argument.length()), LIMIT);
        int offset = 0;
        for (int count = 0; count < limit; count++) {
            final int point = argument.codePointAt(offset);
            offset += Character.charCount(point);
            final int type = Character.getType(point);
            shown.appendCodePoint(type == Character.CONTROL || type == Character.SURROGATE ? 0xFFFD : point);
        }
        return shown.toString();
    }
}
