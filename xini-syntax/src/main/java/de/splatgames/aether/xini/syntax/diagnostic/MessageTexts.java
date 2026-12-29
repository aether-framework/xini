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

package de.splatgames.aether.xini.syntax.diagnostic;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Prepares texts of a file for the message of a diagnostic.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class MessageTexts {

    /**
     * Prevents construction of the static helper.
     */
    private MessageTexts() {
        throw new AssertionError("no instances");
    }

    /**
     * Brings a text into one short line, because the first line of a message is the whole sentence about a place.
     *
     * <p>A line break becomes one blank together with the blanks and line breaks behind it. Only the part of the text
     * that is shown is read, so the cost does not depend on its length.
     *
     * @param text the text
     * @param max the longest text that is kept whole, in UTF-16 units
     * @return the text on one line, cut to {@code max} units with an ellipsis when longer and never inside a character
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code max} is not positive
     */
    @NotNull
    @Contract(pure = true)
    public static String shortened(@NotNull final String text, final int max) {
        Objects.requireNonNull(text, "text");
        if (max < 1) {
            throw new IllegalArgumentException("max must be positive: " + max);
        }
        final StringBuilder line = new StringBuilder(Math.min(text.length(), max + 1));
        boolean broken = false;
        for (int index = 0; index < text.length() && line.length() <= max; index++) {
            final char unit = text.charAt(index);
            if (unit == '\n' || unit == '\r') {
                broken = true;
            } else if (!broken || unit != ' ' && unit != '\t') {
                if (broken) {
                    line.append(' ');
                    broken = false;
                }
                line.append(unit);
            }
        }
        if (line.length() <= max) {
            return line.toString();
        }
        line.setLength(Character.isHighSurrogate(line.charAt(max - 1)) ? max - 1 : max);
        return line.append("...").toString();
    }
}
