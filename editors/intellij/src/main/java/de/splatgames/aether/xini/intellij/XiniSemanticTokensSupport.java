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

import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.platform.lsp.api.customization.LspSemanticTokensSupport;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Advertises the XINI token type {@code unit} and colours XINI's semantic tokens with XINI's own colour-scheme
 * entries.
 *
 * <p>The platform support maps token types straight to the language defaults, and leaves several types the XINI
 * server sends, such as {@code namespace}, {@code macro}, {@code modifier} and {@code decorator}, uncoloured. This
 * support maps every type the server sends to an entry of {@link XiniColors}, which inherits the colour of the
 * matching Java element. A type without such an entry keeps the platform colour, with {@code unit} still mapped to a
 * static {@code enumMember}.
 *
 * <p>The platform asks a server for semantic tokens only in plain-text and TextMate files, because it expects a
 * language of its own to colour its files itself. XINI leaves the colours to the server, so its files are asked too.
 *
 * <p>Instances hold no state and are safe for the platform's concurrent highlighting passes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniTokenTypes
 * @see XiniColors
 * @see XiniLspCustomization
 */
final class XiniSemanticTokensSupport extends LspSemanticTokensSupport {

    /**
     * Creates the semantic-token support of the XINI client.
     */
    XiniSemanticTokensSupport() {
    }

    /**
     * Reports whether the server colours a file.
     *
     * @param file file in an editor
     * @return {@code true} for a file of the XINI language, otherwise the platform's answer
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Override
    public boolean shouldAskServerForSemanticTokens(@NotNull final PsiFile file) {
        return file.getLanguage() == XiniPsiLanguage.INSTANCE || super.shouldAskServerForSemanticTokens(file);
    }

    /**
     * Returns the platform's token types followed by {@code unit}, for the client capabilities.
     *
     * @return an unmodifiable list of the advertised token types
     */
    @Override
    @NotNull
    public List<String> getTokenTypes() {
        return XiniTokenTypes.withCustomTypes(super.getTokenTypes());
    }

    /**
     * Returns the colour of a token: its XINI entry, or the platform's colour when it has none.
     *
     * @param tokenType token type from the server's legend
     * @param modifiers token modifiers from the server's legend
     * @return the XINI entry of the token, otherwise the attributes key the platform assigns to the type, with
     *         {@code unit} mapped to {@code enumMember} and {@code static}, or {@code null} when it assigns none
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    @Nullable
    public TextAttributesKey getTextAttributesKey(@NotNull final String tokenType,
                                                  @NotNull final List<String> modifiers) {
        final TextAttributesKey xini = XiniColors.forToken(tokenType, modifiers);
        if (xini != null) {
            return xini;
        }
        return super.getTextAttributesKey(XiniTokenTypes.colourType(tokenType),
                XiniTokenTypes.colourModifiers(tokenType, modifiers));
    }
}
