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

import com.intellij.platform.lsp.api.customization.LspRenameSupport;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

/**
 * Lets the language server rename the name at the caret.
 *
 * <p>The platform asks a server only in files without a language of their own. XINI files have one, because the plugin
 * reads them itself, but the names and their uses are known to the server alone. {@link XiniRenameHandler} looks first
 * whether a rename can work, so the platform's own way is open only while that one hands over.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniRenameSupport extends LspRenameSupport {

    /**
     * Creates the support.
     */
    XiniRenameSupport() {
    }

    /**
     * Allows the rename while {@link XiniRenameHandler} hands over.
     *
     * @param psiFile file that the server has open
     * @return whether it does
     */
    @Override
    public boolean shouldRunRename(@NotNull final PsiFile psiFile) {
        return XiniRenameHandler.isPassing();
    }
}
