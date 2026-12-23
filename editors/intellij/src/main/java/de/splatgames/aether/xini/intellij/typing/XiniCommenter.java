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

import com.intellij.codeInsight.generation.SelfManagingCommenter;
import com.intellij.codeInsight.generation.SelfManagingCommenterUtil;
import com.intellij.lang.Commenter;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtilCore;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Comments lines and selections in the way their place needs.
 *
 * <p>XINI has {@code ;} for data and {@code //} for scripts, and each is an error in the other. The first line of a
 * selection decides for all, so that a function is commented as a whole. Lines of a text block that begins above the
 * selection stay as they are, because there a comment would become part of the value.
 *
 * <p>This is the only class of the package that reads the tree of the file: whether a line belongs to a script cannot
 * be seen from the tokens near it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniCommenter implements SelfManagingCommenter<XiniCommentState>, Commenter {

    /**
     * Beginning of a comment in data.
     */
    private static final String DATA = ";";

    /**
     * Beginning of a comment in a script.
     */
    private static final String SCRIPT = "//";

    /**
     * Beginning of a block comment.
     */
    private static final String BLOCK_START = "/*";

    /**
     * End of a block comment.
     */
    private static final String BLOCK_END = "*/";

    /**
     * Creates the commenter; the platform calls this.
     */
    public XiniCommenter() {
    }

    /**
     * Returns no beginning of a comment, because it depends on the place. With one, the platform would write it in
     * front of pasted lines by itself, which {@link XiniPasteHandler} does.
     *
     * @return {@code null}
     */
    @Override
    @Nullable
    public String getLineCommentPrefix() {
        return null;
    }

    /**
     * Returns the beginnings of comments, which the platform needs to offer the action.
     *
     * @return the one for data and the one for a script
     */
    @Override
    @NotNull
    public List<String> getLineCommentPrefixes() {
        return List.of(DATA, SCRIPT);
    }

    /**
     * Returns the beginning of a block comment for callers that name no place.
     *
     * @return the one for a script; without any the platform would switch the action off
     */
    @Override
    @NotNull
    public String getBlockCommentPrefix() {
        return BLOCK_START;
    }

    /**
     * Returns the end of a block comment for callers that name no place.
     *
     * @return the one for a script; without any the platform would switch the action off
     */
    @Override
    @NotNull
    public String getBlockCommentSuffix() {
        return BLOCK_END;
    }

    /**
     * Returns how the beginning of a block comment is written inside one.
     *
     * @return {@code null}, because block comments nest
     */
    @Override
    @Nullable
    public String getCommentedBlockCommentPrefix() {
        return null;
    }

    /**
     * Returns how the end of a block comment is written inside one.
     *
     * @return {@code null}, because block comments nest
     */
    @Override
    @Nullable
    public String getCommentedBlockCommentSuffix() {
        return null;
    }

    /**
     * Looks at the lines of a selection, each token once.
     *
     * @param startLine number of the first line
     * @param endLine number of the last line
     * @param document text
     * @param file file with the text
     * @return what the lines are
     */
    @Override
    @NotNull
    public XiniCommentState createLineCommentingState(final int startLine, final int endLine,
                                                      @NotNull final Document document, @NotNull final PsiFile file) {
        PsiDocumentManager.getInstance(file.getProject()).commitDocument(document);
        final CharSequence text = document.getCharsSequence();
        final boolean[] commented = new boolean[endLine - startLine + 1];
        int textLines = 0;
        boolean script = false;
        PsiElement leaf = file.findElementAt(document.getLineStartOffset(startLine));
        for (int line = startLine; line <= endLine; line++) {
            final int start = document.getLineStartOffset(line);
            leaf = leafAt(leaf, start);
            if (textLines == line - startLine && isInText(leaf, start)) {
                textLines++;
                continue;
            }
            final int first = CharArrayUtil.shiftForward(text, start, XiniTypingContext.BLANKS);
            leaf = leafAt(leaf, first);
            commented[line - startLine] = isLineComment(leaf, text, first);
            if (textLines == line - startLine) {
                script = isInScript(file, leaf);
            }
        }
        return new XiniCommentState(script, startLine, textLines, commented);
    }

    /**
     * Looks at a selection that becomes a block comment or is one.
     *
     * @param start offset of the selection
     * @param end offset behind the selection, equal to its start without one
     * @param document text
     * @param file file with the text
     * @return what the selection is
     */
    @Override
    @NotNull
    public XiniCommentState createBlockCommentingState(final int start, final int end, @NotNull final Document document,
                                                       @NotNull final PsiFile file) {
        PsiDocumentManager.getInstance(file.getProject()).commitDocument(document);
        final CharSequence text = document.getCharsSequence();
        final int first = start == end ? start : CharArrayUtil.shiftForward(text, start, end, " \t\n");
        final int last = start == end ? end : CharArrayUtil.shiftBackward(text, start, end - 1, " \t\n") + 1;
        final PsiElement leaf = file.findElementAt(first);
        if (leaf != null && kindOf(leaf) == XiniKind.BLOCK_COMMENT) {
            final TextRange comment = leaf.getTextRange();
            final boolean whole = start == end ? comment.getStartOffset() < start
                    : comment.getStartOffset() == first && comment.getEndOffset() == last;
            if (whole && comment.getLength() >= BLOCK_START.length() + BLOCK_END.length()
                    && CharArrayUtil.regionMatches(text, comment.getEndOffset() - BLOCK_END.length(), BLOCK_END)) {
                return new XiniCommentState(true, comment);
            }
        }
        final PsiElement script = leaf == null ? null : scriptAround(leaf, first);
        final boolean inside = script != null && !isInText(leaf, first) && !isInString(leaf, first)
                && last <= closerOf(script);
        return new XiniCommentState(inside, null);
    }

    /**
     * Reports whether a line counts as commented.
     *
     * @param line number of the line
     * @param offset offset of its first text
     * @param document text
     * @param state what the selection is
     * @return {@code true} for a comment and for a line of a text block, which no comment can stand in
     */
    @Override
    public boolean isLineCommented(final int line, final int offset, @NotNull final Document document,
                                   @NotNull final XiniCommentState state) {
        return state.isText(line) || state.isCommented(line);
    }

    /**
     * Comments a line.
     *
     * @param line number of the line
     * @param offset offset where the comment begins
     * @param document text
     * @param state what the selection is
     */
    @Override
    public void commentLine(final int line, final int offset, @NotNull final Document document,
                            @NotNull final XiniCommentState state) {
        if (!state.isText(line)) {
            document.insertString(offset, prefix(state) + " ");
        }
    }

    /**
     * Removes the comment characters of a line and the blank behind them.
     *
     * @param line number of the line
     * @param offset offset of its first text
     * @param document text
     * @param state what the selection is
     */
    @Override
    public void uncommentLine(final int line, final int offset, @NotNull final Document document,
                              @NotNull final XiniCommentState state) {
        if (state.isText(line) || !state.isCommented(line)) {
            return;
        }
        final CharSequence text = document.getCharsSequence();
        final int start = CharArrayUtil.shiftForward(text, document.getLineStartOffset(line), XiniTypingContext.BLANKS);
        final int end = start + (CharArrayUtil.regionMatches(text, start, SCRIPT) ? SCRIPT.length() : DATA.length());
        document.deleteString(start, CharArrayUtil.regionMatches(text, end, " ") ? end + 1 : end);
    }

    /**
     * Returns the beginning of a comment on a line.
     *
     * @param line number of the line
     * @param document text
     * @param state what the selection is
     * @return the characters for data or for a script
     */
    @Override
    @NotNull
    public String getCommentPrefix(final int line, @NotNull final Document document,
                                   @NotNull final XiniCommentState state) {
        return prefix(state);
    }

    /**
     * Returns the block comment to remove.
     *
     * @param start offset of the selection
     * @param end offset behind the selection
     * @param document text
     * @param state what the selection is
     * @return the comment around the caret or the whole selection, or {@code null}
     */
    @Override
    @Nullable
    public TextRange getBlockCommentRange(final int start, final int end, @NotNull final Document document,
                                          @NotNull final XiniCommentState state) {
        return state.blockComment();
    }

    /**
     * Returns the beginning of a block comment.
     *
     * @param start offset of the selection
     * @param document text
     * @param state what the selection is
     * @return the characters, or {@code null} in data, where the action does nothing
     */
    @Override
    @Nullable
    public String getBlockCommentPrefix(final int start, @NotNull final Document document,
                                        @NotNull final XiniCommentState state) {
        return state.inScript() ? BLOCK_START : null;
    }

    /**
     * Returns the end of a block comment.
     *
     * @param end offset behind the selection
     * @param document text
     * @param state what the selection is
     * @return the characters, or {@code null} in data, where the action does nothing
     */
    @Override
    @Nullable
    public String getBlockCommentSuffix(final int end, @NotNull final Document document,
                                        @NotNull final XiniCommentState state) {
        return state.inScript() ? BLOCK_END : null;
    }

    /**
     * Removes the characters around a block comment.
     *
     * @param start offset of the comment
     * @param end offset behind the comment
     * @param document text
     * @param state what the selection is
     */
    @Override
    public void uncommentBlockComment(final int start, final int end, @NotNull final Document document,
                                      @NotNull final XiniCommentState state) {
        SelfManagingCommenterUtil.uncommentBlockComment(start, end, document, BLOCK_START, BLOCK_END);
    }

    /**
     * Puts a selection into a block comment.
     *
     * @param start offset of the selection
     * @param end offset behind the selection
     * @param document text
     * @param state what the selection is
     * @return the range of the comment
     */
    @Override
    @NotNull
    public TextRange insertBlockComment(final int start, final int end, @NotNull final Document document,
                                        @NotNull final XiniCommentState state) {
        return SelfManagingCommenterUtil.insertBlockComment(start, end, document, BLOCK_START, BLOCK_END);
    }

    /**
     * Returns the beginning of a comment.
     *
     * @param state what the selection is
     * @return the characters for data or for a script
     */
    @NotNull
    private static String prefix(@NotNull final XiniCommentState state) {
        return state.inScript() ? SCRIPT : DATA;
    }

    /**
     * Returns the kind of a token.
     *
     * @param leaf token of the tree
     * @return its kind, or {@code null} for white space
     */
    @Nullable
    private static XiniKind kindOf(@NotNull final PsiElement leaf) {
        return XiniTypingContext.kindOf(PsiUtilCore.getElementType(leaf));
    }

    /**
     * Goes on to the token at an offset.
     *
     * @param from token at or before the offset, or {@code null} at the end of the file
     * @param offset offset in the file
     * @return the token, or {@code null} at the end of the file
     */
    @Nullable
    private static PsiElement leafAt(@Nullable final PsiElement from, final int offset) {
        PsiElement leaf = from;
        while (leaf != null && leaf.getTextRange().getEndOffset() <= offset) {
            leaf = PsiTreeUtil.nextLeaf(leaf);
        }
        return leaf;
    }

    /**
     * Reports whether a line begins inside a text block.
     *
     * @param leaf token at the start of the line, or {@code null}
     * @param offset offset of the start of the line
     * @return {@code true} when the block began above
     */
    private static boolean isInText(@Nullable final PsiElement leaf, final int offset) {
        if (leaf == null) {
            return false;
        }
        return switch (kindOf(leaf)) {
            case TEXT_BLOCK, RAW_TEXT_BLOCK, TEMPLATE_TEXT -> leaf.getTextRange().getStartOffset() < offset;
            case INTERPOLATION_OPEN, TEMPLATE_END -> true;
            case null, default -> false;
        };
    }

    /**
     * Reports whether an offset stands inside a string.
     *
     * @param leaf token at the offset
     * @param offset offset in the file
     * @return {@code true} behind the first character of the string
     */
    private static boolean isInString(@NotNull final PsiElement leaf, final int offset) {
        return switch (kindOf(leaf)) {
            case TEMPLATE_TEXT -> true;
            case STRING, RAW_STRING, TEMPLATE_START -> leaf.getTextRange().getStartOffset() < offset;
            case null, default -> false;
        };
    }

    /**
     * Reports whether a comment to the end of the line begins at an offset.
     *
     * <p>Inside a block comment such a comment is no token of its own, and the characters alone decide, so that a line
     * commented there loses its comment again.
     *
     * @param leaf token at the offset, or {@code null}
     * @param text text of the file
     * @param offset offset of the first text of a line
     * @return {@code true} for an ordinary comment, {@code false} for a documentation comment and a directive
     */
    private static boolean isLineComment(@Nullable final PsiElement leaf, @NotNull final CharSequence text,
                                         final int offset) {
        if (leaf == null) {
            return false;
        }
        final XiniKind kind = kindOf(leaf);
        final boolean begins = leaf.getTextRange().getStartOffset() == offset;
        if (!begins && kind != XiniKind.BLOCK_COMMENT && kind != XiniKind.DOC_COMMENT) {
            return false;
        }
        return switch (kind) {
            case SEMI_COMMENT, HASH_COMMENT -> true;
            // A library file is read without documentation comments, so they are ordinary ones in its tree.
            case LINE_COMMENT -> isOrdinary(text, offset);
            case BLOCK_COMMENT, DOC_COMMENT -> !begins && isOrdinary(text, offset);
            case null, default -> false;
        };
    }

    /**
     * Reports whether the characters of an ordinary comment of a script stand at an offset.
     *
     * @param text text of the file
     * @param offset offset in the text
     * @return {@code true} for {@code //} that begins no documentation comment
     */
    private static boolean isOrdinary(@NotNull final CharSequence text, final int offset) {
        return CharArrayUtil.regionMatches(text, offset, SCRIPT) && !CharArrayUtil.regionMatches(text, offset, "///")
                && !CharArrayUtil.regionMatches(text, offset, "//!");
    }

    /**
     * Reports whether a line belongs to a script.
     *
     * @param file file with the line
     * @param first token at the first text of the line, white space for an empty line, or {@code null} at the end
     * @return {@code true} when the first text from there on, or without one the end of the file, stands in a script
     */
    private static boolean isInScript(@NotNull final PsiFile file, @Nullable final PsiElement first) {
        PsiElement leaf = first;
        while (leaf instanceof PsiWhiteSpace) {
            leaf = PsiTreeUtil.nextLeaf(leaf);
        }
        if (leaf != null) {
            return scriptAround(leaf, leaf.getTextRange().getStartOffset()) != null;
        }
        // Only a script without its closing bracket goes on behind the last token.
        leaf = PsiTreeUtil.getDeepestLast(file);
        while (leaf instanceof PsiWhiteSpace) {
            leaf = PsiTreeUtil.prevLeaf(leaf);
        }
        final PsiElement script = leaf == null ? null : scriptAround(leaf, file.getTextLength());
        return script != null && closerOf(script) > script.getTextRange().getEndOffset();
    }

    /**
     * Finds the script around a token.
     *
     * @param leaf token of the tree
     * @param offset offset at or behind the token
     * @return the innermost item or value with a script that is open before the offset, or {@code null}
     */
    @Nullable
    private static PsiElement scriptAround(@NotNull final PsiElement leaf, final int offset) {
        for (PsiElement element = leaf.getParent(); element != null && !(element instanceof PsiFile);
             element = element.getParent()) {
            final XiniKind kind = kindOf(element);
            if (kind == XiniKind.COMPUTED_VALUE || kind == XiniKind.SCRIPT_BLOCK || kind == XiniKind.FN_ITEM
                    || kind == XiniKind.CHECK_ITEM) {
                final int opener = openerOf(element, kind == XiniKind.CHECK_ITEM);
                if (opener >= 0 && opener < offset) {
                    return element;
                }
            }
        }
        return null;
    }

    /**
     * Finds where the script of an item begins.
     *
     * @param item item or value with a script
     * @param check whether the item is a check, whose script has no brackets
     * @return the offset of the first bracket, or of the equals sign of a check, or -1 without any
     */
    private static int openerOf(@NotNull final PsiElement item, final boolean check) {
        final int end = item.getTextRange().getEndOffset();
        PsiElement leaf = PsiTreeUtil.getDeepestFirst(item);
        while (leaf != null && leaf.getTextRange().getStartOffset() < end) {
            final XiniKind kind = kindOf(leaf);
            if (check ? kind == XiniKind.EQUALS : XiniTypingContext.isOpener(kind)) {
                return leaf.getTextRange().getStartOffset();
            }
            leaf = PsiTreeUtil.nextLeaf(leaf);
        }
        return -1;
    }

    /**
     * Returns where a script ends.
     *
     * @param script item or value with a script
     * @return the offset of its closing bracket, the end of a check, or a very large number without the bracket
     */
    private static int closerOf(@NotNull final PsiElement script) {
        final int end = script.getTextRange().getEndOffset();
        if (kindOf(script) == XiniKind.CHECK_ITEM) {
            return end;
        }
        final XiniKind last = kindOf(PsiTreeUtil.getDeepestLast(script));
        return last == XiniKind.SCRIPT_CLOSE || last == XiniKind.R_BRACE ? end - 1 : Integer.MAX_VALUE;
    }
}
