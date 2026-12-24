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
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.ide.format.FormattingProvider;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.format.XiniFormatOptions;
import de.splatgames.aether.xini.format.XiniFormatResult;
import de.splatgames.aether.xini.format.XiniFormatter;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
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
 * already formatted gets no edit. Formatter diagnostics are never published. A text of the standard library stays as it
 * is.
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
        final XiniFormatResult result = XiniFormatter.create(options(options.tabSize(), options.insertSpaces()))
                .format(context.unit(), context.cancellation());
        return result.succeeded() && result.changed() ? result.text() : null;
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
        final XiniFormatResult result = XiniFormatter.create(options(options.tabSize(), options.insertSpaces()))
                .format(context.unit(), context.cancellation());
        return result.succeeded() && result.changed()
                ? SelectedLines.of(result, context.unit().text(), List.of(range)) : null;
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
        final LevelDetection detection = XiniLanguage.detectLevel(unit.text(), null, unit.name());
        final XiniParse parse = XiniLanguage.of(detection.level(), options.parseOptions().forVersion(detection))
                .parse(unit, cancellation);
        final XiniFormatResult result = XiniFormatter.create(options).format(parse, cancellation);
        final List<TextRange> selected = ranges == null ? null
                : ranges.stream().map(range -> SelectedLines.lines(unit.text().lines(), range)).toList();
        final String text = !result.changed() ? null
                : selected == null ? result.text() : SelectedLines.of(result, unit.text(), selected);
        return new Outcome(text == null || text.equals(unit.text().asString()) ? null : text,
                switch (result.status()) {
                    case INI_LEVEL_KEPT -> "a file without a '#xini' line is plain INI and keeps its layout";
                    case REFUSED -> "the formatter could not keep the meaning of this file";
                    case FORMATTED, UNCHANGED -> syntaxError(parse, selected, cancellation);
                });
    }

    /**
     * Names the first syntax error that keeps a part of the text as it is.
     *
     * @param parse the parsed text
     * @param selected the selected lines, or {@code null} for the whole text
     * @param cancellation token that ends the walk
     * @return the reason, or {@code null} when no selected part is kept
     */
    @Nullable
    private static String syntaxError(@NotNull final XiniParse parse, @Nullable final List<TextRange> selected,
                                      @NotNull final Cancellation cancellation) {
        final Deque<SyntaxNode> open = new ArrayDeque<>();
        open.push(parse.tree().root());
        while (!open.isEmpty()) {
            cancellation.checkCancelled();
            final List<SyntaxNode> children = open.pop().children();
            for (final SyntaxNode child : children.reversed()) {
                if (!child.containsError()) {
                    open.push(child);
                }
            }
            for (final SyntaxNode child : children) {
                final TextRange kept = child.range();
                if (child.containsError()
                        && (selected == null || SelectedLines.touches(kept.start(), kept.end(), selected))) {
                    final int error = parse.diagnostics().stream()
                            .filter(diagnostic -> diagnostic.severity().isError() && !diagnostic.labels().isEmpty())
                            .mapToInt(diagnostic -> diagnostic.labels().getFirst().span().start())
                            .filter(at -> at >= kept.start() && at <= kept.end())
                            .min().orElse(kept.start());
                    return "line " + (parse.unit().text().lines().lineOf(error) + 1) + " has a syntax error";
                }
            }
        }
        return null;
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
