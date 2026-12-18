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

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Provides typed access to a script function type.
 *
 * <p>Direct type children before the arrow are parameters and the direct child after it is the return type. The view is
 * immutable, thread-safe and total over parser recovery.
 *
 * @param syntax wrapped {@code FUNCTION_TYPE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FunctionTypeView(@NotNull SyntaxNode syntax) implements TypeView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<FunctionTypeView> TYPE =
            ViewType.of(XiniKind.FUNCTION_TYPE.kind(), FunctionTypeView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FunctionTypeView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.FUNCTION_TYPE), "FUNCTION_TYPE");
    }

    /**
     * Returns function parameter types in document order.
     *
     * @return a fresh unmodifiable parameter list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<TypeView> parameters() {
        final SyntaxToken arrow = NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.ARROW));
        final List<TypeView> result = new ArrayList<>();
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode child && TypeView.TYPE.accepts(child.kind())
                    && (arrow == null || child.range().end() <= arrow.range().start())) {
                result.add(TypeView.TYPE.cast(child));
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns the explicit return type.
     *
     * @return return type, or {@code null} when omitted or erroneous
     */
    @Nullable
    @Contract(pure = true)
    public TypeView returnType() {
        final SyntaxToken arrow = NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.ARROW));
        if (arrow == null) {
            return null;
        }
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode child && TypeView.TYPE.accepts(child.kind())
                    && child.range().start() >= arrow.range().end()) {
                return TypeView.TYPE.cast(child);
            }
        }
        return null;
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
        return NodeAccess.describe("FunctionTypeView", this.syntax);
    }
}
