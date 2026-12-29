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

package de.splatgames.aether.xini.syntax.view.script.expression;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed, recovery-tolerant access to one anchor expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code ANCHOR_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AnchorExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Classifies script anchor keywords.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Anchor {
        /**
         * Current object anchor.
         */
        SELF,
        /**
         * Parent object anchor.
         */
        SUPER,
        /**
         * Root object anchor.
         */
        ROOT
    }

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<AnchorExprView> TYPE =
            ViewType.of(XiniKind.ANCHOR_EXPR.kind(), AnchorExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AnchorExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.ANCHOR_EXPR),
                "ANCHOR_EXPR");
    }

    /**
     * Returns the anchor keyword.
     *
     * @return keyword token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken keyword() {
        return NodeAccess.firstToken(this.syntax,
                XiniKind.KINDS.setOf(XiniKind.SELF, XiniKind.SUPER, XiniKind.ROOT));
    }

    /**
     * Classifies the anchor keyword.
     *
     * @return anchor form, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public Anchor anchor() {
        final SyntaxToken keyword = this.keyword();
        if (keyword == null) {
            return null;
        }
        return switch (XiniKind.of(keyword.kind())) {
            case SELF -> Anchor.SELF;
            case SUPER -> Anchor.SUPER;
            case ROOT -> Anchor.ROOT;
            default -> null;
        };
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
        return NodeAccess.describe("AnchorExprView", this.syntax);
    }
}
