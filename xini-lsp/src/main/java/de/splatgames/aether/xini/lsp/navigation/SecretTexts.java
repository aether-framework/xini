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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.lsp.internal.StrangerMarkdown;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hides the secret values of a load in the documentation of its files.
 *
 * <p>A documentation comment is written by hand and may repeat the value that it explains. The values come from the
 * source text of every file of the load: what stands in a masked range, and every definition of a key that is secret in
 * any of them. A value counts as a whole, without its quotes, and with each element of a list, value of a map and line
 * of a text block on its own.
 *
 * <p>A value of at least {@link #SHORTEST} characters is hidden wherever it stands, also when it is wrapped to the next
 * line. A shorter one, and the words {@code true}, {@code false} and {@code none}, are hidden only as whole words in
 * the documentation of a secret key, as they would blank out ordinary sentences elsewhere. If the values of a file are
 * not known completely, no documentation is shown at all.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SecretTexts {

    /**
     * Length from which a value is hidden in every text.
     */
    private static final int SHORTEST = 4;

    /**
     * Length of the longest value that is hidden as a whole word only.
     */
    private static final int WORD_LENGTH = 5;

    /**
     * Characters looked at between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 4_096;

    /**
     * Number of comparisons for one text after which it counts as not checked.
     */
    private static final int MAX_STEPS = 20_000_000;

    /**
     * Words that are values and ordinary words alike.
     */
    @NotNull
    private static final Set<String> WORDS = Set.of("true", "false", "none");

    /**
     * An inserted expression in a text value.
     */
    @NotNull
    private static final Pattern INSERT = Pattern.compile("\\\\\\{[^}]*+}|\\$\\{[^}]*+}");

    /**
     * An escape in a quoted text that stands for another character.
     */
    @NotNull
    private static final Pattern ESCAPE = Pattern.compile("\\\\(?:u\\{([0-9A-Fa-f]{1,6})}|u([0-9A-Fa-f]{4})|(.))",
            Pattern.DOTALL);

    /**
     * Values hidden in every text, by their first characters.
     */
    @NotNull
    private final Map<Long, List<String>> values;

    /**
     * Values hidden only as whole words and near a secret key.
     */
    @NotNull
    private final Set<String> words;

    /**
     * Whether every secret value is known.
     */
    private final boolean complete;

    /**
     * Creates the texts from values as written.
     *
     * @param written source texts of secret values
     * @param complete whether every secret value is among them
     * @param cancellation request cancellation, polled for each value
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @VisibleForTesting
    SecretTexts(@NotNull final Iterable<String> written, final boolean complete,
                @NotNull final Cancellation cancellation) {
        final Set<String> pieces = new HashSet<>();
        for (final String value : written) {
            cancellation.checkCancelled();
            collect(value, pieces);
        }
        final Map<Long, List<String>> long4 = new HashMap<>();
        final Set<String> brief = new HashSet<>();
        for (final String piece : pieces) {
            final String plain = Canonical.of(piece).text().strip();
            if (plain.length() >= SHORTEST && !WORDS.contains(plain)) {
                long4.computeIfAbsent(head(plain, 0), _ -> new ArrayList<>()).add(plain);
            } else if (plain.codePoints().anyMatch(Character::isLetterOrDigit)) {
                brief.add(plain);
            }
        }
        this.values = long4;
        this.words = Set.copyOf(brief);
        this.complete = complete;
    }

    /**
     * Collects the secret values of a load.
     *
     * @param load the load
     * @return the texts to hide
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static SecretTexts of(@NotNull final XiniEditorLoad load) {
        final Cancellation cancellation = load.cancellation();
        final Set<String> written = new HashSet<>();
        final Set<XiniPath> secret = new HashSet<>();
        final List<Declaration> declarations = new ArrayList<>();
        final Map<Declaration, XiniDocument> files = new HashMap<>();
        boolean complete = true;
        for (final XiniDocument document : load.graph().documents()) {
            cancellation.checkCancelled();
            final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(load.key(), document.unit().resource()));
            final SecretView view = SecretView.of(entries, document, cancellation);
            complete &= view.isComplete();
            final int[] masked = view.ranges();
            for (int index = 0; index < masked.length; index += 2) {
                written.add(document.text().substring(masked[index], masked[index + 1]));
            }
            for (final Declaration declaration : SiteIndex.lines(entries)) {
                declarations.add(declaration);
                files.put(declaration, document);
                if (declaration.isSecret()) {
                    secret.add(declaration.path());
                }
            }
        }
        for (final Declaration declaration : declarations) {
            final Span value = declaration.valueSpan();
            final XiniDocument document = files.get(declaration);
            if (value != null && secret.contains(declaration.path()) && value.unit().equals(document.unit().id())
                    && value.end() <= document.text().length()) {
                written.add(document.text().substring(value.start(), value.end()));
            }
        }
        return new SecretTexts(written, complete, cancellation);
    }

    /**
     * Hides the secret values in a doc comment.
     *
     * @param doc the doc comment as written
     * @param secret whether it documents a secret key
     * @param cancellation request cancellation, polled while the text is searched
     * @return the doc comment with {@link StrangerMarkdown#HIDDEN} for every value and without its examples, or
     *         {@code null} if not every value is known
     * @throws NullPointerException if {@code doc} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    LibraryDoc mask(@NotNull final LibraryDoc doc, final boolean secret, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(doc, "doc");
        if (!this.complete) {
            return null;
        }
        final Search search = new Search(secret, cancellation);
        final List<String> see = new ArrayList<>(doc.see().size());
        for (final String reference : doc.see()) {
            see.add(search.mask(reference));
        }
        final List<LibraryDoc.Author> authors = new ArrayList<>(doc.authors().size());
        for (final LibraryDoc.Author author : doc.authors()) {
            final String url = author.url();
            authors.add(new LibraryDoc.Author(search.mask(author.name()),
                    url == null || !search.mask(url).equals(url) ? null : url));
        }
        final LibraryDoc masked = new LibraryDoc(search.mask(doc.markdown()), search.mask(doc.summary()), null,
                search.mask(doc.parameters()), search.orNull(doc.returns()), search.mask(doc.traps()), see,
                search.orNull(doc.since()), authors, List.of());
        return search.isExhausted() ? null : masked;
    }

    /**
     * Hides the secret values in a plain text.
     *
     * @param text the text as written, or {@code null}
     * @param secret whether it belongs to a secret key
     * @param cancellation request cancellation, polled while the text is searched
     * @return the text with {@link StrangerMarkdown#HIDDEN} for every value, or {@code null} without a text or if not
     *         every value is known
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    String mask(@Nullable final String text, final boolean secret, @NotNull final Cancellation cancellation) {
        if (text == null || !this.complete) {
            return null;
        }
        final Search search = new Search(secret, cancellation);
        final String masked = search.mask(text);
        return search.isExhausted() ? null : masked;
    }

    /**
     * Adds a value and its parts.
     *
     * @param written the value as written
     * @param pieces texts to add to
     */
    private static void collect(@NotNull final String written, @NotNull final Set<String> pieces) {
        final String value = written.strip();
        pieces.add(value);
        final boolean nested = value.startsWith("[") || value.startsWith("{") || value.indexOf('\n') >= 0;
        int start = 0;
        int index = 0;
        while (index < value.length()) {
            final char unit = value.charAt(index);
            if (unit == '"' || unit == '\'') {
                final String mark = value.startsWith(String.valueOf(unit).repeat(3), index)
                        ? String.valueOf(unit).repeat(3) : String.valueOf(unit);
                final int from = index + mark.length();
                final int end = closing(value, from, mark);
                text(value.substring(from, end), pieces);
                index = Math.min(value.length(), end + mark.length());
            } else {
                if (nested && ",[]{}=:\n".indexOf(unit) >= 0) {
                    pieces.add(value.substring(start, index).strip());
                    start = index + 1;
                }
                index++;
            }
        }
        pieces.add(value.substring(start).strip());
    }

    /**
     * Finds the end of a quoted text.
     *
     * @param value the value
     * @param from offset behind the opening quote
     * @param mark the closing quote
     * @return offset of the closing quote, or the length of the value without one
     */
    private static int closing(@NotNull final String value, final int from, @NotNull final String mark) {
        int index = from;
        while (index < value.length()) {
            if (value.charAt(index) == '\\') {
                index += 2;
            } else if (value.startsWith(mark, index)) {
                return index;
            } else {
                index++;
            }
        }
        return value.length();
    }

    /**
     * Adds the content of a quoted text: as written and without escapes, as a whole, between its inserted expressions
     * and line by line.
     *
     * @param content the text between the quotes
     * @param pieces texts to add to
     */
    private static void text(@NotNull final String content, @NotNull final Set<String> pieces) {
        for (final String part : INSERT.split(content)) {
            for (final String form : List.of(part, unescaped(part))) {
                pieces.add(form.strip());
                for (final String line : form.split("\n")) {
                    pieces.add(line.strip());
                }
            }
        }
        pieces.add(content.strip());
    }

    /**
     * Replaces the escapes of a quoted text.
     *
     * @param content the text between the quotes
     * @return the text that it stands for
     */
    @NotNull
    private static String unescaped(@NotNull final String content) {
        if (content.indexOf('\\') < 0) {
            return content;
        }
        return ESCAPE.matcher(content).replaceAll(match -> {
            final String code = match.group(1) != null ? match.group(1) : match.group(2);
            final String character;
            if (code != null) {
                final int point = Integer.parseInt(code, 16);
                character = Character.isValidCodePoint(point) ? Character.toString(point) : "";
            } else {
                character = switch (match.group(3)) {
                    case "n" -> "\n";
                    case "t" -> "\t";
                    case "r" -> "\r";
                    default -> match.group(3);
                };
            }
            return Matcher.quoteReplacement(character);
        });
    }

    /**
     * Packs the first characters of a value into a number.
     *
     * @param text the text
     * @param start offset of the first character, with {@link #SHORTEST} characters behind it
     * @return the number
     */
    private static long head(@NotNull final String text, final int start) {
        return (long) text.charAt(start) << 48 | (long) text.charAt(start + 1) << 32
                | (long) text.charAt(start + 2) << 16 | text.charAt(start + 3);
    }

    /**
     * A text in which every run of blanks and line ends is one blank and a backslash in front of a mark is left out, so
     * that a wrapped or escaped value is found as well.
     *
     * @param text the text
     * @param offsets for each character its offset in the original, followed by the length of the original
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Canonical(@NotNull String text, int @NotNull [] offsets) {

        /**
         * Reads a text.
         *
         * @param original the text
         * @return its canonical form
         */
        @NotNull
        private static Canonical of(@NotNull final String original) {
            final StringBuilder text = new StringBuilder(original.length());
            final int[] offsets = new int[original.length() + 1];
            for (int index = 0; index < original.length(); index++) {
                final char unit = original.charAt(index);
                final boolean blank = Character.isWhitespace(unit);
                if (blank && !text.isEmpty() && text.charAt(text.length() - 1) == ' '
                        || unit == '\\' && index + 1 < original.length() && isMark(original.charAt(index + 1))) {
                    continue;
                }
                offsets[text.length()] = index;
                text.append(blank ? ' ' : unit);
            }
            offsets[text.length()] = original.length();
            return new Canonical(text.toString(), offsets);
        }

        /**
         * Reports whether a character is one that a backslash can stand in front of in Markdown.
         *
         * @param unit the character
         * @return whether it is ASCII punctuation
         */
        private static boolean isMark(final char unit) {
            return unit > ' ' && unit < 0x7F && !Character.isLetterOrDigit(unit);
        }
    }

    /**
     * Searches the texts of one doc comment and counts the work.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private final class Search {

        /**
         * Whether short values are hidden as well.
         */
        private final boolean secret;

        /**
         * Request cancellation.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Comparisons so far.
         */
        private int steps;

        /**
         * Creates a search.
         *
         * @param secret whether short values are hidden as well
         * @param cancellation request cancellation
         */
        private Search(final boolean secret, @NotNull final Cancellation cancellation) {
            this.secret = secret;
            this.cancellation = cancellation;
        }

        /**
         * Reports whether the search ended before every value was compared.
         *
         * @return whether a text may still show a value
         */
        private boolean isExhausted() {
            return this.steps >= MAX_STEPS;
        }

        /**
         * Hides the values in an optional text.
         *
         * @param text the text, or {@code null}
         * @return the text without the values, or {@code null} for none
         */
        @Nullable
        private String orNull(@Nullable final String text) {
            return text == null ? null : this.mask(text);
        }

        /**
         * Hides the values in named texts. Names that become equal keep the first text.
         *
         * @param texts texts by name
         * @return the texts without the values
         */
        @NotNull
        private SequencedMap<String, String> mask(@NotNull final SequencedMap<String, String> texts) {
            final SequencedMap<String, String> result = new LinkedHashMap<>();
            texts.forEach((name, text) -> result.putIfAbsent(this.mask(name), this.mask(text)));
            return result;
        }

        /**
         * Hides the values in a text.
         *
         * @param text the text
         * @return the text without the values
         */
        @NotNull
        private String mask(@NotNull final String text) {
            if (SecretTexts.this.values.isEmpty() && (!this.secret || SecretTexts.this.words.isEmpty())) {
                return text;
            }
            final Canonical canonical = Canonical.of(text);
            final String plain = canonical.text();
            final StringBuilder result = new StringBuilder(text.length());
            int copied = 0;
            int hidden = 0;
            for (int index = 0; index < plain.length() && !this.isExhausted(); index++) {
                if (index % POLL_INTERVAL == 0) {
                    this.cancellation.checkCancelled();
                }
                final int end = Math.max(this.value(plain, index), this.word(plain, index));
                if (end > hidden) {
                    final int start = canonical.offsets()[index];
                    if (index > hidden || hidden == 0) {
                        result.append(text, copied, start).append(StrangerMarkdown.HIDDEN);
                    }
                    hidden = end;
                    copied = canonical.offsets()[end - 1] + 1;
                }
            }
            return result.append(text, copied, text.length()).toString();
        }

        /**
         * Finds the longest value that starts at an offset.
         *
         * @param plain the canonical text
         * @param start the offset
         * @return offset behind the value, or zero without one
         */
        private int value(@NotNull final String plain, final int start) {
            this.steps++;
            if (start + SHORTEST > plain.length()) {
                return 0;
            }
            int end = 0;
            for (final String value : SecretTexts.this.values.getOrDefault(head(plain, start), List.of())) {
                this.steps += 1 + value.length() / 16;
                if (value.length() > end - start && plain.startsWith(value, start)) {
                    end = start + value.length();
                }
            }
            return end;
        }

        /**
         * Finds the short value that stands at an offset as a whole word.
         *
         * @param plain the canonical text
         * @param start the offset
         * @return offset behind the value, or zero without one
         */
        private int word(@NotNull final String plain, final int start) {
            if (!this.secret || start > 0 && Character.isLetterOrDigit(plain.charAt(start - 1))
                    && Character.isLetterOrDigit(plain.charAt(start))) {
                return 0;
            }
            for (int end = Math.min(plain.length(), start + WORD_LENGTH); end > start; end--) {
                final boolean whole = end == plain.length() || !Character.isLetterOrDigit(plain.charAt(end))
                        || !Character.isLetterOrDigit(plain.charAt(end - 1));
                if (whole && SecretTexts.this.words.contains(plain.substring(start, end))) {
                    return end;
                }
            }
            return 0;
        }
    }
}
