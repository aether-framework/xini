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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.ide.format.FormattingProvider;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.format.XiniFormatOptions;
import de.splatgames.aether.xini.format.XiniFormatResult;
import de.splatgames.aether.xini.format.XiniFormatter;
import de.splatgames.aether.xini.format.diagnostic.XiniFormatCodes;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Formats a document or its selected lines with the XINI formatter.
 *
 * <p>The editor's tab size becomes the indentation width, clamped to the formatter's range of 1 to 16, and its choice
 * of spaces or tabs is kept. A document the formatter refuses, for example one with a syntax error, or one that is
 * already formatted gets no edit. Scripts are laid out whether they run or not, and a {@code #xini} line with only
 * blanks in front of it moves to the start of the file. Formatter diagnostics are never published. A text of the
 * standard library stays as it is.
 *
 * <p>The editor gets no reason when nothing changes, because the protocol has no place for one. {@link #outcome} gives
 * it to a request that has.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniFormatting implements FormattingProvider {

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniFormatting INSTANCE = new XiniFormatting();

    /**
     * Mark that may stand in front of everything else in a file.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String BYTE_ORDER_MARK = "\uFEFF";

    /**
     * Start of the line that makes a file a XINI file.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String MARKER = "#xini";

    /**
     * Largest indentation width the formatter accepts.
     */
    private static final int MAX_INDENT = 16;

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniFormatting() {
    }

    /**
     * Returns the formatted text of the context's document.
     *
     * @param context active feature context
     * @param options the editor's formatting preferences
     * @return the formatted text, or {@code null} when the formatter refuses the document or changes nothing
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    @Override
    public String format(@NotNull final FeatureContext context, @NotNull final FormattingOptions options) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(options, "options");
        if (LibraryDocuments.isLibraryDocument(context)) {
            return null;
        }
        return outcome(context.unit(), null, options.tabSize(), options.insertSpaces(), context.cancellation())
                .text();
    }

    /**
     * Returns the document of the context with its selected lines formatted.
     *
     * @param context active feature context
     * @param range the selected part, whose lines are formatted
     * @param options the editor's formatting preferences
     * @return the text, or {@code null} when the formatter refuses the document or changes nothing
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    @Override
    public String formatRange(@NotNull final FeatureContext context, @NotNull final TextRange range,
                              @NotNull final FormattingOptions options) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(options, "options");
        if (LibraryDocuments.isLibraryDocument(context)) {
            return null;
        }
        return outcome(context.unit(), List.of(range), options.tabSize(), options.insertSpaces(),
                context.cancellation()).text();
    }

    /**
     * Formats a text that need not be a document of the server and says why a part of it keeps its layout.
     *
     * @param unit the text
     * @param ranges the selected parts, whose lines are formatted, or {@code null} for the whole text
     * @param tabSize the editor's width of a level
     * @param insertSpaces whether the editor indents with blanks
     * @param cancellation token that ends the work
     * @return the outcome
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    public static Outcome outcome(@NotNull final SourceUnit unit, @Nullable final List<TextRange> ranges,
                                  final int tabSize, final boolean insertSpaces,
                                  @NotNull final Cancellation cancellation) {
        final XiniFormatOptions options = options(tabSize, insertSpaces);
        final SourceText original = unit.text();
        final List<TextRange> selected = ranges == null ? null
                : ranges.stream().map(range -> SelectedLines.lines(original.lines(), range)).toList();
        final int removed = blanksBeforeMarker(original, unit.name());
        final int marker = original.asString().startsWith(BYTE_ORDER_MARK) ? 1 : 0;
        final LevelDetection before = XiniLanguage.detectLevel(original, null, unit.name());
        if (removed > 0 && before.level() == XiniLevel.INI) {
            return new Outcome(null, misplacedMarker(original, cancellation));
        }
        final SourceUnit moved = removed == 0 ? unit : SourceUnit.standalone(SourceText.of(unit.name(),
                original.asString().substring(0, marker) + original.asString().substring(marker + removed)));
        final LevelDetection detection = removed == 0 ? before
                : XiniLanguage.detectLevel(moved.text(), null, unit.name());
        final XiniParse scripts = XiniLanguage.of(detection.level(), options.parseOptions().forVersion(detection))
                .parse(moved, cancellation);
        final XiniParse parse = withoutScriptErrors(scripts, options, detection, moved, cancellation);
        final Layout layout = layout(XiniFormatter.create(options), parse, scripts, cancellation);
        final String text = selected == null ? layout.text()
                : SelectedLines.of(layout.text(), original, selected, cancellation);
        if (text.equals(original.asString())) {
            return new Outcome(null, reason(parse, scripts, layout, original, removed, selected, cancellation));
        }
        if (selected != null) {
            final SourceText changed = SourceText.of(unit.name(), text);
            final int blanks = blanksBeforeMarker(changed, unit.name());
            final XiniParse after = parse.language().parse(SourceUnit.standalone(blanks == 0 ? changed
                    : SourceText.of(unit.name(), text.substring(0, marker) + text.substring(marker + blanks))),
                    cancellation);
            if (!SelectionCheck.sameContent(parse, after, cancellation)) {
                return new Outcome(null, "the selected lines from line " + line(original, selected.getFirst().start())
                        + " on have no safe layout of their own; format the whole file instead");
            }
        }
        return new Outcome(text, reason(parse, scripts, layout, original, removed, selected, cancellation));
    }

    /**
     * Formats a text, and its correct scripts also when others have errors.
     *
     * @param formatter the formatter
     * @param parse the text as the formatter gets it
     * @param scripts the text with the structure of its scripts
     * @param cancellation token that ends the work
     * @return the formatted text
     * @since 0.2.0
     */
    @NotNull
    private static Layout layout(@NotNull final XiniFormatter formatter, @NotNull final XiniParse parse,
                                 @NotNull final XiniParse scripts, @NotNull final Cancellation cancellation) {
        final BrokenScripts broken = parse == scripts ? null : BrokenScripts.of(parse, scripts, cancellation);
        if (broken != null) {
            final XiniFormatResult result = formatter.format(broken.replaced(), cancellation);
            final String text = result.status() == XiniFormatResult.Status.REFUSED ? null
                    : broken.restore(result.text(), cancellation);
            if (text != null) {
                return new Layout(text, result, broken);
            }
        }
        final XiniFormatResult result = formatter.format(parse, cancellation);
        return new Layout(result.text(), result, null);
    }

    /**
     * Leaves scripts as they are when their errors would keep other parts of the text from its layout.
     *
     * <p>A file that does not ask for scripts may hold values that only look like one, such as {@code ${HOME:-/tmp}}.
     *
     * @param scripts the text with the structure of its scripts
     * @param options the options of the formatter
     * @param detection level and version of the text
     * @param unit the text
     * @param cancellation token that ends the work
     * @return the text without that structure when the file does not allow scripts and has fewer errors this way
     * @since 0.2.0
     */
    @NotNull
    private static XiniParse withoutScriptErrors(@NotNull final XiniParse scripts,
                                                 @NotNull final XiniFormatOptions options,
                                                 @NotNull final LevelDetection detection,
                                                 @NotNull final SourceUnit unit,
                                                 @NotNull final Cancellation cancellation) {
        if (errors(scripts).isEmpty()) {
            return scripts;
        }
        final XiniParse plain = XiniLanguage.of(detection.level(), options.parseOptions().forVersion(detection)
                .withScriptStructure(ScriptStructure.WHEN_HEADER_ALLOWS)).parse(unit, cancellation);
        return errors(plain).size() < errors(scripts).size() ? plain : scripts;
    }

    /**
     * Returns the places of the errors in a text.
     *
     * @param parse the parsed text
     * @return the offset of each error in the order of the text
     * @since 0.2.0
     */
    @NotNull
    static List<Integer> errors(@NotNull final XiniParse parse) {
        return parse.diagnostics().stream()
                .filter(diagnostic -> diagnostic.severity().isError() && !diagnostic.labels().isEmpty())
                .map(diagnostic -> MissingPieces.atLineEnd(diagnostic).labels().getFirst().span().start()).sorted()
                .toList();
    }

    /**
     * Finds the script error that keeps the blocks of a file without permission for scripts from a layout.
     *
     * @param parse the formatted form of the text
     * @param scripts the text with the structure of its scripts
     * @param removed number of blanks that the text of the editor has in front of it
     * @param selected the selected lines, or {@code null} for the whole text
     * @param cancellation token that ends the walk
     * @return its offset in the text of the editor, or -1 when no selected script block is kept
     * @since 0.2.0
     */
    private static int scriptError(@NotNull final XiniParse parse, @NotNull final XiniParse scripts, final int removed,
                                   @Nullable final List<TextRange> selected,
                                   @NotNull final Cancellation cancellation) {
        final Deque<SyntaxNode> open = new ArrayDeque<>();
        if (parse != scripts) {
            open.push(parse.tree().root());
        }
        while (!open.isEmpty()) {
            cancellation.checkCancelled();
            final SyntaxNode node = open.pop();
            final TextRange range = node.range();
            if (XiniKind.of(node.kind()) != XiniKind.SCRIPT_BLOCK) {
                node.children().reversed().forEach(open::push);
            } else if (selected == null
                    || SelectedLines.touches(range.start() + removed, range.end() + removed, selected)) {
                final Set<Integer> known = Set.copyOf(errors(parse));
                return removed + errors(scripts).stream().filter(at -> !known.contains(at)).findFirst()
                        .orElse(range.start());
            }
        }
        return -1;
    }

    /**
     * Says why a part of a text keeps its layout.
     *
     * @param parse the parsed text
     * @param scripts the same with the structure of its scripts, when that has too many errors to be formatted
     * @param layout what the formatter made of it
     * @param original the text of the editor
     * @param removed number of blanks that it has in front of the parsed text
     * @param selected the selected lines, or {@code null} for the whole text
     * @param cancellation token that ends the walk
     * @return the reason, or {@code null} when no selected part is kept
     * @since 0.2.0
     */
    @Nullable
    private static String reason(@NotNull final XiniParse parse, @NotNull final XiniParse scripts,
                                 @NotNull final Layout layout,
                                 @NotNull final SourceText original, final int removed,
                                 @Nullable final List<TextRange> selected, @NotNull final Cancellation cancellation) {
        final XiniFormatResult result = layout.result();
        if (result.status() == XiniFormatResult.Status.INI_LEVEL_KEPT) {
            return markerLine(original, cancellation) >= 0 ? misplacedMarker(original, cancellation)
                    : "the file has no '#xini' line, so it is plain INI, and plain INI keeps every character";
        }
        if (result.status() == XiniFormatResult.Status.REFUSED) {
            for (final Diagnostic diagnostic : result.diagnostics()) {
                final Span span = diagnostic.anchorSpan();
                final int at = (span == null ? 0 : span.start()) + removed;
                if (XiniFormatCodes.MARKER_POSITION.equals(diagnostic.code())) {
                    return misplacedMarker(original, cancellation);
                }
                if (diagnostic.severity() == Severity.BUG) {
                    return "the formatter has no safe layout for line " + line(original, at)
                            + " and leaves the file as it is";
                }
            }
        }
        final int error = syntaxError(parse, removed, selected, cancellation);
        if (error >= 0) {
            return "line " + line(original, error) + " has a syntax error";
        }
        final BrokenScripts broken = layout.broken();
        final int script = broken == null ? scriptError(parse, scripts, removed, selected, cancellation)
                : broken.error(removed, selected);
        if (script >= 0) {
            return "line " + line(original, script) + " has a syntax error, so "
                    + (broken == null ? "the scripts keep their layout" : "this script keeps its layout");
        }
        for (final Diagnostic diagnostic : result.diagnostics()) {
            if (XiniFormatCodes.DECLARATION_KEPT.equals(diagnostic.code())) {
                final Span kept = diagnostic.labels().getLast().span();
                if (selected == null
                        || SelectedLines.touches(kept.start() + removed, kept.end() + removed, selected)) {
                    final int bracket = missingBracket(parse, kept.start(), kept.end());
                    if (bracket >= 0) {
                        return "line " + line(original, bracket + removed) + " has a syntax error";
                    }
                    return "the formatter has no safe layout for line "
                            + line(original, diagnostic.labels().getFirst().span().start() + removed);
                }
            }
            // a file that stays whole because of a missing bracket is marked at its start, not at a part of it
            final Span mark = diagnostic.anchorSpan();
            if (XiniFormatCodes.KEPT_ERROR_REGIONS.equals(diagnostic.code()) && mark != null && mark.length() == 0) {
                final int bracket = missingBracket(parse, 0, parse.tree().text().length());
                if (bracket >= 0) {
                    return "line " + line(original, bracket + removed) + " has a syntax error";
                }
            }
        }
        return null;
    }

    /**
     * Finds the first list, map, script or unit in a part of a text that has no closing bracket.
     *
     * @param parse the parsed text
     * @param start start of the part
     * @param end end of the part
     * @return offset of the error that says so, or -1 when all are closed
     * @since 0.2.0
     */
    private static int missingBracket(@NotNull final XiniParse parse, final int start, final int end) {
        return parse.diagnostics().stream()
                .filter(diagnostic -> (XiniValueSyntaxCodes.UNCLOSED_COLLECTION.equals(diagnostic.code())
                        || XiniTypeSyntaxCodes.MALFORMED_UNIT_DECLARATION.equals(diagnostic.code())
                        || XiniScriptSyntaxCodes.UNTERMINATED_REGION.equals(diagnostic.code()))
                        && !diagnostic.labels().isEmpty())
                .mapToInt(diagnostic -> diagnostic.labels().getFirst().span().start())
                .filter(at -> at >= start && at <= end).min().orElse(-1);
    }

    /**
     * Counts the blanks and line ends in front of a {@code #xini} line that has nothing else in front of it.
     *
     * <p>Such a line does not count as long as they are there. It can only be meant for its place at the start, so the
     * formatter may move it there.
     *
     * @param text the text
     * @param name name of the file
     * @return their number, or 0 when the text does not start with them or has no such line behind them
     * @since 0.2.0
     */
    private static int blanksBeforeMarker(@NotNull final SourceText text, @NotNull final String name) {
        final String all = text.asString();
        final int start = all.startsWith(BYTE_ORDER_MARK) ? 1 : 0;
        int end = start;
        while (end < all.length() && " \t\r\n".indexOf(all.charAt(end)) >= 0) {
            end++;
        }
        return end > start && XiniLanguage.detectLevel(SourceText.of(name, all.substring(end)), null, name).marker()
                == LevelDetection.MarkerState.VALID ? end - start : 0;
    }

    /**
     * Returns the reason for a {@code #xini} line at the wrong place.
     *
     * @param text the text of the editor
     * @param cancellation token that ends the search
     * @return the reason
     * @since 0.2.0
     */
    @NotNull
    private static String misplacedMarker(@NotNull final SourceText text, @NotNull final Cancellation cancellation) {
        return "line " + line(text, Math.max(0, markerLine(text, cancellation)))
                + " has a '#xini' line that does not stand at the start of the file";
    }

    /**
     * Finds the first line that starts with {@code #xini}, with or without blanks in front of it.
     *
     * @param text the text of the editor
     * @param cancellation token that ends the search
     * @return offset of its {@code #}, or -1 when there is none
     * @since 0.2.0
     */
    private static int markerLine(@NotNull final SourceText text, @NotNull final Cancellation cancellation) {
        final String all = text.asString();
        for (int at = all.indexOf(MARKER); at >= 0; at = all.indexOf(MARKER, at + 1)) {
            cancellation.checkCancelled();
            int start = at;
            while (start > 0 && " \t\uFEFF".indexOf(all.charAt(start - 1)) >= 0) {
                start--;
            }
            final int end = at + MARKER.length();
            if ((start == 0 || "\r\n".indexOf(all.charAt(start - 1)) >= 0)
                    && (end == all.length() || !Character.isLetterOrDigit(all.charAt(end)))) {
                return at;
            }
        }
        return -1;
    }

    /**
     * Returns the number of a line as an editor shows it.
     *
     * @param text the text of the editor
     * @param offset an offset in the line
     * @return the number, counted from 1
     * @since 0.2.0
     */
    private static int line(@NotNull final SourceText text, final int offset) {
        return text.lines().lineOf(Math.min(offset, text.length())) + 1;
    }

    /**
     * Finds the first syntax error that keeps a part of the text as it is.
     *
     * @param parse the parsed text
     * @param removed number of blanks that the text of the editor has in front of it
     * @param selected the selected lines, or {@code null} for the whole text
     * @param cancellation token that ends the walk
     * @return its offset in the text of the editor, or -1 when no selected part is kept
     * @since 0.2.0
     */
    private static int syntaxError(@NotNull final XiniParse parse, final int removed,
                                   @Nullable final List<TextRange> selected,
                                   @NotNull final Cancellation cancellation) {
        final Deque<SyntaxNode> open = new ArrayDeque<>();
        open.push(parse.tree().root());
        while (!open.isEmpty()) {
            cancellation.checkCancelled();
            final List<SyntaxNode> children = open.pop().children();
            for (final SyntaxNode child : children.reversed()) {
                if (!isKept(child)) {
                    open.push(child);
                }
            }
            for (final SyntaxNode child : children) {
                final TextRange kept = child.range();
                if (isKept(child) && (selected == null
                        || SelectedLines.touches(kept.start() + removed, kept.end() + removed, selected))) {
                    return removed + parse.diagnostics().stream()
                            .filter(diagnostic -> diagnostic.severity().isError() && !diagnostic.labels().isEmpty())
                            .mapToInt(diagnostic ->
                                    MissingPieces.atLineEnd(diagnostic).labels().getFirst().span().start())
                            .filter(at -> at >= kept.start() && at <= kept.end())
                            .min().orElse(kept.start());
                }
            }
        }
        return -1;
    }

    /**
     * Reports whether the formatter keeps a node because of a syntax error in it.
     *
     * @param node the node
     * @return whether it has one, or is a list, a map or a unit without its closing bracket
     * @since 0.2.0
     */
    private static boolean isKept(@NotNull final SyntaxNode node) {
        if (node.containsError()) {
            return true;
        }
        return switch (XiniKind.KINDS.require(node.kind())) {
            case LIST_VALUE, MAP_VALUE, UNIT_LIST -> !(node.element(node.elementCount() - 1)
                    instanceof final SyntaxToken last && XiniKindSets.CLOSE_BRACKETS.contains(last.kind()));
            default -> false;
        };
    }

    /**
     * Returns the options of the formatter for an editor.
     *
     * @param tabSize the editor's width of a level
     * @param insertSpaces whether the editor indents with blanks
     * @return the options
     * @since 0.2.0
     */
    @NotNull
    private static XiniFormatOptions options(final int tabSize, final boolean insertSpaces) {
        return XiniFormatOptions.defaults().toBuilder()
                .indentWidth(Math.clamp(tabSize, 1, MAX_INDENT))
                .useTabs(!insertSpaces)
                .parseOptions(XiniFormatOptions.defaults().parseOptions()
                        .withScriptStructure(ScriptStructure.STRUCTURED))
                .build();
    }

    /**
     * What the formatter made of a text.
     *
     * @param text the formatted text
     * @param result the answer of the formatter, whose offsets are those of the text before
     * @param broken the scripts that keep their layout because of an error, or {@code null} when all scripts keep it or
     *         none does
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Layout(@NotNull String text, @NotNull XiniFormatResult result, @Nullable BrokenScripts broken) {
    }

    /**
     * What came of a formatted text.
     *
     * @param text the new text, or {@code null} when nothing changes
     * @param reason why a part of the text, or all of it, keeps its layout, as the end of a sentence, or {@code null}
     *         when every selected line has the layout of the formatter
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Outcome(@Nullable String text, @Nullable String reason) {
    }
}
