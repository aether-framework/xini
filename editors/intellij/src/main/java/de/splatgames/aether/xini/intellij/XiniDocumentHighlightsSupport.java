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

import com.intellij.platform.lsp.api.customization.LspDocumentHighlightsSupport;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;

/**
 * Asks the server where the name at the caret is used, so the editor can highlight those places.
 *
 * <p>The platform asks a server only in plain-text and TextMate files, because it expects a language of its own to
 * resolve its names itself. XINI leaves names to the server, so its files are asked too.
 *
 * <p>Instances hold no state and are safe for the platform's concurrent highlighting passes.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniSemanticTokensSupport
 * @see XiniLspCustomization
 */
final class XiniDocumentHighlightsSupport extends LspDocumentHighlightsSupport {

    /**
     * Creates the support of the XINI client.
     */
    XiniDocumentHighlightsSupport() {
    }

    /**
     * Reports whether the server is asked for the places to highlight in a file.
     *
     * @param file file in an editor
     * @return {@code true} for a file of the XINI language, otherwise the platform's answer
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Override
    public boolean shouldAskServerForDocumentHighlights(@NotNull final PsiFile file) {
        return file.getLanguage() == XiniPsiLanguage.INSTANCE || super.shouldAskServerForDocumentHighlights(file);
    }
}
