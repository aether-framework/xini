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
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.pattern.PatternView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed, recovery-tolerant access to one match arm node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code MATCH_ARM} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record MatchArmView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<MatchArmView> TYPE =
            ViewType.of(XiniKind.MATCH_ARM.kind(), MatchArmView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MatchArmView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.MATCH_ARM),
                "MATCH_ARM");
    }

    /**
     * Returns the arm pattern.
     *
     * @return pattern, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public PatternView pattern() {
        return NodeAccess.child(this.syntax, PatternView.TYPE, 0);
    }

    /**
     * Returns the optional guard expression.
     *
     * @return guard, or {@code null} when absent or erroneous
     */
    @Nullable
    @Contract(pure = true)
    public ExprView guard() {
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode child && child.kind().equals(XiniKind.MATCH_GUARD.kind())) {
                return NodeAccess.child(child, ExprView.TYPE, 0);
            }
        }
        return null;
    }

    /**
     * Returns the expression behind the match arrow.
     *
     * @return body expression, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView body() {
        boolean afterArrow = false;
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxToken token && token.kind().equals(XiniKind.FAT_ARROW.kind())) {
                afterArrow = true;
            } else if (afterArrow && element instanceof SyntaxNode child) {
                return ExprView.TYPE.accepts(child.kind()) ? ExprView.TYPE.cast(child) : null;
            }
        }
        return null;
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
        return NodeAccess.describe("MatchArmView", this.syntax);
    }
}
