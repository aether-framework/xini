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

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed access to one assignment statement.
 *
 * <p>Syntactic assignment places are exposed without deciding whether they are semantically assignable. The view is
 * shallow, immutable, thread-safe and total over recovery.
 *
 * @param syntax wrapped {@code ASSIGN_STMT} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AssignStmtView(@NotNull SyntaxNode syntax) implements StmtView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<AssignStmtView> TYPE =
            ViewType.of(XiniKind.ASSIGN_STMT.kind(), AssignStmtView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AssignStmtView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.ASSIGN_STMT), "ASSIGN_STMT");
    }

    /**
     * Returns the syntactic assignment place.
     *
     * @return place expression, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView place() {
        return this.expressionBeforeOperator();
    }

    /**
     * Returns the assignment operator token.
     *
     * @return operator, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken operator() {
        return NodeAccess.firstToken(this.syntax, XiniKindSets.ASSIGNMENT_OPERATORS);
    }

    /**
     * Reports whether the assignment combines the old and new values.
     *
     * @return {@code true} for every operator other than plain equals
     */
    @Contract(pure = true)
    public boolean isCompound() {
        final SyntaxToken operator = this.operator();
        return operator != null && operator.kind() != XiniKind.EQUALS.kind();
    }

    /**
     * Returns the value expression.
     *
     * @return value expression, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView value() {
        return this.expressionAfterOperator();
    }

    /**
     * Returns the direct expression before the operator without crossing recovery syntax.
     *
     * @return direct preceding expression, or {@code null} when missing or recovered
     */
    @Nullable
    @Contract(pure = true)
    private ExprView expressionBeforeOperator() {
        final SyntaxToken operator = this.operator();
        if (operator == null) {
            return null;
        }
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode child && ExprView.TYPE.accepts(child.kind())
                    && child.range().end() <= operator.range().start()) {
                return ExprView.TYPE.cast(child);
            }
        }
        return null;
    }

    /**
     * Returns the direct expression after the operator without crossing recovery syntax.
     *
     * @return direct following expression, or {@code null} when missing or recovered
     */
    @Nullable
    @Contract(pure = true)
    private ExprView expressionAfterOperator() {
        final SyntaxToken operator = this.operator();
        if (operator == null) {
            return null;
        }
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode child && ExprView.TYPE.accepts(child.kind())
                    && child.range().start() >= operator.range().end()) {
                return ExprView.TYPE.cast(child);
            }
        }
        return null;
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
        return NodeAccess.describe("AssignStmtView", this.syntax);
    }
}
