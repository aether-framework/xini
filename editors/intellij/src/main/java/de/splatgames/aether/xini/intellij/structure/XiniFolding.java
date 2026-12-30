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

package de.splatgames.aether.xini.intellij.structure;

import com.intellij.lang.ASTNode;
import com.intellij.lang.folding.FoldingBuilderEx;
import com.intellij.lang.folding.FoldingDescriptor;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.XiniLibraryFolding;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Folds sections, functions, lists, branches, regions and other parts of a XINI file.
 *
 * <p>A library text keeps the parts its index names; {@link XiniLibraryFolding} offers those.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniFolding extends FoldingBuilderEx implements DumbAware {

    /**
     * Creates the extension-point implementation.
     */
    public XiniFolding() {
    }

    /**
     * Returns the parts of a file that fold.
     *
     * @param root root element of the file
     * @param document document of the editor
     * @param quick whether only a quick pass is wanted; one pass over the tree is quick either way
     * @return the parts, empty for a library text with an index
     */
    @Override
    public @NotNull FoldingDescriptor @NotNull [] buildFoldRegions(@NotNull final PsiElement root,
                                                                  @NotNull final Document document,
                                                                  final boolean quick) {
        final PsiFile file = root.getContainingFile();
        if (file == null || XiniLibraryFolding.serves(file, document.getImmutableCharSequence())) {
            return FoldingDescriptor.EMPTY_ARRAY;
        }
        final List<XiniFolds.Fold> folds = XiniFolds.of(file, document.getImmutableCharSequence());
        final FoldingDescriptor[] descriptors = new FoldingDescriptor[folds.size()];
        for (int position = 0; position < descriptors.length; position++) {
            final XiniFolds.Fold fold = folds.get(position);
            descriptors[position] = new FoldingDescriptor(fold.element().getNode(),
                    new TextRange(fold.start(), fold.end()), null, fold.placeholder());
        }
        return descriptors;
    }

    /**
     * Returns the text shown in place of a folded part when the descriptor names none.
     *
     * @param node node of the part
     * @return three dots
     */
    @Override
    @NotNull
    public String getPlaceholderText(@NotNull final ASTNode node) {
        return "...";
    }

    /**
     * Leaves every part open when a file is opened.
     *
     * @param node node of the part
     * @return {@code false}
     */
    @Override
    public boolean isCollapsedByDefault(@NotNull final ASTNode node) {
        return false;
    }
}
