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

package de.splatgames.aether.xini.intellij.formatting;

import com.intellij.application.options.CodeStyle;
import com.intellij.formatting.Block;
import com.intellij.formatting.FormattingContext;
import com.intellij.formatting.FormattingMode;
import com.intellij.formatting.FormattingModel;
import com.intellij.formatting.FormattingModelBuilder;
import com.intellij.formatting.FormattingModelProvider;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiFile;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.typing.XiniLineLayout;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Tells the platform how far lines within brackets are indented, and nothing else about the layout.
 *
 * <p>The layout of a file comes from the language server, through {@link XiniFormattingService}. The platform also has
 * actions that only indent, such as Auto-Indent Lines and End on an empty line, and these need a model of the file. For
 * a request to format, the whole file is one piece, so that the platform changes nothing by itself.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniIndentModelBuilder implements FormattingModelBuilder {

    /**
     * Characters between two pieces of the text.
     */
    @NotNull
    private static final String BLANKS = " \t\n";

    /**
     * Creates the builder; the platform calls this.
     */
    public XiniIndentModelBuilder() {
    }

    /**
     * Creates the model of a file.
     *
     * @param context the file, and what the platform wants to do
     * @return the model
     */
    @Override
    @NotNull
    public FormattingModel createModel(@NotNull final FormattingContext context) {
        final PsiFile file = context.getContainingFile();
        return FormattingModelProvider.createFormattingModelForPsiFile(file, root(context, file),
                context.getCodeStyleSettings());
    }

    /**
     * Divides a file into the lines that the platform asks about.
     *
     * @param context what the platform wants to do
     * @param file the file
     * @return one block over everything, with one block for each line that can move
     */
    @NotNull
    private static Block root(@NotNull final FormattingContext context, @NotNull final PsiFile file) {
        final Document document = file.getViewProvider().getDocument();
        if (context.getFormattingMode() != FormattingMode.ADJUST_INDENT || document == null || !file.isPhysical()
                || document.getTextLength() != file.getTextLength()) {
            return whole(file);
        }
        // The rule reads the tokens of an editor. A file that no editor shows keeps its lines.
        final Editor[] editors = EditorFactory.getInstance().getEditors(document, file.getProject());
        if (editors.length == 0) {
            return whole(file);
        }
        final int length = document.getTextLength();
        final TextRange asked = context.getFormattingRange();
        final int first = document.getLineNumber(Math.min(asked.getStartOffset(), length));
        final int last = document.getLineNumber(Math.min(asked.getEndOffset(), length));
        final int tab = CodeStyle.getIndentOptions(file).TAB_SIZE;
        final NavigableMap<Integer, String> indents = XiniLineLayout.indents(editors[0], first, last);
        if (!indents.isEmpty()) {
            return lines(document, indents, tab, 0);
        }
        final String indent = first == last ? XiniLineLayout.indentOfEmptyLine(editors[0], first) : null;
        return indent == null ? whole(file) : emptyLine(document, indent, first, tab);
    }

    /**
     * Creates the block of a file in which no line moves.
     *
     * @param file the file
     * @return one block over everything
     */
    @NotNull
    private static Block whole(@NotNull final PsiFile file) {
        return new XiniLineBlock(file.getTextRange(), 0, List.of(), 0);
    }

    /**
     * Divides a file at an empty line.
     *
     * @param document text
     * @param indent blanks that belong into the line
     * @param line number of the line
     * @param tab width of a tab
     * @return one block over everything
     */
    @NotNull
    private static Block emptyLine(@NotNull final Document document, @NotNull final String indent, final int line,
                                   final int tab) {
        final CharSequence text = document.getImmutableCharSequence();
        final NavigableMap<Integer, String> next = new TreeMap<>();
        final int code = CharArrayUtil.shiftForward(text, document.getLineStartOffset(line), BLANKS);
        if (code < text.length()) {
            final int below = document.getLineNumber(code);
            next.put(below, text.subSequence(document.getLineStartOffset(below), code).toString());
        }
        return lines(document, next, tab, width(indent, tab));
    }

    /**
     * Creates the blocks of some lines.
     *
     * @param document text
     * @param indents blanks in front of each line that can move, by its number
     * @param tab width of a tab
     * @param inserted column of a line that begins between two blocks
     * @return one block over everything
     */
    @NotNull
    private static Block lines(@NotNull final Document document, @NotNull final NavigableMap<Integer, String> indents,
                               final int tab, final int inserted) {
        final CharSequence text = document.getImmutableCharSequence();
        final List<Block> blocks = new ArrayList<>();
        int start = 0;
        int column = 0;
        for (final Map.Entry<Integer, String> indent : indents.entrySet()) {
            final int line = document.getLineStartOffset(indent.getKey());
            final int end = CharArrayUtil.shiftBackward(text, line - 1, BLANKS) + 1;
            if (end > start) {
                blocks.add(new XiniLineBlock(new TextRange(start, end), column, List.of(), 0));
            }
            start = CharArrayUtil.shiftForward(text, line, BLANKS);
            column = width(indent.getValue(), tab);
            // The platform moves all lines of a piece alike, so what follows a line that moves is a piece of its own.
            final int below = CharArrayUtil.shiftForward(text, document.getLineEndOffset(indent.getKey()), BLANKS);
            final int next = below < text.length() ? document.getLineNumber(below) : -1;
            if (next > 0 && !indents.containsKey(next)) {
                blocks.add(new XiniLineBlock(new TextRange(start, CharArrayUtil.shiftBackward(text,
                        document.getLineEndOffset(indent.getKey()) - 1, BLANKS) + 1), column, List.of(), 0));
                start = below;
                column = width(text.subSequence(document.getLineStartOffset(next), below).toString(), tab);
            }
        }
        final int end = Math.max(start, CharArrayUtil.shiftBackward(text, text.length() - 1, BLANKS) + 1);
        blocks.add(new XiniLineBlock(new TextRange(start, end), column, List.of(), 0));
        return new XiniLineBlock(new TextRange(0, end), 0, blocks, inserted);
    }

    /**
     * Returns the width of an indentation.
     *
     * @param indent blanks and tabs
     * @param tab width of a tab
     * @return the number of columns
     */
    private static int width(@NotNull final String indent, final int tab) {
        int column = 0;
        for (int index = 0; index < indent.length(); index++) {
            column += indent.charAt(index) == '\t' ? tab - column % tab : 1;
        }
        return column;
    }
}
