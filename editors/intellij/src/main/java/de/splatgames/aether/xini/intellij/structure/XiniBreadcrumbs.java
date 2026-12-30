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

import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.psi.PsiElement;
import com.intellij.ui.breadcrumbs.BreadcrumbsProvider;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import de.splatgames.aether.xini.intellij.moving.XiniNodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;

/**
 * Names the declarations around the caret, such as {@code db}, {@code #if DEV} and {@code url}.
 *
 * <p>The platform takes the lines that stick to the top of an editor from here as well: the first line of each of these
 * declarations. It asks for every line of a file, so an answer is found by going up the tree, not
 * along it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniBreadcrumbs implements BreadcrumbsProvider {

    /**
     * Languages with these breadcrumbs.
     */
    private static final @NotNull Language @NotNull [] LANGUAGES = {XiniPsiLanguage.INSTANCE};

    /**
     * Largest number of comments and blanks to step over between an element and the section before it. The platform
     * asks for every line, so a longer run of comments must not be walked again for each of its lines.
     */
    private static final int GAP = 256;

    /**
     * Creates the extension-point implementation.
     */
    public XiniBreadcrumbs() {
    }

    /**
     * Returns the languages with these breadcrumbs.
     *
     * @return XINI alone
     */
    @Override
    public @NotNull Language @NotNull [] getLanguages() {
        return LANGUAGES.clone();
    }

    /**
     * Reports whether an element is a crumb.
     *
     * @param element element around the caret
     * @return {@code true} for a declaration of the outline and for a branch of a conditional group
     */
    @Override
    public boolean acceptElement(@NotNull final PsiElement element) {
        return XiniOutlineTree.isDeclaration(element) || directive(element) != null;
    }

    /**
     * Returns the text of a crumb.
     *
     * @param element element that is a crumb
     * @return its name or its directive, empty for an element that is no crumb
     */
    @Override
    @NotNull
    public String getElementInfo(@NotNull final PsiElement element) {
        final String directive = directive(element);
        final String text = directive == null ? XiniOutlineNames.of(element) : directive;
        return text == null ? "" : text;
    }

    /**
     * Returns the icon of a crumb.
     *
     * @param element element that is a crumb
     * @return its icon, or {@code null} for a branch
     */
    @Override
    @Nullable
    public Icon getElementIcon(@NotNull final PsiElement element) {
        return XiniOutlineNames.icon(element);
    }

    /**
     * Returns the element around another one.
     *
     * <p>Blank lines and comments behind the last key of a section stand outside its node, but a key typed there
     * belongs to the section, so the section counts as the element around them.
     *
     * @param element element to start from
     * @return the element around it, or {@code null} for the file
     */
    @Override
    @Nullable
    public PsiElement getParent(@NotNull final PsiElement element) {
        final ASTNode node = element.getNode();
        if (node != null && (XiniNodes.isBlank(node) || XiniNodes.isComment(node))) {
            ASTNode before = node.getTreePrev();
            int steps = 0;
            while (before != null && steps++ < GAP && (XiniNodes.isBlank(before) || XiniNodes.isComment(before))) {
                before = before.getTreePrev();
            }
            if (before != null && XiniNodes.kindOf(before) == XiniKind.SECTION) {
                return before.getPsi();
            }
        }
        return element.getParent();
    }

    /**
     * Returns the directive of a branch.
     *
     * @param element element of any kind
     * @return the directive, or {@code null} for everything but a branch
     */
    @Nullable
    private static String directive(@NotNull final PsiElement element) {
        final ASTNode node = element.getNode();
        return node == null ? null : XiniOutlineNames.directive(node);
    }
}
