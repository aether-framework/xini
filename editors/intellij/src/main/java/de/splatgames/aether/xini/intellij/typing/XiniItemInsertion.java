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

package de.splatgames.aether.xini.intellij.typing;

import com.intellij.codeInsight.AutoPopupController;
import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionInitializationContext;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.InsertionContext;
import com.intellij.codeInsight.lookup.Lookup;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementDecorator;
import com.intellij.openapi.editor.CaretModel;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAware;
import org.jetbrains.annotations.NotNull;

/**
 * Writes an accepted item so that the text around it stays right.
 *
 * <p>The platform takes from an item of the language server where its text starts, but not where it ends. This class
 * adds what is missing:
 *
 * <ul>
 *   <li>Tab replaces the rest of the name as XINI reads it, at each caret for itself. Enter keeps it.</li>
 *   <li>A folder that is accepted in front of a slash does not double it.</li>
 *   <li>With several carets, what an item writes elsewhere, such as a {@code use} line, is written once.</li>
 *   <li>The list opens again behind a folder that ends the path.</li>
 *   <li>A closing brace of a text with a place for the caret is written without a backslash.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniItemInsertion extends CompletionContributor implements DumbAware {

    /**
     * Place of the caret in the text of an item that has one.
     */
    @NotNull
    private static final String CARET = "${0}";

    /**
     * A closing brace as it stands in the text of an item that has a place for the caret.
     */
    @NotNull
    private static final String ESCAPED_BRACE = "\\}";

    /**
     * Creates the contributor.
     */
    public XiniItemInsertion() {
    }

    /**
     * Keeps the platform from removing text behind the caret, because it ends a name at a hyphen.
     *
     * @param context the start of a completion
     */
    @Override
    public void beforeCompletion(@NotNull final CompletionInitializationContext context) {
        context.setReplacementOffset(context.getSelectionEndOffset());
    }

    /**
     * Passes on the items of all other contributors.
     *
     * @param parameters the place of the completion
     * @param result receives the items
     */
    @Override
    public void fillCompletionVariants(@NotNull final CompletionParameters parameters,
                                       @NotNull final CompletionResultSet result) {
        result.runRemainingContributors(parameters, found -> result.passResult(found.withLookupElement(
                LookupElementDecorator.withInsertHandler(found.getLookupElement(), XiniItemInsertion::insert))));
    }

    /**
     * Completes the insertion of an item at one caret.
     *
     * @param context the place of the item, whose text stands there already
     * @param item the item
     */
    private static void insert(@NotNull final InsertionContext context,
                               @NotNull final LookupElementDecorator<LookupElement> item) {
        final Document document = context.getDocument();
        final Editor editor = context.getEditor();
        final int start = context.getStartOffset();
        final int tail = context.getTailOffset();
        final boolean folder = item.getLookupString().endsWith("/");
        final int word = XiniWordEnd.of(editor, start, tail, item.getLookupString());
        int end = context.getCompletionChar() == Lookup.REPLACE_SELECT_CHAR ? word : tail;
        if (folder && end < document.getTextLength() && document.getCharsSequence().charAt(end) == '/') {
            end++;
        }
        if (folder && word == tail && end == tail) {
            context.setLaterRunnable(() ->
                    AutoPopupController.getInstance(context.getProject()).scheduleAutoPopup(editor));
        }
        document.deleteString(tail, end);

        final int behind = document.getTextLength() - tail;
        final CaretModel carets = editor.getCaretModel();
        if (carets.getCurrentCaret().equals(carets.getPrimaryCaret())) {
            item.getDelegate().handleInsert(context);
        } else {
            placeCaret(context);
        }
        if (item.getLookupString().contains(ESCAPED_BRACE)) {
            unescapeBraces(document, start, document.getTextLength() - behind);
        }
    }

    /**
     * Writes each closing brace of an inserted text without the backslash in front of it.
     *
     * <p>A language server escapes the brace in a text with a place for the caret, and the platform writes the
     * backslash along.
     *
     * @param document the document
     * @param start start of the inserted text
     * @param end end of the inserted text
     */
    private static void unescapeBraces(@NotNull final Document document, final int start, final int end) {
        for (int at = end - ESCAPED_BRACE.length(); at >= start; at--) {
            if (document.getCharsSequence().subSequence(at, at + ESCAPED_BRACE.length()).toString()
                    .equals(ESCAPED_BRACE)) {
                document.deleteString(at, at + 1);
            }
        }
    }

    /**
     * Moves a caret to its place in the text of an item and removes the sign for that place.
     *
     * @param context the place of the item
     */
    private static void placeCaret(@NotNull final InsertionContext context) {
        final Document document = context.getDocument();
        final int sign = document.getCharsSequence()
                .subSequence(context.getStartOffset(), context.getTailOffset()).toString().lastIndexOf(CARET);
        if (sign >= 0) {
            final int at = context.getStartOffset() + sign;
            document.deleteString(at, at + CARET.length());
            context.getEditor().getCaretModel().moveToOffset(at);
        }
    }
}
