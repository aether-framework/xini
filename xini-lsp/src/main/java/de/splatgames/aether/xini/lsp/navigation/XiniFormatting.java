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
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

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
     */
    @NotNull
    private static final String BYTE_ORDER_MARK = "\uFEFF";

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
            return new Outcome(null, misplacedMarker(original));
        }
        final SourceUnit moved = removed == 0 ? unit : SourceUnit.standalone(SourceText.of(unit.name(),
                original.asString().substring(0, marker) + original.asString().substring(marker + removed)));
        final LevelDetection detection = removed == 0 ? before
                : XiniLanguage.detectLevel(moved.text(), null, unit.name());
        final XiniParse parse = XiniLanguage.of(detection.level(), options.parseOptions().forVersion(detection))
                .parse(moved, cancellation);
        final XiniFormatResult result = XiniFormatter.create(options).format(parse, cancellation);
        final String text = selected == null ? result.text()
                : SelectedLines.of(result.text(), original, selected, cancellation);
        return new Outcome(text.equals(original.asString()) ? null : text,
                reason(parse, result, original, removed, selected, cancellation));
    }

    /**
     * Says why a part of a text keeps its layout.
     *
     * @param parse the parsed text
     * @param result what the formatter made of it
     * @param original the text of the editor
     * @param removed number of blanks that it has in front of the parsed text
     * @param selected the selected lines, or {@code null} for the whole text
     * @param cancellation token that ends the walk
     * @return the reason, or {@code null} when no selected part is kept
     */
    @Nullable
    private static String reason(@NotNull final XiniParse parse, @NotNull final XiniFormatResult result,
                                 @NotNull final SourceText original, final int removed,
                                 @Nullable final List<TextRange> selected, @NotNull final Cancellation cancellation) {
        if (result.status() == XiniFormatResult.Status.INI_LEVEL_KEPT) {
            return "a file without a '#xini' line is plain INI and keeps its layout";
        }
        if (result.status() == XiniFormatResult.Status.REFUSED) {
            for (final Diagnostic diagnostic : result.diagnostics()) {
                final Span span = diagnostic.anchorSpan();
                final int at = (span == null ? 0 : span.start()) + removed;
                if (XiniFormatCodes.MARKER_POSITION.equals(diagnostic.code())) {
                    return misplacedMarker(original);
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
        for (final Diagnostic diagnostic : result.diagnostics()) {
            if (XiniFormatCodes.DECLARATION_KEPT.equals(diagnostic.code())) {
                final Span kept = diagnostic.labels().getLast().span();
                if (selected == null
                        || SelectedLines.touches(kept.start() + removed, kept.end() + removed, selected)) {
                    return "the formatter has no safe layout for line "
                            + line(original, diagnostic.labels().getFirst().span().start() + removed);
                }
            }
        }
        return null;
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
     * @return the reason
     */
    @NotNull
    private static String misplacedMarker(@NotNull final SourceText text) {
        return "line " + line(text, Math.max(0, text.asString().indexOf("#xini")))
                + " has a '#xini' line that does not stand at the start of the file";
    }

    /**
     * Returns the number of a line as an editor shows it.
     *
     * @param text the text of the editor
     * @param offset an offset in the line
     * @return the number, counted from 1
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
                            .mapToInt(diagnostic -> diagnostic.labels().getFirst().span().start())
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
     * @return whether it has one, or is a unit without its closing brace
     */
    private static boolean isKept(@NotNull final SyntaxNode node) {
        if (node.containsError()) {
            return true;
        }
        final SyntaxToken last = XiniKind.of(node.kind()) == XiniKind.UNIT_LIST ? node.lastToken() : null;
        return last != null && XiniKind.of(last.kind()) != XiniKind.R_BRACE;
    }

    /**
     * Returns the options of the formatter for an editor.
     *
     * @param tabSize the editor's width of a level
     * @param insertSpaces whether the editor indents with blanks
     * @return the options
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
