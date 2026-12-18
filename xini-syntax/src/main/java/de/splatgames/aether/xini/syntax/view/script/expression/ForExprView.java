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

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.pattern.PatternView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed, recovery-tolerant access to one for expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code FOR_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ForExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<ForExprView> TYPE =
            ViewType.of(XiniKind.FOR_EXPR.kind(), ForExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ForExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.FOR_EXPR),
                "FOR_EXPR");
    }

    /**
     * Returns the iteration pattern.
     *
     * @return pattern, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public PatternView pattern() {
        return NodeAccess.child(this.syntax, PatternView.TYPE, 0);
    }

    /**
     * Returns the ordinary iterable expression.
     *
     * @return iterable, or {@code null} for an explicit range or recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView iterable() {
        if (this.rangeExpression() != null) {
            return null;
        }
        final int bodyIndex = this.bodyIndex();
        final int end = bodyIndex >= 0 ? bodyIndex : this.syntax.elementCount();
        for (int index = 0; index < end; index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode child && ExprView.TYPE.accepts(child.kind())) {
                return ExprView.TYPE.cast(child);
            }
        }
        return null;
    }

    /**
     * Returns the explicit range expression in the iteration head.
     *
     * <p>{@link de.splatgames.aether.nodes.syntax.view.AstView#range()} continues to return the wrapped node's source
     * range, so this distinct name exposes the semantic range expression.
     *
     * @return range expression, or {@code null} for an ordinary iterable or recovery
     */
    @Nullable
    @Contract(pure = true)
    public RangeExprView rangeExpression() {
        return NodeAccess.child(this.syntax, RangeExprView.TYPE, 0);
    }

    /**
     * Returns the loop body.
     *
     * @return body, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public BlockExprView body() {
        final int index = this.bodyIndex();
        if (index < 0) {
            return null;
        }
        return BlockExprView.TYPE.cast((SyntaxNode) this.syntax.element(index));
    }

    /**
     * Finds a final direct block child that occupies the loop-body slot.
     *
     * @return direct element index, or {@code -1} when the final node is not a block
     */
    private int bodyIndex() {
        for (int index = this.syntax.elementCount() - 1; index >= 0; index--) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode child) {
                return BlockExprView.TYPE.accepts(child.kind()) ? index : -1;
            }
        }
        return -1;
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
        return NodeAccess.describe("ForExprView", this.syntax);
    }
}
