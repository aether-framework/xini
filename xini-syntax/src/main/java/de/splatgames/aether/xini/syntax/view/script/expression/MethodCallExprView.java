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
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Provides typed, recovery-tolerant access to one method call expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code METHOD_CALL_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record MethodCallExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<MethodCallExprView> TYPE =
            ViewType.of(XiniKind.METHOD_CALL_EXPR.kind(), MethodCallExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MethodCallExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.METHOD_CALL_EXPR),
                "METHOD_CALL_EXPR");
    }

    /**
     * Returns the receiver expression.
     *
     * @return receiver, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView receiver() {
        return NodeAccess.child(this.syntax, ExprView.TYPE, 0);
    }

    /**
     * Returns the method name token.
     *
     * @return identifier token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT));
    }

    /**
     * Returns explicit method type arguments in document order.
     *
     * @return a fresh unmodifiable type-argument list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<TypeView> typeArguments() {
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode child && child.kind().equals(XiniKind.TYPE_ARGUMENTS.kind())) {
                return NodeAccess.children(child, TypeView.TYPE);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>());
    }

    /**
     * Returns method arguments in document order.
     *
     * @return a fresh unmodifiable argument list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ExprView> arguments() {
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode child && child.kind().equals(XiniKind.ARG_LIST.kind())) {
                return NodeAccess.children(child, ExprView.TYPE);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>());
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
        return NodeAccess.describe("MethodCallExprView", this.syntax);
    }
}
