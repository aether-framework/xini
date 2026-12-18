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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Provides typed, recovery-tolerant access to one struct expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code STRUCT_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StructExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<StructExprView> TYPE =
            ViewType.of(XiniKind.STRUCT_EXPR.kind(), StructExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StructExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.STRUCT_EXPR),
                "STRUCT_EXPR");
    }

    /**
     * Returns the struct type name.
     *
     * @return name expression, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public NameExprView name() {
        return NodeAccess.child(this.syntax, NameExprView.TYPE, 0);
    }

    /**
     * Returns initialized fields in document order.
     *
     * @return a fresh unmodifiable field list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<FieldInitView> fields() {
        return NodeAccess.children(this.syntax, FieldInitView.TYPE);
    }

    /**
     * Returns the optional struct-base expression.
     *
     * @return base expression, or {@code null} when absent or erroneous
     */
    @Nullable
    @Contract(pure = true)
    public ExprView base() {
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode child && child.kind().equals(XiniKind.STRUCT_BASE.kind())) {
                return NodeAccess.child(child, ExprView.TYPE, 0);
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
        return NodeAccess.describe("StructExprView", this.syntax);
    }
}
