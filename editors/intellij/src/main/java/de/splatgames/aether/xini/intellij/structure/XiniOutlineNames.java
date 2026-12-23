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

import com.intellij.icons.AllIcons;
import com.intellij.lang.ASTNode;
import com.intellij.psi.PsiElement;
import de.splatgames.aether.xini.intellij.moving.XiniNodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

/**
 * Turns the declarations of a XINI file into the texts and icons of the structure view and the breadcrumbs.
 *
 * <p>A name is taken from the tokens that name a declaration, never from its value.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniOutlineNames {

    /**
     * Largest number of characters of a condition; a longer one ends in three dots.
     */
    private static final int CONDITION_LENGTH = 60;

    /**
     * Stands between the conditions of nested branches, the outer one first.
     */
    @NotNull
    private static final String NESTING = " \u203a ";

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniOutlineNames() {
    }

    /**
     * Returns the name of a declaration.
     *
     * @param element element of any file
     * @return the name on one line, {@code []} for a section without one, or {@code null} for a declaration without a
     *         name and for every other element
     */
    @Nullable
    static String of(@NotNull final PsiElement element) {
        final ASTNode node = element.getNode();
        final XiniKind kind = node == null ? null : XiniNodes.kindOf(node);
        if (kind == null) {
            return null;
        }
        return switch (kind) {
            case SCRIPT_BLOCK -> "script";
            case SECTION -> {
                final String name = textOf(nameNode(node, kind));
                yield name == null ? "[]" : name;
            }
            case FN_ITEM, FN_DECL, EXTERN_FN_DECL -> {
                final String name = textOf(nameNode(node, kind));
                yield name == null ? null : name + parameters(node);
            }
            default -> textOf(nameNode(node, kind));
        };
    }

    /**
     * Reports whether {@link #of(PsiElement)} has a name for an element, without building it. The editor asks this for
     * every element of a file when it collects its sticky lines.
     *
     * @param element element of any file
     * @return {@code true} for a section, a script block and every other declaration that has a name
     */
    static boolean isNamed(@NotNull final PsiElement element) {
        final ASTNode node = element.getNode();
        final XiniKind kind = node == null ? null : XiniNodes.kindOf(node);
        return kind != null && (kind == XiniKind.SCRIPT_BLOCK || kind == XiniKind.SECTION
                || textOf(nameNode(node, kind), 1) != null);
    }

    /**
     * Returns the directive of the branch a declaration stands in.
     *
     * @param element element of the outline
     * @return the directive between the declaration and the one around it, such as {@code #if DEV}; of nested ones
     *         the outer ones, shortened together, then the innermost one, as in {@code #if DEV › #if TEST}; or
     *         {@code null} when there is none
     */
    @Nullable
    static String condition(@NotNull final PsiElement element) {
        final ASTNode node = element.getNode();
        ASTNode at = node == null ? null : node.getTreeParent();
        final List<String> directives = new ArrayList<>();
        while (at != null) {
            final String directive = directive(at);
            if (directive != null) {
                directives.addFirst(directive);
            } else if (XiniNodes.kindOf(at) != XiniKind.CONDITIONAL_GROUP) {
                break;
            }
            at = at.getTreeParent();
        }
        if (directives.size() < 2) {
            return directives.isEmpty() ? null : directives.getFirst();
        }
        final String outer = String.join(NESTING, directives.subList(0, directives.size() - 1));
        return shortened(outer, CONDITION_LENGTH / 2) + NESTING + directives.getLast();
    }

    /**
     * Returns the directive that opens a branch.
     *
     * @param node node of any kind
     * @return the directive on one line, such as {@code #elif PROD}, or {@code null} for everything but a branch
     */
    @Nullable
    static String directive(@NotNull final ASTNode node) {
        final XiniKind kind = XiniNodes.kindOf(node);
        final ASTNode directive = kind == null ? null : switch (kind) {
            case IF_BRANCH -> XiniNodes.child(node, XiniKind.IF_DIRECTIVE);
            case ELIF_BRANCH -> XiniNodes.child(node, XiniKind.ELIF_DIRECTIVE);
            case ELSE_BRANCH -> XiniNodes.child(node, XiniKind.ELSE_DIRECTIVE);
            default -> null;
        };
        final String text = textOf(directive);
        return text == null ? null : shortened(text, CONDITION_LENGTH);
    }

    /**
     * Cuts a long text without splitting a character.
     *
     * @param text text to cut
     * @param length number of characters that stay
     * @return the text, or its start followed by three dots
     */
    @NotNull
    private static String shortened(@NotNull final String text, final int length) {
        if (text.length() <= length) {
            return text;
        }
        final int end = Character.isHighSurrogate(text.charAt(length - 1)) ? length - 1 : length;
        return text.substring(0, end) + "...";
    }

    /**
     * Returns the icon of a declaration.
     *
     * @param element element of the outline
     * @return the icon, or {@code null} for an element that is no declaration
     */
    @Nullable
    static Icon icon(@NotNull final PsiElement element) {
        final ASTNode node = element.getNode();
        final XiniKind kind = node == null ? null : XiniNodes.kindOf(node);
        return kind == null ? null : switch (kind) {
            case SECTION -> AllIcons.Nodes.Package;
            case ENTRY -> AllIcons.Nodes.Property;
            case FN_ITEM, FN_DECL, EXTERN_FN_DECL -> AllIcons.Nodes.Function;
            case CHECK_ITEM -> AllIcons.Nodes.Test;
            case SCRIPT_BLOCK -> AllIcons.Nodes.Lambda;
            case UNIT_DECLARATION, ENUM_DECL -> AllIcons.Nodes.Enum;
            case UNIT_ENTRY, VARIANT, CONST_DECL -> AllIcons.Nodes.Constant;
            case STRUCT_DECL -> AllIcons.Nodes.Record;
            case FIELD_DECL -> AllIcons.Nodes.Field;
            case IMPL_DECL -> AllIcons.Nodes.Class;
            case TYPE_ALIAS_DECL -> AllIcons.Nodes.Alias;
            case EXTERN_CAPABILITY_DECL -> AllIcons.Nodes.Plugin;
            default -> null;
        };
    }

    /**
     * Returns the offset of the name of a declaration, where the caret goes when a user chooses it.
     *
     * @param element element of the outline
     * @return the offset in the file, that of the element itself when it has no name
     */
    static int offset(@NotNull final PsiElement element) {
        final ASTNode node = element.getNode();
        if (node == null) {
            return element.getTextOffset();
        }
        final XiniKind kind = XiniNodes.kindOf(node);
        final ASTNode name = kind == null ? null : nameNode(node, kind);
        return name == null ? node.getStartOffset() : name.getStartOffset();
    }

    /**
     * Finds what names a declaration.
     *
     * @param node node of the declaration
     * @param kind kind of the node
     * @return a token or a path, or {@code null} when the declaration has no name or cannot have one
     */
    @Nullable
    private static ASTNode nameNode(@NotNull final ASTNode node, @NotNull final XiniKind kind) {
        return switch (kind) {
            case SECTION -> {
                final ASTNode header = XiniNodes.child(node, XiniKind.SECTION_HEADER);
                yield header == null ? null : either(header, XiniKind.SECTION_PATH, XiniKind.SECTION_TEXT);
            }
            case ENTRY -> either(node, XiniKind.KEY_PATH, XiniKind.KEY_TEXT);
            // The XINI library writes a type with arguments there, as in impl<T> List<T>.
            case IMPL_DECL -> either(node, XiniKind.TYPE_REFERENCE, XiniKind.IDENT);
            case FN_ITEM, FN_DECL, EXTERN_FN_DECL, CHECK_ITEM, UNIT_DECLARATION, UNIT_ENTRY, STRUCT_DECL, ENUM_DECL,
                    VARIANT, FIELD_DECL, CONST_DECL, TYPE_ALIAS_DECL, EXTERN_CAPABILITY_DECL ->
                    XiniNodes.child(node, XiniKind.IDENT);
            default -> null;
        };
    }

    /**
     * Returns the first child of either kind.
     *
     * @param node composite
     * @param path kind of a composite name, such as the path that XINI writes
     * @param token kind of a name of one token, such as the one that INI writes
     * @return the child, or {@code null} when there is neither
     */
    @Nullable
    private static ASTNode either(@NotNull final ASTNode node, @NotNull final XiniKind path,
                                  @NotNull final XiniKind token) {
        final ASTNode found = XiniNodes.child(node, path);
        return found == null ? XiniNodes.child(node, token) : found;
    }

    /**
     * Writes the parameters of a function as they stand in the file.
     *
     * @param function node of the function
     * @return the names and types in parentheses
     */
    @NotNull
    private static String parameters(@NotNull final ASTNode function) {
        final StringJoiner parameters = new StringJoiner(", ", "(", ")");
        ASTNode list = XiniNodes.child(function, XiniKind.PARAM_LIST);
        if (list == null) {
            final ASTNode body = XiniNodes.child(function, XiniKind.SCRIPT_BODY);
            list = body == null ? null : XiniNodes.child(body, XiniKind.PARAM_LIST);
        }
        ASTNode child = list == null ? null : list.getFirstChildNode();
        while (child != null) {
            final XiniKind kind = XiniNodes.kindOf(child);
            final String text = kind == XiniKind.PARAM || kind == XiniKind.SELF ? textOf(child) : null;
            if (text != null) {
                parameters.add(text);
            }
            child = child.getTreeNext();
        }
        return parameters.toString();
    }

    /**
     * Reads a node on one line: comments, blanks and line ends between two tokens become one blank. Text the
     * parser could not read is left out, except in a path, where it belongs to the name, as in {@code remote "origin"}.
     *
     * @param node node to read, or {@code null}
     * @return the text, or {@code null} when nothing is left
     */
    @Nullable
    private static String textOf(@Nullable final ASTNode node) {
        return textOf(node, Integer.MAX_VALUE);
    }

    /**
     * Reads the start of a node on one line, as {@link #textOf(ASTNode)} does.
     *
     * @param node node to read, or {@code null}
     * @param length number of characters after which no further token is read
     * @return the text, or {@code null} when nothing is left
     */
    @Nullable
    private static String textOf(@Nullable final ASTNode node, final int length) {
        if (node == null) {
            return null;
        }
        final StringBuilder text = new StringBuilder();
        final XiniKind kind = XiniNodes.kindOf(node);
        final boolean path = kind == XiniKind.SECTION_PATH || kind == XiniKind.KEY_PATH;
        boolean gap = false;
        ASTNode at = node;
        while (at != null && text.length() < length) {
            if (XiniNodes.isBlank(at) || XiniNodes.isComment(at)
                    || !path && XiniNodes.kindOf(at) == XiniKind.ERROR) {
                gap = true;
            } else if (at.getFirstChildNode() != null) {
                at = at.getFirstChildNode();
                continue;
            } else if (at.getTextLength() > 0) {
                if (gap && !text.isEmpty()) {
                    text.append(' ');
                }
                gap = false;
                text.append(at.getChars());
            }
            while (at != node && at.getTreeNext() == null) {
                at = at.getTreeParent();
            }
            at = at == node ? null : at.getTreeNext();
        }
        final String name = text.toString().strip();
        return name.isEmpty() ? null : name;
    }
}
