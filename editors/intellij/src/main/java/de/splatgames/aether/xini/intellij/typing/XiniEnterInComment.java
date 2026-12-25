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

import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegate;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.actionSystem.EditorActionHandler;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.util.Ref;
import com.intellij.psi.PsiFile;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Continues a comment on the next line.
 *
 * <p>An ordinary comment goes on only when Enter splits its text. A documentation comment always goes on, and Enter in
 * an empty line of it ends it. In a block comment the next line gets a {@code *} when the current one has one.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniEnterInComment implements EnterHandlerDelegate {

    /**
     * Beginning of a line inside a block comment.
     */
    private static final String STAR = "*";

    /**
     * Creates the handler; the platform calls this.
     */
    public XiniEnterInComment() {
    }

    /**
     * Writes the beginning of the next comment line behind the caret, before the platform breaks the line there.
     *
     * @param file file in the editor
     * @param editor editor with any language
     * @param caret offset of the caret
     * @param advance number of characters the caret moves on after the line break
     * @param context data of the action
     * @param original the platform's own Enter, or {@code null}
     * @return {@link Result#Continue} outside a comment, {@link Result#Stop} when a documentation comment ends or a
     *         block comment got its end
     */
    @Override
    @NotNull
    public Result preprocessEnter(@NotNull final PsiFile file, @NotNull final Editor editor,
                                  @NotNull final Ref<Integer> caret, @NotNull final Ref<Integer> advance,
                                  @NotNull final DataContext context, @Nullable final EditorActionHandler original) {
        final Document document = editor.getDocument();
        final int offset = caret.get();
        if (offset <= 0 || offset > document.getTextLength()) {
            return Result.Continue;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, offset - 1);
        final XiniKind kind = XiniTypingContext.kindAt(tokens);
        if (kind == null) {
            return Result.Continue;
        }
        final int start = tokens.getStart();
        return switch (kind) {
            case SEMI_COMMENT -> continueText(document, start, ";", offset, advance);
            case HASH_COMMENT -> continueText(document, start, "#", offset, advance);
            case LINE_COMMENT -> continueText(document, start, "//", offset, advance);
            case DOC_LINE -> continueDocumentation(editor, start, "///", caret, advance);
            case INNER_DOC_LINE -> continueDocumentation(editor, start, "//!", caret, advance);
            case BLOCK_COMMENT, DOC_COMMENT -> beginsBlock(document, tokens, offset) ? endBlock(editor, start, caret)
                    : continueBlock(document, start, offset, advance);
            default -> Result.Continue;
        };
    }

    /**
     * Splits an ordinary comment.
     *
     * @param document text
     * @param start offset of the comment
     * @param prefix beginning of the comment
     * @param offset offset of the caret
     * @param advance number of characters the caret moves on after the line break
     * @return {@link Result#Continue} when no text stands behind the caret
     */
    @NotNull
    private static Result continueText(@NotNull final Document document, final int start, @NotNull final String prefix,
                                       final int offset, @NotNull final Ref<Integer> advance) {
        if (offset < start + prefix.length() || isBlank(document, offset, lineEnd(document, offset))) {
            return Result.Continue;
        }
        return next(document, prefix, offset, advance);
    }

    /**
     * Continues a documentation comment, or ends it when its line is empty.
     *
     * @param editor editor with XINI
     * @param start offset of the comment
     * @param prefix beginning of the comment
     * @param caret offset of the caret, changed when the comment ends
     * @param advance number of characters the caret moves on after the line break
     * @return {@link Result#Stop} when the comment has ended
     */
    @NotNull
    private static Result continueDocumentation(@NotNull final Editor editor, final int start,
                                                @NotNull final String prefix, @NotNull final Ref<Integer> caret,
                                                @NotNull final Ref<Integer> advance) {
        final Document document = editor.getDocument();
        final int offset = caret.get();
        if (offset < start + prefix.length()) {
            return Result.Continue;
        }
        if (isBlank(document, start + prefix.length(), lineEnd(document, offset))) {
            document.deleteString(start, lineEnd(document, offset));
            editor.getCaretModel().moveToOffset(start);
            caret.set(start);
            return Result.Stop;
        }
        return next(document, prefix, offset, advance);
    }

    /**
     * Reports whether a block comment was only just begun.
     *
     * @param document text
     * @param comment tokens of the editor at the comment
     * @param offset offset of the caret
     * @return {@code true} when nothing but its beginning stands on the line, and it has no end
     */
    private static boolean beginsBlock(@NotNull final Document document, @NotNull final HighlighterIterator comment,
                                       final int offset) {
        final CharSequence text = document.getCharsSequence();
        final int start = comment.getStart();
        final int length = offset - start;
        if (length != 2 && (length != 3 || !CharArrayUtil.regionMatches(text, start, "/**"))
                || !CharArrayUtil.regionMatches(text, start, "/*") || comment.getEnd() < document.getTextLength()
                || !isBlank(document, offset, lineEnd(document, offset))) {
            return false;
        }
        // Comments nest, so the end of one further down does not have to be the end of this one.
        int depth = 0;
        for (int next = start; next < text.length(); next++) {
            if (CharArrayUtil.regionMatches(text, next, "/*")) {
                depth++;
                next++;
            } else if (CharArrayUtil.regionMatches(text, next, "*/")) {
                depth--;
                next++;
            }
        }
        return depth > 0;
    }

    /**
     * Writes the end of a block comment and an empty line in front of it.
     *
     * @param editor editor with XINI
     * @param start offset of the comment
     * @param caret offset of the caret, changed to that in the empty line
     * @return always {@link Result#Stop}, because the lines are broken already
     */
    @NotNull
    private static Result endBlock(@NotNull final Editor editor, final int start, @NotNull final Ref<Integer> caret) {
        final Document document = editor.getDocument();
        final int offset = caret.get();
        final String indent = XiniTypingContext.indentOfLine(document, start);
        final String line = "\n" + indent + (offset - start > 2 ? " * " : "");
        document.replaceString(offset, lineEnd(document, offset), line + "\n" + indent + " */");
        caret.set(offset + line.length());
        editor.getCaretModel().moveToOffset(caret.get());
        return Result.Stop;
    }

    /**
     * Continues a block comment whose lines begin with a star.
     *
     * @param document text
     * @param start offset of the comment
     * @param offset offset of the caret
     * @param advance number of characters the caret moves on after the line break
     * @return {@link Result#Continue} when the line has no star or the caret stands before it
     */
    @NotNull
    private static Result continueBlock(@NotNull final Document document, final int start, final int offset,
                                        @NotNull final Ref<Integer> advance) {
        final CharSequence text = document.getCharsSequence();
        final int star = CharArrayUtil.shiftForward(text,
                document.getLineStartOffset(document.getLineNumber(offset)), XiniTypingContext.BLANKS);
        if (star <= start || star >= offset || !CharArrayUtil.regionMatches(text, star, STAR)
                || CharArrayUtil.regionMatches(text, star, "*/")) {
            return Result.Continue;
        }
        return next(document, STAR, offset, advance);
    }

    /**
     * Writes the beginning of the next line and drops the blanks that would follow it.
     *
     * @param document text
     * @param prefix beginning of the comment line
     * @param offset offset of the caret
     * @param advance number of characters the caret moves on after the line break
     * @return the request to break the line and to indent it
     */
    @NotNull
    private static Result next(@NotNull final Document document, @NotNull final String prefix, final int offset,
                               @NotNull final Ref<Integer> advance) {
        final int text = CharArrayUtil.shiftForward(document.getCharsSequence(), offset, lineEnd(document, offset),
                XiniTypingContext.BLANKS);
        document.replaceString(offset, text, prefix + " ");
        advance.set(prefix.length() + 1);
        return Result.DefaultForceIndent;
    }

    /**
     * Reports whether a part of a line has no text.
     *
     * @param document text
     * @param start offset of the part
     * @param end offset behind the part
     * @return {@code true} when it has only blanks
     */
    private static boolean isBlank(@NotNull final Document document, final int start, final int end) {
        return CharArrayUtil.shiftForward(document.getCharsSequence(), start, end, XiniTypingContext.BLANKS) >= end;
    }

    /**
     * Returns the end of a line.
     *
     * @param document text
     * @param offset offset in the line
     * @return the offset of its line break or of the end of the text
     */
    private static int lineEnd(@NotNull final Document document, final int offset) {
        return document.getLineEndOffset(document.getLineNumber(offset));
    }
}
