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

package de.splatgames.aether.xini.model.internal.header;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.diagnostic.XiniHeaderCodes;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.HeaderView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Builds header and script-mode diagnostics without receiving configuration values or script source.
 *
 * <p>Names are bounded before they become diagnostic arguments. The helper is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HeaderReports {

    /**
     * Directive that says whether the scripts of a file run.
     *
     * @since 0.2.0
     */
    private static final String SCRIPTS = "#scripts";
    /**
     * Mode of that directive in which the scripts run.
     *
     * @since 0.2.0
     */
    private static final String ALLOW = ScriptMode.ALLOW.keyword();

    /**
     * Prevents instantiation of the static helper.
     */
    private HeaderReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports the configurable missing-marker lint at the insertion point.
     *
     * @param diagnostics active query collector
     * @param unit extension-selected XINI source
     * @throws NullPointerException if an argument is {@code null}
     */
    static void missingMarker(@NotNull final Diagnostics diagnostics, @NotNull final SourceUnit unit) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(unit, "unit");
        final Span insertion = Span.of(unit.id(), 0, 0);
        final DiagnosticBuilder report = diagnostics.build(XiniSyntaxCodes.MISSING_MARKER, insertion,
                        XiniSyntaxCodes.MISSING_MARKER.message(
                                Arg.code("file", ModelReports.boundedFileName(unit.name()))))
                .help("add `#xini 1` as the first line");
        withMarker(report, unit);
    }

    /**
     * Reports a host-required marker at the insertion point.
     *
     * @param diagnostics active query collector
     * @param unit extension-selected XINI source
     * @throws NullPointerException if an argument is {@code null}
     */
    static void markerRequired(@NotNull final Diagnostics diagnostics, @NotNull final SourceUnit unit) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(unit, "unit");
        final Span insertion = Span.of(unit.id(), 0, 0);
        final DiagnosticBuilder report = diagnostics.build(XiniSyntaxCodes.MARKER_REQUIRED, insertion,
                        XiniSyntaxCodes.MARKER_REQUIRED.message(
                                Arg.code("file", ModelReports.boundedFileName(unit.name()))))
                .help("add `#xini 1` as the first line");
        withMarker(report, unit);
    }

    /**
     * Emits a report about a missing marker, with the line to add if no marker stands further down.
     *
     * @param report the open report
     * @param unit the source
     * @since 0.2.0
     */
    private static void withMarker(@NotNull final DiagnosticBuilder report, @NotNull final SourceUnit unit) {
        final Suggestion marker = TextFixes.marker(unit.id(), unit.text().asString());
        final ErrorReported _ = (marker == null ? report : report.suggest(marker)).emit();
    }

    /**
     * Reports that the host reduced an explicit request.
     *
     * @param diagnostics active query collector
     * @param file source display name
     * @param mode exact request-token span
     * @param scripts effective script policy
     * @throws NullPointerException if an argument is {@code null}
     */
    public static void belowRequest(@NotNull final Diagnostics diagnostics, @NotNull final String file,
                             @NotNull final Span mode, @NotNull final EffectiveScriptMode scripts) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(scripts, "scripts");
        final ErrorReported _ = diagnostics.build(XiniHeaderCodes.SCRIPT_MODE_REDUCED, mode,
                        XiniHeaderCodes.SCRIPT_MODE_REDUCED.message(
                                Arg.code("file", ModelReports.boundedFileName(file)),
                                Arg.code("request", scripts.request().keyword()),
                                Arg.code("effective", scripts.effective().keyword())))
                .primaryLabel("requested here")
                .note("the host grants `" + scripts.grant().keyword() + "` for this file")
                .emit();
    }

    /**
     * Warns once that a file's script forms do not run.
     *
     * @param diagnostics active query collector
     * @param first span that shows the first script form in source order
     * @param count positive number of script forms
     * @param reason reason execution is not allowed
     * @param document document that holds the forms
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code count} is not positive or {@code reason} is
     *         {@link EffectiveScriptMode.Reason#ALLOWED}
     */
    @SuppressWarnings("CheckReturnValue")
    public static void scriptsWillNotRun(@NotNull final Diagnostics diagnostics, @NotNull final Span first,
                                         final int count, @NotNull final EffectiveScriptMode.Reason reason,
                                         @NotNull final XiniDocument document) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(document, "document");
        if (count < 1) {
            throw new IllegalArgumentException("script form count must be positive: " + count);
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptSyntaxCodes.SCRIPTS_WILL_NOT_RUN,
                        XiniScriptSyntaxCodes.SCRIPTS_WILL_NOT_RUN.message(
                                Arg.text("scripts", count == 1 ? "1 script" : count + " scripts"),
                                Arg.text("reason", reasonText(reason))))
                .primary(first, "first script")
                .help(helpText(reason));
        final Suggestion request = reason == EffectiveScriptMode.Reason.HEADER_SILENT ? scriptRequest(document) : null;
        if (request != null) {
            builder.suggest(request);
        }
        diagnostics.emit(builder.build());
    }

    /**
     * Builds the change that requests script execution below the version marker, or in the line that was meant to.
     *
     * <p>The author decides whether the scripts of a file run, so the change is never certain.
     *
     * @param document document whose header requests nothing
     * @return the change, or {@code null} without a valid marker, beside a mistake in the header and beside a
     *         {@code #scripts} line that does not count or asks for another mode
     * @since 0.2.0
     */
    @Nullable
    private static Suggestion scriptRequest(@NotNull final XiniDocument document) {
        final FileView file = document.view();
        final HeaderView header = file == null ? null : file.header();
        if (header == null || document.detection().marker() != LevelDetection.MarkerState.VALID) {
            return null;
        }
        for (final SyntaxNode line : header.syntax().children()) {
            final XiniKind kind = XiniKind.of(line.kind());
            if (kind == XiniKind.SCRIPTS_DIRECTIVE || kind == XiniKind.ERROR
                    || kind == XiniKind.CONDITIONAL_GROUP && line.text().contains(SCRIPTS)) {
                return null;
            }
        }
        final String text = document.text();
        final String line = SCRIPTS + " " + ALLOW;
        final String title = "Request script execution with `" + line + "` (the host must still grant it)";
        final Span misspelt = misspeltRequest(document, file);
        if (misspelt != null) {
            final int behind = TextFixes.lineEnd(text, misspelt.end());
            final String mode = text.substring(misspelt.end(), behind).strip();
            if (mode.equals(ALLOW)) {
                return TextFixes.likely(title, TextEdit.replace(misspelt, SCRIPTS));
            }
            if (mode.equals(ScriptMode.DENY.keyword()) || mode.equals(ScriptMode.TEXT.keyword())) {
                return null;
            }
        }
        final int end = TextFixes.lineEnd(text, document.detection().markerEnd());
        return TextFixes.likely(title,
                TextEdit.insert(document.unit().id(), end, TextFixes.terminatorAt(text, end) + line));
    }

    /**
     * Finds a comment that was meant to be the {@code #scripts} line of the header.
     *
     * @param document document whose header requests nothing
     * @param file its tree
     * @return the span of the misspelt name, or {@code null} without one in front of the first section or key
     * @since 0.2.0
     */
    @Nullable
    private static Span misspeltRequest(@NotNull final XiniDocument document, @NotNull final FileView file) {
        final SyntaxNode body = file.syntax().child(XiniKind.ROOT_SECTION.kind());
        final SyntaxNode first = body == null || body.children().isEmpty() ? null : body.children().getFirst();
        for (final Diagnostic diagnostic : document.diagnostics()) {
            final Span place = diagnostic.anchorSpan();
            if (diagnostic.code() == XiniDirectiveCodes.DIRECTIVE_NEAR_MISS && place != null
                    && (first == null || place.end() <= first.range().start())
                    && diagnostic.message().toPlainString().contains("`" + SCRIPTS + "`")) {
                return place;
            }
        }
        return null;
    }

    /**
     * Returns the user-facing explanation fragment for a non-running mode.
     *
     * @param reason policy reason
     * @return literal reason text without script source
     * @throws NullPointerException if {@code reason} is {@code null}
     * @throws IllegalArgumentException if {@code reason} is {@link EffectiveScriptMode.Reason#ALLOWED}
     */
    @NotNull
    static String reasonText(@NotNull final EffectiveScriptMode.Reason reason) {
        Objects.requireNonNull(reason, "reason");
        return switch (reason) {
            case HEADER_SILENT -> "the header has no valid `#scripts` directive";
            case HEADER_REQUESTS_DENY -> "the header requests `deny`";
            case HEADER_REQUESTS_TEXT -> "the header requests `text`";
            case HOST_GRANTS_DENY -> "the host grants `deny`";
            case HOST_GRANTS_TEXT -> "the host grants `text`";
            case ALLOWED -> throw new IllegalArgumentException("allowed scripts do not need a denial reason");
        };
    }

    /**
     * Returns actionable help for a non-running mode.
     *
     * @param reason policy reason
     * @return literal help text
     * @throws NullPointerException if {@code reason} is {@code null}
     * @throws IllegalArgumentException if {@code reason} is {@link EffectiveScriptMode.Reason#ALLOWED}
     */
    @NotNull
    private static String helpText(@NotNull final EffectiveScriptMode.Reason reason) {
        Objects.requireNonNull(reason, "reason");
        return switch (reason) {
            case HEADER_SILENT, HEADER_REQUESTS_DENY, HEADER_REQUESTS_TEXT ->
                    "request execution with `#scripts allow` in the header; the host must grant it";
            case HOST_GRANTS_DENY, HOST_GRANTS_TEXT ->
                    "the host application decides whether the scripts of a file run";
            case ALLOWED -> throw new IllegalArgumentException("allowed scripts do not need denial help");
        };
    }
}
