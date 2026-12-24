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

package de.splatgames.aether.xini.intellij.usages;

import com.intellij.lang.ASTNode;
import com.intellij.model.psi.PsiSymbolDeclaration;
import com.intellij.model.psi.PsiSymbolDeclarationProvider;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.XiniLibrary;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.intellij.moving.XiniNodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;

/**
 * Tells the platform which names of a XINI file are declared where they stand.
 *
 * <p>Go to Declaration on such a name then shows its uses. Where the language server knows a place to go to, as for a
 * key that overrides another one, that place wins. The texts of the XINI library are left out, because the server does
 * not search them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniDeclarations implements PsiSymbolDeclarationProvider {

    /**
     * Creates the extension-point implementation.
     */
    public XiniDeclarations() {
    }

    /**
     * Returns the declaration that an element names.
     *
     * @param element element of any file
     * @param offset offset in the element, or a negative number for all declarations in it
     * @return one declaration, or none when the element is no declared name
     */
    @Override
    @NotNull
    public Collection<? extends PsiSymbolDeclaration> getDeclarations(@NotNull final PsiElement element,
                                                                      final int offset) {
        final ASTNode node = element instanceof PsiFile ? null : element.getNode();
        if (node == null || node.getTextLength() == 0 || !isDeclaredName(node)
                || !(element.getContainingFile() instanceof final XiniPsiFile file)) {
            return List.of();
        }
        final VirtualFile shown = file.getOriginalFile().getVirtualFile();
        if (shown == null || XiniLibrary.address(shown) != null) {
            return List.of();
        }
        return List.of(new Declaration(element,
                new XiniDeclaredName(file, element.getTextRange(), Math.max(0, offset))));
    }

    /**
     * Reports whether a node is the name of the declaration around it.
     *
     * @param node node of any kind
     * @return {@code true} for a declared name, {@code false} for a use and for everything else
     */
    private static boolean isDeclaredName(@NotNull final ASTNode node) {
        final XiniKind kind = XiniNodes.kindOf(node);
        final ASTNode parent = node.getTreeParent();
        final XiniKind around = parent == null ? null : XiniNodes.kindOf(parent);
        if (kind == null || around == null) {
            return false;
        }
        if (around == XiniKind.DEFINE_DIRECTIVE) {
            // The parser takes any one word as the name of a symbol, also a word of the language.
            return !XiniNodes.isBlank(node) && !XiniNodes.isComment(node) && node != parent.getFirstChildNode()
                    && previousWord(node) == parent.getFirstChildNode();
        }
        return switch (kind) {
            case KEY_PATH, KEY_TEXT -> around == XiniKind.ENTRY;
            case SECTION_PATH, SECTION_TEXT -> around == XiniKind.SECTION_HEADER;
            case IDENT -> declares(parent, around) && XiniNodes.child(parent, XiniKind.IDENT) == node;
            default -> false;
        };
    }

    /**
     * Returns the node in front of another one, blanks aside.
     *
     * @param node a node
     * @return the node, or {@code null} for the first one
     */
    @Nullable
    private static ASTNode previousWord(@NotNull final ASTNode node) {
        ASTNode previous = node.getTreePrev();
        while (previous != null && XiniNodes.isBlank(previous)) {
            previous = previous.getTreePrev();
        }
        return previous;
    }

    /**
     * Reports whether the first word in a node is a name that the node declares.
     *
     * @param node node around the word
     * @param kind kind of the node
     * @return whether it is
     */
    private static boolean declares(@NotNull final ASTNode node, @NotNull final XiniKind kind) {
        return switch (kind) {
            case FN_ITEM, FN_DECL, EXTERN_FN_DECL, CHECK_ITEM, UNIT_DECLARATION, UNIT_ENTRY, STRUCT_DECL, ENUM_DECL,
                    VARIANT, FIELD_DECL, CONST_DECL, TYPE_ALIAS_DECL, EXTERN_CAPABILITY_DECL, PARAM, TYPE_PARAM,
                    BINDING_PATTERN -> true;
            // In `Point { x }` the field name is also the name of the new variable.
            case FIELD_PATTERN -> XiniNodes.child(node, XiniKind.COLON) == null;
            default -> false;
        };
    }

    /**
     * A declared name in the tree.
     *
     * @param getDeclaringElement element that is the name
     * @param getSymbol what the name stands for
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Declaration(@NotNull PsiElement getDeclaringElement, @NotNull XiniDeclaredName getSymbol)
            implements PsiSymbolDeclaration {

        /**
         * Returns the range of the name.
         *
         * @return the whole element
         */
        @Override
        @NotNull
        public TextRange getRangeInDeclaringElement() {
            return TextRange.from(0, this.getDeclaringElement.getTextLength());
        }
    }
}
