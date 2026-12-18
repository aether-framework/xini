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

package de.splatgames.aether.xini.syntax.view.script.body;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBodyView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamListView;
import de.splatgames.aether.xini.syntax.view.script.expression.BlockExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Provides typed access to a structured section-level function body.
 *
 * <p>The body includes its parameter list, optional return type and body introducer. Opaque and recovered nameless
 * forms have no structured projection. Instances are immutable and thread-safe.
 *
 * @param syntax wrapped {@code SCRIPT_BODY} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FunctionBodyView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<FunctionBodyView> TYPE =
            ViewType.of(XiniKind.SCRIPT_BODY.kind(), FunctionBodyView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FunctionBodyView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.SCRIPT_BODY), "SCRIPT_BODY");
    }

    /**
     * Finds the structured body of one existing function item.
     *
     * @param item function item to inspect
     * @return structured body, or {@code null} for an opaque or recovered head
     * @throws NullPointerException if {@code item} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static FunctionBodyView find(@NotNull final FunctionItemView item) {
        final ScriptBodyView body = Objects.requireNonNull(item, "item").body();
        if (body == null || body.syntax().child(XiniKind.PARAM_LIST.kind()) == null) {
            return null;
        }
        return new FunctionBodyView(body.syntax());
    }

    /**
     * Returns the required parameter list.
     *
     * @return structured parameter list, or {@code null} for recovered syntax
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
     * Returns the line-body expression.
     *
     * @return expression, or {@code null} for a block or recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView expression() {
        return this.isLineBody() ? NodeAccess.child(this.syntax, ExprView.TYPE, 0) : null;
    }

    /**
     * Returns the block body.
     *
     * @return block, or {@code null} for a line body or recovery
     */
    @Nullable
    @Contract(pure = true)
    public BlockExprView block() {
        return this.isLineBody() ? null : NodeAccess.child(this.syntax, BlockExprView.TYPE, 0);
    }

    /**
     * Reports whether equals introduces a single expression body.
     *
     * @return whether the direct equals token is present
     */
    @Contract(pure = true)
    public boolean isLineBody() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.EQUALS)) != null;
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
        return NodeAccess.describe("FunctionBodyView", this.syntax);
    }
}
