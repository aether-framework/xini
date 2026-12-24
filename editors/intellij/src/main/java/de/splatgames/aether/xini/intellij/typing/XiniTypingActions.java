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

import com.intellij.codeInsight.CodeInsightSettings;
import com.intellij.codeInsight.editorActions.DefaultTypingActionsExtension;
import com.intellij.codeInsight.editorActions.EnterHandler;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.util.DocumentUtil;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.NavigableMap;

/**
 * Indents the line of a typed bracket without reading the whole file again, and keeps pasted lines as they are where
 * moving them would change what the file means.
 *
 * <p>The platform asks for this when a curly or round bracket is the first text of its line. Its own way builds the
 * tree of the file first and needs a formatter in the IDE, while the one of XINI is in the language server.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniTypingActions extends DefaultTypingActionsExtension {

    /**
     * Creates the extension; the platform calls this.
     */
    public XiniTypingActions() {
    }

    /**
     * Reports whether an editor shows XINI.
     *
     * @param project project of the editor
     * @param editor any editor
     * @return {@code true} for a file of the XINI language
     */
    @Override
    public boolean isSuitableContext(@NotNull final Project project, @NotNull final Editor editor) {
        return PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument()) instanceof XiniPsiFile;
    }

    /**
     * Indents or formats a part of the text.
     *
     * @param project project of the editor
     * @param editor editor with XINI
     * @param mode what to do, one of the constants for the formatting of pasted text
     * @param start offset of the part
     * @param end offset behind the part, equal to its start for a typed bracket
     * @param column column of the caret before the change
     * @param indentFirst whether the lines are indented before they are formatted
     * @param injected whether parts in other languages are formatted too
     */
    @Override
    public void format(@NotNull final Project project, @NotNull final Editor editor, final int mode, final int start,
                       final int end, final int column, final boolean indentFirst, final boolean injected) {
        if (start == end) {
            EnterHandler.adjustLineIndentNoCommit(XiniPsiLanguage.INSTANCE, editor.getDocument(), editor, start);
        } else if (mode == CodeInsightSettings.NO_REFORMAT) {
            // The lines stay as they were copied.
        } else if (isInText(editor, start)) {
            moveLines(editor.getDocument(), start, end, column);
        } else if (isInBrackets(editor, start)) {
            indentLines(editor, start, end);
        }
    }

    /**
     * Reports whether a part begins within a text, whose blanks are a part of its value.
     *
     * @param editor editor with XINI
     * @param start offset of the part
     * @return {@code true} in a text block and in a string of a script, not at the level of the entries for a string on
     *         one line
     */
    private static boolean isInText(@NotNull final Editor editor, final int start) {
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, start);
        final XiniKind kind = XiniTypingContext.kindAt(tokens);
        if (kind == null) {
            return false;
        }
        return switch (kind) {
            // Only a string has them, and a pasted one begins a script in it.
            case TEMPLATE_TEXT, INTERPOLATION_OPEN -> true;
            case TEXT_BLOCK, RAW_TEXT_BLOCK, TEMPLATE_START -> tokens.getStart() < start;
            case STRING, RAW_STRING -> tokens.getStart() < start
                    && XiniTypingContext.openerBefore(editor, start) >= 0;
            default -> false;
        };
    }

    /**
     * Moves every line of a part behind the first one to the right, and keeps their blanks.
     *
     * @param document text
     * @param start offset of the part
     * @param end offset behind the part
     * @param column number of blanks to add
     */
    private static void moveLines(@NotNull final Document document, final int start, final int end,
                                  final int column) {
        final CharSequence text = document.getImmutableCharSequence();
        final int first = CharArrayUtil.shiftForward(text, start, XiniTypingContext.BLANKS);
        if (column <= 0 || first >= end || text.charAt(first) == '\n') {
            return;
        }
        final int line = document.getLineNumber(start);
        final int last = document.getLineNumber(end - 1);
        DocumentUtil.executeInBulk(document, () -> {
            for (int below = last; below > line; below--) {
                document.insertString(document.getLineStartOffset(below), " ".repeat(column));
            }
        });
    }

    /**
     * Reports whether a part begins within brackets and outside of a text and a comment.
     *
     * @param editor editor with XINI
     * @param start offset of the part
     * @return {@code true} in a script, a list, a map and a block of units
     */
    private static boolean isInBrackets(@NotNull final Editor editor, final int start) {
        if (start <= 0) {
            return false;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, start - 1);
        final XiniKind kind = XiniTypingContext.kindAt(tokens);
        final boolean text = kind == XiniKind.TEXT_BLOCK || kind == XiniKind.RAW_TEXT_BLOCK
                || kind == XiniKind.TEMPLATE_TEXT || kind == XiniKind.TEMPLATE_START;
        return !text && !XiniElementTypes.COMMENTS.contains(tokens.getTokenType())
                && XiniTypingContext.openerBefore(editor, start) >= 0;
    }

    /**
     * Gives every line of a part its place, in one change of the text and without the language server.
     *
     * @param editor editor with XINI
     * @param start offset of the part
     * @param end offset behind the part
     */
    private static void indentLines(@NotNull final Editor editor, final int start, final int end) {
        final Document document = editor.getDocument();
        final CharSequence text = document.getImmutableCharSequence();
        final int line = document.getLineNumber(start);
        // The first line moves only when the part begins it.
        final int from = CharArrayUtil.shiftForward(text, document.getLineStartOffset(line),
                XiniTypingContext.BLANKS) >= start ? line : line + 1;
        final int below = document.getLineNumber(end);
        final NavigableMap<Integer, String> indents = XiniLineLayout.indentsOfPasted(editor, from,
                end == document.getLineStartOffset(below) ? below - 1 : below, start);
        DocumentUtil.executeInBulk(document, () -> {
            for (final Map.Entry<Integer, String> indent : indents.descendingMap().entrySet()) {
                final int begin = document.getLineStartOffset(indent.getKey());
                final int first = CharArrayUtil.shiftForward(text, begin, XiniTypingContext.BLANKS);
                if (!text.subSequence(begin, first).toString().equals(indent.getValue())) {
                    document.replaceString(begin, first, indent.getValue());
                }
            }
        });
    }
}
