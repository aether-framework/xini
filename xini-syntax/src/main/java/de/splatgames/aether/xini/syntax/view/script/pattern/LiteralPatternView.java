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

package de.splatgames.aether.xini.syntax.view.script.pattern;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.Nullable;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Provides typed, recovery-tolerant access to one literal pattern node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code LITERAL_PATTERN} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LiteralPatternView(@NotNull SyntaxNode syntax) implements PatternView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<LiteralPatternView> TYPE =
            ViewType.of(XiniKind.LITERAL_PATTERN.kind(), LiteralPatternView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LiteralPatternView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.LITERAL_PATTERN),
                "LITERAL_PATTERN");
    }

    /**
     * Returns the literal token, excluding an optional sign.
     *
     * @return literal token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken token() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(
                XiniKind.INT_LITERAL, XiniKind.FLOAT_LITERAL, XiniKind.DURATION_LITERAL, XiniKind.SIZE_LITERAL,
                XiniKind.UNIT_LITERAL, XiniKind.STRING, XiniKind.RAW_STRING, XiniKind.TRUE, XiniKind.FALSE));
    }

    /**
     * Reports whether the pattern has a leading minus sign.
     *
     * @return {@code true} for a negative literal pattern
     */
    @Contract(pure = true)
    public boolean isNegative() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.MINUS)) != null;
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
        return NodeAccess.describe("LiteralPatternView", this.syntax);
    }
}
