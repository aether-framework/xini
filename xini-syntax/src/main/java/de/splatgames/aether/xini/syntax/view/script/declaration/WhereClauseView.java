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

package de.splatgames.aether.xini.syntax.view.script.declaration;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Provides typed access to the {@code where} clause of one library function, for example {@code where T: equal}.
 *
 * <p>Whether the bound exists is a semantic concern. This immutable, thread-safe view exposes direct syntax and is
 * total over parser recovery.
 *
 * @param syntax wrapped {@code WHERE_CLAUSE} node
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public record WhereClauseView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<WhereClauseView> TYPE =
            ViewType.of(XiniKind.WHERE_CLAUSE.kind(), WhereClauseView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WhereClauseView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.WHERE_CLAUSE), "WHERE_CLAUSE");
    }

    /**
     * Returns the name of the constrained type parameter.
     *
     * @return parameter name, or an empty string under recovery
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.identifier(1);
    }

    /**
     * Returns the name of the required bound.
     *
     * @return bound name, or an empty string under recovery
     */
    @NotNull
    @Contract(pure = true)
    public String bound() {
        return this.identifier(2);
    }

    /**
     * Returns one direct identifier; the first one is the word {@code where}.
     *
     * @param index zero-based identifier index
     * @return identifier text, or an empty string when it is missing
     */
    @NotNull
    private String identifier(final int index) {
        final List<SyntaxToken> names = NodeAccess.tokens(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT));
        return index < names.size() ? names.get(index).text() : "";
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
        return NodeAccess.describe("WhereClauseView", this.syntax);
    }
}
