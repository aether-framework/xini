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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Provides typed access to the type parameters of one library declaration, for example {@code <K, V: data>}.
 *
 * <p>Which bounds exist is a semantic concern. This immutable, thread-safe view exposes direct syntax and is total over
 * parser recovery.
 *
 * @param syntax wrapped {@code TYPE_PARAM_LIST} node
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public record TypeParamListView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<TypeParamListView> TYPE =
            ViewType.of(XiniKind.TYPE_PARAM_LIST.kind(), TypeParamListView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TypeParamListView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.TYPE_PARAM_LIST), "TYPE_PARAM_LIST");
    }

    /**
     * Returns the named type parameters in document order.
     *
     * @return an unmodifiable parameter list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<TypeParam> parameters() {
        final List<TypeParam> parameters = new ArrayList<>();
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            if (!(this.syntax.element(index) instanceof final SyntaxNode node)
                    || !node.kind().equals(XiniKind.TYPE_PARAM.kind())) {
                continue;
            }
            final List<SyntaxToken> names = NodeAccess.tokens(node, XiniKind.KINDS.setOf(XiniKind.IDENT));
            if (!names.isEmpty()) {
                parameters.add(new TypeParam(names.getFirst().text(), names.size() > 1 ? names.get(1).text() : null));
            }
        }
        return List.copyOf(parameters);
    }

    /**
     * Describes one declared type parameter.
     *
     * @param name parameter name
     * @param bound name of its bound, or {@code null} when it has none
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public record TypeParam(@NotNull String name, @Nullable String bound) {

        /**
         * Validates the parameter name.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TypeParam {
            Objects.requireNonNull(name, "name");
        }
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
        return NodeAccess.describe("TypeParamListView", this.syntax);
    }
}
