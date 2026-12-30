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

import com.intellij.codeInsight.completion.CompletionProcess;
import com.intellij.codeInsight.completion.CompletionService;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupEx;
import com.intellij.codeInsight.lookup.LookupManager;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.actionSystem.EditorActionHandler;
import com.intellij.openapi.editor.actionSystem.EditorActionManager;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Breaks the line with Enter although a list is open, when the word before the caret is complete or was never begun.
 *
 * <p>The platform closes a list by itself only when every item stands in the text already. Behind {@code size: int} the
 * list still has {@code bigint}, and Enter would write {@code int} once more and leave the caret where it is. Here such
 * an item is accepted as well, and when the text is still the same after that, Enter breaks the line. So an item that
 * adds a bracket, a {@code use} line or a modifier is written as usual. An item that the user has chosen in the list is
 * always written.
 *
 * <p>A list that opened by itself, behind an equals sign for example, has not been asked for. As long as nothing is
 * typed for it, Enter closes it and breaks the line where a value may continue on the next one. A name cannot end
 * behind a dot, a {@code ::} or in the middle of a path, so there Enter accepts the item as in Java.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniEnterInList extends EditorActionHandler {

    /**
     * Characters behind which a line may be broken.
     */
    @NotNull
    private static final String BREAKS = "=[{(,";

    /**
     * Handler of the platform, which accepts the selected item.
     */
    @NotNull
    private final EditorActionHandler original;

    /**
     * Creates the handler; the platform calls this.
     *
     * @param original handler of the platform
     */
    public XiniEnterInList(@NotNull final EditorActionHandler original) {
        this.original = original;
    }

    /**
     * Tells whether Enter belongs to a list.
     *
     * @param editor the editor
     * @param caret the caret
     * @param context data of the action
     * @return whether the platform would accept an item
     */
    @Override
    protected boolean isEnabledForCaret(@NotNull final Editor editor, @NotNull final Caret caret,
                                        @Nullable final DataContext context) {
        return this.original.isEnabled(editor, caret, context);
    }

    /**
     * Accepts an item and breaks the line when that changes nothing.
     *
     * @param editor the editor
     * @param caret the caret, or {@code null} for all
     * @param context data of the action
     */
    @Override
    protected void doExecute(@NotNull final Editor editor, @Nullable final Caret caret,
                             @Nullable final DataContext context) {
        final LookupEx list = LookupManager.getActiveLookup(editor) instanceof LookupEx open ? open : null;
        if (list != null && isUnasked(list) && mayBreak(editor)) {
            list.hideLookup(true);
            EditorActionManager.getInstance().getActionHandler(IdeActions.ACTION_EDITOR_ENTER)
                    .execute(editor, caret, context);
            return;
        }
        final LookupElement complete = list == null ? null : complete(list);
        if (complete == null) {
            this.original.execute(editor, caret, context);
            return;
        }
        list.setCurrentItem(complete);
        final CharSequence before = editor.getDocument().getImmutableCharSequence();
        this.original.execute(editor, caret, context);
        if (before.toString().contentEquals(editor.getDocument().getImmutableCharSequence())) {
            EditorActionManager.getInstance().getActionHandler(IdeActions.ACTION_EDITOR_ENTER)
                    .execute(editor, caret, context);
        }
    }

    /**
     * Tells whether a line may be broken at the caret.
     *
     * @param editor the editor
     * @return whether the last character in front of the caret, blanks aside, allows it
     */
    private static boolean mayBreak(@NotNull final Editor editor) {
        final CharSequence text = editor.getDocument().getImmutableCharSequence();
        final int last = CharArrayUtil.shiftBackward(text, editor.getCaretModel().getOffset() - 1, " \t");
        return last >= 0 && BREAKS.indexOf(text.charAt(last)) >= 0;
    }

    /**
     * Tells whether a list opened by itself and nothing was typed for it yet.
     *
     * @param list an open list
     * @return whether the user has neither asked for the list nor used it
     */
    private static boolean isUnasked(@NotNull final LookupEx list) {
        final CompletionProcess completion = CompletionService.getCompletionService().getCurrentCompletion();
        final LookupElement selected = list.getCurrentItem();
        return isUntouched(list) && completion != null && completion.isAutopopupCompletion()
                && selected != null && list.itemPattern(selected).isEmpty();
    }

    /**
     * Tells whether a list completes XINI and the user has chosen no item in it.
     *
     * @param list an open list
     * @return whether the selected item is only the one the list begins with
     */
    private static boolean isUntouched(@NotNull final LookupEx list) {
        return list.isCompletion() && !list.isSelectionTouched() && list.getPsiFile() != null
                && list.getPsiFile().getLanguage() == XiniPsiLanguage.INSTANCE;
    }

    /**
     * Finds the item that stands before the caret already.
     *
     * @param list an open list
     * @return the selected item if it does, otherwise the first one that does, or {@code null} when there is none, when
     *         the user has chosen an item or when the list is not about XINI
     */
    @Nullable
    private static LookupElement complete(@NotNull final LookupEx list) {
        if (!isUntouched(list)) {
            return null;
        }
        final LookupElement selected = list.getCurrentItem();
        if (selected != null && isComplete(list, selected)) {
            return selected;
        }
        for (final LookupElement item : list.getItems()) {
            if (isComplete(list, item)) {
                return item;
            }
        }
        return null;
    }

    /**
     * Tells whether the text that filters an item is the whole item.
     *
     * @param list an open list
     * @param item one of its items
     * @return whether nothing of it is missing before the caret
     */
    private static boolean isComplete(@NotNull final LookupEx list, @NotNull final LookupElement item) {
        return item.getLookupString().equals(list.itemPattern(item));
    }
}
