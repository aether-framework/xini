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
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Provides typed access to a symbol-definition directive.
 *
 * <p>Name and body tokens retain source spelling for semantic validation. An empty body means the symbol is defined as
 * true after semantic checks accept its name. The view is immutable and thread-safe.
 *
 * @param syntax wrapped {@code DEFINE_DIRECTIVE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DefineDirectiveView(@NotNull SyntaxNode syntax) implements DirectiveView {

    /**
     * Describes the sole accepted node kind.
     */
    @NotNull
    public static final ViewType<DefineDirectiveView> TYPE =
            ViewType.of(XiniKind.DEFINE_DIRECTIVE.kind(), DefineDirectiveView::new);

    /**
     * Validates the wrapped node without exposing source text.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DefineDirectiveView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.DEFINE_DIRECTIVE), "DEFINE_DIRECTIVE");
    }

    /**
     * Returns the first direct symbol-name argument.
     *
     * @return name token, or {@code null} when absent or malformed
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken name() {
        return ViewSupport.firstToken(this.syntax, ViewSupport.DIRECTIVE_ARGUMENTS);
    }

    /**
     * Returns direct definition-body arguments behind the name.
     *
     * @return a fresh unmodifiable list in file order
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxToken> body() {
        final List<SyntaxToken> arguments = this.arguments();
        final List<SyntaxToken> result = new ArrayList<>();
        for (int index = 1; index < arguments.size(); index++) {
            result.add(arguments.get(index));
        }
        return Collections.unmodifiableList(result);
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
        return ViewSupport.describe("DefineDirectiveView", this.syntax);
    }
}
