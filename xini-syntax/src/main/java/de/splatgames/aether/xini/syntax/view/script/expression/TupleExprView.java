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

package de.splatgames.aether.xini.syntax.view.script.expression;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Provides typed, recovery-tolerant access to one tuple expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code TUPLE_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TupleExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<TupleExprView> TYPE =
            ViewType.of(XiniKind.TUPLE_EXPR.kind(), TupleExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TupleExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.TUPLE_EXPR),
                "TUPLE_EXPR");
    }

    /**
     * Returns the direct tuple elements in document order.
     *
     * @return a fresh unmodifiable list, possibly shorter under recovery
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ExprView> elements() {
        return NodeAccess.children(this.syntax, ExprView.TYPE);
    }

    /**
     * Reports whether this is the empty unit tuple rather than recovered syntax.
     *
     * @return {@code true} when no expression or recovery child is present
     */
    @Contract(pure = true)
    public boolean isUnit() {
        return this.elements().isEmpty() && !this.syntax.containsError();
    }

    /**
     * Returns the kind and semantic range without source text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return NodeAccess.describe("TupleExprView", this.syntax);
    }
}
