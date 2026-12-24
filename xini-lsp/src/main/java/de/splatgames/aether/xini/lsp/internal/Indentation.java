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

package de.splatgames.aether.xini.lsp.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Reads how a document is indented, so that text the server writes is laid out as the file is.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class Indentation {

    /**
     * One level of indentation where the document shows none.
     */
    private static final String LEVEL = "    ";

    /**
     * Not instantiable.
     */
    private Indentation() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds what a document writes for one level of indentation: what the first line behind an opening brace has more
     * than the line with the brace.
     *
     * @param text the text of the document
     * @param prefix the indentation of the line that is written into
     * @return that indentation; where no line shows it, a tab when the given line holds one, otherwise four blanks
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String unit(@NotNull final String text, @NotNull final String prefix) {
        String outer = null;
        for (final String line : (Iterable<String>) text.lines()::iterator) {
            if (!line.isBlank()) {
                final String indent = blanks(line);
                if (outer != null && indent.length() > outer.length() && indent.startsWith(outer)) {
                    return indent.substring(outer.length());
                }
                outer = line.stripTrailing().endsWith("{") ? indent : null;
            }
        }
        return prefix.indexOf('\t') >= 0 ? "\t" : LEVEL;
    }

    /**
     * Returns the blanks and tabs that a line begins with.
     *
     * @param line the line or its beginning
     * @return the indentation
     * @throws NullPointerException if {@code line} is {@code null}
     */
    @NotNull
    public static String blanks(@NotNull final String line) {
        int length = 0;
        while (length < line.length() && (line.charAt(length) == ' ' || line.charAt(length) == '\t')) {
            length++;
        }
        return line.substring(0, length);
    }
}
