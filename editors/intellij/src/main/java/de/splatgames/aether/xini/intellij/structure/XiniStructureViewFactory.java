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

import com.intellij.ide.structureView.StructureViewBuilder;
import com.intellij.ide.structureView.StructureViewModel;
import com.intellij.ide.structureView.TreeBasedStructureViewBuilder;
import com.intellij.lang.PsiStructureViewFactory;
import com.intellij.openapi.editor.Editor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Creates the structure view of XINI files from their tree.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniStructureViewFactory implements PsiStructureViewFactory {

    /**
     * Creates the extension-point implementation.
     */
    public XiniStructureViewFactory() {
    }

    /**
     * Returns the builder for a file.
     *
     * @param file file to show
     * @return a builder that shows the declarations without an entry for the file itself
     */
    @Override
    @NotNull
    public StructureViewBuilder getStructureViewBuilder(@NotNull final PsiFile file) {
        return new Builder(file);
    }

    /**
     * Creates the model when a view opens.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Builder extends TreeBasedStructureViewBuilder {

        /**
         * File to show.
         */
        @NotNull
        private final PsiFile file;

        /**
         * Creates the builder of a file.
         *
         * @param file file to show
         */
        private Builder(@NotNull final PsiFile file) {
            this.file = file;
        }

        /**
         * Creates the model of a view.
         *
         * @param editor editor whose caret the view follows, or {@code null}
         * @return a new model
         */
        @Override
        @NotNull
        public StructureViewModel createStructureViewModel(@Nullable final Editor editor) {
            return new XiniStructureViewModel(this.file, editor);
        }

        /**
         * Leaves the entry of the file out, because the tab of the editor already names it.
         *
         * @return {@code false}
         */
        @Override
        public boolean isRootNodeShown() {
            return false;
        }
    }
}
