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

package de.splatgames.aether.xini.model.secret;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Holds what the parser made of every word of a load that is {@code secret} or close to it.
 *
 * <p>Such a word is a hit. When each hit is a {@code secret} modifier, the parser saw every secret of the load. A hit
 * anywhere else can be the start of a secret that another text swallowed, and then nobody knows where its value ends.
 *
 * <p>A load without an error has no broken text, but it can still hold a secret whose first line is commented out or
 * stands in a text, while the lines below it are read as entries. {@link #shortensWarnings()} finds those: a hit in a
 * text that spans lines or in a script, and a hit in a comment, in a text on one line or in a file of the INI level
 * with a quote or a bracket left open behind it on its line. A name or a modifier above the INI level has its value
 * delimited by the parser, so only an unquoted value that leaves something open counts behind it.
 *
 * <h2>Thread safety</h2>
 * Immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class SecretHits {

    /**
     * Number of hits or tokens between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Most hits of one line whose rest is read. A line with more counts as leaving something open, so one long line
     * is not read again for each of its words.
     */
    private static final int MAX_READS_PER_LINE = 8;

    /**
     * Nodes whose text is a script.
     */
    @NotNull
    private static final Set<SyntaxKind> SCRIPTS = Set.of(XiniKind.COMPUTED_VALUE.kind(), XiniKind.SCRIPT_BODY.kind(),
            XiniKind.SCRIPT_BLOCK.kind(), XiniKind.FN_ITEM.kind(), XiniKind.CHECK_ITEM.kind(),
            XiniKind.TEMPLATE_EXPR.kind());

    /**
     * Tokens that are names or modifiers.
     */
    @NotNull
    private static final Set<SyntaxKind> NAMES = Set.of(XiniKind.KEY_TEXT.kind(), XiniKind.SECTION_TEXT.kind(),
            XiniKind.IDENT.kind(), XiniKind.SECRET.kind());

    /**
     * Tokens of a value without quotes.
     */
    @NotNull
    private static final Set<SyntaxKind> UNQUOTED = Set.of(XiniKind.BARE_VALUE.kind(), XiniKind.STRAY_TEXT.kind());

    /**
     * Number of files that were searched.
     */
    private final int files;

    /**
     * Whether no word counts.
     */
    private final boolean empty;

    /**
     * Whether each hit is a {@code secret} modifier.
     */
    private final boolean modifiers;

    /**
     * Whether each hit is a {@code secret} modifier or the word of an unknown one.
     */
    private final boolean modifiersOrMisspelled;

    /**
     * Whether a load without an error is shown as summaries.
     */
    private final boolean shortens;

    /**
     * Words of unknown modifiers that are hits.
     */
    @NotNull
    private final Set<Span> misspelled;

    /**
     * Stores the outcome of a search.
     *
     * @param search finished search
     */
    private SecretHits(@NotNull final Search search) {
        this.files = search.files;
        this.empty = search.hits == 0;
        this.modifiers = search.hits == search.modifiers;
        this.modifiersOrMisspelled = search.hits == search.modifiers + search.misspelledHits;
        this.shortens = search.shortens;
        this.misspelled = Set.copyOf(search.misspelled);
    }

    /**
     * Searches the raw text of every file of a load.
     *
     * <p>A file that was read but not parsed holds only other text.
     *
     * @param graph source graph of the load, complete or failed
     * @param cancellation cooperative cancellation token
     * @return the hits of the load
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static SecretHits of(@NotNull final XiniSourceGraph graph, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(cancellation, "cancellation");
        final Map<SourceId, XiniDocument> documents = new LinkedHashMap<>();
        for (final XiniDocument document : graph.documents()) {
            documents.put(document.unit().id(), document);
        }
        final Search search = new Search(cancellation);
        for (final SourceUnit unit : graph.sources().units()) {
            search.file(unit, documents.remove(unit.id()));
        }
        for (final XiniDocument document : documents.values()) {
            search.file(document.unit(), document);
        }
        return new SecretHits(search);
    }

    /**
     * Returns whether the load holds no such word.
     *
     * @return whether there is no hit
     */
    public boolean isEmpty() {
        return this.empty;
    }

    /**
     * Returns whether the parser took each hit for a {@code secret} modifier.
     *
     * @return whether no hit is anything else, also when there is none
     */
    public boolean allModifiers() {
        return this.modifiers;
    }

    /**
     * Returns whether each hit is a {@code secret} modifier or the whole word of an unknown modifier.
     *
     * @return whether no hit is anything else, also when there is none
     */
    public boolean allModifiersOrMisspelled() {
        return this.modifiersOrMisspelled;
    }

    /**
     * Returns whether the diagnostics of this load are shown as summaries although none of them is an error.
     *
     * @return whether a line below a hit can belong to a secret
     */
    public boolean shortensWarnings() {
        return this.shortens;
    }

    /**
     * Returns whether a span is the word of an unknown modifier that is close to {@code secret}.
     *
     * @param word span of the word
     * @return whether the word holds a hit
     */
    boolean isMisspelled(@NotNull final Span word) {
        return this.misspelled.contains(word);
    }

    /**
     * Returns the number of files of the load.
     *
     * @return number of files that were searched
     */
    int files() {
        return this.files;
    }

    /**
     * Collects the hits of one load.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Search {

        /**
         * Cooperative cancellation token.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Words of unknown modifiers that are hits.
         */
        @NotNull
        private final Set<Span> misspelled = new HashSet<>();

        /**
         * Number of files.
         */
        private int files;

        /**
         * Number of hits.
         */
        private int hits;

        /**
         * Number of hits that are {@code secret} modifiers.
         */
        private int modifiers;

        /**
         * Number of hits that are the whole word of an unknown modifier.
         */
        private int misspelledHits;

        /**
         * Whether one hit shortens the warnings of the load.
         */
        private boolean shortens;

        /**
         * Index of the line of the last hit in the current file, or {@code -1}.
         */
        private int line;

        /**
         * Number of hits on that line so far.
         */
        private int onLine;

        /**
         * Number of steps since the start, for the cancellation polls.
         */
        private int steps;

        /**
         * Creates an empty search.
         *
         * @param cancellation cooperative cancellation token
         */
        private Search(@NotNull final Cancellation cancellation) {
            this.cancellation = cancellation;
        }

        /**
         * Counts one step and polls cancellation now and then.
         */
        private void step() {
            if (++this.steps % POLL_INTERVAL == 0) {
                this.cancellation.checkCancelled();
            }
        }

        /**
         * Searches one file.
         *
         * @param unit source of the file
         * @param document its parsed form, or {@code null}
         */
        private void file(@NotNull final SourceUnit unit, @Nullable final XiniDocument document) {
            this.files++;
            final String text = unit.text().asString();
            final NavigableMap<Integer, Span> unknown = document == null ? new TreeMap<>() : unknownModifiers(document);
            final Set<TextRange> seen = new HashSet<>();
            this.line = -1;
            SecretWords.search(text, this.cancellation, (start, end) -> {
                this.step();
                if (seen.add(TextRange.of(start, end))) {
                    this.hit(unit, document, TextRange.of(start, end));
                    final Map.Entry<Integer, Span> word = unknown.floorEntry(start);
                    if (word != null && end <= word.getValue().end()) {
                        this.misspelled.add(word.getValue());
                        this.misspelledHits += word.getKey() == start && word.getValue().end() == end ? 1 : 0;
                    }
                }
                return true;
            });
        }

        /**
         * Finds the words of unknown modifiers.
         *
         * @param document parsed file
         * @return spans of the words by their start
         */
        @NotNull
        private static NavigableMap<Integer, Span> unknownModifiers(@NotNull final XiniDocument document) {
            final NavigableMap<Integer, Span> words = new TreeMap<>();
            for (final Diagnostic diagnostic : document.diagnostics()) {
                final Span word = diagnostic.anchorSpan();
                if (XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.equals(diagnostic.code()) && word != null
                        && word.unit().equals(document.unit().id())) {
                    words.putIfAbsent(word.start(), word);
                }
            }
            return words;
        }

        /**
         * Counts one hit.
         *
         * @param unit source of the file
         * @param document its parsed form, or {@code null}
         * @param hit range of the word
         */
        private void hit(@NotNull final SourceUnit unit, @Nullable final XiniDocument document,
                         @NotNull final TextRange hit) {
            this.hits++;
            final SyntaxToken token = document == null ? null
                    : document.syntax().root().tokenAtOffset(hit.start()).preferRight();
            if (token != null && token.kind().equals(XiniKind.SECRET.kind()) && token.range().equals(hit)) {
                this.modifiers++;
            }
            if (this.shortens) {
                return;
            }
            final int current = unit.text().lines().lineOf(hit.start());
            this.onLine = current == this.line ? this.onLine + 1 : 1;
            this.line = current;
            final boolean crowded = this.onLine > MAX_READS_PER_LINE;
            this.shortens = document == null || token == null || document.level() == XiniLevel.INI
                    ? crowded || leavesOpen(unit, hit.end())
                    : this.shortens(unit, token, hit, crowded);
        }

        /**
         * Decides about one hit above the INI level.
         *
         * @param unit source of the file
         * @param token token that owns the text of the hit
         * @param hit range of the word
         * @param crowded whether the line has more hits than are read
         * @return whether the hit shortens warnings
         */
        private boolean shortens(@NotNull final SourceUnit unit, @NotNull final SyntaxToken token,
                                 @NotNull final TextRange hit, final boolean crowded) {
            for (final SyntaxNode node : token.ancestors()) {
                if (SCRIPTS.contains(node.kind()) && node.range().contains(hit)) {
                    return true;
                }
            }
            final TextRange range = token.range();
            if (!range.contains(hit)) {
                return crowded || leavesOpen(unit, hit.end());
            }
            final LineMap lines = unit.text().lines();
            if (lines.lineOf(range.start()) != lines.lineOf(range.end())) {
                return true;
            }
            if (crowded) {
                return true;
            }
            if (NAMES.contains(token.kind())) {
                return this.unquotedLeavesOpen(token, lines.lineContentEnd(lines.lineOf(hit.start())));
            }
            final int closing = closingQuotes(token.text());
            return closing == 0 ? leavesOpen(unit, hit.end())
                    : OpenText.in(unit.text().asString(), hit.end(), Math.max(hit.end(), range.end() - closing))
                            || leavesOpen(unit, range.end());
        }

        /**
         * Returns whether the rest of a line leaves a quote or a bracket open.
         *
         * @param unit source of the file
         * @param offset offset at which the rest starts
         * @return whether something is open at the end of the line
         */
        private static boolean leavesOpen(@NotNull final SourceUnit unit, final int offset) {
            final LineMap lines = unit.text().lines();
            return OpenText.in(unit.text().asString(), offset,
                    Math.max(offset, lines.lineContentEnd(lines.lineOf(offset))));
        }

        /**
         * Returns whether an unquoted value behind a name leaves a quote or a bracket open.
         *
         * @param name token of the name
         * @param end end of its line
         * @return whether a value without quotes on the line does
         */
        private boolean unquotedLeavesOpen(@NotNull final SyntaxToken name, final int end) {
            for (SyntaxToken token = name.nextToken(); token != null && token.range().start() < end;
                    token = token.nextToken()) {
                this.step();
                if (UNQUOTED.contains(token.kind()) && OpenText.in(token.text(), 0, token.text().length())) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Counts the quotes that close a text.
         *
         * @param text source of a token
         * @return length of its closing quotes, or zero when it does not start with a quote or is not closed
         */
        private static int closingQuotes(@NotNull final String text) {
            if (text.isEmpty() || text.charAt(0) != '"' && text.charAt(0) != '\'') {
                return 0;
            }
            final String quote = text.substring(0, 1);
            final String closing = text.startsWith(quote.repeat(3)) ? quote.repeat(3) : quote;
            return text.length() >= 2 * closing.length() && text.endsWith(closing) ? closing.length() : 0;
        }
    }
}
