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
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides typed, recovery-tolerant access to one closure expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code CLOSURE_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ClosureExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<ClosureExprView> TYPE =
            ViewType.of(XiniKind.CLOSURE_EXPR.kind(), ClosureExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ClosureExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.CLOSURE_EXPR),
                "CLOSURE_EXPR");
    }

    /**
     * Returns closure parameters in document order.
     *
     * @return a fresh unmodifiable parameter list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ClosureParamView> parameters() {
        return NodeAccess.children(this.syntax, ClosureParamView.TYPE);
    }

    /**
     * Returns the explicit return type of an arrow-bodied closure.
     *
     * @return return type, or {@code null} when omitted or erroneous
     */
    @Nullable
    @Contract(pure = true)
    public TypeView returnType() {
        return NodeAccess.child(this.syntax, TypeView.TYPE, 0);
    }

    /**
     * Returns the closure body.
     *
     * @return body expression, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView body() {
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
        return NodeAccess.describe("ClosureExprView", this.syntax);
    }
}
