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

import com.intellij.codeInsight.editorActions.CopyPastePreProcessor;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.RawText;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps lines that are pasted into a comment in the comment.
 *
 * <p>Each further line gets the indentation of the line of the caret and the characters of the comment there. The
 * lines keep their indentation among each other.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniPasteHandler implements CopyPastePreProcessor {

    /**
     * Creates the handler; the platform calls this.
     */
    public XiniPasteHandler() {
    }

    /**
     * Leaves copied text as it is.
     *
     * @param file file in the editor
     * @param starts offsets of the copied parts
     * @param ends offsets behind the copied parts
     * @param text the copied text
     * @return always {@code null}
     */
    @Override
    @Nullable
    public String preprocessOnCopy(@NotNull final PsiFile file, final int @NotNull [] starts,
                                   final int @NotNull [] ends, @NotNull final String text) {
        return null;
    }

    /**
     * Writes the characters of the comment in front of every further line.
     *
     * @param project project of the editor
     * @param file file in the editor
     * @param editor editor with any language
     * @param text text to paste, its lines ended by line feeds
     * @param raw the text as it was copied, or {@code null}
     * @return the text to insert
     */
    @Override
    @NotNull
    public String preprocessOnPaste(@NotNull final Project project, @NotNull final PsiFile file,
                                    @NotNull final Editor editor, @NotNull final String text,
                                    @Nullable final RawText raw) {
        final int offset = editor.getSelectionModel().getSelectionStart();
        if (!(file instanceof XiniPsiFile) || text.indexOf('\n') < 0 || offset <= 0) {
            return text;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, offset - 1);
        final String prefix = prefixOf(XiniTypingContext.kindAt(tokens));
        if (prefix == null || offset < tokens.getStart() + prefix.length()) {
            return text;
        }
        final Document document = editor.getDocument();
        final CharSequence before = document.getCharsSequence();
        final int behind = tokens.getStart() + prefix.length();
        final String blank = behind < before.length() && before.charAt(behind) == ' ' ? " " : "";
        final boolean followed = CharArrayUtil.shiftForward(before, offset, XiniTypingContext.BLANKS)
                < document.getLineEndOffset(document.getLineNumber(offset));
        return commented(text.split("\n", -1), XiniTypingContext.indentOfLine(document, offset), prefix, blank,
                followed);
    }

    /**
     * Returns the characters that a comment to the end of the line begins with.
     *
     * @param kind kind of a token, or {@code null}
     * @return the characters, or {@code null} for no such comment
     */
    @Nullable
    private static String prefixOf(@Nullable final XiniKind kind) {
        return switch (kind) {
            case SEMI_COMMENT -> ";";
            case HASH_COMMENT -> "#";
            case LINE_COMMENT -> "//";
            case DOC_LINE -> "///";
            case INNER_DOC_LINE -> "//!";
            case null, default -> null;
        };
    }

    /**
     * Joins lines into one comment.
     *
     * @param lines lines of the pasted text, at least two
     * @param indent indentation of the comment
     * @param prefix characters of the comment
     * @param blank what stands between the characters and the text
     * @param followed whether text of the comment follows the pasted one, so that an empty last line needs them too
     * @return the text to insert
     */
    @NotNull
    private static String commented(final String @NotNull [] lines, @NotNull final String indent,
                                    @NotNull final String prefix, @NotNull final String blank,
                                    final boolean followed) {
        int common = Integer.MAX_VALUE;
        for (int index = 1; index < lines.length; index++) {
            if (!lines[index].isBlank()) {
                common = Math.min(common, lines[index].length() - lines[index].stripLeading().length());
            }
        }
        final StringBuilder text = new StringBuilder(lines[0]);
        for (int index = 1; index < lines.length; index++) {
            final String line = lines[index];
            text.append('\n');
            if (line.stripLeading().startsWith(prefix)) {
                text.append(indent).append(line.stripLeading());
            } else if (!line.isBlank()) {
                text.append(indent).append(prefix).append(blank).append(line.substring(common));
            } else if (index < lines.length - 1) {
                text.append(indent).append(prefix);
            } else if (followed) {
                text.append(indent).append(prefix).append(blank);
            }
        }
        return text.toString();
    }
}
