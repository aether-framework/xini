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

package de.splatgames.aether.xini.syntax.view.script.statement;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed access to one terminated expression statement.
 *
 * <p>The view is shallow, immutable, thread-safe and total over parser recovery. Its description contains no source
 * text.
 *
 * @param syntax wrapped {@code EXPR_STMT} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExprStmtView(@NotNull SyntaxNode syntax) implements StmtView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<ExprStmtView> TYPE = ViewType.of(XiniKind.EXPR_STMT.kind(), ExprStmtView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExprStmtView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.EXPR_STMT), "EXPR_STMT");
    }

    /**
     * Returns the statement expression.
     *
     * @return expression, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView expression() {
        return NodeAccess.child(this.syntax, ExprView.TYPE, 0);
    }

    /**
     * Reports whether a direct semicolon terminates the statement.
     *
     * @return whether the terminator is present
     */
    @Contract(pure = true)
    public boolean hasSemicolon() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.SEMI)) != null;
    }

    /**
     * Returns kind and semantic range without source text.
     *
     * @return bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return NodeAccess.describe("ExprStmtView", this.syntax);
    }
}
