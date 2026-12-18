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

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Provides typed, recovery-tolerant access to one name expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code NAME_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record NameExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<NameExprView> TYPE =
            ViewType.of(XiniKind.NAME_EXPR.kind(), NameExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public NameExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.NAME_EXPR),
                "NAME_EXPR");
    }

    /**
     * Returns qualifier name tokens before the first namespace separator.
     *
     * @return a fresh unmodifiable list, empty for an unqualified name
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxToken> qualifier() {
        return this.nameParts(true);
    }

    /**
     * Returns name tokens after the first namespace separator, or the sole unqualified name.
     *
     * @return a fresh unmodifiable list, possibly shorter under recovery
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxToken> names() {
        return this.nameParts(false);
    }

    /**
     * Reports whether the node contains a namespace separator.
     *
     * @return {@code true} when the name has a qualifier
     */
    @Contract(pure = true)
    public boolean isQualified() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.COLON_COLON)) != null;
    }

    /**
     * Collects either side of the first namespace separator without exposing text.
     *
     * @param qualifier whether to collect the qualifier side
     * @return a fresh unmodifiable token list
     */
    @NotNull
    private @Unmodifiable List<SyntaxToken> nameParts(final boolean qualifier) {
        final List<SyntaxToken> result = new ArrayList<>();
        final boolean qualified = this.isQualified();
        boolean afterSeparator = false;
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (!(element instanceof SyntaxToken token)) {
                continue;
            }
            if (token.kind().equals(XiniKind.COLON_COLON.kind())) {
                afterSeparator = true;
            } else if ((token.kind().equals(XiniKind.IDENT.kind()) || token.kind().equals(XiniKind.ROOT.kind())
                    || XiniKindSets.SCRIPT_KEYWORDS.contains(token.kind()))
                    && (qualifier ? qualified && !afterSeparator : !qualified || afterSeparator)) {
                result.add(token);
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
        return NodeAccess.describe("NameExprView", this.syntax);
    }
}
