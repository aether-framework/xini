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
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.Nullable;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Provides typed, recovery-tolerant access to one binary expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code BINARY_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record BinaryExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Direct token kinds used by script binary operators.
     */
    @NotNull
    private static final de.splatgames.aether.nodes.kind.KindSet OPERATORS = XiniKind.KINDS.setOf(
            XiniKind.STAR, XiniKind.SLASH, XiniKind.PERCENT, XiniKind.STAR_PERCENT, XiniKind.STAR_PIPE,
            XiniKind.PLUS, XiniKind.MINUS, XiniKind.PLUS_PERCENT, XiniKind.MINUS_PERCENT, XiniKind.PLUS_PIPE,
            XiniKind.MINUS_PIPE, XiniKind.SHL, XiniKind.SHR, XiniKind.GT, XiniKind.AMP, XiniKind.CARET, XiniKind.PIPE,
            XiniKind.EQ_EQ, XiniKind.BANG_EQ, XiniKind.LT, XiniKind.LT_EQ, XiniKind.GT_EQ, XiniKind.EQUALS,
            XiniKind.AMP_AMP,
            XiniKind.PIPE_PIPE, XiniKind.QUESTION_QUESTION);

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<BinaryExprView> TYPE =
            ViewType.of(XiniKind.BINARY_EXPR.kind(), BinaryExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BinaryExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.BINARY_EXPR),
                "BINARY_EXPR");
    }

    /**
     * Returns the first direct token of the binary operator.
     *
     * @return operator token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken operator() {
        return NodeAccess.firstToken(this.syntax, OPERATORS);
    }

    /**
     * Returns the expression before the operator.
     *
     * <p>A condition-only operand is not a script expression and returns {@code null}.
     *
     * @return left operand, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView left() {
        return this.operand(false);
    }

    /**
     * Returns the expression after the operator.
     *
     * <p>A condition-only operand is not a script expression and returns {@code null}.
     *
     * @return right operand, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView right() {
        return this.operand(true);
    }

    /**
     * Finds a direct operand on one side of the operator.
     *
     * @param after whether to select the right side
     * @return matching operand, or {@code null} under recovery
     */
    @Nullable
    private ExprView operand(final boolean after) {
        boolean behind = false;
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxToken token && OPERATORS.contains(token.kind())) {
                behind = true;
            } else if (element instanceof SyntaxNode child && behind == after) {
                return ExprView.TYPE.accepts(child.kind()) ? ExprView.TYPE.cast(child) : null;
            }
        }
        return null;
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
        return NodeAccess.describe("BinaryExprView", this.syntax);
    }
}
