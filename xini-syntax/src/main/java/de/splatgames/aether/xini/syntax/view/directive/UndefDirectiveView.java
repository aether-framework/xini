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
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed access to a symbol-removal directive.
 *
 * <p>The symbol token retains its source spelling and requires semantic validation. The view is immutable and
 * thread-safe.
 *
 * @param syntax wrapped {@code UNDEF_DIRECTIVE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record UndefDirectiveView(@NotNull SyntaxNode syntax) implements DirectiveView {

    /**
     * Describes the sole accepted node kind.
     */
    @NotNull
    public static final ViewType<UndefDirectiveView> TYPE =
            ViewType.of(XiniKind.UNDEF_DIRECTIVE.kind(), UndefDirectiveView::new);

    /**
     * Validates the wrapped node without exposing source text.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public UndefDirectiveView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.UNDEF_DIRECTIVE), "UNDEF_DIRECTIVE");
    }

    /**
     * Returns the direct symbol-name argument.
     *
     * @return name token, or {@code null} when absent or malformed
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken name() {
        return ViewSupport.firstToken(this.syntax, ViewSupport.DIRECTIVE_ARGUMENTS);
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
        return ViewSupport.describe("UndefDirectiveView", this.syntax);
    }
}
