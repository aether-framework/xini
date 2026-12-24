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

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.backend.documentation.DocumentationTarget;
import com.intellij.platform.backend.documentation.DocumentationTargetProvider;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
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
 * @see XiniDocumentation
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
        final VirtualFile opened = file.getOriginalFile().getVirtualFile();
        final XiniDocTarget target = opened == null || XiniLibraryIndex.of(file) == null ? null
                : XiniDocumentation.at(file.getProject(), opened, offset, false);
        return target == null ? List.of() : List.of(target);
    }
}
