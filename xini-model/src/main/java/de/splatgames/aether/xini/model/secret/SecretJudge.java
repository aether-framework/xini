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
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDocSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPathSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides what a view may show of each diagnostic of one load.
 *
 * <p>A load that may contain a secret is shown shortened: {@link SecretSummaries#summarise} names the failed loads,
 * {@link SecretHits#shortensWarnings()} the others. Then {@link #project} is the only way from a diagnostic to a view,
 * and it gives the summary of its code, or, where it is certain that a message quotes no secret, that message and its
 * masked line. The library facade and the language server both ask this class, so a file never
 * shows more in one of them.
 *
 * <p>A summary has a position, but one that tells nothing about a text in front of it. The column stays when only
 * blanks and known modifiers stand before it on its line. When the parser found every secret of the load and nothing
 * else to complain about, a key, a type name and the {@code :} and {@code =} between them may stand there as well.
 * Otherwise the position is the first character of the line that is not blank. A position has no length.
 *
 * <p>An unknown modifier that is close to {@code secret} has fixed help. It has the edit that corrects it as well when
 * no other word can belong to a secret that another text swallowed.
 *
 * <h2>Thread safety</h2>
 * Thread-safe. The judge holds the trees and the sources of its load, not the evaluator.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class SecretJudge {

    /**
     * Number of diagnostics between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Warnings of the parser about text that it understood completely.
     *
     * <p>They tell of a file without a marker, of a value that only starts like a comment and of scripts that the host
     * does not run. Every other code of the parser counts as an error whatever its severity is, since it can stand for
     * text that is not a part of any entry.
     */
    @NotNull
    private static final Set<DiagnosticCode> HARMLESS = Set.of(XiniSyntaxCodes.MISSING_MARKER,
            XiniSyntaxCodes.COMMENT_LIKE_VALUE, XiniScriptSyntaxCodes.SCRIPTS_WILL_NOT_RUN);

    /**
     * Sources of the load.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Trees of the parsed files.
     */
    @NotNull
    private final Map<SourceId, SyntaxNode> roots;

    /**
     * Hits of the load, or {@code null} when it is not shortened.
     */
    @Nullable
    private final SecretHits hits;

    /**
     * Whether every hit is a modifier and the parser found nothing to complain about but {@link #HARMLESS}.
     */
    private final boolean clean;

    /**
     * Whether a misspelled {@code secret} has the edit that corrects it.
     */
    private final boolean corrects;

    /**
     * Diagnostics that keep their text, by position.
     */
    @NotNull
    private final Map<Span, Shown> kept;

    /**
     * Places of the lines asked for so far.
     */
    @NotNull
    private final Map<Line, Place> places = new ConcurrentHashMap<>();

    /**
     * Stores the facts of one load.
     *
     * @param graph source graph of the load
     * @param hits hits of a shortened load, or {@code null}
     * @param syntax syntax errors of a shortened load
     */
    private SecretJudge(@NotNull final XiniSourceGraph graph, @Nullable final SecretHits hits,
                        @NotNull final Syntax syntax) {
        this.sources = graph.sources();
        this.hits = hits;
        this.clean = hits != null && hits.allModifiers() && syntax == Syntax.CLEAN;
        this.corrects = hits != null && hits.allModifiersOrMisspelled() && syntax != Syntax.BROKEN;
        this.kept = new HashMap<>();
        this.roots = new HashMap<>();
        if (hits != null) {
            for (final XiniDocument document : graph.documents()) {
                this.roots.put(document.unit().id(), document.syntax().root());
            }
        }
    }

    /**
     * Judges one load.
     *
     * <p>A load without a diagnostic is not searched.
     *
     * @param graph source graph of the load, complete or failed
     * @param evaluator evaluator that owns the model of the load
     * @param key key of the load
     * @param diagnostics every diagnostic of the load, also those a view hides
     * @param cancellation cooperative cancellation token
     * @return a new judge of the load
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static SecretJudge of(@NotNull final XiniSourceGraph graph, @NotNull final QueryEvaluator evaluator,
                                 @NotNull final LoadKey key, @NotNull final DiagnosticList diagnostics,
                                 @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(evaluator, "evaluator");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        final boolean fails = SecretSummaries.fails(diagnostics);
        if (diagnostics.isEmpty() || fails && !SecretSummaries.summarise(graph, diagnostics, cancellation)) {
            return new SecretJudge(graph, null, Syntax.CLEAN);
        }
        final SecretHits hits = SecretHits.of(graph, cancellation);
        if (!fails && !hits.shortensWarnings()) {
            return new SecretJudge(graph, null, Syntax.CLEAN);
        }
        final SecretJudge judge = new SecretJudge(graph, hits, syntax(graph, hits, diagnostics, cancellation));
        if (judge.clean) {
            judge.kept.putAll(
                    KeptTypes.of(graph, evaluator, key, diagnostics, judge::placeOfName, cancellation));
        }
        return judge;
    }

    /**
     * Returns whether the diagnostics of the load are shown shortened.
     *
     * @return whether {@link #project} has to be asked for each of them
     */
    public boolean shortens() {
        return this.hits != null;
    }

    /**
     * Returns what a view may show of one diagnostic.
     *
     * @param source diagnostic of the load
     * @param code code it is shown under, or {@code null} for a defect report of the framework
     * @return its safe form, or the diagnostic itself when the load is not shortened
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @NotNull
    public Shown project(@NotNull final Diagnostic source, @Nullable final DiagnosticCode code) {
        Objects.requireNonNull(source, "source");
        if (this.hits == null) {
            return new Shown(source, true, null);
        }
        final Span word = source.anchorSpan();
        final Shown text = word == null || source.labels().size() != 1 || code == null
                || !KeptTypes.CODES.contains(code) ? null : this.kept.get(word);
        if (text != null) {
            return text;
        }
        final Diagnostic summary = SecretSummaries.summary(source, code, this::place);
        if (word == null || !XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.equals(code) || !this.hits.isMisspelled(word)) {
            return new Shown(summary, false, null);
        }
        final Diagnostic.Builder builder = summary.toBuilder().help("did you mean `secret`?");
        return new Shown(this.corrects && Provenance.isEditable(word.unit(), this.sources)
                ? builder.suggestReplace(word, "secret", "a modifier with a similar name exists").build()
                : builder.build(), false, null);
    }

    /**
     * Returns every diagnostic that keeps its text although the load is shortened.
     *
     * @return the safe forms, each with its line
     */
    @NotNull
    @Unmodifiable
    public Collection<Shown> kept() {
        return Collections.unmodifiableCollection(this.kept.values());
    }

    /**
     * Returns the note that closes a report in which a message became a summary.
     *
     * @return the note without a label in front of it, or {@code null} when the load is not shortened
     */
    @Nullable
    public String note() {
        return this.hits == null ? null : this.hits.files() > 1
                ? "some messages are shortened, because these files may contain a secret"
                : "some messages are shortened, because this file may contain a secret";
    }

    /**
     * Returns where a name is shown.
     *
     * @param name position of a name that is shown
     * @return the same position, or an empty span in front of it when hidden text stands between them
     */
    @NotNull
    private Span placeOfName(@NotNull final Span name) {
        final Span place = this.place(name);
        return place.start() == name.start() ? name : place;
    }

    /**
     * Returns where a label of a summary is shown.
     *
     * @param span span of the label
     * @return an empty span on the same line
     */
    @NotNull
    private Span place(@NotNull final Span span) {
        final SourceUnit unit = this.sources.findUnit(span.unit());
        if (unit == null || span.start() > unit.length()) {
            return Span.empty(span.unit(), 0);
        }
        final int line = unit.text().lines().lineOf(span.start());
        final Place place = this.places.computeIfAbsent(new Line(span.unit(), line), key -> this.place(unit, line));
        return Span.empty(span.unit(), span.start() <= place.open() ? span.start() : place.first());
    }

    /**
     * Reads the start of one line.
     *
     * @param unit source of the file
     * @param line index of the line
     * @return its first position and its last open one
     */
    @NotNull
    private Place place(@NotNull final SourceUnit unit, final int line) {
        final String text = unit.text().asString();
        final LineMap lines = unit.text().lines();
        final int end = lines.lineContentEnd(line);
        int first = lines.lineStart(line);
        while (first < end && isBlank(text.charAt(first))) {
            first++;
        }
        final SyntaxNode root = this.roots.get(unit.id());
        int open = first;
        SyntaxToken token = root == null || first == end ? null : root.tokenAtOffset(first).preferRight();
        while (token != null && token.range().start() == open && this.isOpen(token)) {
            open = token.range().end();
            while (open < end && isBlank(text.charAt(open))) {
                open++;
            }
            token = token.nextToken();
        }
        return new Place(first, open);
    }

    /**
     * Returns whether a character at the start of a line shows nothing.
     *
     * @param character character of a file
     * @return whether it is a blank or a byte-order mark
     */
    private static boolean isBlank(final char character) {
        return character == ' ' || character == '\t' || character == '\uFEFF';
    }

    /**
     * Returns whether a token may stand in front of a column that is shown.
     *
     * @param token next token of a line
     * @return whether it is a known modifier, or a part of a key or a type in a load where these are delimited
     */
    private boolean isOpen(@NotNull final SyntaxToken token) {
        return EntryHead.isModifier(token) || this.clean && EntryHead.entry(token) != null;
    }

    /**
     * Collects what the parser had to complain about, in branches not taken as well.
     *
     * @param graph source graph of the load
     * @param hits hits of the load
     * @param diagnostics every diagnostic of the load
     * @param cancellation cooperative cancellation token
     * @return the worst finding
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static Syntax syntax(@NotNull final XiniSourceGraph graph, @NotNull final SecretHits hits,
                                 @NotNull final DiagnosticList diagnostics, @NotNull final Cancellation cancellation) {
        Syntax worst = Syntax.CLEAN;
        int count = 0;
        for (final XiniDocument document : graph.documents()) {
            for (final Diagnostic diagnostic : document.diagnostics()) {
                if (count++ % POLL_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                worst = worst.and(diagnostic, hits);
            }
        }
        for (final Diagnostic diagnostic : diagnostics) {
            if (count++ % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (isSyntax(diagnostic.code())) {
                worst = worst.and(diagnostic, hits);
            }
        }
        return worst;
    }

    /**
     * Returns whether a code reports broken text.
     *
     * @param code code of a diagnostic, or {@code null}
     * @return whether it is one of the parser, one of the framework or missing
     */
    private static boolean isSyntax(@Nullable final DiagnosticCode code) {
        return code == null || code.space() != XiniSyntaxCodes.LIMIT_EXCEEDED.space()
                || code instanceof XiniSyntaxCodes || code instanceof XiniDirectiveCodes
                || code instanceof XiniDocSyntaxCodes || code instanceof XiniModifierSyntaxCodes
                || code instanceof XiniPathSyntaxCodes || code instanceof XiniPreprocessSyntaxCodes
                || code instanceof XiniScriptSyntaxCodes || code instanceof XiniTypeSyntaxCodes
                || code instanceof XiniValueSyntaxCodes;
    }

    /**
     * What a view may show of one diagnostic.
     *
     * @param diagnostic safe form of the diagnostic
     * @param kept whether it has its own message and not a summary
     * @param line source line of a message that is kept in a shortened load, or {@code null}
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Internal
    public record Shown(@NotNull Diagnostic diagnostic, boolean kept, @Nullable MaskedLine line) {

        /**
         * Rejects a missing diagnostic.
         *
         * @throws NullPointerException if {@code diagnostic} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Shown {
            Objects.requireNonNull(diagnostic, "diagnostic");
        }
    }

    /**
     * Names one line.
     *
     * @param unit file
     * @param index index of the line
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Line(@NotNull SourceId unit, int index) {
    }

    /**
     * Positions of one line that tell nothing.
     *
     * @param first offset of the first character that is not blank
     * @param open last offset with nothing before it but text that may be known
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Place(int first, int open) {
    }

    /**
     * What the parser had to complain about.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Syntax {
        /**
         * Nothing.
         */
        CLEAN,
        /**
         * Only misspellings of {@code secret}.
         */
        MISSPELLED,
        /**
         * Anything else.
         */
        BROKEN;

        /**
         * Adds one finding.
         *
         * @param diagnostic finding of the parser
         * @param hits hits of the load
         * @return the worse of this value and the finding
         */
        @NotNull
        private Syntax and(@NotNull final Diagnostic diagnostic, @NotNull final SecretHits hits) {
            if (diagnostic.code() != null && HARMLESS.contains(diagnostic.code())) {
                return this;
            }
            final Span word = diagnostic.anchorSpan();
            return this != BROKEN && XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.equals(diagnostic.code())
                    && word != null && hits.isMisspelled(word) ? MISSPELLED : BROKEN;
        }
    }
}
