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
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The documentation of one name in its parts, as the language server answers {@code xini/documentation}.
 *
 * <p>The index of the packed library holds the same parts. Texts that explain something are Markdown; the declaration
 * and the {@linkplain Entry#code() code} of a fact are not.
 *
 * @param kind what the name stands for, such as {@code function}
 * @param place where it is declared, or {@code null}
 * @param signature the declaration
 * @param tokens coloured words of the declaration, in order and without overlap
 * @param deprecated why the name should not be used any more, or {@code null} when it may be used
 * @param text documentation comment, or an empty text
 * @param rows facts with a label each
 * @param foot file of the declaration, or {@code null}
 * @param since version of the language that added the name, or {@code null}
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniPageHtml
 */
public record XiniPage(@NotNull String kind, @Nullable Place place, @NotNull String signature,
                       @NotNull @Unmodifiable List<Token> tokens, @Nullable String deprecated, @NotNull String text,
                       @NotNull @Unmodifiable List<Row> rows, @Nullable Place foot, @Nullable String since) {

    /**
     * Copies the lists.
     *
     * @param kind what the name stands for
     * @param place where it is declared, or {@code null}
     * @param signature the declaration
     * @param tokens coloured words of the declaration
     * @param deprecated why the name should not be used any more, or {@code null}
     * @param text documentation comment
     * @param rows facts
     * @param foot file of the declaration, or {@code null}
     * @param since version that added the name, or {@code null}
     * @throws NullPointerException if a part that is always there is {@code null}
     */
    public XiniPage {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(signature, "signature");
        Objects.requireNonNull(text, "text");
        tokens = List.copyOf(tokens);
        rows = List.copyOf(rows);
    }

    /**
     * A place that a part of the documentation leads to.
     *
     * @param uri address of the file, as the server writes it
     * @param line zero-based line
     * @param character number of UTF-16 units before the place in its line
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Target(@NotNull String uri, int line, int character) {

        /**
         * Checks the address.
         *
         * @param uri address of the file
         * @param line zero-based line
         * @param character number of UTF-16 units before the place
         * @throws NullPointerException if {@code uri} is {@code null}
         */
        public Target {
            Objects.requireNonNull(uri, "uri");
        }
    }

    /**
     * A coloured word of the declaration.
     *
     * @param start offset of the first character
     * @param end offset after the last character
     * @param type token type of the server's legend
     * @param modifiers token modifiers of the server's legend
     * @param target where the word leads, or {@code null}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Token(int start, int end, @NotNull String type, @NotNull @Unmodifiable List<String> modifiers,
                        @Nullable Target target) {

        /**
         * Copies the modifiers.
         *
         * @param start offset of the first character
         * @param end offset after the last character
         * @param type token type
         * @param modifiers token modifiers
         * @param target where the word leads, or {@code null}
         * @throws NullPointerException if {@code type} or {@code modifiers} is {@code null}
         */
        public Token {
            Objects.requireNonNull(type, "type");
            modifiers = List.copyOf(modifiers);
        }
    }

    /**
     * A text that may lead somewhere.
     *
     * @param text the text
     * @param target where it leads, or {@code null}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Place(@NotNull String text, @Nullable Target target) {

        /**
         * Checks the text.
         *
         * @param text the text
         * @param target where it leads, or {@code null}
         * @throws NullPointerException if {@code text} is {@code null}
         */
        public Place {
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Facts under one label.
     *
     * @param label the label, such as {@code Returns}
     * @param entries the facts
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Row(@NotNull String label, @NotNull @Unmodifiable List<Entry> entries) {

        /**
         * Copies the facts.
         *
         * @param label the label
         * @param entries the facts
         * @throws NullPointerException if an argument is {@code null}
         */
        public Row {
            Objects.requireNonNull(label, "label");
            entries = List.copyOf(entries);
        }
    }

    /**
     * One fact.
     *
     * @param code part in the language, or an empty text
     * @param text part in words, in Markdown, or an empty text
     * @param target where the first part leads, or {@code null}
     * @param muted whether the fact is less important and shown in grey
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Entry(@NotNull String code, @NotNull String text, @Nullable Target target, boolean muted) {

        /**
         * Checks the parts.
         *
         * @param code part in the language
         * @param text part in words
         * @param target where the first part leads, or {@code null}
         * @param muted whether the fact is less important
         * @throws NullPointerException if {@code code} or {@code text} is {@code null}
         */
        public Entry {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Adds facts behind the others.
     *
     * @param row the facts
     * @return the documentation with them
     * @throws NullPointerException if {@code row} is {@code null}
     */
    @NotNull
    public XiniPage with(@NotNull final Row row) {
        final List<Row> all = new ArrayList<>(this.rows);
        all.add(Objects.requireNonNull(row, "row"));
        return new XiniPage(this.kind, this.place, this.signature, this.tokens, this.deprecated, this.text, all,
                this.foot, this.since);
    }

    /**
     * Reads the documentation from an answer of the server or from the index of the library.
     *
     * <p>A part that does not have the documented form is left out, and so are words that overlap.
     *
     * @param json the members, with numbers as {@code Double}
     * @return the documentation, or {@code null} when there is no declaration
     */
    @Nullable
    public static XiniPage read(@Nullable final Object json) {
        final Object signature = member(json, "signature");
        final String text = string(signature, "text");
        if (text.isEmpty()) {
            return null;
        }
        final List<Token> tokens = new ArrayList<>();
        for (final Object token : list(signature, "tokens")) {
            final int start = number(token, "start");
            final int end = number(token, "end");
            if (start >= (tokens.isEmpty() ? 0 : tokens.getLast().end()) && start < end && end <= text.length()) {
                tokens.add(new Token(start, end, string(token, "type"), list(token, "modifiers").stream()
                        .filter(String.class::isInstance).map(String.class::cast).toList(), target(token)));
            }
        }
        final List<Row> rows = new ArrayList<>();
        for (final Object row : list(json, "rows")) {
            final List<Entry> entries = list(row, "entries").stream().map(entry -> new Entry(string(entry, "code"),
                    string(entry, "text"), target(entry), Boolean.TRUE.equals(member(entry, "muted")))).toList();
            if (!entries.isEmpty()) {
                rows.add(new Row(string(row, "label"), entries));
            }
        }
        return new XiniPage(string(json, "kind"), place(member(json, "place")), text, tokens,
                member(json, "deprecated") instanceof final String reason ? reason : null, string(json, "text"), rows,
                place(member(json, "foot")), member(json, "since") instanceof final String version ? version : null);
    }

    /**
     * Reads a place.
     *
     * @param json the members, or {@code null}
     * @return the place, or {@code null} without a text
     */
    @Nullable
    private static Place place(@Nullable final Object json) {
        final String text = string(json, "text");
        return text.isEmpty() ? null : new Place(text, target(json));
    }

    /**
     * Reads where a part leads.
     *
     * @param json members of the part
     * @return the start of its {@code target}, or {@code null} when it leads nowhere
     */
    @Nullable
    private static Target target(@Nullable final Object json) {
        final Object location = member(json, "target");
        final String uri = string(location, "uri");
        final Object start = member(member(location, "range"), "start");
        final int line = number(start, "line");
        final int character = number(start, "character");
        return uri.isEmpty() || line < 0 || character < 0 ? null : new Target(uri, line, character);
    }

    /**
     * Returns a member of an object.
     *
     * @param json the object, or anything else
     * @param name name of the member
     * @return the value, or {@code null} when it is missing
     */
    @Nullable
    private static Object member(@Nullable final Object json, @NotNull final String name) {
        return json instanceof final Map<?, ?> members ? members.get(name) : null;
    }

    /**
     * Returns a text of an object.
     *
     * @param json the object, or anything else
     * @param name name of the member
     * @return the text, empty when it is missing
     */
    @NotNull
    private static String string(@Nullable final Object json, @NotNull final String name) {
        return member(json, name) instanceof final String text ? text : "";
    }

    /**
     * Returns a list of an object.
     *
     * @param json the object, or anything else
     * @param name name of the member
     * @return the list, empty when it is missing
     */
    @NotNull
    private static List<?> list(@Nullable final Object json, @NotNull final String name) {
        return member(json, name) instanceof final List<?> values ? values : List.of();
    }

    /**
     * Returns a number of an object.
     *
     * @param json the object, or anything else
     * @param name name of the member
     * @return the number, {@code -1} when it is missing
     */
    private static int number(@Nullable final Object json, @NotNull final String name) {
        return member(json, name) instanceof final Number number ? number.intValue() : -1;
    }
}
