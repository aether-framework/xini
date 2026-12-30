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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.extapi.psi.PsiFileBase;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.PsiReference;
import com.intellij.psi.impl.source.resolve.reference.ReferenceProvidersRegistry;
import de.splatgames.aether.xini.intellij.XiniFileType;
import org.jetbrains.annotations.NotNull;

/**
 * A XINI file in the platform's tree.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniPsiFile extends PsiFileBase {

    /**
     * Creates the element of a file.
     *
     * @param provider text of the file
     */
    XiniPsiFile(@NotNull final FileViewProvider provider) {
        super(provider, XiniPsiLanguage.INSTANCE);
    }

    /**
     * Returns the type of all XINI files.
     *
     * @return {@link XiniFileType#INSTANCE}, also for a file with another extension
     */
    @Override
    @NotNull
    public FileType getFileType() {
        return XiniFileType.INSTANCE;
    }

    /**
     * Returns the references that extensions contribute. A library text gets its links this way; other files have none,
     * because the language server resolves their names.
     *
     * @return the contributed references
     */
    @Override
    public @NotNull PsiReference @NotNull [] getReferences() {
        return ReferenceProvidersRegistry.getReferencesFromProviders(this);
    }
}
