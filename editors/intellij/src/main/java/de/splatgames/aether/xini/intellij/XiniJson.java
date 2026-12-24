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

package de.splatgames.aether.xini.intellij;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads a JSON text into maps, lists, strings, doubles and booleans.
 *
 * <p>These are the types in which the platform hands over an answer of the language server that has no type of its own,
 * so the documentation in the packed library and the one of the server are read by the same code.
 *
 * <p>Not thread-safe; each call of {@link #parse(String)} uses an instance of its own.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniPage
 */
final class XiniJson {

    /**
     * Greatest number of objects and lists inside each other.
     */
    private static final int MAX_DEPTH = 32;

    /**
     * The text.
     */
    @NotNull
    private final String text;

    /**
     * Offset of the next character.
     */
    private int next;

    /**
     * Creates a reader at the start of a text.
     *
     * @param text the text
     */
    private XiniJson(@NotNull final String text) {
        this.text = text;
    }

    /**
     * Reads a text that holds one value.
     *
     * @param text the text
     * @return a {@code Map}, {@code List}, {@code String}, {@code Double}, {@code Boolean} or {@code null}
     * @throws IllegalArgumentException if the text is no JSON or its values are nested too deeply
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    static Object parse(@NotNull final String text) {
        final XiniJson reader = new XiniJson(Objects.requireNonNull(text, "text"));
        final Object value = reader.value(0);
        reader.space();
        if (reader.next != text.length()) {
            throw reader.damaged();
        }
        return value;
    }

    /**
     * Reads the next value.
     *
     * @param depth number of objects and lists around it
     * @return the value
     */
    @Nullable
    private Object value(final int depth) {
        if (depth > MAX_DEPTH) {
            throw this.damaged();
        }
        this.space();
        return switch (this.peek()) {
            case '{' -> this.object(depth);
            case '[' -> this.list(depth);
            case '"' -> this.string();
            case 't' -> this.word("true", Boolean.TRUE);
            case 'f' -> this.word("false", Boolean.FALSE);
            case 'n' -> this.word("null", null);
            default -> this.number();
        };
    }

    /**
     * Reads an object.
     *
     * @param depth number of objects and lists around it
     * @return its members in their order
     */
    @NotNull
    private Map<String, Object> object(final int depth) {
        final Map<String, Object> members = new LinkedHashMap<>();
        this.next++;
        this.space();
        if (this.take('}')) {
            return members;
        }
        do {
            this.space();
            if (this.peek() != '"') {
                throw this.damaged();
            }
            final String name = this.string();
            this.space();
            this.expect(':');
            members.put(name, this.value(depth + 1));
            this.space();
        } while (this.take(','));
        this.expect('}');
        return members;
    }

    /**
     * Reads a list.
     *
     * @param depth number of objects and lists around it
     * @return its values in their order
     */
    @NotNull
    private List<Object> list(final int depth) {
        final List<Object> values = new ArrayList<>();
        this.next++;
        this.space();
        if (this.take(']')) {
            return values;
        }
        do {
            values.add(this.value(depth + 1));
            this.space();
        } while (this.take(','));
        this.expect(']');
        return values;
    }

    /**
     * Reads a string.
     *
     * @return its characters without the quotes and the escapes
     */
    @NotNull
    private String string() {
        final StringBuilder characters = new StringBuilder();
        this.next++;
        while (!this.take('"')) {
            final char character = this.peek();
            this.next++;
            if (character < ' ') {
                throw this.damaged();
            }
            characters.append(character == '\\' ? this.escape() : character);
        }
        return characters.toString();
    }

    /**
     * Reads the rest of an escape.
     *
     * @return the character it stands for
     */
    private char escape() {
        final char kind = this.peek();
        this.next++;
        return switch (kind) {
            case '"', '\\', '/' -> kind;
            case 'b' -> '\b';
            case 'f' -> '\f';
            case 'n' -> '\n';
            case 'r' -> '\r';
            case 't' -> '\t';
            case 'u' -> {
                int code = 0;
                for (int digit = 0; digit < 4; digit++) {
                    final int value = Character.digit(this.peek(), 16);
                    if (value < 0) {
                        throw this.damaged();
                    }
                    code = code * 16 + value;
                    this.next++;
                }
                yield (char) code;
            }
            default -> throw this.damaged();
        };
    }

    /**
     * Reads a number.
     *
     * @return the number
     */
    @NotNull
    private Double number() {
        final int start = this.next;
        while (this.next < this.text.length() && "+-.0123456789Ee".indexOf(this.text.charAt(this.next)) >= 0) {
            this.next++;
        }
        // A NumberFormatException is an IllegalArgumentException.
        return Double.valueOf(this.text.substring(start, this.next));
    }

    /**
     * Reads a word.
     *
     * @param word the word that stands here
     * @param value what it means
     * @return the value
     */
    @Nullable
    private Object word(@NotNull final String word, @Nullable final Object value) {
        if (!this.text.startsWith(word, this.next)) {
            throw this.damaged();
        }
        this.next += word.length();
        return value;
    }

    /**
     * Passes the space before the next value or mark.
     */
    private void space() {
        while (this.next < this.text.length() && " \t\r\n".indexOf(this.text.charAt(this.next)) >= 0) {
            this.next++;
        }
    }

    /**
     * Returns the next character without passing it.
     *
     * @return the character
     */
    private char peek() {
        if (this.next >= this.text.length()) {
            throw this.damaged();
        }
        return this.text.charAt(this.next);
    }

    /**
     * Passes a character if it stands here.
     *
     * @param character the character
     * @return whether it stood here
     */
    private boolean take(final char character) {
        final boolean here = this.peek() == character;
        if (here) {
            this.next++;
        }
        return here;
    }

    /**
     * Passes a character that has to stand here.
     *
     * @param character the character
     */
    private void expect(final char character) {
        if (!this.take(character)) {
            throw this.damaged();
        }
    }

    /**
     * Creates the exception for a text that is no JSON.
     *
     * @return the exception, with the offset
     */
    @NotNull
    private IllegalArgumentException damaged() {
        return new IllegalArgumentException("no JSON at offset " + this.next);
    }
}
