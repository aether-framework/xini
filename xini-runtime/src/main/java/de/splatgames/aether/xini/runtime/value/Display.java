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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.Objects;

/**
 * Produces bounded canonical text for a missing map key diagnostic.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Display {

    /**
     * Maximum UTF-16 units retained before the ellipsis.
     */
    private static final int MAX_UNITS = 64;

    /**
     * Prevents construction of the display helper.
     *
     * @throws AssertionError always
     */
    private Display() {
        throw new AssertionError("no instances");
    }

    /**
     * Formats one valid map key without revealing unrelated carrier state.
     *
     * @param key key carrier
     * @param type static key type
     * @return canonical text abbreviated to 64 UTF-16 units plus an optional ellipsis
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the carrier and type do not form a supported key
     */
    @NotNull
    static String key(@NotNull final Object key, @NotNull final XiniType type) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(type, "type");
        final String displayed;
        if (key instanceof final String string && XiniType.STRING.equals(type)) {
            displayed = quote(string);
        } else if (key instanceof final Boolean bool && XiniType.BOOLEAN.equals(type)) {
            displayed = bool.toString();
        } else if (key instanceof final Long integer) {
            displayed = integer(type, integer.longValue());
        } else if (key instanceof final XiniVariant variant
                && variant.family() == XiniVariant.Family.ENUM && variant.arity() == 0
                && type.equals(variant.type())) {
            displayed = type.name() + "::" + variant.name();
        } else {
            throw new IllegalArgumentException("key carrier does not match " + type.name());
        }
        return abbreviate(displayed);
    }

    /**
     * Formats a long-backed key according to its static type.
     *
     * @param type static key type
     * @param value long carrier
     * @return canonical key text
     * @throws IllegalArgumentException if the type is not long-backed or the carrier is invalid
     */
    @NotNull
    private static String integer(@NotNull final XiniType type, final long value) {
        if (XiniType.CHAR.equals(type)) {
            return quote(Values.text(type, value));
        }
        return Values.text(type, value);
    }

    /**
     * Quotes and escapes at most the prefix needed for a bounded display.
     *
     * @param text source text
     * @return quoted text, possibly already longer than the retained prefix
     */
    @NotNull
    private static String quote(@NotNull final String text) {
        final StringBuilder result = new StringBuilder(Math.min(MAX_UNITS + 8, text.length() + 2));
        result.append('"');
        int offset = 0;
        while (offset < text.length() && result.length() <= MAX_UNITS) {
            final int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            appendEscaped(result, codePoint);
        }
        if (offset == text.length()) {
            result.append('"');
        } else if (result.length() <= MAX_UNITS) {
            result.append("...");
        }
        return result.toString();
    }

    /**
     * Appends one character as a string literal of the language writes it.
     *
     * @param result text to append to
     * @param codePoint character, or one half of a pair of surrogates, which is appended as it is
     * @since 0.2.0
     */
    static void appendEscaped(@NotNull final StringBuilder result, final int codePoint) {
        switch (codePoint) {
            case '\\' -> result.append("\\\\");
            case '"' -> result.append("\\\"");
            case '\n' -> result.append("\\n");
            case '\r' -> result.append("\\r");
            case '\t' -> result.append("\\t");
            default -> {
                if (Character.isISOControl(codePoint)) {
                    result.append("\\u{").append(Integer.toHexString(codePoint).toUpperCase(Locale.ROOT)).append('}');
                } else {
                    result.appendCodePoint(codePoint);
                }
            }
        }
    }

    /**
     * Returns the number of UTF-16 code units that {@link #appendEscaped} writes for one code unit.
     *
     * @param unit code unit
     * @return length of the escape, or 1
     * @since 0.2.0
     */
    static int escapedLength(final char unit) {
        return switch (unit) {
            case '\\', '"', '\n', '\r', '\t' -> 2;
            default -> !Character.isISOControl(unit) ? 1 : unit < 0x10 ? 5 : 6;
        };
    }

    /**
     * Abbreviates text without splitting a surrogate pair.
     *
     * @param text text to abbreviate
     * @return bounded text
     */
    @NotNull
    private static String abbreviate(@NotNull final String text) {
        if (text.length() <= MAX_UNITS) {
            return text;
        }
        int end = MAX_UNITS;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }
}
