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

import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegateAdapter;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.actionSystem.EditorActionHandler;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.util.Ref;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Set;

/**
 * Splits a string of a script into two that are joined with {@code +} when Enter is pressed inside it.
 *
 * <p>A string ends at the end of its line, so a plain line break would leave two broken ones. In a value there is no
 * operator that could join them, and a text block goes over several lines anyway.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniEnterInString extends EnterHandlerDelegateAdapter {

    /**
     * Declarations that name a type before their value.
     */
    @NotNull
    private static final Set<XiniKind> DECLARATIONS = EnumSet.of(XiniKind.LET_STMT, XiniKind.CONST_DECL);

    /**
     * Creates the handler; the platform calls this.
     */
    public XiniEnterInString() {
    }

    /**
     * Ends the string before the caret and begins another one behind it.
     *
     * @param file file in the editor
     * @param editor editor with any language
     * @param caret offset of the caret, changed when it stands in an escape
     * @param advance number of characters the caret moves on after the line break
     * @param context data of the action
     * @param original the platform's own Enter, or {@code null}
     * @return {@link Result#DefaultForceIndent} when the string was split, otherwise {@link Result#Continue}
     */
    @Override
    @NotNull
    public Result preprocessEnter(@NotNull final PsiFile file, @NotNull final Editor editor,
                                  @NotNull final Ref<Integer> caret, @NotNull final Ref<Integer> advance,
                                  @NotNull final DataContext context, @Nullable final EditorActionHandler original) {
        final Document document = editor.getDocument();
        final int offset = caret.get();
        if (!(file instanceof XiniPsiFile) || offset <= 0 || offset >= document.getTextLength()) {
            return Result.Continue;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, offset);
        final XiniKind kind = XiniTypingContext.kindAt(tokens);
        final boolean template = kind == XiniKind.TEMPLATE_START || kind == XiniKind.TEMPLATE_TEXT
                || kind == XiniKind.TEMPLATE_END;
        if (kind != XiniKind.STRING && !template) {
            return Result.Continue;
        }
        final int piece = tokens.getStart();
        final int first = template ? edge(editor, piece, false) : piece;
        final int end = template ? edge(editor, piece, true) : tokens.getEnd();
        final CharSequence text = document.getImmutableCharSequence();
        if (first < 0 || offset <= first || offset >= end || text.charAt(first) != '"' || text.charAt(end - 1) != '"'
                || CharArrayUtil.regionMatches(text, first, "\"\"\"") || !XiniWordEnd.isInScript(editor, first)
                || !isExpression(file, document, first)) {
            return Result.Continue;
        }
        final int split = beforeEscape(text, piece == first ? first + 1 : piece, offset);
        // A call belongs to the whole text, not to its second half.
        final boolean called = isCalled(editor, end);
        if (called) {
            document.insertString(end, ")");
        }
        document.insertString(split, "\" +\"");
        if (called) {
            document.insertString(first, "(");
        }
        caret.set(split + (called ? 1 : 0) + "\" +".length());
        advance.set(1);
        return Result.DefaultForceIndent;
    }

    /**
     * Reports whether a string is an expression, so that {@code +} can stand behind it.
     *
     * @param file file in the editor
     * @param document its text
     * @param first offset of the first character of the string
     * @return {@code false} in a pattern, in an import and in the place of a type
     */
    private static boolean isExpression(@NotNull final PsiFile file, @NotNull final Document document,
                                        final int first) {
        PsiDocumentManager.getInstance(file.getProject()).commitDocument(document);
        final PsiElement token = file.findElementAt(first);
        final PsiElement parent = token == null ? null : token.getParent();
        final XiniKind kind = parent == null || parent.getNode() == null ? null
                : XiniTypingContext.kindOf(parent.getNode().getElementType());
        return (kind == XiniKind.LITERAL_EXPR || kind == XiniKind.TEMPLATE_EXPR) && !isBehindTypeColon(parent);
    }

    /**
     * Reports whether an expression stands where a declaration names its type.
     *
     * @param expression the expression, which the parser takes for the value when the type is missing
     * @return {@code true} directly behind the colon of a variable or a constant
     */
    private static boolean isBehindTypeColon(@NotNull final PsiElement expression) {
        final PsiElement owner = expression.getParent();
        if (owner == null || !DECLARATIONS.contains(XiniTypingContext.kindOf(owner.getNode().getElementType()))) {
            return false;
        }
        PsiElement above = expression.getPrevSibling();
        while (above != null && (above instanceof PsiWhiteSpace || above instanceof PsiComment
                || above.getTextLength() == 0)) {
            above = above.getPrevSibling();
        }
        return above != null && XiniTypingContext.kindOf(above.getNode().getElementType()) == XiniKind.COLON;
    }

    /**
     * Finds the beginning or the end of a string with scripts.
     *
     * @param editor editor with XINI
     * @param piece offset of one of its pieces of text
     * @param behind whether the end is asked for
     * @return the offset of its first character or behind its last one, or -1 when it has none
     */
    private static int edge(@NotNull final Editor editor, final int piece, final boolean behind) {
        final XiniKind same = behind ? XiniKind.TEMPLATE_END : XiniKind.TEMPLATE_START;
        final XiniKind other = behind ? XiniKind.TEMPLATE_START : XiniKind.TEMPLATE_END;
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, piece);
        int inner = 0;
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (kind == same && inner-- == 0) {
                return behind ? tokens.getEnd() : tokens.getStart();
            }
            if (kind == other && count > 0) {
                inner++;
            }
            if (behind) {
                tokens.advance();
            } else {
                tokens.retreat();
            }
        }
        return -1;
    }

    /**
     * Moves an offset out of an escape.
     *
     * @param text text of the editor
     * @param start offset at which a piece of the string begins
     * @param offset offset in the piece
     * @return the offset, or that of the backslash before it
     */
    private static int beforeEscape(@NotNull final CharSequence text, final int start, final int offset) {
        int next = start;
        while (next < offset) {
            final int begin = next;
            if (text.charAt(next) != '\\') {
                next++;
                continue;
            }
            next += 2;
            if (CharArrayUtil.regionMatches(text, begin, "\\u{")) {
                while (next < text.length() && text.charAt(next - 1) != '}' && text.charAt(next) != '"') {
                    next++;
                }
            }
            if (next > offset) {
                return begin;
            }
        }
        return offset;
    }

    /**
     * Reports whether a function of a value is called.
     *
     * @param editor editor with XINI
     * @param end offset behind the value
     * @return {@code true} when a dot follows
     */
    private static boolean isCalled(@NotNull final Editor editor, final int end) {
        if (end >= editor.getDocument().getTextLength()) {
            return false;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, end);
        while (!tokens.atEnd() && (XiniElementTypes.WHITE_SPACE.contains(tokens.getTokenType())
                || XiniElementTypes.COMMENTS.contains(tokens.getTokenType()))) {
            tokens.advance();
        }
        return XiniTypingContext.kindAt(tokens) == XiniKind.DOT;
    }
}
