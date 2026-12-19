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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides typed access to one function parameter list.
 *
 * <p>The view is shallow, immutable, thread-safe and total over recovered parameter syntax. Its description contains no
 * source text.
 *
 * @param syntax wrapped {@code PARAM_LIST} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ParamListView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<ParamListView> TYPE = ViewType.of(XiniKind.PARAM_LIST.kind(), ParamListView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ParamListView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.PARAM_LIST), "PARAM_LIST");
    }

    /**
     * Returns a method's direct {@code self} parameter token.
     *
     * @return self token, or {@code null} when absent or erroneous
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken selfToken() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.SELF));
    }

    /**
     * Reports whether a library method takes its receiver as {@code mut self}.
     *
     * @return whether {@code mut} stands before {@code self}, {@code false} in every file that is not a library file
     * @since 0.2.0
     */
    @ApiStatus.Internal
    @Contract(pure = true)
    public boolean isMutSelf() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.MUT)) != null;
    }

    /**
     * Returns named parameters in document order.
     *
     * @return a fresh unmodifiable parameter list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ParamView> parameters() {
        return NodeAccess.children(this.syntax, ParamView.TYPE);
    }

    /**
     * Reports whether a direct right parenthesis closes the list.
     *
     * @return whether the list is closed
     */
    @Contract(pure = true)
    public boolean isClosed() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.R_PAREN)) != null;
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
        return NodeAccess.describe("ParamListView", this.syntax);
    }
}
