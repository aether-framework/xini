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

import de.splatgames.aether.xini.model.value.LiteralClassifier;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.Objects;

/**
 * Spells a string view as a XINI-level value that reads back as the same string.
 *
 * <p>A value is written bare when nothing in it can be read as something else: no line terminator, no control,
 * format, separator, unassigned or surrogate character, no opening quote, bracket, brace or script start, no comment
 * start behind a blank, no leading or trailing blank, and not the placeholder {@code <redacted>}, which XINI refuses.
 * Otherwise it is single-quoted when it holds no {@code '} and no such character, and double-quoted with escapes in
 * every other case. A double-quoted value escapes {@code $} as well, so it can never start an interpolation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Values {

    /**
     * Prevents construction of the static helper.
     */
    private Values() {
        throw new AssertionError("no instances");
    }

    /**
     * Spells a non-empty string view.
     *
     * @param value  the string view
     * @param quoted whether the value is quoted even where it could stay bare
     * @return the spelling to write behind {@code key = }
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    static String spell(@NotNull final String value, final boolean quoted) {
        Objects.requireNonNull(value, "value");
        final boolean plain = plainCharacters(value);
        if (plain && !quoted && bare(value)) {
            return value;
        }
        if (plain && value.indexOf('\'') < 0) {
            return "'" + value + "'";
        }
        return escaped(value);
    }

    /**
     * Tells whether a value without unsafe characters may stay bare.
     *
     * @param value the string view
     * @return whether its first characters, blanks and comment starts are safe
     */
    private static boolean bare(@NotNull final String value) {
        final char first = value.charAt(0);
        if (first == '"' || first == '\'' || first == '[' || first == '{' || first == ';' || first == '#'
                || first == ' ' || value.charAt(value.length() - 1) == ' ' || value.startsWith("${")
                || value.startsWith("$\"") || LiteralClassifier.REDACTED.equals(value)) {
            return false;
        }
        for (int index = 0; index + 1 < value.length(); index++) {
            final char next = value.charAt(index + 1);
            if (value.charAt(index) == ' ' && (next == ';' || next == '#')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tells whether a value holds only characters that a bare or single-quoted value can carry.
     *
     * @param value the string view
     * @return whether no code point is a control, format, separator other than space, unassigned or surrogate
     */
    private static boolean plainCharacters(@NotNull final String value) {
        int index = 0;
        while (index < value.length()) {
            final int codePoint = value.codePointAt(index);
            if (!plain(codePoint)) {
                return false;
            }
            index += Character.charCount(codePoint);
        }
        return true;
    }

    /**
     * Tells whether one code point can be written as it is.
     *
     * @param codePoint the code point
     * @return whether it is neither a control, format, line or paragraph separator, unassigned nor surrogate
     */
    private static boolean plain(final int codePoint) {
        return switch (Character.getType(codePoint)) {
            case Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.UNASSIGNED,
                 Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> false;
            default -> true;
        };
    }

    /**
     * Makes a kept line safe to stand in a XINI comment.
     *
     * <p>A XINI comment may not hold control or format characters other than the tab, while an INI comment or an
     * ignored INI line may; each such character is written as its escape spelling, which the comment then shows as
     * text. A comment carries no value, so the model is unchanged.
     *
     * @param line the line content without terminator
     * @return the line itself, or a copy with the characters escaped
     */
    @NotNull
    static String commentText(@NotNull final String line) {
        final StringBuilder safe = new StringBuilder(line.length());
        int index = 0;
        while (index < line.length()) {
            final int codePoint = line.codePointAt(index);
            if (codePoint == '\t' || plain(codePoint)) {
                safe.appendCodePoint(codePoint);
            } else {
                safe.append("\\u{").append(Integer.toHexString(codePoint).toUpperCase(Locale.ROOT)).append('}');
            }
            index += Character.charCount(codePoint);
        }
        return safe.toString();
    }

    /**
     * Spells a value double-quoted with escapes.
     *
     * @param value the string view
     * @return the quoted spelling
     */
    @NotNull
    private static String escaped(@NotNull final String value) {
        final StringBuilder spelled = new StringBuilder(value.length() + 2).append('"');
        int index = 0;
        while (index < value.length()) {
            final int codePoint = value.codePointAt(index);
            switch (codePoint) {
                case '\\' -> spelled.append("\\\\");
                case '"' -> spelled.append("\\\"");
                case '\n' -> spelled.append("\\n");
                case '\t' -> spelled.append("\\t");
                case '\r' -> spelled.append("\\r");
                case '$' -> spelled.append("\\u{24}");
                default -> {
                    if (plain(codePoint)) {
                        spelled.appendCodePoint(codePoint);
                    } else {
                        spelled.append("\\u{").append(Integer.toHexString(codePoint).toUpperCase(Locale.ROOT))
                                .append('}');
                    }
                }
            }
            index += Character.charCount(codePoint);
        }
        return spelled.append('"').toString();
    }
}
