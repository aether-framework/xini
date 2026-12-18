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

package de.splatgames.aether.xini.syntax.view;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides total typed access to a section path.
 *
 * <p>Segment tokens retain their exact spelling, including quotes. Decoding quoted text, normalization and path
 * identity belong to the model layer. An unterminated quoted segment has no closing delimiter. Instances are
 * immutable and thread-safe.
 *
 * @param syntax wrapped {@code SECTION_PATH} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SectionPathView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Token kinds that represent section path segments.
     */
    @NotNull
    private static final KindSet SEGMENTS = XiniKind.KINDS.setOf(
            XiniKind.SECTION_TEXT, XiniKind.STRING, XiniKind.RAW_STRING);

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<SectionPathView> TYPE = ViewType.of(
            XiniKind.SECTION_PATH.kind(), SectionPathView::new);

    /**
     * Validates the wrapped section path node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SectionPathView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.SECTION_PATH), "SECTION_PATH");
    }

    /**
     * Returns path segment tokens in document order.
     *
     * @return a fresh unmodifiable list with quotes retained
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxToken> segments() {
        return ViewSupport.tokens(this.syntax, SEGMENTS);
    }

    /**
     * Reports whether direct children form a non-empty dotted segment sequence.
     *
     * @return {@code true} for {@code segment (DOT segment)*} without recovery nodes or empty quoted segments
     */
    @Contract(pure = true)
    public boolean isWellFormed() {
        return ViewSupport.pathWellFormed(this.syntax, SEGMENTS);
    }

    /**
     * Returns kind and range without section text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("SectionPathView", this.syntax);
    }
}
