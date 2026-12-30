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

package de.splatgames.aether.xini.internal.render;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.render.DiagnosticRenderer;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.render.ShortRenderer;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.PresumedPosition;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.secret.SecretReports;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Selects and retains the safe rendering strategy for one completed load.
 *
 * <p>Ordinary loads use annotated human rendering against the real source map. A failed load whose files hold the
 * word {@code secret} or one close to it, or which reports an unknown modifier or a reserved annotation, uses fixed
 * code summaries and never renders source lines. A successful secret-bearing load uses a masked map with equivalent
 * coordinates only for a one-file graph when masking can be proven complete. A multi-file graph uses short rendering
 * until every effective secret definition has a common masking proof. Plans are immutable and thread-safe.
 *
 * <p>Whether a load writes a secret, whether it counts as failed and what a summary looks like is decided by
 * {@link SecretReports}. A report with a shortened message ends with a note that says so.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RenderPlan {

    /**
     * Rendering strategies selected at load completion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Mode {
        /**
         * Annotated human rendering with source excerpts.
         */
        HUMAN,
        /**
         * Compact rendering without source excerpts.
         */
        SHORT,
        /**
         * Compact rendering with fixed summaries for positioned diagnostics.
         */
        SUMMARY
    }

    /**
     * Note that closes a report with a shortened message.
     *
     * @since 0.2.0
     */
    private static final String SHORTENED_NOTE = "some messages are shortened, because this file may contain a "
            + "secret; the editor shows them in full";

    /**
     * Safe rendering strategy.
     */
    @NotNull
    private final Mode mode;

    /**
     * Real source lineage used by diagnostic spans.
     */
    @NotNull
    private final SourceMap real;

    /**
     * Lineage for human rendering, or {@code null}: the real one, or a masked one whose offsets {@link #shifts}
     * translates.
     */
    @Nullable
    private final SourceMap renderMap;

    /**
     * Whether a plan that masks a written secret reports the end of a span at its start.
     *
     * <p>The length of a span next to a secret would tell how long the secret is, so such a plan states where a span
     * begins and nothing about its extent. The human rendering with a replayed mask knows its masked literals and keeps
     * the end of every moved span that touches none of them.
     */
    private final boolean hidesEnd;

    /**
     * Where a masking plan shows the places of its reports.
     *
     * @since 0.2.0
     */
    @NotNull
    private final HiddenPlaces places;

    /**
     * Whether a summary may name the modifier that a misspelled word means.
     *
     * @since 0.2.0
     */
    private final boolean namesModifiers;

    /**
     * Translation of the spans of each unit whose secrets the render map replaced, empty when nothing is masked.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Map<SourceId, MaskShift> shifts;

    /**
     * Stores one validated rendering strategy.
     *
     * @param mode selected mode
     * @param real real source lineage
     * @param renderMap masked human-render lineage or {@code null}
     * @param hidesEnd whether the plan masks because a secret is written, and so reports no span length
     * @param namesModifiers whether a summary may name the modifier that a misspelled word means
     * @param literals masked literals of each unit, or {@code null} when they are not known
     * @throws NullPointerException if {@code mode} or {@code real} is {@code null}
     */
    private RenderPlan(@NotNull final Mode mode, @NotNull final SourceMap real,
                       @Nullable final SourceMap renderMap, final boolean hidesEnd,
                       final boolean namesModifiers, @Nullable final Map<SourceId, List<Span>> literals) {
        this(mode, real, renderMap, hidesEnd, namesModifiers, literals, Map.of());
    }

    /**
     * Stores one validated rendering strategy whose render map moved offsets behind its placeholders.
     *
     * @param mode selected mode
     * @param real real source lineage
     * @param renderMap masked human-render lineage or {@code null}
     * @param hidesEnd whether the plan masks because a secret is written, and so reports no span length
     * @param namesModifiers whether a summary may name the modifier that a misspelled word means
     * @param literals masked literals of each unit, or {@code null} when they are not known
     * @param shifts translation of each masked unit of {@code renderMap}
     * @throws NullPointerException if {@code mode}, {@code real} or {@code shifts} is {@code null}
     * @since 0.2.0
     */
    private RenderPlan(@NotNull final Mode mode, @NotNull final SourceMap real,
                       @Nullable final SourceMap renderMap, final boolean hidesEnd,
                       final boolean namesModifiers, @Nullable final Map<SourceId, List<Span>> literals,
                       @NotNull final Map<SourceId, MaskShift> shifts) {
        this.shifts = Map.copyOf(shifts);
        this.places = new HiddenPlaces(real, literals);
        this.mode = Objects.requireNonNull(mode, "mode");
        this.real = Objects.requireNonNull(real, "real");
        this.renderMap = renderMap;
        this.hidesEnd = hidesEnd;
        this.namesModifiers = namesModifiers;
    }

    /**
     * Creates an ordinary human plan over a source lineage.
     *
     * @param sources source lineage
     * @return a new plan that renders the real source map
     * @throws NullPointerException if {@code sources} is {@code null}
     */
    @NotNull
    public static RenderPlan human(@NotNull final SourceMap sources) {
        return new RenderPlan(Mode.HUMAN, Objects.requireNonNull(sources, "sources"), sources, false, false,
                null);
    }

    /**
     * Creates a source-line-free short plan over a source lineage.
     *
     * @param sources source lineage
     * @return a new compact rendering plan
     * @throws NullPointerException if {@code sources} is {@code null}
     */
    @NotNull
    public static RenderPlan shortPlan(@NotNull final SourceMap sources) {
        return new RenderPlan(Mode.SHORT, Objects.requireNonNull(sources, "sources"), null, false, false,
                null);
    }

    /**
     * Selects a safe plan while the load evaluator and complete source graph remain available.
     *
     * @param graph complete or failed load graph
     * @param evaluator evaluator that owns model query results
     * @param key root load key
     * @param diagnostics complete policy diagnostics after load-level projection
     * @param cancellation cooperative cancellation token
     * @return a new immutable rendering plan
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static RenderPlan of(@NotNull final XiniSourceGraph graph,
                                @NotNull final QueryEvaluator evaluator,
                                @NotNull final LoadKey key,
                                @NotNull final DiagnosticList diagnostics,
                                @NotNull final Cancellation cancellation) {
        return select(graph, evaluator, key, diagnostics, cancellation);
    }

    /**
     * Selects the strategy for {@link #of}.
     *
     * @param graph complete or failed load graph
     * @param evaluator evaluator that owns model query results
     * @param key root load key
     * @param diagnostics complete policy diagnostics after load-level projection
     * @param cancellation cooperative cancellation token
     * @return a new rendering plan
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    private static RenderPlan select(@NotNull final XiniSourceGraph graph,
                                     @NotNull final QueryEvaluator evaluator,
                                     @NotNull final LoadKey key,
                                     @NotNull final DiagnosticList diagnostics,
                                     @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(evaluator, "evaluator");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        final SourceMap real = graph.sources();
        final List<XiniDocument> documents = graph.documents();
        if (SecretReports.summarise(graph, diagnostics, cancellation)) {
            return new RenderPlan(Mode.SUMMARY, real, null, true,
                    SecretReports.namesModifiers(graph, diagnostics, cancellation), null);
        }
        if (!SecretReports.writtenSecret(graph, diagnostics, cancellation)) {
            return new RenderPlan(Mode.HUMAN, real, real, false, false, null);
        }
        if (SecretReports.matchesSecretModifier(diagnostics)) {
            return new RenderPlan(Mode.SHORT, real, null, true, false, null);
        }
        if (documents.size() > 1) {
            return new RenderPlan(Mode.SHORT, real, null, true, false, null);
        }
        final Map<SourceId, XiniDocument> byUnit = new HashMap<>(documents.size());
        for (final XiniDocument document : documents) {
            byUnit.put(document.unit().id(), document);
        }
        final Map<SourceId, List<Span>> ranges = new HashMap<>();
        final Set<SourceId> seen = new HashSet<>();
        for (final SourceUnit unit : real.units()) {
            cancellation.checkCancelled();
            final XiniDocument document = byUnit.get(unit.id());
            if (document == null || unit.resource() == null) {
                return new RenderPlan(Mode.SHORT, real, null, true, false, null);
            }
            final FileEntries entries = evaluator.get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(key, unit.resource()));
            if (!entries.maskedRangesComplete()) {
                return new RenderPlan(Mode.SHORT, real, null, true, false, null);
            }
            ranges.put(unit.id(), WrittenLiterals.merge(WrittenLiterals.merge(entries.maskedRanges(),
                    writtenLiterals(evaluator, key, document, unit, cancellation)),
                    openBelowSecretKeys(entries, cancellation)));
            seen.add(unit.id());
        }
        if (seen.size() != documents.size()) {
            return new RenderPlan(Mode.SHORT, real, null, true, false, null);
        }
        return maskedSecretPlan(real, ranges, cancellation);
    }

    /**
     * Collects the values of keys that are not secret but lie below a key written with {@code secret}.
     *
     * <p>The warning about these keys shows their lines, and it exists because such a value can be a secret by mistake.
     * One file is enough to look at, because a load of several files renders without source lines.
     *
     * @param entries entries of the file
     * @param cancellation cooperative cancellation token
     * @return the spans in document order, possibly empty
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    private static List<Span> openBelowSecretKeys(@NotNull final FileEntries entries,
                                                  @NotNull final Cancellation cancellation) {
        final List<Declaration> keys = entries.writtenKeys();
        final Set<XiniPath> secrets = new HashSet<>();
        for (final Declaration declaration : keys) {
            cancellation.checkCancelled();
            if (declaration.modifiers().contains(XiniModifier.SECRET)) {
                secrets.add(declaration.path());
            }
        }
        final List<Span> result = new ArrayList<>();
        if (secrets.isEmpty()) {
            return result;
        }
        for (final Declaration declaration : keys) {
            cancellation.checkCancelled();
            final Span value = declaration.valueSpan();
            XiniPath above = declaration.path();
            while (value != null && above.length() > 1) {
                above = above.parent();
                if (secrets.contains(above)) {
                    result.add(value);
                    break;
                }
            }
        }
        return result;
    }

    /**
     * Collects the literal spans that functions of one file write into secret keys.
     *
     * @param evaluator evaluator that owns the query results
     * @param key root load key
     * @param document the document of the file
     * @param unit the source unit of the file
     * @param cancellation cooperative cancellation token
     * @return the spans, possibly empty
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static List<Span> writtenLiterals(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey key,
                                              @NotNull final XiniDocument document, @NotNull final SourceUnit unit,
                                              @NotNull final Cancellation cancellation) {
        final XiniAuditReport report = evaluator.get(XiniScriptQueries.AUDIT, key);
        return WrittenLiterals.of(document, Objects.requireNonNull(unit.resource(), "resource"), report.scripts(),
                Set.copyOf(report.secrets()), cancellation);
    }

    /**
     * Creates the successful-secret plan after a complete mask fact set has been collected.
     *
     * <p>Replay is deliberately conservative. A refused replay selects compact rendering rather than risking a source
     * excerpt from an inconsistent masked lineage.
     *
     * @param real real source lineage
     * @param ranges secret spans grouped by source id
     * @param cancellation cooperative cancellation token
     * @return human rendering with a replayed mask, or short rendering when replay is refused
     * @throws NullPointerException if an argument, key, list or span is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static RenderPlan maskedSecretPlan(@NotNull final SourceMap real,
                                       @NotNull final Map<SourceId, List<Span>> ranges,
                                       @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(real, "real");
        Objects.requireNonNull(ranges, "ranges");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final RenderMaps.Replay masked = RenderMaps.replay(real, ranges, cancellation);
        cancellation.checkCancelled();
        return masked == null ? new RenderPlan(Mode.SHORT, real, null, true, false, null)
                : new RenderPlan(Mode.HUMAN, real, masked.map(), false, false, ranges, masked.shifts());
    }

    /**
     * Returns the selected strategy.
     *
     * @return immutable rendering mode
     */
    @NotNull
    public Mode mode() {
        return this.mode;
    }

    /**
     * Projects policy diagnostics into safe public and rendering values.
     *
     * @param diagnostics policy diagnostics in source order
     * @return immutable projected diagnostics in the same order
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     * @throws IllegalStateException if a non-BUG diagnostic has no code
     */
    @NotNull
    @Unmodifiable
    public List<ShownDiagnostic> show(@NotNull final DiagnosticList diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final List<ShownDiagnostic> result = new ArrayList<>(diagnostics.size());
        for (final Diagnostic source : diagnostics) {
            result.add(this.show(source));
        }
        return List.copyOf(result);
    }

    /**
     * Renders a bounded prefix of already projected diagnostics.
     *
     * @param diagnostics projected diagnostics in report order
     * @param terminal whether terminal-sensitive human styling is requested
     * @param maximum maximum diagnostic blocks to render
     * @return complete rendering without a trailing line feed
     * @throws NullPointerException if {@code diagnostics} or an element is {@code null}
     * @throws IllegalArgumentException if {@code maximum} is outside {@code [1, 10000]}
     */
    @NotNull
    public String render(@NotNull final List<ShownDiagnostic> diagnostics, final boolean terminal,
                         final int maximum) {
        return this.render(diagnostics, terminal, maximum, "diagnostic", 0);
    }

    /**
     * Renders a bounded prefix of a report of which some diagnostics were already left out.
     *
     * @param diagnostics projected diagnostics in report order
     * @param terminal whether terminal-sensitive human styling is requested
     * @param maximum maximum diagnostic blocks to render
     * @param noun singular of what the diagnostics are called when some are left out
     * @param omitted number of diagnostics left out before this call
     * @return complete rendering without a trailing line feed
     * @throws NullPointerException if an argument or an element is {@code null}
     * @throws IllegalArgumentException if {@code maximum} is outside {@code [1, 10000]}
     * @since 0.2.0
     */
    @NotNull
    public String render(@NotNull final List<ShownDiagnostic> diagnostics, final boolean terminal,
                         final int maximum, @NotNull final String noun, final int omitted) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(noun, "noun");
        if (maximum < 1 || maximum > 10_000) {
            throw new IllegalArgumentException("maximum diagnostics must be between 1 and 10000: " + maximum);
        }
        if (diagnostics.isEmpty()) {
            return close("", noun, omitted, null);
        }
        final int shownCount = Math.min(maximum, diagnostics.size());
        final List<Diagnostic> values = new ArrayList<>(shownCount);
        for (int index = 0; index < shownCount; index++) {
            values.add(Objects.requireNonNull(diagnostics.get(index), "diagnostics[" + index + ']').hostShown());
        }
        final String rendered;
        if (terminal && this.mode == Mode.HUMAN) {
            rendered = trimTrailingLineFeeds(humanRenderer(true).renderToString(DiagnosticList.of(values),
                    Objects.requireNonNull(this.renderMap, "human render map")));
        } else {
            final String separator = this.mode == Mode.HUMAN ? "\n\n" : "\n";
            final StringBuilder blocks = new StringBuilder();
            for (int index = 0; index < shownCount; index++) {
                if (index > 0) {
                    blocks.append(separator);
                }
                blocks.append(diagnostics.get(index).block());
            }
            rendered = blocks.toString();
        }
        String note = null;
        for (int index = 0; index < shownCount && note == null; index++) {
            note = diagnostics.get(index).note();
        }
        return close(rendered, noun, omitted + diagnostics.size() - shownCount, note);
    }

    /**
     * Ends a report with the count of the diagnostics left out and the note about shortened messages.
     *
     * @param body rendered blocks without a trailing line feed
     * @param noun singular of what the diagnostics are called
     * @param omitted number of diagnostics left out
     * @param note note of a shortened message of the report, or {@code null}
     * @return the report without a trailing line feed
     * @throws NullPointerException if {@code body} or {@code noun} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    public static String close(@NotNull final String body, @NotNull final String noun, final int omitted,
                               @Nullable final String note) {
        final StringBuilder report = new StringBuilder(Objects.requireNonNull(body, "body"));
        Objects.requireNonNull(noun, "noun");
        if (omitted > 0) {
            report.append(report.isEmpty() ? "" : "\n").append("... and ").append(omitted).append(" more ")
                    .append(noun).append(omitted == 1 ? "" : "s");
        }
        if (note != null) {
            report.append(report.isEmpty() ? "" : "\n").append("note: ").append(note);
        }
        return report.toString();
    }

    /**
     * Renders a bounded prefix as compact source-line-free blocks for an exception message.
     *
     * @param diagnostics projected diagnostics in report order
     * @param maximum maximum diagnostic blocks to render
     * @return compact rendering without a trailing line feed
     * @throws NullPointerException if {@code diagnostics} or an element is {@code null}
     * @throws IllegalArgumentException if {@code maximum} is outside {@code [1, 10000]}
     */
    @NotNull
    public String renderShort(@NotNull final List<ShownDiagnostic> diagnostics, final int maximum) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (maximum < 1 || maximum > 10_000) {
            throw new IllegalArgumentException("maximum diagnostics must be between 1 and 10000: " + maximum);
        }
        final int count = Math.min(maximum, diagnostics.size());
        final List<Diagnostic> values = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            values.add(Objects.requireNonNull(diagnostics.get(index), "diagnostics[" + index + ']').shown());
        }
        return trimTrailingLineFeeds(shortRenderer().renderToString(DiagnosticList.of(values), this.real));
    }

    /**
     * Projects one diagnostic through this plan.
     *
     * <p>A framework-coded diagnostic is retained as a note beneath {@code XINI0040}, so malformed content remains a
     * facade result rather than an implementation exception. An unnumbered framework BUG becomes {@code XINI5011}.
     *
     * @param source original policy diagnostic
     * @return safe rendered projection
     * @throws IllegalStateException if a non-BUG diagnostic has no code
     */
    @NotNull
    private ShownDiagnostic show(@NotNull final Diagnostic source) {
        final DiagnosticCode sourceCode = source.code();
        if (sourceCode == null && source.severity() != de.splatgames.aether.nodes.diagnostic.Severity.BUG) {
            throw new IllegalStateException("a non-BUG diagnostic needs a XINI code");
        }
        final DiagnosticCode code = publicCode(sourceCode);
        final String frameworkCode = sourceCode != null && sourceCode.space() != XiniCodeSpace.SPACE
                ? sourceCode.id() : null;
        final Diagnostic complete = this.mode == Mode.SUMMARY
                ? SecretReports.summary(source, code, this.namesModifiers) : flatten(source, code, frameworkCode);
        // the one decision for masking and for places: a plan that masks shows no place behind a literal
        // Without known literals, every literal of a line can be a secret one
        final boolean masked = this.hidesEnd || this.renderMap != null && this.renderMap != this.real;
        final Diagnostic shown = masked ? this.places.of(complete) : complete;
        final Span anchor = shown.anchorSpan();
        final String file;
        final String resource;
        final int line;
        final int column;
        int endLine = 0;
        int endColumn = 0;
        if (anchor == null) {
            file = null;
            resource = null;
            line = 0;
            column = 0;
        } else {
            final PresumedPosition position = this.real.presumedPosition(
                    anchor.unit(), anchor.start(), ColumnUnit.CODE_POINT);
            file = path(position.name());
            resource = Bounded.oneLine(fullName(anchor.unit(), position.name()));
            line = position.line();
            column = position.column();
            final PresumedPosition end = this.real.presumedPosition(
                    anchor.unit(), Math.max(anchor.end(), anchor.start()), ColumnUnit.CODE_POINT);
            endLine = this.hidesEnd ? line : end.line();
            endColumn = this.hidesEnd ? column : end.column();
        }
        final StringBuilder helps = new StringBuilder();
        for (final Note note : shown.notes()) {
            if (note.kind() == NoteKind.HELP) {
                if (!helps.isEmpty()) {
                    helps.append('\n');
                }
                helps.append(Bounded.oneLine(note.message().toPlainString()));
            }
        }
        final String help = helps.isEmpty() ? null : helps.toString();
        final String message = Bounded.oneLine(shown.message().toPlainString());
        final SourceMap sources = this.mode == Mode.HUMAN
                ? Objects.requireNonNull(this.renderMap, "human render map") : this.real;
        // the spans of the rendering point into the render map, whose placeholders moved what stands behind them
        final Diagnostic rendered = this.mode == Mode.HUMAN ? MaskShift.of(shown, this.shifts) : shown;
        final DiagnosticRenderer renderer = this.mode == Mode.HUMAN ? humanRenderer(false) : shortRenderer();
        final String block = trimTrailingLineFeeds(
                renderer.renderToString(DiagnosticList.of(List.of(rendered)), sources));
        return new ShownDiagnostic(source, shown, code.id(), source.severity(), message, file, resource, line, column,
                endLine, endColumn, help, block, this.sourceLine(rendered.anchorSpan()), rendered,
                this.mode == Mode.HUMAN ? this.renderMap : null,
                this.mode == Mode.SUMMARY && anchor != null ? SHORTENED_NOTE : null);
    }

    /**
     * Returns the line that annotated rendering prints for a diagnostic anchor.
     *
     * <p>The human renderer prints the physical line holding the display location of the primary span in the render
     * map, which is the masked map under a successful secret plan. The anchor is resolved the same way and the same
     * line is read, so the result never holds text the rendered block could not show. Compact and summary plans
     * print no source excerpt and therefore yield {@code null}.
     *
     * @param anchor primary span of the shown diagnostic in the coordinates of the render map, or {@code null}
     * @return terminator-free line from the render map, or {@code null} when no excerpt is printed
     */
    @Nullable
    private String sourceLine(@Nullable final Span anchor) {
        if (anchor == null || this.mode != Mode.HUMAN) {
            return null;
        }
        final SourceMap sources = Objects.requireNonNull(this.renderMap, "human render map");
        final Span display = Provenance.resolve(anchor, sources).display();
        if (display == null) {
            return null;
        }
        final SourceUnit unit = sources.findUnit(display.unit());
        if (unit == null || display.end() > unit.length()) {
            return null;
        }
        final SourceText text = unit.text();
        final LineMap lines = text.lines();
        final int line = lines.lineOf(display.start());
        return text.slice(lines.lineStart(line), lines.lineContentEnd(line));
    }

    /**
     * Selects a declared XINI code for a facade diagnostic.
     *
     * <p>The parser can report a framework resource-limit diagnostic before the model translates it. The facade
     * uses the XINI frontend-limit code as its primary code and retains the framework code as provenance.
     *
     * @param sourceCode source declaration, or {@code null} for a framework BUG without a declaration
     * @return a declared XINI code suitable for the public facade
     */
    @NotNull
    private static DiagnosticCode publicCode(@Nullable final DiagnosticCode sourceCode) {
        if (sourceCode == null) {
            return XiniAccessCodes.INTERNAL_ERROR;
        }
        return sourceCode.space() == XiniCodeSpace.SPACE ? sourceCode : XiniSyntaxCodes.LIMIT_EXCEEDED;
    }

    /**
     * Rebuilds a diagnostic with plain messages while preserving all semantic children.
     *
     * @param source source diagnostic
     * @param code public XINI code
     * @param frameworkCode originating framework code, or {@code null}
     * @return flattened diagnostic with the original effective severity
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private static Diagnostic flatten(@NotNull final Diagnostic source, @NotNull final DiagnosticCode code,
                                      @Nullable final String frameworkCode) {
        final Diagnostic.Builder builder = Diagnostic.builder(code, Message.text(source.message().toPlainString()));
        for (final Label label : source.labels()) {
            builder.label(flatten(label));
        }
        for (final Note note : source.notes()) {
            final List<Label> labels = new ArrayList<>(note.labels().size());
            for (final Label label : note.labels()) {
                labels.add(flatten(label));
            }
            builder.child(Note.of(note.kind(), Message.text(note.message().toPlainString()), labels));
        }
        if (frameworkCode != null) {
            builder.child(Note.note("framework diagnostic " + frameworkCode));
        }
        for (final Suggestion suggestion : source.suggestions()) {
            builder.suggest(suggestion);
        }
        for (final TraceFrame frame : source.trace()) {
            builder.trace(frame);
        }
        for (final DiagnosticTag tag : source.tags()) {
            builder.tag(tag);
        }
        builder.payload(source.payload());
        return builder.build().withSeverity(source.severity());
    }

    /**
     * Returns the full name of the file of a position, in the canonical form the load used for it.
     *
     * <p>The presented name of a file unit is its display name below the load root, which is short and reveals no
     * directory above the root. The full name stays the absolute path of the file, so two files are told apart and a
     * caller can open the file.
     *
     * @param unit unit of the position
     * @param presented presented name of the position
     * @return the absolute path of a file unit that is shown under its own name, else the presented name
     */
    @NotNull
    private String fullName(@NotNull final SourceId unit, @NotNull final String presented) {
        final SourceUnit source = this.real.unit(unit);
        final ResourceId resource = source.resource();
        final Path path = resource == null ? null : resource.toPath();
        return path != null && presented.equals(source.name()) ? path.toString() : presented;
    }

    /**
     * Rebuilds one label with literal plain text.
     *
     * @param label source label
     * @return flattened label
     */
    @NotNull
    private static Label flatten(@NotNull final Label label) {
        final Message message = label.message();
        return new Label(label.span(), message == null ? null : Message.text(message.toPlainString()), label.style());
    }

    /**
     * Builds a configured human renderer.
     *
     * @param terminal whether current terminal capabilities are used
     * @return renderer with bounded paths and no footer
     */
    @NotNull
    private static HumanRenderer humanRenderer(final boolean terminal) {
        final HumanRenderer.Builder builder = terminal
                ? HumanRenderer.forTerminal().toBuilder() : HumanRenderer.builder();
        return builder.footer(false).pathFormatter(unit -> path(unit.name())).build();
    }

    /**
     * Builds the one compact renderer profile.
     *
     * @return renderer with notes and bounded paths
     */
    @NotNull
    private static ShortRenderer shortRenderer() {
        return ShortRenderer.builder().includeNotes(true).pathFormatter(unit -> path(unit.name())).build();
    }

    /**
     * Bounds and escapes a source presentation name.
     *
     * @param name source name
     * @return bounded one-line tail
     */
    @NotNull
    private static String path(@NotNull final String name) {
        return Bounded.tail(Bounded.oneLine(name));
    }

    /**
     * Removes every renderer-owned trailing line feed.
     *
     * @param value rendered text
     * @return text without a trailing line feed
     */
    @NotNull
    private static String trimTrailingLineFeeds(@NotNull final String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '\n') {
            end--;
        }
        return end == value.length() ? value : value.substring(0, end);
    }
}
