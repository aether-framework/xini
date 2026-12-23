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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniHeaderCodes;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.NotNull;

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
        final ErrorReported _ = diagnostics.build(XiniSyntaxCodes.MISSING_MARKER, insertion,
                        XiniSyntaxCodes.MISSING_MARKER.message(
                                Arg.code("file", ModelReports.boundedFileName(unit.name()))))
                .help("add `#xini 1` as the first line")
                .emit();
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
        final ErrorReported _ = diagnostics.build(XiniSyntaxCodes.MARKER_REQUIRED, insertion,
                        XiniSyntaxCodes.MARKER_REQUIRED.message(
                                Arg.code("file", ModelReports.boundedFileName(unit.name()))))
                .help("add `#xini 1` as the first line")
                .emit();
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
     * @param first span of the opening token of the first script form in source order
     * @param count positive number of script forms
     * @param reason reason execution is not allowed
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code count} is not positive or {@code reason} is
     *         {@link EffectiveScriptMode.Reason#ALLOWED}
     */
    public static void scriptsWillNotRun(@NotNull final Diagnostics diagnostics, @NotNull final Span first,
                                  final int count, @NotNull final EffectiveScriptMode.Reason reason) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(reason, "reason");
        if (count < 1) {
            throw new IllegalArgumentException("script form count must be positive: " + count);
        }
        final ErrorReported _ = diagnostics.build(XiniScriptSyntaxCodes.SCRIPTS_WILL_NOT_RUN, first,
                        XiniScriptSyntaxCodes.SCRIPTS_WILL_NOT_RUN.message(
                                Arg.text("scripts", count == 1 ? "1 script" : count + " scripts"),
                                Arg.text("reason", reasonText(reason))))
                .primaryLabel("first script")
                .help(helpText(reason))
                .emit();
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
