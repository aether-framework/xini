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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.IdeSettings;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineColumn;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.analysis.XiniCodeActions;
import de.splatgames.aether.xini.lsp.analysis.XiniDiagnostics;
import de.splatgames.aether.xini.lsp.navigation.ClosedIncludingTexts;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Opens one document in the XINI editor analysis, as a language client would, and reads back what it shows.
 *
 * <p>The host loads no file from disk: an {@code #include} resolves nowhere, so only the open document decides what
 * the editor shows. Symbol sets reach the analysis as the workspace settings {@code xini.symbols.<NAME>}, exactly as
 * a client sends them. Only the published editor entry point and the framework's IDE layer are used; the providers
 * behind them stay internal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EditorHost implements AutoCloseable {

    /**
     * Prefix of a workspace setting naming one editor symbol.
     */
    @NotNull
    static final String SYMBOL_SETTING = "xini.symbols.";

    /**
     * Code of the hint that greys one inactive range.
     */
    @NotNull
    static final String INACTIVE_CODE = "XINI7200";

    /**
     * Analysis host owning the document.
     */
    @NotNull
    private final AnalysisHost host;

    /**
     * Path of the open document.
     */
    @NotNull
    private final VfsPath path;

    /**
     * Describes the language for a machine of any speed: the checks of the quick fixes see a clock that stands still.
     * A quick fix that fails ends its request, because it would look like a mistake without a fix otherwise.
     *
     * @return the features of the language server
     */
    @NotNull
    static LanguageFeatures features() {
        return XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .codeActions(new XiniCodeActions(new ClosedIncludingTexts(Runnable::run, () -> 0L), () -> 0L,
                        XiniDiagnostics.INSTANCE, line -> {
                    throw new AssertionError(line);
                }), Set.of(CodeActionKind.QUICK_FIX, CodeActionKind.REFACTOR_REWRITE, CodeActionKind.REFACTOR_INLINE))
                .build();
    }

    /**
     * Opens a document under the given name.
     *
     * @param uri document address, whose extension decides the level as for a file on disk
     * @param text document text
     * @throws NullPointerException if an argument is {@code null}
     */
    private EditorHost(@NotNull final String uri, @NotNull final String text) {
        this.path = VfsPath.of(Objects.requireNonNull(uri, "uri"));
        this.host = AnalysisHost.builder(features()).fileLoader(FileLoader.none()).build();
        try {
            this.host.apply(WorkspaceChange.builder()
                    .setOverlay(this.path, Objects.requireNonNull(text, "text"), List.of())
                    .build());
        } catch (final RuntimeException | Error failure) {
            this.host.close();
            throw failure;
        }
    }

    /**
     * Opens a document under the given name.
     *
     * @param uri document address, whose extension decides the level as for a file on disk
     * @param text document text
     * @return open host, to be closed by the caller
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static EditorHost open(@NotNull final String uri, @NotNull final String text) {
        return new EditorHost(uri, text);
    }

    /**
     * Replaces the editor symbols with one set; an empty set configures nothing.
     *
     * @param symbols symbol names mapped to the setting values a client sends
     * @throws NullPointerException if {@code symbols} or one of its names or values is {@code null}
     */
    void symbols(@NotNull final Map<String, String> symbols) {
        final Map<String, String> settings = new TreeMap<>();
        for (final Map.Entry<String, String> symbol : Objects.requireNonNull(symbols, "symbols").entrySet()) {
            settings.put(SYMBOL_SETTING + symbol.getKey(), Objects.requireNonNull(symbol.getValue(), "value"));
        }
        this.host.apply(WorkspaceChange.builder().settings(IdeSettings.of(settings)).build());
    }

    /**
     * Returns the folding ranges of the document.
     *
     * @return ranges in provider order
     */
    @NotNull
    @Unmodifiable
    List<FoldingRange> folding() {
        return this.host.snapshot().folding(this.file(), Cancellation.NONE);
    }

    /**
     * Returns the outline of the document.
     *
     * @return top-level symbols with their children
     */
    @NotNull
    @Unmodifiable
    List<DocumentSymbol> outline() {
        return this.host.snapshot().symbols(this.file(), Cancellation.NONE);
    }

    /**
     * Returns every diagnostic the editor shows for the document.
     *
     * @return diagnostics in provider order
     * @since 0.1.1
     */
    @NotNull
    @Unmodifiable
    List<FileDiagnostic> diagnostics() {
        return this.host.snapshot().diagnostics(this.file(), Cancellation.NONE);
    }

    /**
     * Returns the inactive-range hints of the document, and no other diagnostic.
     *
     * @return hints with the code {@code XINI7200} in provider order
     */
    @NotNull
    @Unmodifiable
    List<FileDiagnostic> inactive() {
        return this.host.snapshot().diagnostics(this.file(), Cancellation.NONE).stream()
                .filter(diagnostic -> diagnostic.diagnostic().code() != null
                        && INACTIVE_CODE.equals(Objects.requireNonNull(diagnostic.diagnostic().code()).id()))
                .toList();
    }

    /**
     * Returns the hover at a caret position of the document.
     *
     * @param offset caret position in {@code [0, text length]}
     * @return hover, or {@code null} where the editor shows none
     * @since 0.2.0
     */
    @Nullable
    Hover hover(final int offset) {
        return this.host.snapshot().hover(new FilePosition(this.file(), offset), Cancellation.NONE);
    }

    /**
     * Returns the completion items at a caret position of the document, asked for by hand.
     *
     * @param offset caret position in {@code [0, text length]}
     * @return the items in the order an editor lists them
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<CompletionItem> completion(final int offset) {
        return this.host.snapshot()
                .completion(new FilePosition(this.file(), offset), CompletionTrigger.invoked(), Cancellation.NONE)
                .items();
    }

    /**
     * Returns the hints that the editor shows in the document while no setting is changed.
     *
     * @return the hints in text order
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<InlayHint> hints() {
        return this.host.snapshot().inlayHints(this.file(), TextRange.of(0, this.length()), Cancellation.NONE);
    }

    /**
     * Returns the actions that the editor offers for a range of the document.
     *
     * @param range the range, empty for a caret
     * @param only the kinds to ask for, none for those that a menu shows
     * @return the actions in the order an editor lists them
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<CodeAction> actions(@NotNull final TextRange range, @NotNull final Set<CodeActionKind> only) {
        return this.host.snapshot().codeActions(CodeActionRequest.of(this.file(), range).withOnly(only),
                Cancellation.NONE);
    }

    /**
     * Returns the edits that an action makes in the document.
     *
     * @param action an action of this host
     * @return one line {@code L:C-L:C "<new text>"} per edit in the order of the file, a line break written as
     *         {@code \\n}
     * @throws AssertionError if the action changes another file
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<String> edits(@NotNull final CodeAction action) {
        final WorkspaceEdit edit = action.edit();
        if (edit == null || !edit.files().equals(List.of(this.file()))) {
            throw new AssertionError(action.title() + ": the action does not change the document alone");
        }
        return edit.edits(this.file()).stream().map(one -> this.position(one.range().start()) + "-"
                + this.position(one.range().end()) + " \"" + one.newText().replace("\n", "\\n") + "\"").toList();
    }

    /**
     * Returns the text that the document has after an action.
     *
     * @param action an action of this host
     * @return the whole text
     * @throws NullPointerException if the action has no edit
     * @since 0.2.0
     */
    @NotNull
    String applied(@NotNull final CodeAction action) {
        final StringBuilder text = new StringBuilder();
        final String before = this.text().asString();
        int end = 0;
        for (final TextReplacement one : Objects.requireNonNull(action.edit()).edits(this.file())) {
            text.append(before, end, one.range().start()).append(one.newText());
            end = one.range().end();
        }
        return text.append(before, end, before.length()).toString();
    }

    /**
     * Returns the places where <em>Go to definition</em> leads from a caret position of the document.
     *
     * @param offset caret position in {@code [0, text length]}
     * @return one text {@code <file name> L:C-L:C} per target in provider order, the range that of the name
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<String> definition(final int offset) {
        final List<String> targets = new ArrayList<>();
        for (final NavigationTarget target : this.host.snapshot()
                .definition(new FilePosition(this.file(), offset), Cancellation.NONE)) {
            final String file = this.host.snapshot().path(target.file()).value();
            final SourceText text = this.host.snapshot().text(target.file());
            targets.add(file.substring(file.lastIndexOf('/') + 1) + ' ' + position(text, target.focusRange().start())
                    + '-' + position(text, target.focusRange().end()));
        }
        return List.copyOf(targets);
    }

    /**
     * Returns the length of the document.
     *
     * @return length in UTF-16 units, the last caret position
     * @since 0.2.0
     */
    int length() {
        return this.text().length();
    }

    /**
     * Converts a UTF-16 offset of the document into a one-based line and a one-based UTF-16 column.
     *
     * @param offset offset in {@code [0, text length]}
     * @return {@code line:column}
     * @throws IndexOutOfBoundsException if the offset lies outside the text
     */
    @NotNull
    String position(final int offset) {
        return position(this.text(), offset);
    }

    /**
     * Converts a UTF-16 offset of a text into a one-based line and a one-based UTF-16 column.
     *
     * @param text text of a file
     * @param offset offset in {@code [0, text length]}
     * @return {@code line:column}
     * @throws IndexOutOfBoundsException if the offset lies outside the text
     * @since 0.2.0
     */
    @NotNull
    private static String position(@NotNull final SourceText text, final int offset) {
        final LineColumn position = text.lines().lineColumn(offset, ColumnUnit.UTF16);
        return (position.line() + 1) + ":" + (position.column() + 1);
    }

    /**
     * Returns the one-based line of a UTF-16 offset of the document.
     *
     * @param offset offset in {@code [0, text length]}
     * @return one-based line
     * @throws IndexOutOfBoundsException if the offset lies outside the text
     */
    int line(final int offset) {
        return this.text().lines().lineOf(offset) + 1;
    }

    /**
     * Returns the text of the open document as the analysis sees it.
     *
     * @return document text
     */
    @NotNull
    private SourceText text() {
        return this.host.snapshot().text(this.file());
    }

    /**
     * Returns the file id of the open document.
     *
     * @return file id
     * @throws IllegalStateException if the document is not open
     */
    @NotNull
    private FileId file() {
        final FileId file = this.host.snapshot().fileId(this.path);
        if (file == null) {
            throw new IllegalStateException("the open document has no file id");
        }
        return file;
    }

    /**
     * Closes the analysis host; a second call has no effect.
     */
    @Override
    public void close() {
        this.host.close();
    }
}
