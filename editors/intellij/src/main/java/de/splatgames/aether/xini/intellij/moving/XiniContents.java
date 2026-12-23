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

package de.splatgames.aether.xini.intellij.moving;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.text.StringUtil;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * What a part of a file contains that decides whether it may pass another part.
 *
 * @param broken whether the parser found an error in it, or a bracket, a string or a comment in it has no end
 * @param code whether it holds a key, a section or an item, and not only directives and comments
 * @param ordered whether it holds a line that has to stay where it is, such as {@code #define}
 * @param sections whether it holds a section
 * @param regions whether it holds a line of a region
 * @param whole whether each region that starts in it ends in it, and the other way round
 * @param names paths of its keys and sections, without quotes
 * @author Erik Pförtner
 * @since 0.2.0
 */
record XiniContents(boolean broken, boolean code, boolean ordered, boolean sections, boolean regions, boolean whole,
                    @NotNull @Unmodifiable Set<String> names) {

    /**
     * Reads a part of a file.
     *
     * @param from first node of the part, which can be a leaf
     * @param end offset at which the part ends
     * @return the contents
     */
    @NotNull
    static XiniContents of(@NotNull final ASTNode from, final int end) {
        boolean broken = false;
        boolean code = false;
        boolean ordered = false;
        boolean sections = false;
        boolean regions = false;
        boolean whole = true;
        int open = 0;
        int brackets = 0;
        String section = "";
        final Set<String> names = new HashSet<>();
        for (ASTNode node = from; node != null; node = following(node)) {
            ProgressManager.checkCanceled();
            // An error without text can stand right at the end.
            if (node.getStartOffset() + Math.min(1, node.getTextLength()) > end) {
                break;
            }
            final XiniKind kind = XiniNodes.kindOf(node);
            if (kind == null) {
                continue;
            }
            broken |= !XiniNodes.isClosed(node);
            // As an operator, "<" and ">" need no partner.
            if (kind != XiniKind.LT && kind != XiniKind.GT) {
                brackets += XiniNodes.OPENING.containsKey(kind) ? -1 : XiniNodes.OPENING.containsValue(kind) ? 1 : 0;
            }
            switch (kind) {
                case ERROR -> broken = true;
                case DEFINE_DIRECTIVE, UNDEF_DIRECTIVE, INCLUDE_DIRECTIVE -> ordered = true;
                case FN_ITEM, CHECK_ITEM, SCRIPT_BLOCK, UNIT_DECLARATION -> code = true;
                case SECTION -> {
                    code = true;
                    sections = true;
                    final ASTNode header = XiniNodes.child(node, XiniKind.SECTION_HEADER);
                    section = header == null ? "" : path(XiniNodes.child(header, XiniKind.SECTION_PATH)) + ".";
                    names.add(section);
                }
                case IF_BRANCH, ELIF_BRANCH, ELSE_BRANCH -> section = "";
                case ENTRY -> {
                    code = true;
                    names.add(section + path(XiniNodes.child(node, XiniKind.KEY_PATH)));
                }
                case REGION_DIRECTIVE -> {
                    regions = true;
                    open++;
                }
                case ENDREGION_DIRECTIVE -> {
                    regions = true;
                    whole &= open > 0;
                    open--;
                }
                default -> {
                }
            }
        }
        return new XiniContents(broken || brackets != 0, code, ordered, sections, regions,
                whole && open == 0, Set.copyOf(names));
    }

    /**
     * Reports whether two parts name the same key or section.
     *
     * @param other other part
     * @return {@code true} when their order decides which value counts
     */
    boolean sharesName(@NotNull final XiniContents other) {
        return !Collections.disjoint(this.names, other.names);
    }

    /**
     * Returns the names of a path without quotes and blanks.
     *
     * @param path node of the path, or {@code null} when it is missing
     * @return the path with its dots
     */
    @NotNull
    private static String path(@Nullable final ASTNode path) {
        final StringBuilder names = new StringBuilder();
        for (ASTNode leaf = path == null ? null : path.getFirstChildNode(); leaf != null; leaf = leaf.getTreeNext()) {
            if (!XiniNodes.isBlank(leaf)) {
                names.append(StringUtil.unquoteString(leaf.getText()));
            }
        }
        return names.toString();
    }

    /**
     * Returns the node behind another one, parents before their children.
     *
     * @param node node of the tree
     * @return the node, or {@code null} at the end of the file
     */
    @Nullable
    private static ASTNode following(@NotNull final ASTNode node) {
        if (node.getFirstChildNode() != null) {
            return node.getFirstChildNode();
        }
        ASTNode at = node;
        while (at != null && at.getTreeNext() == null) {
            at = at.getTreeParent();
        }
        return at == null ? null : at.getTreeNext();
    }
}
