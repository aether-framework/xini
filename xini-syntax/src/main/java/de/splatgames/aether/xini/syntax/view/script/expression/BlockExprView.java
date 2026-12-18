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
import de.splatgames.aether.xini.syntax.view.script.statement.StmtView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides typed, recovery-tolerant access to one block expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code BLOCK_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record BlockExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<BlockExprView> TYPE =
            ViewType.of(XiniKind.BLOCK_EXPR.kind(), BlockExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BlockExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.BLOCK_EXPR),
                "BLOCK_EXPR");
    }

    /**
     * Returns direct statements in document order, skipping recovery wrappers.
     *
     * @return a fresh unmodifiable statement list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<StmtView> statements() {
        return NodeAccess.children(this.syntax, StmtView.TYPE);
    }

    /**
     * Returns the final direct child when it is a script expression.
     *
     * @return tail expression, or {@code null} for a statement-ending or erroneous block
     */
    @Nullable
    @Contract(pure = true)
    public ExprView tail() {
        for (int index = this.syntax.elementCount() - 1; index >= 0; index--) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode child) {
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
        return NodeAccess.describe("BlockExprView", this.syntax);
    }
}
