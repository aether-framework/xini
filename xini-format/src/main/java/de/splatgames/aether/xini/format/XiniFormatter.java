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

package de.splatgames.aether.xini.format;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.format.PrintOptions;
import de.splatgames.aether.nodes.format.cst.FormatOptions;
import de.splatgames.aether.nodes.format.cst.FormatResult;
import de.splatgames.aether.nodes.format.cst.Formatter;
import de.splatgames.aether.nodes.format.cst.SyntaxErrorPolicy;
import de.splatgames.aether.nodes.format.cst.TextDiff;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.format.diagnostic.XiniFormatCodes;
import de.splatgames.aether.xini.format.internal.KeptDeclarations;
import de.splatgames.aether.xini.format.internal.LineEndings;
import de.splatgames.aether.xini.format.internal.OutputCheck;
import de.splatgames.aether.xini.format.internal.ProblemTranslation;
import de.splatgames.aether.xini.format.internal.XiniNodeFormatter;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Formats one lossless XINI syntax tree and refuses output that fails semantic-preservation checks.
 *
 * <p>The formatter canonicalizes XINI layout and, when explicitly enabled, the non-indentation-sensitive INI profiles.
 * Structured script forms receive canonical token-preserving spacing while opaque forms remain verbatim. Sections with
 * syntax errors also remain verbatim. Comments remain attached to their original owners; directives use two blanks
 * before a trailing comment. Immutable {@link XiniFormatOptions} control all layout and parsing policies.
 *
 * <p>Every changed output is reparsed with the same language. Normalized tokens, parser diagnostic codes and a second
 * formatting pass must agree before output is returned. A failed check produces a source-text-free XINI diagnostic and
 * returns the input unchanged. Marker creation caused accidentally by layout is similarly refused. Malformed input is
 * represented by diagnostics and retained regions, not exceptions.
 *
 * <p>Error retention follows the formatter framework's outermost non-root policy. Consequently an error in one entry
 * keeps its containing section, root section or header verbatim. An informational diagnostic reports the retained
 * region count. A declaration for which no layout keeps every comment and token stays as it is too; an informational
 * diagnostic names its place, and the rest of the file is formatted. Physical terminators inside verbatim token forms
 * are normalized to the selected output separator.
 *
 * <p>The layout is not stable before XINI 1.0: any 0.x release may change the text this formatter writes, so a build
 * that checks the layout of its files pins the XINI version. The layout becomes stable with 1.0.
 *
 * <p>Typical use parses and formats in one call:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=formatXini :
 * final XiniFormatResult result = XiniFormatter.create().format(SourceUnit.standalone(
 *         SourceText.of("app.xini", "#xini 1\nsecret read-only [db]\nport:int=5432\n")));
 * return result.text();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Scripts</h2>
 * Script forms are formatted only when parsing produced structure for them. The default parses a script body as
 * structure after the header explicitly requests {@code #scripts allow}:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=formatScript :
 * final XiniFormatResult result = XiniFormatter.create().format(SourceUnit.standalone(SourceText.of("app.xini",
 *         """
 *         #xini 1
 *         #scripts allow
 *         [db]
 *         port: int = 5432
 *         check valid = self.port>0&&self.port<65536
 *         """)));
 * return result.text();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Cost and cancellation</h2>
 * A changed request performs two parses and two formatter passes, then computes a line-aligned diff. Syntax walks are
 * iterative and bounded by frontend limits. The diff is bounded by the framework's maximum edit distance. Cancellable
 * overloads poll through parsing, formatting, verification and diff construction.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Each request creates its own node formatter and intermediate state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniFormatOptions
 * @see XiniFormatResult
 */
public final class XiniFormatter {

    /**
     * Immutable formatting settings shared by requests.
     */
    @NotNull
    private final XiniFormatOptions options;

    /**
     * Creates one immutable formatter.
     *
     * @param options settings copied by reference because the value is immutable
     * @throws NullPointerException if {@code options} is {@code null}
     */
    private XiniFormatter(@NotNull final XiniFormatOptions options) {
        this.options = Objects.requireNonNull(options, "options");
    }

    /**
     * Creates a formatter with {@link XiniFormatOptions#defaults()}.
     *
     * @return a new immutable formatter
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static XiniFormatter create() {
        return new XiniFormatter(XiniFormatOptions.defaults());
    }

    /**
     * Creates a formatter with explicit immutable options.
     *
     * @param options formatting and verification settings
     * @return a new immutable formatter
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static XiniFormatter create(@NotNull final XiniFormatOptions options) {
        return new XiniFormatter(options);
    }

    /**
     * Returns the immutable options used for every request.
     *
     * @return the exact options value supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    public XiniFormatOptions options() {
        return this.options;
    }

    /**
     * Detects, parses and formats one source unit without request cancellation.
     *
     * @param unit complete materialized source unit
     * @return verified formatted output or unchanged input with diagnostics
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @NotNull
    public XiniFormatResult format(@NotNull final SourceUnit unit) {
        return this.format(unit, Cancellation.NONE);
    }

    /**
     * Detects, parses and formats one source unit with cooperative cancellation.
     *
     * <p>Level detection uses {@link XiniFormatOptions#forcedLevel()} first, then a marker and the source name. Parsing
     * uses {@link XiniFormatOptions#parseOptions()} with the version of the marker; script forms are
     * formatted when those options structure them.
     *
     * @param unit complete materialized source unit
     * @param cancellation token checked throughout proportional work
     * @return verified formatted output or unchanged input with diagnostics
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public XiniFormatResult format(@NotNull final SourceUnit unit, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        // The command line parses the same way to find syntax errors before it formats; keep both alike.
        final LevelDetection detection = XiniLanguage.detectLevel(
                unit.text(), this.options.forcedLevel(), unit.name());
        final XiniParse parse = XiniLanguage.of(detection.level(),
                this.options.parseOptions().forVersion(detection)).parse(unit, cancellation);
        return this.format(parse, cancellation);
    }

    /**
     * Formats one existing lossless parse without request cancellation.
     *
     * @param parse parse whose language, profile, unit and tree are retained
     * @return verified formatted output or unchanged input with diagnostics
     * @throws NullPointerException if {@code parse} is {@code null}
     */
    @NotNull
    public XiniFormatResult format(@NotNull final XiniParse parse) {
        return this.format(parse, Cancellation.NONE);
    }

    /**
     * Formats one existing lossless parse with cooperative cancellation.
     *
     * <p>INI-level input remains byte-identical unless INI formatting is enabled. The {@code configparser} profile is
     * always retained because leading indentation changes its continuation semantics. Script layout follows the
     * structure already present in {@code parse}; a parse made with {@code XiniParseOptions.defaults()} keeps all
     * script forms verbatim. XINI syntax errors retain their outermost non-root regions, and the whole file where
     * a closing bracket is missing and another layout would change what its lines mean. Every changed result has
     * line-aligned edits in input coordinates.
     *
     * @param parse parse whose language, profile, unit and tree are retained
     * @param cancellation token checked throughout proportional work
     * @return verified formatted output or unchanged input with diagnostics
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public XiniFormatResult format(@NotNull final XiniParse parse, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(parse, "parse");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final String input = parse.tree().text();
        final XiniLevel level = parse.language().level();
        if (level == XiniLevel.INI && (this.options.iniLevel() == XiniFormatOptions.IniLevel.KEEP
                || parse.language().options().profile() == XiniProfile.CONFIGPARSER)) {
            final String reason = this.options.iniLevel() == XiniFormatOptions.IniLevel.KEEP
                    ? "the caller did not ask for INI-level formatting"
                    : "indentation is significant under the profile configparser";
            final Diagnostic diagnostic = Diagnostic.builder(
                            XiniFormatCodes.INI_LEVEL_KEPT, XiniFormatCodes.INI_LEVEL_KEPT.message())
                    .label(Label.primary(Span.of(parse.unit().id(), 0, 0)))
                    .note(reason)
                    .build();
            return new XiniFormatResult(input, XiniFormatResult.Status.INI_LEVEL_KEPT, level,
                    List.of(), List.of(diagnostic));
        }

        // the file does not load, and another layout would hide that such a directive starts a line
        if (parse.diagnostics().stream()
                .anyMatch(diagnostic -> diagnostic.code() == XiniPreprocessSyntaxCodes.DIRECTIVE_IN_VALUE)) {
            return keptWhole(parse, "a directive between brackets is left where it stands");
        }

        final String explicitSeparator = switch (this.options.lineEnding()) {
            case PRESERVE -> null;
            case LF -> "\n";
            case CRLF -> "\r\n";
            case CR -> "\r";
        };
        final String separator = LineEndings.choose(explicitSeparator, input, cancellation);
        final KeptDeclarations kept = new KeptDeclarations();
        XiniFormatResult result = this.attempt(parse, input, separator, kept, cancellation);
        while (result.status() == XiniFormatResult.Status.REFUSED
                && kept.add(parse.tree().root(), result.diagnostics(), cancellation)) {
            result = this.attempt(parse, input, separator, kept, cancellation);
        }
        // a refusal because of the '#xini' line keeps its own reason
        if (result.status() == XiniFormatResult.Status.REFUSED
                && result.diagnostics().stream().noneMatch(
                        diagnostic -> diagnostic.code() == XiniFormatCodes.MARKER_POSITION)
                && hasUnclosedForm(parse, cancellation)) {
            return keptWhole(parse, "another layout of this file would change what its lines mean");
        }
        return result;
    }

    /**
     * Formats a parse once and checks the output.
     *
     * @param parse the parse
     * @param input its text
     * @param separator terminator of the output lines
     * @param kept declarations that stay as they are
     * @param cancellation token checked throughout proportional work
     * @return the result, refused when a check fails
     * @since 0.2.0
     */
    @NotNull
    private XiniFormatResult attempt(@NotNull final XiniParse parse, @NotNull final String input,
                                     @NotNull final String separator, @NotNull final KeptDeclarations kept,
                                     @NotNull final Cancellation cancellation) {
        final XiniLevel level = parse.language().level();
        final LevelDetection inputDetection = detect(parse.unit(), input);
        final LayoutPass first = this.layout(parse, input, separator, inputDetection, kept, cancellation);
        final ArrayList<Diagnostic> diagnostics = new ArrayList<>(ProblemTranslation.translate(
                first.framework().problems(), parse.tree(), parse.unit().id(), cancellation));
        final LevelDetection layoutDetection = XiniLanguage.detectLevel(
                SourceText.of(parse.unit().name(), first.framework().text()),
                this.options.forcedLevel(), parse.unit().name());
        final LevelDetection outputDetection = XiniLanguage.detectLevel(
                SourceText.of(parse.unit().name(), first.text()), this.options.forcedLevel(), parse.unit().name());
        if (!markerChangeAllowed(inputDetection, layoutDetection, false)
                || !markerChangeAllowed(inputDetection, outputDetection, first.markerInserted())) {
            diagnostics.add(markerDiagnostic(parse, inputDetection));
            return refused(input, level, diagnostics);
        }
        if (hasBug(diagnostics, cancellation)) {
            return refused(input, level, diagnostics);
        }

        if (!first.text().equals(input)) {
            final XiniParse outputParse = parse.language().parse(SourceUnit.standalone(
                    SourceText.of(parse.unit().name(), first.text())), cancellation);
            final LayoutPass second = this.layout(outputParse, first.text(), separator, outputDetection, kept,
                    cancellation);
            final List<Diagnostic> failures = OutputCheck.verify(parse,
                    outputParse,
                    this.options.sortModifiers(),
                    this.options.quoteIncludePaths(),
                    first.markerInserted(),
                    first.text(),
                    second.text(),
                    cancellation);
            if (!failures.isEmpty()) {
                diagnostics.addAll(failures);
                return refused(input, level, diagnostics);
            }
        }

        diagnostics.addAll(kept.notes(parse.unit().id()));
        final List<Diagnostic> finished = sorted(diagnostics);
        if (first.text().equals(input)) {
            return new XiniFormatResult(input, XiniFormatResult.Status.UNCHANGED, level, List.of(), finished);
        }
        final List<TextEdit> edits = TextDiff.minimalEdits(
                parse.unit().id(), input, first.text(), cancellation);
        return new XiniFormatResult(first.text(), XiniFormatResult.Status.FORMATTED, level, edits, finished);
    }

    /**
     * Returns a source-text-free description of this formatter's immutable options.
     *
     * @return stable formatter summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "XiniFormatter[" + this.options + ']';
    }

    /**
     * Performs one framework formatting pass and optional marker insertion.
     *
     * @param parse parse to format
     * @param input exact source text already materialized for this pass
     * @param separator selected physical line separator
     * @param detection marker state of the pass input
     * @param kept declarations that stay as they are
     * @param cancellation request cancellation token
     * @return pass output, framework findings and marker-insertion state
     */
    @NotNull
    private LayoutPass layout(@NotNull final XiniParse parse, @NotNull final String input,
                              @NotNull final String separator, @NotNull final LevelDetection detection,
                              @NotNull final KeptDeclarations kept, @NotNull final Cancellation cancellation) {
        cancellation.checkCancelled();
        final PrintOptions print = PrintOptions.defaults()
                .withLineSeparator(separator)
                .withIndentWidth(this.options.indentWidth())
                .withTabs(this.options.useTabs())
                .withLineWidth(10_000);
        final FormatOptions frameworkOptions = FormatOptions.builder(XiniKindSets.COMMENTS)
                .print(print)
                .maxBlankLines(this.options.maxBlankLines())
                .errorPolicy(SyntaxErrorPolicy.VERBATIM)
                .build();
        final XiniNodeFormatter nodes = new XiniNodeFormatter(parse.tree().root(), input, parse.language().level(),
                this.options.indentBranches(), this.options.sortModifiers(),
                this.options.quoteIncludePaths(), this.options.maxBlankLines(), cancellation);
        final Set<SyntaxNode> verbatim = kept.nodes(parse.tree().root(), cancellation);
        final FormatResult framework = Formatter.create((node, context) -> verbatim.contains(node)
                        ? context.verbatim(node) : nodes.format(node, context), frameworkOptions)
                .format(parse.tree(), cancellation);
        final boolean insert = this.options.addMarker()
                && parse.language().level() == XiniLevel.XINI
                && detection.marker() == LevelDetection.MarkerState.NONE;
        final String text = insert ? insertMarker(framework.text(), separator) : framework.text();
        return new LayoutPass(text, framework, insert);
    }

    /**
     * Detects marker state against one unit name and the formatter's forced-level setting.
     *
     * @param unit unit supplying the display name
     * @param text complete decoded text
     * @return deterministic level and marker detection
     */
    @NotNull
    private LevelDetection detect(@NotNull final SourceUnit unit, @NotNull final String text) {
        return XiniLanguage.detectLevel(
                SourceText.of(unit.name(), text), this.options.forcedLevel(), unit.name());
    }

    /**
     * Inserts a canonical marker after an optional decoded BOM and an optional shebang line.
     *
     * @param text first-pass formatted text
     * @param separator selected physical line separator
     * @return text with exactly one new canonical marker line
     */
    @NotNull
    private static String insertMarker(@NotNull final String text, @NotNull final String separator) {
        final int contentStart = text.startsWith("﻿") ? 1 : 0;
        if (text.startsWith("#!", contentStart)) {
            final int terminator = firstTerminator(text, contentStart);
            if (terminator < 0) {
                return text + separator + "#xini 1" + separator;
            }
            final int afterLine = afterTerminator(text, terminator);
            return text.substring(0, afterLine) + "#xini 1" + separator + text.substring(afterLine);
        }
        return text.substring(0, contentStart) + "#xini 1" + separator + text.substring(contentStart);
    }

    /**
     * Finds the first physical terminator at or after an offset.
     *
     * @param text complete text
     * @param start inclusive scan offset
     * @return terminator start, or {@code -1} when absent
     */
    private static int firstTerminator(@NotNull final String text, final int start) {
        for (int index = start; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\r' || character == '\n') {
                return index;
            }
        }
        return -1;
    }

    /**
     * Advances past one LF, CR or CRLF terminator.
     *
     * @param text complete text
     * @param terminator known terminator start
     * @return first offset after that terminator
     */
    private static int afterTerminator(@NotNull final String text, final int terminator) {
        if (text.charAt(terminator) == '\r' && terminator + 1 < text.length()
                && text.charAt(terminator + 1) == '\n') {
            return terminator + 2;
        }
        return terminator + 1;
    }

    /**
     * Reports whether marker identity was preserved or changed only by requested insertion.
     *
     * @param input marker state before layout
     * @param output marker state after layout and insertion
     * @param inserted whether this pass requested canonical insertion
     * @return {@code true} when the transition is safe
     */
    private static boolean markerChangeAllowed(@NotNull final LevelDetection input,
                                               @NotNull final LevelDetection output,
                                               final boolean inserted) {
        if (input.marker() == output.marker()
                && input.markerMajor() == output.markerMajor()
                && input.markerMinor() == output.markerMinor()) {
            return true;
        }
        return inserted
                && input.marker() == LevelDetection.MarkerState.NONE
                && output.marker() == LevelDetection.MarkerState.VALID
                && output.markerMajor() == 1
                && output.markerMinor() == 0;
    }

    /**
     * Builds a warning at the input marker-like line when one is known.
     *
     * @param parse input parse supplying source identity
     * @param detection input marker detection
     * @return fixed-text marker-safety diagnostic
     */
    @NotNull
    private static Diagnostic markerDiagnostic(@NotNull final XiniParse parse,
                                               @NotNull final LevelDetection detection) {
        final int start = Math.max(0, detection.markerStart());
        final int end = detection.markerEnd() < start ? start : detection.markerEnd();
        return Diagnostic.builder(XiniFormatCodes.MARKER_POSITION, XiniFormatCodes.MARKER_POSITION.message())
                .label(Label.primary(Span.of(parse.unit().id(), start, end)))
                .build();
    }

    /**
     * Reports whether translated framework findings contain a formatter bug.
     *
     * @param diagnostics translated diagnostics
     * @param cancellation token checked during the scan
     * @return {@code true} when any effective severity is BUG
     */
    private static boolean hasBug(@NotNull final List<Diagnostic> diagnostics,
                                  @NotNull final Cancellation cancellation) {
        for (final Diagnostic diagnostic : diagnostics) {
            cancellation.checkCancelled();
            if (diagnostic.severity() == Severity.BUG) {
                return true;
            }
        }
        return false;
    }

    /**
     * Creates a refused result with sorted diagnostics and no edits.
     *
     * @param input unchanged input text
     * @param level effective language level
     * @param diagnostics accumulated diagnostics
     * @return refused result
     */
    @NotNull
    static XiniFormatResult refused(@NotNull final String input, @NotNull final XiniLevel level,
                                   @NotNull final List<Diagnostic> diagnostics) {
        return new XiniFormatResult(input, XiniFormatResult.Status.REFUSED, level, List.of(), sorted(diagnostics));
    }

    /**
     * Reports whether a list, map or script region of a file lacks its closing bracket, or a unit is malformed, which
     * is also the error of one without its closing brace.
     *
     * @param parse parse of the unchanged input
     * @param cancellation token checked during the scan
     * @return whether the indentation of its lines decides where a form ends
     * @since 0.2.0
     */
    private static boolean hasUnclosedForm(@NotNull final XiniParse parse, @NotNull final Cancellation cancellation) {
        for (final Diagnostic diagnostic : parse.diagnostics()) {
            cancellation.checkCancelled();
            if (diagnostic.code() == XiniValueSyntaxCodes.UNCLOSED_COLLECTION
                    || diagnostic.code() == XiniTypeSyntaxCodes.MALFORMED_UNIT_DECLARATION
                    || diagnostic.code() == XiniScriptSyntaxCodes.UNTERMINATED_REGION) {
                return true;
            }
        }
        return false;
    }

    /**
     * Keeps a file with a missing closing bracket as it is, because another layout would change what its lines mean.
     *
     * <p>The indentation of the lines below decides where a list, map or block without its closing bracket ends.
     *
     * @param parse parse of the unchanged input
     * @param reason why the whole file stays, for the note of the diagnostic
     * @return unchanged result with one informational diagnostic at the start of the file
     * @since 0.2.0
     */
    @NotNull
    private static XiniFormatResult keptWhole(@NotNull final XiniParse parse, @NotNull final String reason) {
        final Diagnostic diagnostic = Diagnostic.builder(XiniFormatCodes.KEPT_ERROR_REGIONS,
                        XiniFormatCodes.KEPT_ERROR_REGIONS.message(Arg.count("regions", 1, "region", "regions")))
                .label(Label.primary(Span.of(parse.unit().id(), 0, 0)))
                .note(reason)
                .build();
        return new XiniFormatResult(parse.tree().text(), XiniFormatResult.Status.UNCHANGED, parse.language().level(),
                List.of(), List.of(diagnostic));
    }

    /**
     * Freezes diagnostics in source-location order.
     *
     * @param diagnostics accumulated diagnostics
     * @return immutable sorted diagnostic list
     */
    @NotNull
    private static List<Diagnostic> sorted(@NotNull final List<Diagnostic> diagnostics) {
        return DiagnosticList.of(diagnostics).sortedByLocation().all();
    }

    /**
     * Stores one formatter pass before XINI-level verification.
     *
     * @param text complete pass output after optional marker insertion
     * @param framework framework pass result before marker insertion
     * @param markerInserted whether the canonical marker was inserted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LayoutPass(@NotNull String text, @NotNull FormatResult framework, boolean markerInserted) {

        /**
         * Validates immutable reference components.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private LayoutPass {
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(framework, "framework");
        }
    }
}
