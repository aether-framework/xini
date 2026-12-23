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

import com.intellij.extapi.psi.ASTWrapperPsiElement;
import com.intellij.lang.ASTNode;
import com.intellij.lang.ParserDefinition;
import com.intellij.lang.PsiBuilder;
import com.intellij.lang.PsiParser;
import com.intellij.lexer.Lexer;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.IFileElementType;
import com.intellij.psi.tree.TokenSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Tells the platform how the tree of a XINI file is made and what its elements are.
 *
 * <p>A file is parsed by its {@linkplain #getFileNodeType() element type}, which knows its name. The lexer and the
 * parser of this class serve callers that bring only a text; they read it as a {@code .xini} file.
 *
 * <p>A syntax error is an element like any other. The language server reports it, and the platform would report its own
 * kind of error element a second time.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniParserDefinition implements ParserDefinition {

    /**
     * Name of a text without a file.
     */
    @NotNull
    private static final String NAME = "x.xini";

    /**
     * Creates the extension-point implementation.
     */
    public XiniParserDefinition() {
    }

    /**
     * Parses a text without a file.
     *
     * @param text complete text
     * @return the root of the tree
     */
    @NotNull
    private static SyntaxNode parse(@NotNull final CharSequence text) {
        return XiniTreeSource.parse(text, NAME, false, ProgressManager::checkCanceled);
    }

    /**
     * Creates a lexer for a complete text without a file.
     *
     * @param project project of the caller, not used
     * @return a new lexer
     */
    @Override
    @NotNull
    public Lexer createLexer(@Nullable final Project project) {
        return new XiniTreeLexer((@NotNull final CharSequence text) -> XiniTreeTokens.of(parse(text)));
    }

    /**
     * Creates a parser for a complete text without a file, split by the lexer of this class.
     *
     * @param project project of the caller, not used
     * @return a new parser
     */
    @Override
    @NotNull
    public PsiParser createParser(@Nullable final Project project) {
        return (@NotNull final IElementType type, @NotNull final PsiBuilder builder) -> {
            final SyntaxNode root = parse(builder.getOriginalText());
            return XiniPsiTree.build(builder, root, XiniTreeTokens.of(root), type);
        };
    }

    /**
     * Returns the type that parses a file.
     *
     * @return the same type on every call
     */
    @Override
    @NotNull
    public IFileElementType getFileNodeType() {
        return XiniFileElementType.INSTANCE;
    }

    /**
     * Returns the types of the characters that mean nothing.
     *
     * @return {@link XiniElementTypes#WHITE_SPACE}
     */
    @Override
    @NotNull
    public TokenSet getWhitespaceTokens() {
        return XiniElementTypes.WHITE_SPACE;
    }

    /**
     * Returns the types of the comments, which are also what the platform checks for spelling mistakes.
     *
     * @return {@link XiniElementTypes#COMMENTS}
     */
    @Override
    @NotNull
    public TokenSet getCommentTokens() {
        return XiniElementTypes.COMMENTS;
    }

    /**
     * Returns no type of a string: the platform would check such texts for spelling mistakes.
     *
     * @return the empty set
     */
    @Override
    @NotNull
    public TokenSet getStringLiteralElements() {
        return TokenSet.EMPTY;
    }

    /**
     * Creates the element of a node.
     *
     * @param node node with children, or an empty one
     * @return an element without a name and without references
     */
    @Override
    @NotNull
    public PsiElement createElement(@NotNull final ASTNode node) {
        return new ASTWrapperPsiElement(node);
    }

    /**
     * Creates the element of a file.
     *
     * @param provider text of the file
     * @return a new file element
     */
    @Override
    @NotNull
    public PsiFile createFile(@NotNull final FileViewProvider provider) {
        return new XiniPsiFile(provider);
    }
}
