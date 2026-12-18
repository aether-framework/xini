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
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed, recovery-tolerant access to one prefix expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code PREFIX_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PrefixExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<PrefixExprView> TYPE =
            ViewType.of(XiniKind.PREFIX_EXPR.kind(), PrefixExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PrefixExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.PREFIX_EXPR),
                "PREFIX_EXPR");
    }

    /**
     * Returns the prefix operator token.
     *
     * @return minus or bang token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken operator() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.MINUS, XiniKind.BANG));
    }

    /**
     * Returns the prefix operand.
     *
     * <p>A condition-only operand is not a script expression and returns {@code null}.
     *
     * @return operand, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView operand() {
        return NodeAccess.child(this.syntax, ExprView.TYPE, 0);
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
        return NodeAccess.describe("PrefixExprView", this.syntax);
    }
}
