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
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.moving.XiniNodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Says which declarations of a XINI file stand in its outline, and below which other one.
 *
 * <p>The branches of a conditional group are no level of their own: their declarations belong to whatever surrounds the
 * group. Text the parser could not read has no declarations.
 *
 * <p>The language server has an outline of its own for other editors, in its class {@code XiniOutline}. It does not
 * look into scripts; for everything else both should list the same.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniOutlineTree {

    /**
     * Declarations that may have others below them.
     */
    @NotNull
    private static final @Unmodifiable Set<XiniKind> OWNERS = Collections.unmodifiableSet(EnumSet.of(
            XiniKind.SECTION, XiniKind.UNIT_DECLARATION, XiniKind.SCRIPT_BLOCK, XiniKind.STRUCT_DECL,
            XiniKind.ENUM_DECL, XiniKind.VARIANT, XiniKind.IMPL_DECL));

    /**
     * Declarations without others below them.
     */
    @NotNull
    private static final @Unmodifiable Set<XiniKind> LEAVES = Collections.unmodifiableSet(EnumSet.of(
            XiniKind.ENTRY, XiniKind.FN_ITEM, XiniKind.CHECK_ITEM, XiniKind.FN_DECL, XiniKind.EXTERN_FN_DECL,
            XiniKind.EXTERN_CAPABILITY_DECL, XiniKind.CONST_DECL, XiniKind.TYPE_ALIAS_DECL, XiniKind.UNIT_ENTRY,
            XiniKind.FIELD_DECL));

    /**
     * Nodes whose declarations belong to the declaration around them.
     */
    @NotNull
    private static final @Unmodifiable Set<XiniKind> TRANSPARENT = Collections.unmodifiableSet(EnumSet.of(
            XiniKind.FILE, XiniKind.HEADER, XiniKind.ROOT_SECTION, XiniKind.CONDITIONAL_GROUP, XiniKind.IF_BRANCH,
            XiniKind.ELIF_BRANCH, XiniKind.ELSE_BRANCH, XiniKind.UNIT_LIST, XiniKind.SCRIPT_BODY));

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniOutlineTree() {
    }

    /**
     * Returns the declarations directly below an element.
     *
     * @param element file or declaration
     * @return the declarations in the order of the file, empty for one that has none
     */
    @NotNull
    static @Unmodifiable List<PsiElement> children(@NotNull final PsiElement element) {
        final ASTNode owner = element.getNode();
        if (owner == null || !(element instanceof PsiFile) && !OWNERS.contains(XiniNodes.kindOf(owner))) {
            return List.of();
        }
        final List<PsiElement> found = new ArrayList<>();
        ASTNode at = owner.getFirstChildNode();
        int steps = 0;
        while (at != null) {
            if (++steps % 256 == 0) {
                ProgressManager.checkCanceled();
            }
            final XiniKind kind = XiniNodes.kindOf(at);
            if (kind != null && TRANSPARENT.contains(kind) && at.getFirstChildNode() != null) {
                at = at.getFirstChildNode();
                continue;
            }
            if (isKind(kind)) {
                final PsiElement child = at.getPsi();
                if (XiniOutlineNames.of(child) != null) {
                    found.add(child);
                }
            }
            while (at.getTreeNext() == null) {
                at = at.getTreeParent();
                if (at == owner) {
                    return Collections.unmodifiableList(found);
                }
            }
            at = at.getTreeNext();
        }
        return Collections.unmodifiableList(found);
    }

    /**
     * Reports whether an element stands in the outline.
     *
     * @param element element of any file
     * @return {@code true} for a declaration with a name that is not part of a value or of unreadable text
     */
    static boolean isDeclaration(@NotNull final PsiElement element) {
        return isPlaced(element) && XiniOutlineNames.of(element) != null;
    }

    /**
     * Reports whether an element is a declaration, with or without a name, at a place the outline reaches.
     *
     * @param element element of any file
     * @return {@code true} when {@link #children(PsiElement)} of the declaration around it comes to the element
     */
    private static boolean isPlaced(@NotNull final PsiElement element) {
        final ASTNode node = element.getNode();
        if (node == null || !isKind(XiniNodes.kindOf(node))) {
            return false;
        }
        ASTNode at = node.getTreeParent();
        while (at != null) {
            final XiniKind kind = XiniNodes.kindOf(at);
            if (kind == null || OWNERS.contains(kind)) {
                return true;
            }
            if (!TRANSPARENT.contains(kind)) {
                return false;
            }
            at = at.getTreeParent();
        }
        return true;
    }

    /**
     * Reports whether nodes of a kind stand in the outline.
     *
     * @param kind kind of a node, or {@code null} for a node without one
     * @return {@code true} for a kind of declaration
     */
    private static boolean isKind(@Nullable final XiniKind kind) {
        return kind != null && (OWNERS.contains(kind) || LEAVES.contains(kind));
    }
}
