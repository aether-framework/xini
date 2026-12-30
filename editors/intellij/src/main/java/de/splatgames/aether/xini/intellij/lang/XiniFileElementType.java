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

import com.intellij.lang.ASTNode;
import com.intellij.lang.PsiBuilder;
import com.intellij.lang.PsiBuilderFactory;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IFileElementType;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.intellij.XiniLibrary;
import org.jetbrains.annotations.NotNull;

/**
 * The type of a XINI file in the platform's tree, which parses the text of the file.
 *
 * <p>One run of the parser gives both the tokens and the nodes. The parser's tree is garbage as soon as the platform's
 * tree exists.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniFileElementType extends IFileElementType {

    /**
     * The only instance.
     */
    @NotNull
    static final XiniFileElementType INSTANCE = new XiniFileElementType();

    /**
     * Registers the type.
     */
    private XiniFileElementType() {
        super("XINI_FILE", XiniPsiLanguage.INSTANCE);
    }

    /**
     * Parses the text of a file.
     *
     * @param chameleon element that has the text and no children yet
     * @param psi file the text belongs to, or a copy of it
     * @return the first child of the file
     */
    @Override
    @NotNull
    protected ASTNode doParseContents(@NotNull final ASTNode chameleon, @NotNull final PsiElement psi) {
        final PsiFile file = psi.getContainingFile().getOriginalFile();
        final CharSequence text = chameleon.getChars();
        final SyntaxNode root = XiniTreeSource.parse(text, file.getName(),
                XiniLibrary.address(file.getViewProvider().getVirtualFile()) != null, ProgressManager::checkCanceled);
        final XiniTreeTokens tokens = XiniTreeTokens.of(root);
        final PsiBuilder builder = PsiBuilderFactory.getInstance().createBuilder(psi.getProject(), chameleon,
                new XiniTreeLexer((@NotNull final CharSequence whole) -> tokens), this.getLanguage(), text);
        return XiniPsiTree.build(builder, root, tokens, this).getFirstChildNode();
    }
}
