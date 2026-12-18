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
import org.jetbrains.annotations.Nullable;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Provides typed, recovery-tolerant access to one while expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code WHILE_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record WhileExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<WhileExprView> TYPE =
            ViewType.of(XiniKind.WHILE_EXPR.kind(), WhileExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WhileExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.WHILE_EXPR),
                "WHILE_EXPR");
    }

    /**
     * Returns the ordinary condition, when present.
     *
     * @return condition expression, or {@code null} for a let condition or recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView condition() {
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
     * Returns the let condition, when present.
     *
     * @return let condition, or {@code null} for an ordinary condition or recovery
     */
    @Nullable
    @Contract(pure = true)
    public LetConditionView letCondition() {
        return NodeAccess.child(this.syntax, LetConditionView.TYPE, 0);
    }

    /**
     * Returns the loop body.
     *
     * @return loop body, or {@code null} under recovery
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
        return NodeAccess.describe("WhileExprView", this.syntax);
    }
}
