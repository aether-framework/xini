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

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.Key;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * Knows the open bracket at every place of a text, so that a question for each of many lines reads the text only once.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniOpenBrackets {

    /**
     * Place in the editor for the answers while many are needed.
     */
    @NotNull
    private static final Key<XiniOpenBrackets> KEY = Key.create("xini.open.brackets");

    /**
     * Version of the text.
     */
    private final long stamp;

    /**
     * Innermost open bracket behind each bracket, or -1, by the start of the bracket.
     */
    @NotNull
    private final TreeMap<Integer, Integer> openers = new TreeMap<>();

    /**
     * Reads the text of an editor.
     *
     * @param editor editor with XINI
     */
    private XiniOpenBrackets(@NotNull final Editor editor) {
        this.stamp = editor.getDocument().getModificationStamp();
        final Deque<Integer> open = new ArrayDeque<>();
        // A list within another value or a section header begins a line with the same bracket.
        final Deque<Boolean> certain = new ArrayDeque<>();
        int sure = 0;
        for (final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, 0); !tokens.atEnd();
                tokens.advance()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            final int start = tokens.getStart();
            if (XiniTypingContext.isOpener(kind)) {
                ProgressManager.checkCanceled();
                open.push(start);
                certain.push(kind != XiniKind.L_BRACKET || !XiniTypingContext.isFirstOnLine(editor.getDocument(),
                        start));
                sure += certain.peek() ? 1 : 0;
            } else if (XiniTypingContext.isCloser(kind) && !open.isEmpty()) {
                open.pop();
                sure -= certain.pop() ? 1 : 0;
            } else {
                continue;
            }
            this.openers.put(start, sure == 0 ? -1 : open.element());
        }
    }

    /**
     * Runs something that asks for the open bracket at many places of a text that does not change meanwhile.
     *
     * @param editor editor with XINI
     * @param action what asks
     * @param <T> type of its result
     * @return the result
     */
    static <T> T during(@NotNull final Editor editor, @NotNull final Supplier<T> action) {
        editor.putUserData(KEY, new XiniOpenBrackets(editor));
        try {
            return action.get();
        } finally {
            editor.putUserData(KEY, null);
        }
    }

    /**
     * Returns the answers that are known for the text of an editor.
     *
     * @param editor editor with XINI
     * @return the answers, or {@code null} while nobody needs many
     */
    @Nullable
    static XiniOpenBrackets of(@NotNull final Editor editor) {
        final XiniOpenBrackets known = editor.getUserData(KEY);
        return known == null || known.stamp != editor.getDocument().getModificationStamp() ? null : known;
    }

    /**
     * Returns the bracket that is open at an offset.
     *
     * @param offset offset up to which the text counts, more than 0
     * @return the start of the innermost open bracket, or -1
     */
    int before(final int offset) {
        final Map.Entry<Integer, Integer> last = this.openers.floorEntry(offset - 1);
        return last == null ? -1 : last.getValue();
    }
}
