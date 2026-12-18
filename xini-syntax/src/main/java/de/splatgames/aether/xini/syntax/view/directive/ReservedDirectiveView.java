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

package de.splatgames.aether.xini.syntax.view.directive;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Provides typed access to a reserved directive with no language-version-1 function.
 *
 * <p>A reserved directive is always malformed and defines nothing. The view is immutable and thread-safe.
 *
 * @param syntax wrapped {@code RESERVED_DIRECTIVE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReservedDirectiveView(@NotNull SyntaxNode syntax) implements DirectiveView {

    /**
     * Describes the sole accepted node kind.
     */
    @NotNull
    public static final ViewType<ReservedDirectiveView> TYPE =
            ViewType.of(XiniKind.RESERVED_DIRECTIVE.kind(), ReservedDirectiveView::new);

    /**
     * Validates the wrapped node without exposing source text.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ReservedDirectiveView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.RESERVED_DIRECTIVE),
                "RESERVED_DIRECTIVE");
    }

    /**
     * Reports that a reserved directive never defines language-version-1 state.
     *
     * @return always {@code false}
     */
    @Override
    @Contract(pure = true)
    public boolean isWellFormed() {
        return false;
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
        return ViewSupport.describe("ReservedDirectiveView", this.syntax);
    }
}
