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

package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Is one declaration of the standard library as the generated table holds it.
 *
 * <p>The table consists of lines. {@code @source} names the library file of the lines below it; every other line is
 * {@code minor start end nameStart nameEnd kind text} with one space between the fields. The table is a constant of
 * this library, so a mistake in it ends in an exception that quotes the line.
 *
 * <p>This type mentions no {@link CheckType}: the names of the built-in types are read from the rows while
 * {@code CheckType} may still be initialising.
 *
 * @param declaration where the built-in is declared
 * @param minor minor version of the language that introduced it. For XINI 1 it equals the number that
 *     {@code LibraryTexts} orders versions by, which tools compare it with; a table that holds a later major version
 *     must hold that number instead
 * @param kind what is declared
 * @param text the declaration; for a function, method or constant a row of {@code SignatureParser}
 * @author Erik Pförtner
 * @since 0.2.0
 */
record BuiltinRow(@NotNull BuiltinDeclaration declaration, int minor, @NotNull Kind kind, @NotNull String text) {

    /**
     * Number of fields of a row.
     */
    private static final int FIELDS = 7;

    /**
     * Rejects missing parts.
     *
     * @throws NullPointerException if a reference is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    BuiltinRow {
        Objects.requireNonNull(declaration, "declaration");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
    }

    /**
     * Reads a table.
     *
     * @param table the lines
     * @return the rows in the order of the lines
     * @throws NullPointerException if {@code table} is {@code null}
     * @throws IllegalStateException if a line is malformed
     */
    @NotNull
    static @Unmodifiable List<BuiltinRow> read(@NotNull final String table) {
        final List<BuiltinRow> rows = new ArrayList<>();
        ResourceId source = null;
        for (final String line : Objects.requireNonNull(table, "table").lines().toList()) {
            try {
                if (line.startsWith("@")) {
                    source = ResourceId.parse(line.substring(1));
                } else {
                    rows.add(row(source, line));
                }
            } catch (final IllegalArgumentException error) {
                throw new IllegalStateException("malformed library row: " + line, error);
            }
        }
        return List.copyOf(rows);
    }

    /**
     * Reads one row.
     *
     * @param source library file of the row, or {@code null} when no line named one
     * @param line the line
     * @return the row
     * @throws IllegalArgumentException if the line is malformed
     */
    @NotNull
    private static BuiltinRow row(@Nullable final ResourceId source, @NotNull final String line) {
        final String[] fields = line.split(" ", FIELDS);
        if (source == null || fields.length != FIELDS || fields[FIELDS - 1].isBlank()) {
            throw new IllegalArgumentException("a field is missing");
        }
        final Kind kind = kind(fields[5]);
        final String text = fields[FIELDS - 1];
        final boolean complete = switch (kind) {
            case ALIAS -> text.contains(" = ");
            case VARIANT, QUANTITY -> text.indexOf('.') > 0;
            case FUNCTION, METHOD, CONSTANT, TYPE, ENUM, NON_EXHAUSTIVE_ENUM, CAPABILITY -> true;
        };
        if (!complete) {
            throw new IllegalArgumentException("the declaration is not complete");
        }
        return new BuiltinRow(new BuiltinDeclaration(source, range(fields[1], fields[2]),
                range(fields[3], fields[4])), number(fields[0]), kind, text);
    }

    /**
     * Reads a range.
     *
     * @param start written start
     * @param end written end
     * @return the range
     * @throws IllegalArgumentException if it is no range
     */
    @NotNull
    private static TextRange range(@NotNull final String start, @NotNull final String end) {
        return TextRange.of(number(start), number(end));
    }

    /**
     * Reads a number.
     *
     * @param text decimal digits
     * @return the number
     * @throws IllegalArgumentException if it is no number of at least 0
     */
    private static int number(@NotNull final String text) {
        final int number = Integer.parseInt(text);
        if (number < 0) {
            throw new IllegalArgumentException("negative: " + number);
        }
        return number;
    }

    /**
     * Finds the kind with a word.
     *
     * @param word the word
     * @return the kind
     * @throws IllegalArgumentException if no kind has the word
     */
    @NotNull
    private static Kind kind(@NotNull final String word) {
        for (final Kind kind : Kind.values()) {
            if (kind.word.equals(word)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("no kind: " + word);
    }

    /**
     * Returns the name of a declared type, variant or quantity member.
     *
     * @return the text in front of {@code =} for an alias, and behind the dot for a variant or a quantity member
     * @throws IllegalStateException if the row is a signature, which has a grammar of its own
     */
    @NotNull
    String name() {
        return switch (this.kind) {
            case TYPE, ENUM, NON_EXHAUSTIVE_ENUM -> this.text;
            case ALIAS -> this.text.substring(0, this.text.indexOf(" = "));
            case VARIANT, QUANTITY -> this.text.substring(this.text.indexOf('.') + 1);
            case FUNCTION, METHOD, CONSTANT, CAPABILITY ->
                    throw new IllegalStateException("a signature has no plain name: " + this.text);
        };
    }

    /**
     * Tells what a row declares.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Kind {
        /**
         * A free function of the prelude.
         */
        FUNCTION("fn"),
        /**
         * A method.
         */
        METHOD("method"),
        /**
         * A constant of a type.
         */
        CONSTANT("const"),
        /**
         * A type of its own.
         */
        TYPE("type"),
        /**
         * A second name of a type.
         */
        ALIAS("alias"),
        /**
         * An enum.
         */
        ENUM("enum"),
        /**
         * An enum that later versions extend, which its declaration marks {@code #[non_exhaustive]}: outside the
         * library a {@code match} over it needs an arm that takes every variant.
         */
        NON_EXHAUSTIVE_ENUM("non_exhaustive_enum"),
        /**
         * A variant of an enum.
         */
        VARIANT("variant"),
        /**
         * A member of every quantity type, which has no signature.
         */
        QUANTITY("quantity"),
        /**
         * A function that a granted capability offers.
         */
        CAPABILITY("capability");

        /**
         * Word that names the kind in a row.
         */
        @NotNull private final String word;

        /**
         * Stores the word.
         *
         * @param word word that names the kind in a row
         */
        Kind(@NotNull final String word) {
            this.word = word;
        }
    }
}
