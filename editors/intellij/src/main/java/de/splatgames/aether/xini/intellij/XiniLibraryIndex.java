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

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Holds what the language server knows about one library text: colours, links, documentation and foldable parts.
 *
 * <p>The IDE asks a language server only about files of the project, so the server analyses the library while the plugin
 * is built and the plugin answers from the result. The texts never change after that. Each file of the index carries
 * the length and the hash of its text; one that does not belong to the packed text, or that is damaged, is not used,
 * and the text then shows without colours.
 *
 * <p>A file consists of lines with fields separated by tabs. The first line holds {@code xini-library-index}, the
 * format number, the length and the hash. Each further line begins with the letter of its kind: {@code d} for a
 * documentation text, {@code t} for a token, {@code l} for a link, {@code h} for a place with documentation and
 * {@code f} for a foldable part. Other kinds are skipped. Offsets count UTF-16 units and ends are exclusive.
 *
 * <p>Instances are immutable and thread-safe. There is at most one for each text of the library.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLibrary
 */
final class XiniLibraryIndex {

    /**
     * Log of the plugin for an index that cannot be used.
     */
    @NotNull
    private static final Logger LOG = Logger.getInstance(XiniLibraryIndex.class);

    /**
     * Indexes by address, with an empty value for a text without a usable index, so that each is reported once.
     */
    @NotNull
    private static final Map<String, Optional<XiniLibraryIndex>> INDEXES = new ConcurrentHashMap<>();

    /**
     * Length of the text in UTF-16 units.
     */
    private final int length;

    /**
     * Hash of the text as {@code String.hashCode} defines it.
     */
    private final int hash;

    /**
     * Coloured parts in the order of the text, without overlap.
     */
    @NotNull
    private final @Unmodifiable List<Token> tokens;

    /**
     * Names that lead to a declaration, in the order of the text, without overlap.
     */
    @NotNull
    private final @Unmodifiable List<Link> links;

    /**
     * Names with documentation, in the order of the text, without overlap.
     */
    @NotNull
    private final @Unmodifiable List<Hover> hovers;

    /**
     * Foldable parts.
     */
    @NotNull
    private final @Unmodifiable List<Fold> folds;

    /**
     * Creates an index from its parsed parts.
     *
     * @param length length of the text
     * @param hash hash of the text
     * @param tokens coloured parts
     * @param links names that lead to a declaration
     * @param hovers names with documentation
     * @param folds foldable parts
     */
    private XiniLibraryIndex(final int length, final int hash, @NotNull final List<Token> tokens,
                             @NotNull final List<Link> links, @NotNull final List<Hover> hovers,
                             @NotNull final List<Fold> folds) {
        this.length = length;
        this.hash = hash;
        this.tokens = List.copyOf(tokens);
        this.links = List.copyOf(links);
        this.hovers = List.copyOf(hovers);
        this.folds = List.copyOf(folds);
    }

    /**
     * A part of a library text.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    sealed interface Span permits Token, Link, Hover, Fold {

        /**
         * Returns the offset of the first character.
         *
         * @return the start, at least zero
         */
        int start();

        /**
         * Returns the offset after the last character.
         *
         * @return the end, greater than the start
         */
        int end();
    }

    /**
     * A part of the text with a semantic token of the server.
     *
     * @param start offset of the first character
     * @param end offset after the last character
     * @param type token type of the server's legend
     * @param modifiers token modifiers of the server's legend
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Token(int start, int end, @NotNull String type, @NotNull @Unmodifiable List<String> modifiers)
            implements Span {

        /**
         * Creates a token with a copy of its modifiers.
         *
         * @throws NullPointerException if {@code type} or {@code modifiers} is {@code null}
         */
        Token {
            Objects.requireNonNull(type, "type");
            modifiers = List.copyOf(modifiers);
        }
    }

    /**
     * A name that leads to the name of its declaration.
     *
     * @param start offset of the first character
     * @param end offset after the last character
     * @param address address of the text that holds the declaration
     * @param targetStart offset of the declared name in that text
     * @param targetEnd offset after the declared name in that text
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Link(int start, int end, @NotNull String address, int targetStart, int targetEnd) implements Span {

        /**
         * Creates a link.
         *
         * @throws NullPointerException if {@code address} is {@code null}
         */
        Link {
            Objects.requireNonNull(address, "address");
        }
    }

    /**
     * A name with documentation.
     *
     * @param start offset of the first character
     * @param end offset after the last character
     * @param markdown documentation in Markdown
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Hover(int start, int end, @NotNull String markdown) implements Span {

        /**
         * Creates a place with documentation.
         *
         * @throws NullPointerException if {@code markdown} is {@code null}
         */
        Hover {
            Objects.requireNonNull(markdown, "markdown");
        }
    }

    /**
     * A part of the text that can be folded.
     *
     * @param start offset of the first character
     * @param end offset after the last character
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Fold(int start, int end) implements Span {
    }

    /**
     * Returns the index of a library text.
     *
     * @param address address of the text
     * @return the index, or {@code null} when the plugin has no text for the address or no index that belongs to it
     * @throws NullPointerException if {@code address} is {@code null}
     */
    @Nullable
    static XiniLibraryIndex of(@NotNull final String address) {
        Objects.requireNonNull(address, "address");
        final String text = INDEXES.containsKey(address) ? null : XiniLibrary.text(address);
        if (text != null) {
            INDEXES.computeIfAbsent(address, (@NotNull final String key) -> load(key, text));
        }
        return INDEXES.getOrDefault(address, Optional.empty()).orElse(null);
    }

    /**
     * Returns the index of an opened library text.
     *
     * @param file file of the IDE, of any kind
     * @return the index, or {@code null} when the file is no library text or shows another text than the indexed one
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Nullable
    static XiniLibraryIndex of(@NotNull final PsiFile file) {
        final VirtualFile opened = Objects.requireNonNull(file, "file").getOriginalFile().getVirtualFile();
        final String address = opened == null ? null : XiniLibrary.address(opened);
        final XiniLibraryIndex index = address == null ? null : of(address);
        return index != null && index.matches(file.getViewProvider().getContents()) ? index : null;
    }

    /**
     * Loads and checks the index of one text and writes a line to the log when it cannot be used.
     *
     * @param address address of the text, known to exist
     * @param text text of the library
     * @return the index, or an empty value
     */
    @NotNull
    private static Optional<XiniLibraryIndex> load(@NotNull final String address, @NotNull final String text) {
        final String content = XiniLibrary.resource(
                "/xini-library-index/" + address.substring(address.indexOf(':') + 1) + ".txt");
        final XiniLibraryIndex index = content == null ? null : parse(content, text);
        if (index == null) {
            LOG.warn("The XINI plugin has no usable index for " + address + "; the text is shown without colours.");
        }
        return Optional.ofNullable(index);
    }

    /**
     * Reads an index and checks that it belongs to a text.
     *
     * @param content complete content of the index file
     * @param text text the index must belong to
     * @return the index, or {@code null} when the format number differs, a line is damaged or the text is another one
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    static XiniLibraryIndex parse(@NotNull final String content, @NotNull final CharSequence text) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(text, "text");
        if (!content.endsWith("\n")) {
            return null;
        }
        final String[] lines = content.substring(0, content.length() - 1).split("\n", -1);
        final String[] head = lines[0].split("\t", -1);
        if (head.length != 4 || !"xini-library-index".equals(head[0]) || !"1".equals(head[1])) {
            return null;
        }
        final Reader reader = new Reader(text.length());
        try {
            final int length = Integer.parseInt(head[2]);
            final int hash = Integer.parseInt(head[3]);
            for (int line = 1; line < lines.length; line++) {
                reader.read(lines[line].split("\t", -1));
            }
            final XiniLibraryIndex index = new XiniLibraryIndex(length, hash, reader.tokens, reader.links,
                    reader.hovers, reader.folds);
            return index.matches(text) ? index : null;
        } catch (final IllegalArgumentException damaged) {
            return null;
        }
    }

    /**
     * Tests whether the index belongs to a text.
     *
     * @param text text to compare by length and hash
     * @return {@code true} when both are equal
     * @throws NullPointerException if {@code text} is {@code null}
     */
    boolean matches(@NotNull final CharSequence text) {
        return text.length() == this.length && StringUtil.stringHashCode(text) == this.hash;
    }

    /**
     * Returns the coloured parts.
     *
     * @return the tokens in the order of the text, without overlap
     */
    @NotNull
    @Unmodifiable List<Token> tokens() {
        return this.tokens;
    }

    /**
     * Returns the names that lead to a declaration.
     *
     * @return the links in the order of the text, without overlap
     */
    @NotNull
    @Unmodifiable List<Link> links() {
        return this.links;
    }

    /**
     * Returns the names with documentation.
     *
     * @return the places in the order of the text, without overlap
     */
    @NotNull
    @Unmodifiable List<Hover> hovers() {
        return this.hovers;
    }

    /**
     * Returns the foldable parts.
     *
     * @return the parts in the order of the file
     */
    @NotNull
    @Unmodifiable List<Fold> folds() {
        return this.folds;
    }

    /**
     * Returns the name with documentation at an offset.
     *
     * <p>A caret directly behind a name belongs to that name, unless another one begins there.
     *
     * @param offset offset of the caret or the mouse
     * @return the place, or {@code null} when there is none
     */
    @Nullable
    Hover hoverAt(final int offset) {
        Hover before = null;
        for (final Hover hover : this.hovers) {
            if (hover.start() > offset) {
                break;
            }
            before = hover;
        }
        return before != null && offset <= before.end() ? before : null;
    }

    /**
     * Collects the records of one index file and rejects damaged ones with an exception.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Reader {

        /**
         * Length of the text, the upper bound of every offset into it.
         */
        private final int length;

        /**
         * Documentation texts by their number.
         */
        @NotNull
        private final List<String> documents = new ArrayList<>();

        /**
         * Tokens read so far.
         */
        @NotNull
        private final List<Token> tokens = new ArrayList<>();

        /**
         * Links read so far.
         */
        @NotNull
        private final List<Link> links = new ArrayList<>();

        /**
         * Places with documentation read so far.
         */
        @NotNull
        private final List<Hover> hovers = new ArrayList<>();

        /**
         * Foldable parts read so far.
         */
        @NotNull
        private final List<Fold> folds = new ArrayList<>();

        /**
         * Creates a reader for the index of one text.
         *
         * @param length length of the text
         */
        private Reader(final int length) {
            this.length = length;
        }

        /**
         * Reads one record and skips a kind it does not know.
         *
         * @param fields fields of the line, the kind first
         * @throws IllegalArgumentException if the record is damaged or out of order
         */
        private void read(@NotNull final String @NotNull [] fields) {
            switch (fields[0]) {
                case "d" -> {
                    expect(fields.length == 3 && number(fields[1]) == this.documents.size());
                    this.documents.add(unescape(fields[2]));
                }
                case "t" -> {
                    expect(fields.length == 5 && !fields[3].isEmpty() && !fields[4].isEmpty());
                    final List<String> modifiers = "-".equals(fields[4]) ? List.of() : List.of(fields[4].split(","));
                    this.append(this.tokens, new Token(number(fields[1]), number(fields[2]), fields[3], modifiers));
                }
                case "l" -> {
                    expect(fields.length == 6 && XiniLibrary.isLibrary(fields[3]));
                    final Link link = new Link(number(fields[1]), number(fields[2]), fields[3], number(fields[4]),
                            number(fields[5]));
                    expect(link.targetStart() < link.targetEnd());
                    this.append(this.links, link);
                }
                case "h" -> {
                    expect(fields.length == 4);
                    final int document = number(fields[3]);
                    expect(document < this.documents.size());
                    this.append(this.hovers, new Hover(number(fields[1]), number(fields[2]),
                            this.documents.get(document)));
                }
                case "f" -> {
                    expect(fields.length == 3);
                    final Fold fold = new Fold(number(fields[1]), number(fields[2]));
                    expect(fold.start() < fold.end() && fold.end() <= this.length);
                    this.folds.add(fold);
                }
                default -> {
                    // A later version of the format may add kinds; the known ones keep their meaning.
                }
            }
        }

        /**
         * Adds a part behind the ones read before.
         *
         * @param parts parts of the same kind
         * @param part part to add
         * @param <S> kind of the parts
         * @throws IllegalArgumentException if the part is empty, leaves the text or begins before the last one ends
         */
        private <S extends Span> void append(@NotNull final List<S> parts, @NotNull final S part) {
            final int previous = parts.isEmpty() ? 0 : parts.getLast().end();
            expect(previous <= part.start() && part.start() < part.end() && part.end() <= this.length);
            parts.add(part);
        }

        /**
         * Reads a number that is not negative.
         *
         * @param field field of a record
         * @return the number
         * @throws IllegalArgumentException if the field is no such number
         */
        private static int number(@NotNull final String field) {
            final int value = Integer.parseInt(field);
            expect(value >= 0);
            return value;
        }

        /**
         * Rejects a record that breaks a rule of the format.
         *
         * @param holds whether the rule holds
         * @throws IllegalArgumentException if it does not
         */
        private static void expect(final boolean holds) {
            if (!holds) {
                throw new IllegalArgumentException("damaged record");
            }
        }

        /**
         * Restores the backslashes, line feeds and tabs of a documentation text.
         *
         * @param field escaped field
         * @return the text
         * @throws IllegalArgumentException if a backslash stands before another character or at the end
         */
        @NotNull
        private static String unescape(@NotNull final String field) {
            final StringBuilder text = new StringBuilder(field.length());
            for (int index = 0; index < field.length(); index++) {
                final char character = field.charAt(index);
                if (character != '\\') {
                    text.append(character);
                    continue;
                }
                index++;
                expect(index < field.length());
                text.append(switch (field.charAt(index)) {
                    case '\\' -> '\\';
                    case 'n' -> '\n';
                    case 't' -> '\t';
                    default -> throw new IllegalArgumentException("unknown escape");
                });
            }
            return text.toString();
        }
    }
}
