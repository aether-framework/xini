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

import com.intellij.markdown.utils.doc.DocMarkdownToHtmlConverter;
import com.intellij.model.Pointer;
import com.intellij.openapi.project.Project;
import com.intellij.platform.backend.documentation.DocumentationResult;
import com.intellij.platform.backend.documentation.DocumentationTarget;
import com.intellij.platform.backend.documentation.DocumentationTargetProvider;
import com.intellij.platform.backend.presentation.TargetPresentation;
import com.intellij.pom.Navigatable;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Shows the documentation of the names in a library text, with the texts of its index.
 *
 * <p>The texts are the ones the language server sends for the same name in a file of the project. Every other file gets
 * no documentation here.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLibraryIndex
 */
public final class XiniLibraryDocumentation implements DocumentationTargetProvider {

    /**
     * Creates the extension-point implementation.
     */
    public XiniLibraryDocumentation() {
    }

    /**
     * Returns the documentation at an offset of a file.
     *
     * @param file file of the editor
     * @param offset offset of the caret or the mouse
     * @return one target for a documented name of a library text, otherwise an empty list
     */
    @Override
    @NotNull
    public @Unmodifiable List<? extends DocumentationTarget> documentationTargets(@NotNull final PsiFile file,
                                                                                 final int offset) {
        final XiniLibraryIndex index = XiniLibraryIndex.of(file);
        final XiniLibraryIndex.Hover hover = index == null ? null : index.hoverAt(offset);
        if (hover == null) {
            return List.of();
        }
        final String name = file.getViewProvider().getContents().subSequence(hover.start(), hover.end()).toString();
        return List.of(new Target(file.getProject(), name, hover.markdown(), null));
    }

    /**
     * The documentation of one name.
     *
     * @param project project of the editor
     * @param name documented name
     * @param markdown documentation in Markdown
     * @param navigatable place of the declaration in its text, or {@code null} when the target offers no jump
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Target(@NotNull Project project, @NotNull String name, @NotNull String markdown,
                  @Nullable Navigatable navigatable) implements DocumentationTarget {

        /**
         * Returns a pointer to this target, which holds no element of the file and so stays valid.
         *
         * @return a pointer to the same target
         */
        @Override
        @NotNull
        public Pointer<? extends DocumentationTarget> createPointer() {
            return Pointer.hardPointer(this);
        }

        /**
         * Returns the documented name as the title of the popup.
         *
         * @return the presentation
         */
        @Override
        @NotNull
        public TargetPresentation computePresentation() {
            return TargetPresentation.builder(this.name).icon(XiniFileType.INSTANCE.getIcon()).presentation();
        }

        /**
         * Returns the place to jump to.
         *
         * @return the place of the declaration, or {@code null} for none
         */
        @Override
        @Nullable
        public Navigatable getNavigatable() {
            return this.navigatable;
        }

        /**
         * Converts the documentation to the form the IDE shows.
         *
         * @return the documentation
         */
        @Override
        @NotNull
        public DocumentationResult computeDocumentation() {
            return DocumentationResult.documentation(
                    DocMarkdownToHtmlConverter.convert(this.project, this.markdown));
        }
    }
}
