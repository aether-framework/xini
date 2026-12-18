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

package de.splatgames.aether.xini.syntax.view.value;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides total typed access to one list value.
 *
 * <p>Elements retain source order and omit recovery nodes. A wrong closing brace is not considered a closed list.
 * Instances are immutable and thread-safe.
 *
 * @param syntax wrapped {@code LIST_VALUE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ListValueView(@NotNull SyntaxNode syntax) implements ValueView {

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<ListValueView> TYPE = ViewType.of(XiniKind.LIST_VALUE.kind(), ListValueView::new);

    /**
     * Validates the wrapped list node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ListValueView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.LIST_VALUE), "LIST_VALUE");
    }

    /**
     * Returns parsed value children in document order.
     *
     * @return a fresh unmodifiable list excluding recovery nodes
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ValueView> elements() {
        return this.children(ValueView.TYPE);
    }

    /**
     * Reports whether the final direct token is a right square bracket.
     *
     * @return {@code true} only for a correctly closed list
     */
    @Contract(pure = true)
    public boolean isClosed() {
        final SyntaxToken token = ViewSupport.lastToken(this.syntax);
        return token != null && token.kind().equals(XiniKind.R_BRACKET.kind());
    }

    /**
     * Returns kind and range without value text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("ListValueView", this.syntax);
    }
}
