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
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Captures horizontal entry layout and one line-terminator style.
 *
 * <p>Horizontal runs contain only blanks and tabs. A rendered entry omits blanks behind its delimiter when its literal
 * is empty. Instances are immutable and thread-safe; descriptions expose lengths rather than retained text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StyleInference
 */
@ApiStatus.Internal
public final class LineStyle {

    /**
     * Indentation before a key.
     */
    @NotNull
    private final String indentation;

    /**
     * Horizontal blanks before the delimiter.
     */
    @NotNull
    private final String beforeDelimiter;

    /**
     * Entry delimiter.
     */
    private final char delimiter;

    /**
     * Horizontal blanks behind the delimiter.
     */
    @NotNull
    private final String afterDelimiter;

    /**
     * Line terminator used for inserted lines.
     */
    @NotNull
    private final String lineEnding;

    /**
     * Stores validated style fields.
     *
     * @param indentation indentation before a key
     * @param beforeDelimiter horizontal blanks before the delimiter
     * @param delimiter entry delimiter
     * @param afterDelimiter horizontal blanks after the delimiter
     * @param lineEnding exact line terminator
     */
    private LineStyle(@NotNull final String indentation, @NotNull final String beforeDelimiter,
                      final char delimiter, @NotNull final String afterDelimiter,
                      @NotNull final String lineEnding) {
        this.indentation = indentation;
        this.beforeDelimiter = beforeDelimiter;
        this.delimiter = delimiter;
        this.afterDelimiter = afterDelimiter;
        this.lineEnding = lineEnding;
    }

    /**
     * Creates the conventional unindented equals-delimited style.
     *
     * @param lineEnding exact LF, CRLF or lone CR terminator
     * @return an unindented style with one blank on both sides of {@code =}
     * @throws NullPointerException if {@code lineEnding} is {@code null}
     * @throws IllegalArgumentException if it is not an accepted line terminator
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static LineStyle standard(@NotNull final String lineEnding) {
        return of("", " ", '=', " ", lineEnding);
    }

    /**
     * Creates one validated line style.
     *
     * @param indentation indentation before a key
     * @param beforeDelimiter blanks and tabs before the delimiter
     * @param delimiter {@code =} or {@code :}
     * @param afterDelimiter blanks and tabs after the delimiter
     * @param lineEnding exact LF, CRLF or lone CR terminator
     * @return a new immutable style
     * @throws NullPointerException if a string argument is {@code null}
     * @throws IllegalArgumentException if a horizontal run has another character, the delimiter is unsupported, or the
     *                                  line ending is unsupported
     */
    @NotNull
    @Contract(value = "_, _, _, _, _ -> new", pure = true)
    public static LineStyle of(@NotNull final String indentation, @NotNull final String beforeDelimiter,
                               final char delimiter, @NotNull final String afterDelimiter,
                               @NotNull final String lineEnding) {
        requireHorizontal("indentation", Objects.requireNonNull(indentation, "indentation"));
        requireHorizontal("beforeDelimiter", Objects.requireNonNull(beforeDelimiter, "beforeDelimiter"));
        requireHorizontal("afterDelimiter", Objects.requireNonNull(afterDelimiter, "afterDelimiter"));
        if (delimiter != '=' && delimiter != ':') {
            throw new IllegalArgumentException("delimiter must be '=' or ':'");
        }
        requireLineEnding(Objects.requireNonNull(lineEnding, "lineEnding"));
        return new LineStyle(indentation, beforeDelimiter, delimiter, afterDelimiter, lineEnding);
    }

    /**
     * Returns indentation before the key.
     *
     * @return exact blanks and tabs
     */
    @NotNull
    @Contract(pure = true)
    public String indentation() {
        return this.indentation;
    }

    /**
     * Returns horizontal space before the delimiter.
     *
     * @return exact blanks and tabs
     */
    @NotNull
    @Contract(pure = true)
    public String beforeDelimiter() {
        return this.beforeDelimiter;
    }

    /**
     * Returns the entry delimiter.
     *
     * @return {@code =} or {@code :}
     */
    @Contract(pure = true)
    public char delimiter() {
        return this.delimiter;
    }

    /**
     * Returns horizontal space after the delimiter.
     *
     * @return exact blanks and tabs
     */
    @NotNull
    @Contract(pure = true)
    public String afterDelimiter() {
        return this.afterDelimiter;
    }

    /**
     * Returns the terminator used for inserted lines.
     *
     * @return LF, CRLF or lone CR
     */
    @NotNull
    @Contract(pure = true)
    public String lineEnding() {
        return this.lineEnding;
    }

    /**
     * Copies the style with another indentation.
     *
     * @param indentation replacement blanks and tabs
     * @return a new validated style
     * @throws NullPointerException if {@code indentation} is {@code null}
     * @throws IllegalArgumentException if it contains another character
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LineStyle withIndentation(@NotNull final String indentation) {
        return of(indentation, this.beforeDelimiter, this.delimiter, this.afterDelimiter, this.lineEnding);
    }

    /**
     * Copies the style with another line terminator.
     *
     * @param lineEnding replacement LF, CRLF or lone CR
     * @return a new validated style
     * @throws NullPointerException if {@code lineEnding} is {@code null}
     * @throws IllegalArgumentException if it is not an accepted terminator
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LineStyle withLineEnding(@NotNull final String lineEnding) {
        return of(this.indentation, this.beforeDelimiter, this.delimiter, this.afterDelimiter, lineEnding);
    }

    /**
     * Renders an entry without its line terminator.
     *
     * <p>A literal containing a line terminator is accepted only when it starts with a triple-quoted string opener.
     *
     * @param key complete caller-composed key declaration
     * @param literal exact literal spelling
     * @return indentation, key, delimiter and literal
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the key is empty, contains a line terminator, or the literal contains one
     *                                  without starting a text block
     */
    @NotNull
    public String entryLine(@NotNull final String key, @NotNull final String literal) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(literal, "literal");
        if (key.isEmpty()) {
            throw new IllegalArgumentException("key must not be empty");
        }
        requireSingleLine("key", key, false);
        requireSingleLine("literal", literal, isTextBlock(literal));
        return this.indentation + key + this.delimiterAndValue(literal);
    }

    /**
     * Renders the delimiter and optional value for a key that currently has no delimiter.
     *
     * @param literal exact literal spelling
     * @return blanks before the delimiter, delimiter, and non-empty literal with following blanks
     * @throws NullPointerException if {@code literal} is {@code null}
     * @throws IllegalArgumentException if it contains a line terminator without starting a text block
     */
    @NotNull
    public String delimiterAndValue(@NotNull final String literal) {
        Objects.requireNonNull(literal, "literal");
        requireSingleLine("literal", literal, isTextBlock(literal));
        return this.beforeDelimiter + this.delimiter + (literal.isEmpty() ? "" : this.afterDelimiter + literal);
    }

    /**
     * Compares all layout fields.
     *
     * @param other candidate value
     * @return {@code true} when all five fields are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof LineStyle style && this.delimiter == style.delimiter
                && this.indentation.equals(style.indentation)
                && this.beforeDelimiter.equals(style.beforeDelimiter)
                && this.afterDelimiter.equals(style.afterDelimiter)
                && this.lineEnding.equals(style.lineEnding));
    }

    /**
     * Returns the deterministic layout hash.
     *
     * @return hash of every field
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.indentation, this.beforeDelimiter, this.delimiter,
                this.afterDelimiter, this.lineEnding);
    }

    /**
     * Returns horizontal lengths, delimiter and a symbolic terminator name.
     *
     * @return a bounded description without retained whitespace text
     */
    @NotNull
    @Override
    public String toString() {
        final String ending = switch (this.lineEnding) {
            case "\n" -> "LF";
            case "\r\n" -> "CRLF";
            case "\r" -> "CR";
            default -> throw new AssertionError(this.lineEnding.length());
        };
        return "LineStyle[indent=" + this.indentation.length() + ", before=" + this.beforeDelimiter.length()
                + ", delimiter=" + this.delimiter + ", after=" + this.afterDelimiter.length()
                + ", eol=" + ending + ']';
    }

    /**
     * Validates one horizontal run without including its text in failures.
     *
     * @param name parameter name
     * @param text candidate horizontal text
     * @throws IllegalArgumentException if another character occurs
     */
    private static void requireHorizontal(@NotNull final String name, @NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character != ' ' && character != '\t') {
                throw new IllegalArgumentException(name + " must contain only blanks and tabs");
            }
        }
    }

    /**
     * Validates one of the three supported line terminators.
     *
     * @param lineEnding candidate terminator
     * @throws IllegalArgumentException if unsupported
     */
    static void requireLineEnding(@NotNull final String lineEnding) {
        if (!lineEnding.equals("\n") && !lineEnding.equals("\r\n") && !lineEnding.equals("\r")) {
            throw new IllegalArgumentException("lineEnding must be LF, CRLF, or CR");
        }
    }

    /**
     * Validates that text is single-line unless its syntactic form allows lines.
     *
     * @param name parameter name
     * @param text candidate text
     * @param multiline whether line terminators are allowed
     * @throws IllegalArgumentException if a forbidden terminator occurs
     */
    private static void requireSingleLine(@NotNull final String name, @NotNull final String text,
                                          final boolean multiline) {
        if (!multiline && (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0)) {
            throw new IllegalArgumentException(name + " must not contain a line terminator");
        }
    }

    /**
     * Recognizes either triple-quoted string opener.
     *
     * @param literal candidate literal
     * @return whether it begins an escaped or raw text block
     */
    private static boolean isTextBlock(@NotNull final String literal) {
        return literal.startsWith("\"\"\"") || literal.startsWith("'''");
    }
}
