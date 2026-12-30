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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.diagnostics.DiagnosticsProvider;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.diagnostic.XiniLspCodes;
import de.splatgames.aether.xini.lsp.internal.LibraryDocument;
import de.splatgames.aether.xini.model.doc.DocumentationCheck;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Publishes the diagnostics of the XINI model for an open editor document.
 *
 * <p>Each call opens an {@link XiniEditorLoad} of the document, collects the diagnostics the model and the script check
 * accumulate for the whole load, translates them to the host's source map and emits them. These are the same query
 * definitions the library runs when it loads a file, so the editor shows what a load would report: syntax, header,
 * include, condition, modifier, type and value findings and, for files that request scripts, the script checks, with
 * findings in inactive conditional branches demoted the way the model demotes them. A diagnostic that both checks
 * reach is published once. The host's own parse reports nothing, so no finding is published twice. No script runs.
 * When neither check reports an error, the documentation check follows, as {@code xini check} runs it: links, tags,
 * limits and secret values of doc comments, at the default lint levels and under the limits of the check. The editor
 * loads no example of a doc comment, so {@code XINI0125} reports only an example without a {@code #xini} marker.
 * The load is kept for the requests that follow at the same document, such as the first one for quick fixes.
 *
 * <p>A diagnostic anchored in an included file is published on that file; the host unions the contributions of every
 * open document that includes it and removes equal ones. A document that does not resolve yields no diagnostics.
 *
 * <p>A text of the XINI library, opened under its {@code xini:} address, is not checked: it declares functions without
 * bodies, which no configuration may do, and the user cannot change it.
 *
 * <p>Five things differ from a library load. The undefined-symbol error {@code XINI1721} and the host-grant findings
 * {@code XINI2610} to {@code XINI2613} are not shown: the editor does not know the symbols, host functions and grants
 * of the host that will load the file, and a configuration is not wrong because the editor lacks them; symbols set in
 * the editor settings (see {@link EditorSymbols}) are seen. Every message is published in full, also in a file that
 * holds a secret: the file is open in the editor, so there is nothing to hide from it. No diagnostic is written to a
 * log. The body of every branch not taken in the root document is one {@code XINI7200} hint tagged
 * {@link DiagnosticTag#UNNECESSARY}, which clients grey. A name in the root document that nothing uses is greyed by one
 * {@code XINI7202} hint with the same tag, unless the document has an error. A local variable whose value only goes
 * back in the next statement has one {@code XINI7206} hint. And one check publishes at most
 * {@link #MAX_DIAGNOSTICS} diagnostics, the most severe first, followed by one {@code XINI7201} at the start of the
 * root that counts the rest, over every file of the check.
 *
 * <p>Nothing is caught: a cancellation of a superseded revision travels to the host, which publishes nothing for it,
 * and any other exception is reported by the host as a provider failure. The collection, translation and emission poll
 * the context's cancellation every 1,024 diagnostics.
 *
 * <h2>Thread safety</h2>
 * Thread-safe, and without a state of its own; all state of a call lives in its load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniDiagnostics implements DiagnosticsProvider {

    /**
     * The shared stateless provider, whose messages hold nothing but what they say.
     */
    @NotNull
    public static final XiniDiagnostics INSTANCE = new XiniDiagnostics(() -> false);

    /**
     * Largest number of diagnostics one check publishes, inactive hints included, before the {@code XINI7201} that
     * counts the rest.
     *
     * <p>The bound protects the host's memo of each check, which lives as long as the document is open; the language
     * server's own limit per published file still applies on top of it.
     */
    public static final int MAX_DIAGNOSTICS = 1_000;

    /**
     * Number of diagnostics between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Tells whether the client asks for a mark behind a backquote inside a name or a value.
     *
     * @since 0.2.0
     */
    @NotNull
    private final BooleanSupplier marks;

    /**
     * Creates a provider.
     *
     * @param marks tells whether the client asks for the marks
     */
    private XiniDiagnostics(@NotNull final BooleanSupplier marks) {
        this.marks = marks;
    }

    /**
     * Creates the provider of a server whose client may ask for marks in the messages.
     *
     * <p>A name or a value stands between backquotes in a message. A marked message has the invisible character
     * U+2060 behind each backquote that is part of the name or the value.
     *
     * @param marks tells whether the client asks for them; the answer must not change after the first check
     * @return the provider
     * @throws NullPointerException if {@code marks} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract("_ -> new")
    public static XiniDiagnostics marking(@NotNull final BooleanSupplier marks) {
        return new XiniDiagnostics(Objects.requireNonNull(marks, "marks"));
    }

    /**
     * Reports whether the messages of this provider have the marks.
     *
     * @return whether the client asks for them
     * @since 0.2.0
     */
    boolean isMarking() {
        return this.marks.getAsBoolean();
    }

    /**
     * Checks the context's document with the XINI model and emits its translated diagnostics.
     *
     * @param context active tracked feature context
     * @param diagnostics open host collector
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Override
    public void diagnostics(@NotNull final FeatureContext context, @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final Cancellation cancellation = context.cancellation();
        cancellation.checkCancelled();
        final List<Diagnostic> library = LibraryDocument.diagnostics(context);
        if (library != null) {
            final List<Diagnostic> kept = bound(library, cancellation);
            kept.forEach(diagnostics::emit);
            if (kept.size() < library.size()) {
                diagnostics.emit(Diagnostic.builder(XiniLspCodes.DIAGNOSTICS_OMITTED,
                        XiniLspCodes.DIAGNOSTICS_OMITTED.message(Arg.number("count", library.size() - kept.size())))
                        .build());
            }
            return;
        }
        final List<Diagnostic> shown = new ArrayList<>();
        final Set<String> greyed = new HashSet<>();
        final boolean isMarked = this.isMarking();
        final boolean isUnread;
        // the requests at the document go on with this load
        try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
            if (!load.isLoaded()) {
                return;
            }
            isUnread = load.leavesScriptsUnread();
            for (final Diagnostic diagnostic : shown(load, cancellation)) {
                if (isUnread && diagnostic.code() == XiniLspCodes.UNUSED_NAME) {
                    // a script that is not read may hold the use, or an error that leaves the use open
                    continue;
                }
                final Diagnostic translated = HostDiagnostics.translate(diagnostic, load, isMarked);
                if (load.isThroughDoor() && !isOwn(translated, context)) {
                    // the door and the other parts of the module have messages of their own
                    continue;
                }
                shown.add(translated);
                greyed.add(place(translated));
            }
        }
        // text that does nothing is grey as a help, so it is greyed also where the library checks no script
        if (isUnread) {
            try (XiniEditorLoad help = XiniEditorLoad.openAssumed(context, context.path())) {
                for (final Diagnostic diagnostic : shown(help, cancellation)) {
                    if (diagnostic.code() != XiniLspCodes.INACTIVE_BRANCH
                            && (isUnused(diagnostic) || diagnostic.code() == XiniLspCodes.REDUNDANT_VARIABLE
                            || diagnostic.tags().contains(DiagnosticTag.UNNECESSARY))) {
                        final Diagnostic translated = HostDiagnostics.translate(diagnostic, help, isMarked);
                        if ((!help.isThroughDoor() || isOwn(translated, context)) && greyed.add(place(translated))) {
                            shown.add(translated);
                        }
                    }
                }
            }
        }
        final List<Diagnostic> kept = bound(shown, cancellation);
        int count = 0;
        for (final Diagnostic diagnostic : kept) {
            if (count++ % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            diagnostics.emit(diagnostic);
        }
        if (kept.size() < shown.size()) {
            diagnostics.emit(Diagnostic.builder(XiniLspCodes.DIAGNOSTICS_OMITTED,
                    XiniLspCodes.DIAGNOSTICS_OMITTED.message(Arg.number("count", shown.size() - kept.size()))).build());
        }
    }

    /**
     * Collects what a load has to say about its files.
     *
     * @param load the load
     * @param cancellation cancellation of the request
     * @return the diagnostics, on the load's own source map
     * @since 0.2.0
     */
    @NotNull
    private static List<Diagnostic> shown(@NotNull final XiniEditorLoad load,
                                          @NotNull final Cancellation cancellation) {
        final Set<Diagnostic> collected = new LinkedHashSet<>(load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS));
        collected.addAll(load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_CHECK, load.key(), Accumulator.DIAGNOSTICS));
        if (collected.stream().noneMatch(diagnostic -> diagnostic.severity() == Severity.ERROR)) {
            // the check resolves links against the model, which a load with errors does not have
            collected.addAll(DocumentationCheck.check(load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key()),
                    load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()), Map.of(), null, cancellation));
        }
        final List<Diagnostic> filtered = new ArrayList<>(collected.size());
        final List<Span> allowed = hasUnused(collected) ? UnusedNames.allowedItems(load) : List.of();
        int count = 0;
        for (final Diagnostic diagnostic : collected.stream().map(MissingPieces::atLineEnd).toList()) {
            if (count++ % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (!isHidden(diagnostic.code()) && !isAllowed(diagnostic, allowed)) {
                filtered.add(diagnostic);
            }
        }
        filtered.addAll(inactiveHints(load));
        final List<Diagnostic> shown = new ArrayList<>(UnusedNames.complete(load, filtered));
        shown.addAll(PreludeHints.hints(load));
        shown.addAll(RedundantVariables.hints(load, filtered));
        return shown;
    }

    /**
     * Names what a diagnostic is about, so that two readings of a file report it once.
     *
     * @param diagnostic a diagnostic on the host's source map
     * @return its code and place
     * @since 0.2.0
     */
    @NotNull
    private static String place(@NotNull final Diagnostic diagnostic) {
        return diagnostic.code() + " " + diagnostic.anchorSpan();
    }

    /**
     * Reports whether a diagnostic stands in the context's own document.
     *
     * @param diagnostic a diagnostic on the host's source map
     * @param context the context of the request
     * @return whether its anchor is in the document's unit
     * @since 0.2.0
     */
    private static boolean isOwn(@NotNull final Diagnostic diagnostic, @NotNull final FeatureContext context) {
        final Span anchor = diagnostic.anchorSpan();
        return anchor != null && anchor.unit().equals(context.unit().id());
    }

    /**
     * Reports whether a diagnostic is the warning {@code XINI2801}.
     *
     * @param diagnostic the diagnostic
     * @return whether it is the warning about an unused value or variable
     * @since 0.2.0
     */
    private static boolean isUnused(@NotNull final Diagnostic diagnostic) {
        return "XINI2801".equals(String.valueOf(diagnostic.code()));
    }

    /**
     * Reports whether any diagnostic is the warning {@code XINI2801}.
     *
     * @param diagnostics the diagnostics
     * @return whether one is
     * @since 0.2.0
     */
    private static boolean hasUnused(@NotNull final Collection<Diagnostic> diagnostics) {
        for (final Diagnostic diagnostic : diagnostics) {
            if (isUnused(diagnostic)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether {@code @allow("unused")} silences a diagnostic.
     *
     * @param diagnostic the diagnostic
     * @param allowed the items that carry the attribute
     * @return whether it is {@code XINI2801} inside one of the items
     * @since 0.2.0
     */
    private static boolean isAllowed(@NotNull final Diagnostic diagnostic, @NotNull final List<Span> allowed) {
        if (allowed.isEmpty() || !isUnused(diagnostic) || diagnostic.labels().isEmpty()) {
            return false;
        }
        final Span span = diagnostic.labels().getFirst().span();
        for (final Span item : allowed) {
            if (item.contains(span)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns one {@code XINI7200} hint for each range of the root document that is greyed as inactive.
     *
     * <p>Only the root document of the check gets hints: an included file is greyed by its own check when it is open,
     * under the symbols its own load sees. A root that could not be read has no document and no hints.
     *
     * @param load load of the check
     * @return hints anchored in the model's unit of the root document, ascending
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static List<Diagnostic> inactiveHints(@NotNull final XiniEditorLoad load) {
        final XiniDocument root = load.own();
        if (root == null) {
            return List.of();
        }
        final List<TextRange> ranges = InactiveRegions.of(load);
        final List<Diagnostic> hints = new ArrayList<>(ranges.size());
        final SourceId unit = root.unit().id();
        for (final TextRange range : ranges) {
            hints.add(Diagnostic.builder(XiniLspCodes.INACTIVE_BRANCH, XiniLspCodes.INACTIVE_BRANCH.message())
                    .primary(new Span(unit, range.start(), range.end()), null)
                    .tag(DiagnosticTag.UNNECESSARY)
                    .build());
        }
        return hints;
    }

    /**
     * Keeps at most {@link #MAX_DIAGNOSTICS} diagnostics, the most severe first.
     *
     * <p>The kept diagnostics are those a stable sort by descending severity would put first: every diagnostic of a
     * more severe level before any of a less severe one, and within the level that is cut, the earliest. They keep
     * their accumulation order, so a check that is cut publishes the same relative order as one that is not.
     *
     * @param shown filtered diagnostics in accumulation order
     * @param cancellation token polled every 1,024 diagnostics
     * @return {@code shown} itself when it fits, otherwise the kept diagnostics in accumulation order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<Diagnostic> bound(@NotNull final List<Diagnostic> shown, @NotNull final Cancellation cancellation) {
        if (shown.size() <= MAX_DIAGNOSTICS) {
            return shown;
        }
        final Severity[] levels = Severity.values();
        final int[] perLevel = new int[levels.length];
        int count = 0;
        for (final Diagnostic diagnostic : shown) {
            if (count++ % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            perLevel[diagnostic.severity().ordinal()]++;
        }
        final int[] quota = new int[levels.length];
        int remaining = MAX_DIAGNOSTICS;
        for (int level = levels.length - 1; level >= 0; level--) {
            quota[level] = Math.min(perLevel[level], remaining);
            remaining -= quota[level];
        }
        final List<Diagnostic> kept = new ArrayList<>(MAX_DIAGNOSTICS);
        count = 0;
        for (final Diagnostic diagnostic : shown) {
            if (count++ % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final int level = diagnostic.severity().ordinal();
            if (quota[level] > 0) {
                quota[level]--;
                kept.add(diagnostic);
            }
        }
        return kept;
    }

    /**
     * Returns whether a code is one the editor does not show.
     *
     * <p>The undefined-symbol error depends on the symbols of the host that will load the file, and the host-grant
     * findings {@code XINI2610} to {@code XINI2613} on what that host registers and grants; the editor knows neither,
     * and a file is not wrong because the editor lacks them.
     *
     * @param code code of a diagnostic, or {@code null} for an uncoded one
     * @return whether a diagnostic with this code is dropped
     */
    private static boolean isHidden(@Nullable final DiagnosticCode code) {
        return code == XiniPreprocessCodes.UNDEFINED_SYMBOL
                || code == XiniScriptCodes.WRITE_NOT_GRANTED
                || code == XiniScriptCodes.HOST_FUNCTION_NOT_REGISTERED
                || code == XiniScriptCodes.HOST_SIGNATURE_DIFFERS
                || code == XiniScriptCodes.CAPABILITY_NOT_GRANTED;
    }
}
