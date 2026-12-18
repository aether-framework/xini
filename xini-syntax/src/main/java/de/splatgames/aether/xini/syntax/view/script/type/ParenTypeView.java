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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Provides typed access to a parenthesized script type.
 *
 * <p>The view is shallow, immutable, thread-safe and total over parser recovery. Its description contains no source
 * text.
 *
 * @param syntax wrapped {@code PAREN_TYPE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ParenTypeView(@NotNull SyntaxNode syntax) implements TypeView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<ParenTypeView> TYPE = ViewType.of(XiniKind.PAREN_TYPE.kind(), ParenTypeView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ParenTypeView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.PAREN_TYPE), "PAREN_TYPE");
    }

    /**
     * Returns the enclosed type.
     *
     * @return inner type, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public TypeView inner() {
        return NodeAccess.child(this.syntax, TypeView.TYPE, 0);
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
        return NodeAccess.describe("ParenTypeView", this.syntax);
    }
}
