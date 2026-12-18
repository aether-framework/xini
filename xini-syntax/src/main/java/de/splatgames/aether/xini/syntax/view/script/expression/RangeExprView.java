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
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Provides typed, recovery-tolerant access to one range expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code RANGE_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record RangeExprView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<RangeExprView> TYPE =
            ViewType.of(XiniKind.RANGE_EXPR.kind(), RangeExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RangeExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.RANGE_EXPR),
                "RANGE_EXPR");
    }

    /**
     * Returns the component before the separator.
     *
     * @return start, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView start() {
        return this.component(false);
    }

    /**
     * Returns the component after the separator.
     *
     * @return end, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView end() {
        return this.component(true);
    }

    /**
     * Reports whether the range includes its end.
     *
     * @return {@code true} when the range uses {@code ..=}
     */
    @Contract(pure = true)
    public boolean isInclusive() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.DOT_DOT_EQ)) != null;
    }

    /**
     * Finds a direct component on one side of the separator.
     *
     * @param after whether to select the component after the separator
     * @return matching component, or {@code null} under recovery
     */
    @Nullable
    private ExprView component(final boolean after) {
        boolean behind = false;
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxToken token
                    && (token.kind().equals(XiniKind.DOT_DOT.kind())
                    || token.kind().equals(XiniKind.DOT_DOT_EQ.kind()))) {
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
        return NodeAccess.describe("RangeExprView", this.syntax);
    }
}
