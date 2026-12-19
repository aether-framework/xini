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

package de.splatgames.aether.xini.syntax.view.script.declaration;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.expression.BlockExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides typed access to one script function or implementation method declaration.
 *
 * <p>The view exposes direct syntax without resolving the function or evaluating its body. It is immutable, thread-safe
 * and total over parser recovery.
 *
 * @param syntax wrapped {@code FN_DECL} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FnDeclView(@NotNull SyntaxNode syntax) implements ScriptItemView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<FnDeclView> TYPE = ViewType.of(XiniKind.FN_DECL.kind(), FnDeclView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FnDeclView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.FN_DECL), "FN_DECL");
    }

    /**
     * Returns direct attributes in document order.
     *
     * @return a fresh unmodifiable attribute list
     */
    @NotNull
    @Override
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<AttributeView> attributes() {
        return NodeAccess.children(this.syntax, AttributeView.TYPE);
    }

    /**
     * Returns direct library attributes of the form {@code #[name]} in document order.
     *
     * <p>Only library files have them.
     *
     * @return a fresh unmodifiable attribute list
     * @since 0.2.0
     */
    @NotNull
    @ApiStatus.Internal
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<LibraryAttributeView> libraryAttributes() {
        return NodeAccess.children(this.syntax, LibraryAttributeView.TYPE);
    }

    /**
     * Returns the declared type parameters.
     *
     * <p>Only library files have them.
     *
     * @return type parameter list, or {@code null} when absent
     * @since 0.2.0
     */
    @Nullable
    @ApiStatus.Internal
    @Contract(pure = true)
    public TypeParamListView typeParameters() {
        return NodeAccess.child(this.syntax, TypeParamListView.TYPE, 0);
    }

    /**
     * Returns the {@code where} clause behind the function head.
     *
     * <p>Only library files have it.
     *
     * @return clause, or {@code null} when absent
     * @since 0.2.0
     */
    @Nullable
    @ApiStatus.Internal
    @Contract(pure = true)
    public WhereClauseView whereClause() {
        return NodeAccess.child(this.syntax, WhereClauseView.TYPE, 0);
    }

    /**
     * Reports whether the declaration has direct public visibility.
     *
     * @return whether {@code pub} is present
     */
    @Contract(pure = true)
    public boolean isPub() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.PUB)) != null;
    }

    /**
     * Returns the function name.
     *
     * @return name token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT));
    }

    /**
     * Returns the parameter list.
     *
     * @return parameter list, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ParamListView parameters() {
        return NodeAccess.child(this.syntax, ParamListView.TYPE, 0);
    }

    /**
     * Returns the explicit return type.
     *
     * @return return type, or {@code null} when omitted or erroneous
     */
    @Nullable
    @Contract(pure = true)
    public TypeView returnType() {
        return NodeAccess.child(this.syntax, TypeView.TYPE, 0);
    }

    /**
     * Returns the block body form.
     *
     * @return block, or {@code null} for an expression body, recovery or a library function without a body
     */
    @Nullable
    @Contract(pure = true)
    public BlockExprView block() {
        if (NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.EQUALS)) != null) {
            return null;
        }
        return NodeAccess.child(this.syntax, BlockExprView.TYPE, 0);
    }

    /**
     * Returns the equals-introduced expression body.
     *
     * @return expression, or {@code null} for a block body, recovery or a library function without a body
     */
    @Nullable
    @Contract(pure = true)
    public ExprView expression() {
        if (NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.EQUALS)) == null) {
            return null;
        }
        return NodeAccess.child(this.syntax, ExprView.TYPE, 0);
    }

    /**
     * Returns kind and semantic range without source text.
     *
     * @return bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return NodeAccess.describe("FnDeclView", this.syntax);
    }
}
