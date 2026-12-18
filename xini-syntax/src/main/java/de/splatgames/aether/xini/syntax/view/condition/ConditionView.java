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

package de.splatgames.aether.xini.syntax.view.condition;

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed access to the parsed expression on an if or elif directive.
 *
 * <p>A recovered condition may have no expression. This view reports that shape without throwing or emitting a
 * diagnostic. The view is immutable and thread-safe.
 *
 * @param syntax wrapped {@code CONDITION} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ConditionView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<ConditionView> TYPE = ViewType.of(XiniKind.CONDITION.kind(), ConditionView::new);

    /**
     * Validates that the wrapped node is a condition without exposing source text.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} is not a {@code CONDITION} node
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConditionView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.CONDITION), "CONDITION");
    }

    /**
     * Returns the first direct expression child.
     *
     * @return expression view, or {@code null} for an empty recovered condition
     */
    @Nullable
    @Contract(pure = true)
    public ConditionExpressionView expression() {
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode node && ConditionExpressionView.TYPE.accepts(node.kind())) {
                return ConditionExpressionView.TYPE.cast(node);
            }
        }
        return null;
    }

    /**
     * Reports whether this condition has an expression and no recovered error descendant.
     *
     * @return whether the condition has a complete syntax shape
     */
    @Contract(pure = true)
    public boolean isWellFormed() {
        return this.expression() != null && !this.syntax.containsError();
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
        return ViewSupport.describe("ConditionView", this.syntax);
    }
}
