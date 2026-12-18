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

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed access to a region boundary directive.
 *
 * <p>A label retains every non-blank line character, including comment starters. The view is immutable and thread-safe.
 *
 * @param syntax wrapped {@code REGION_DIRECTIVE} or {@code ENDREGION_DIRECTIVE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record RegionDirectiveView(@NotNull SyntaxNode syntax) implements DirectiveView {

    /**
     * Accepted region-directive kinds.
     */
    @NotNull
    private static final KindSet KINDS =
            XiniKind.KINDS.setOf(XiniKind.REGION_DIRECTIVE, XiniKind.ENDREGION_DIRECTIVE);

    /**
     * Describes both accepted node kinds.
     */
    @NotNull
    public static final ViewType<RegionDirectiveView> TYPE = ViewType.of(KINDS, RegionDirectiveView::new);

    /**
     * Validates the wrapped node without exposing source text.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RegionDirectiveView {
        syntax = ViewSupport.requireKind(syntax, KINDS, "REGION_DIRECTIVE or ENDREGION_DIRECTIVE");
    }

    /**
     * Reports whether the directive closes a region.
     *
     * @return {@code true} for {@code #endregion}
     */
    @Contract(pure = true)
    public boolean isEnd() {
        return this.syntax.kind().equals(XiniKind.ENDREGION_DIRECTIVE.kind());
    }

    /**
     * Returns the optional direct region label.
     *
     * @return label token, or {@code null} when absent
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken label() {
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
        return ViewSupport.describe("RegionDirectiveView", this.syntax);
    }
}
