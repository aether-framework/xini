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
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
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
     * Tokens behind which a curly bracket begins a map.
     */
    @NotNull
    private static final Set<XiniKind> BEFORE_A_MAP = EnumSet.of(XiniKind.EQUALS, XiniKind.COLON, XiniKind.COMMA,
            XiniKind.L_BRACKET, XiniKind.L_BRACE);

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
     * Brackets of lists and maps outside of a script that nothing closes, by their start.
     */
    @NotNull
    private final Set<Integer> unclosed = new HashSet<>();

    /**
     * Beginning of the lines that a statement continues, by the start of the last token, as far as it was asked for.
     */
    @NotNull
    private final Map<Integer, Integer> lines = new HashMap<>();

    /**
     * Beginning of a whole statement by the start of a token at the end of a line, as far as it was asked for.
     */
    @NotNull
    private final Map<Integer, Integer> statements = new HashMap<>();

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
        // Within a script nothing looks like an entry, so only a list or a map around none can be left there.
        final Deque<Boolean> values = new ArrayDeque<>();
        int sure = 0;
        int others = 0;
        XiniKind previous = null;
        for (final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, 0); !tokens.atEnd();
                tokens.advance()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            final int start = tokens.getStart();
            final XiniKind above = previous;
            if (!XiniElementTypes.WHITE_SPACE.contains(tokens.getTokenType())
                    && !XiniElementTypes.COMMENTS.contains(tokens.getTokenType())) {
                previous = kind;
            }
            if (XiniTypingContext.isOpener(kind)) {
                ProgressManager.checkCanceled();
                open.push(start);
                certain.push(kind != XiniKind.L_BRACKET || !XiniTypingContext.isFirstOnLine(editor.getDocument(),
                        start));
                sure += certain.peek() ? 1 : 0;
                values.push(others == 0 && (kind == XiniKind.L_BRACKET || kind == XiniKind.L_BRACE && above != null
                        && BEFORE_A_MAP.contains(above)));
                others += values.peek() ? 0 : 1;
            } else if (XiniTypingContext.isCloser(kind) && !open.isEmpty()) {
                open.pop();
                sure -= certain.pop() ? 1 : 0;
                others -= values.pop() ? 0 : 1;
            } else {
                continue;
            }
            this.openers.put(start, sure == 0 ? -1 : open.element());
        }
        while (!open.isEmpty()) {
            final int start = open.pop();
            if (values.pop()) {
                this.unclosed.add(start);
            }
        }
    }

    /**
     * Returns the brackets of lists and maps outside of a script that nothing closes.
     *
     * @return the start of each one
     */
    @NotNull
    Set<Integer> unclosed() {
        return this.unclosed;
    }

    /**
     * Returns the known answers of {@link XiniBracketLayout#statementOf}.
     *
     * @return the answer by the start of the last token, open for more
     */
    @NotNull
    Map<Integer, Integer> lines() {
        return this.lines;
    }

    /**
     * Returns the known beginnings of statements over several lines.
     *
     * @return an offset in the first line by the start of the last token, open for more
     */
    @NotNull
    Map<Integer, Integer> statements() {
        return this.statements;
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
