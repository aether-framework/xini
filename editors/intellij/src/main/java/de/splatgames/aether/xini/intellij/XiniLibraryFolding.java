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
 * <p>The platform joins all folding builders of plain text, so a file of a project keeps the parts the language server
 * names and gets none from here.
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
            descriptors[position] = new FoldingDescriptor(root.getNode(), new TextRange(fold.start(), fold.end()));
        }
        return descriptors;
    }

    /**
     * Returns the text shown in place of a folded part.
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
