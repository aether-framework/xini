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

package de.splatgames.aether.xini.intellij;

import com.intellij.lang.ASTNode;
import com.intellij.lang.folding.FoldingBuilderEx;
import com.intellij.lang.folding.FoldingDescriptor;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Folds the parts of a library text that its index names.
 *
 * <p>A file of a project gets no part from here: {@code XiniFolding} finds those in its tree.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLibraryIndex
 */
public final class XiniLibraryFolding extends FoldingBuilderEx implements DumbAware {

    /**
     * Creates the extension-point implementation.
     */
    public XiniLibraryFolding() {
    }

    /**
     * Reports whether the parts of a file come from here.
     *
     * @param file file in an editor
     * @param text text of the editor
     * @return {@code true} for a library text whose index fits the text
     */
    public static boolean serves(@NotNull final PsiFile file, @NotNull final CharSequence text) {
        final XiniLibraryIndex index = XiniLibraryIndex.of(file);
        return index != null && index.matches(text);
    }

    /**
     * Returns the foldable parts of a library text.
     *
     * @param root root element of the file
     * @param document document of the editor
     * @param quick whether only a quick pass is wanted; the index is as quick either way
     * @return the parts, empty for every other file
     */
    @Override
    public @NotNull FoldingDescriptor @NotNull [] buildFoldRegions(@NotNull final PsiElement root,
                                                                  @NotNull final Document document,
                                                                  final boolean quick) {
        final PsiFile file = root.getContainingFile();
        final XiniLibraryIndex index = file == null ? null : XiniLibraryIndex.of(file);
        if (index == null || !index.matches(document.getImmutableCharSequence())) {
            return FoldingDescriptor.EMPTY_ARRAY;
        }
        final List<XiniLibraryIndex.Fold> folds = index.folds();
        final FoldingDescriptor[] descriptors = new FoldingDescriptor[folds.size()];
        for (int position = 0; position < descriptors.length; position++) {
            final XiniLibraryIndex.Fold fold = folds.get(position);
            descriptors[position] = new FoldingDescriptor(root.getNode(), new TextRange(fold.start(), fold.end()),
                    null, placeholder(document.getImmutableCharSequence(), fold.start(), fold.end()));
        }
        return descriptors;
    }

    /**
     * Returns the text shown in place of a folded part when the descriptor names none.
     *
     * @param node node of the file
     * @return three dots
     */
    @Override
    @NotNull
    public String getPlaceholderText(@NotNull final ASTNode node) {
        return "...";
    }

    /**
     * Builds the text that stays visible when a part is folded: the first line of the declaration without its
     * documentation comment. A line that opens a block ends in {@code { ... }}.
     *
     * @param text complete text of the file
     * @param start offset of the first character of the part
     * @param end offset after the last character of the part
     * @return the placeholder, three dots when the part has no line to show
     */
    @NotNull
    static String placeholder(@NotNull final CharSequence text, final int start, final int end) {
        final int limit = Math.min(end, text.length());
        int position = Math.max(start, 0);
        while (position < limit) {
            int stop = position;
            while (stop < limit && text.charAt(stop) != '\n' && text.charAt(stop) != '\r') {
                stop++;
            }
            final String line = text.subSequence(position, stop).toString().strip();
            if (!line.isEmpty() && !line.startsWith("//")) {
                return line.endsWith("{") ? line + " ... }" : line;
            }
            position = stop + 1;
        }
        return "...";
    }

    /**
     * Leaves every part open when a text is opened.
     *
     * @param node node of the file
     * @return {@code false}
     */
    @Override
    public boolean isCollapsedByDefault(@NotNull final ASTNode node) {
        return false;
    }
}
