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

package de.splatgames.aether.xini.syntax.view.script.type;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides typed access to a tuple or unit script type.
 *
 * <p>The view is shallow, immutable, thread-safe and total over parser recovery. Its description contains no source
 * text.
 *
 * @param syntax wrapped {@code TUPLE_TYPE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TupleTypeView(@NotNull SyntaxNode syntax) implements TypeView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<TupleTypeView> TYPE = ViewType.of(XiniKind.TUPLE_TYPE.kind(), TupleTypeView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TupleTypeView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.TUPLE_TYPE), "TUPLE_TYPE");
    }

    /**
     * Returns tuple element types in document order.
     *
     * @return a fresh unmodifiable element list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<TypeView> elements() {
        return NodeAccess.children(this.syntax, TypeView.TYPE);
    }

    /**
     * Reports whether this is the well-formed unit type.
     *
     * @return {@code true} when no element and no error child exists
     */
    @Contract(pure = true)
    public boolean isUnit() {
        return this.elements().isEmpty() && !this.syntax.containsError();
    }

    /**
     * Returns the number of direct optional markers.
     *
     * @return non-negative question-mark count
     */
    @Override
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int optionalMarks() {
        return NodeAccess.tokens(this.syntax, XiniKind.KINDS.setOf(XiniKind.QUESTION, XiniKind.QUESTION_QUESTION))
                .stream().mapToInt(token -> token.kind().equals(XiniKind.QUESTION_QUESTION.kind()) ? 2 : 1).sum();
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
        return NodeAccess.describe("TupleTypeView", this.syntax);
    }
}
