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
 * Provides typed access to a required or optional include directive.
 *
 * <p>The path remains quoted and undecoded. Trailing direct arguments are retained for semantic checks rather than
 * treated as syntax errors. The view is immutable and thread-safe.
 *
 * @param syntax wrapped {@code INCLUDE_DIRECTIVE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record IncludeDirectiveView(@NotNull SyntaxNode syntax) implements DirectiveView {

    /**
     * Describes the sole accepted node kind.
     */
    @NotNull
    public static final ViewType<IncludeDirectiveView> TYPE =
            ViewType.of(XiniKind.INCLUDE_DIRECTIVE.kind(), IncludeDirectiveView::new);

    /**
     * Validates the wrapped node without exposing source text.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IncludeDirectiveView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.INCLUDE_DIRECTIVE),
                "INCLUDE_DIRECTIVE");
    }

    /**
     * Reports whether the keyword requests optional inclusion.
     *
     * @return {@code true} exactly for {@code #include?}
     */
    @Contract(pure = true)
    public boolean isOptional() {
        final SyntaxToken keyword = this.keyword();
        return keyword != null && keyword.kind().equals(XiniKind.KW_INCLUDE_OPTIONAL.kind());
    }

    /**
     * Returns the first direct argument when it is a quoted path.
     *
     * @return quoted path token, or {@code null} when absent or malformed
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken path() {
        final SyntaxToken token = ViewSupport.firstToken(this.syntax, ViewSupport.DIRECTIVE_ARGUMENTS);
        if (token == null) {
            return null;
        }
        return token.kind().equals(XiniKind.STRING.kind()) || token.kind().equals(XiniKind.RAW_STRING.kind())
                ? token : null;
    }

    /**
     * Returns direct arguments behind the path in file order.
     *
     * @return a fresh unmodifiable list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxToken> trailing() {
        final List<SyntaxToken> arguments = this.arguments();
        final List<SyntaxToken> result = new ArrayList<>();
        if (this.path() != null) {
            for (int index = 1; index < arguments.size(); index++) {
                result.add(arguments.get(index));
            }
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
        return ViewSupport.describe("IncludeDirectiveView", this.syntax);
    }
}
