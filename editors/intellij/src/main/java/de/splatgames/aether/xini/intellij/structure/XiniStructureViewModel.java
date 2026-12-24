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

import com.intellij.ide.structureView.StructureViewModelBase;
import com.intellij.ide.util.treeView.smartTree.Sorter;
import com.intellij.openapi.editor.Editor;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The structure view of one XINI file, in the order of the file unless a user asks for alphabetical order.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniStructureViewModel extends StructureViewModelBase {

    /**
     * Creates the model.
     *
     * @param file file to show
     * @param editor editor whose caret the view follows, or {@code null}
     */
    XiniStructureViewModel(@NotNull final PsiFile file, @Nullable final Editor editor) {
        super(file, editor, new XiniStructureElement(file));
        this.withSorters(Sorter.ALPHA_SORTER);
    }

    /**
     * Reports whether an element is one the view can mark when the caret is in it.
     *
     * <p>The platform compares classes, but all nodes of a XINI file have the same one.
     *
     * @param element element around the caret, or {@code null}
     * @return {@code true} for a declaration of the outline
     */
    @Override
    protected boolean isSuitable(@Nullable final PsiElement element) {
        return element != null && XiniOutlineTree.isDeclaration(element);
    }
}
