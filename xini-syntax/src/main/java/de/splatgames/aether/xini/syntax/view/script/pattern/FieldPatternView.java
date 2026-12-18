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
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Provides typed, recovery-tolerant access to one field pattern node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code FIELD_PATTERN} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FieldPatternView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<FieldPatternView> TYPE =
            ViewType.of(XiniKind.FIELD_PATTERN.kind(), FieldPatternView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FieldPatternView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.FIELD_PATTERN),
                "FIELD_PATTERN");
    }

    /**
     * Returns the field name token.
     *
     * @return identifier token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT));
    }

    /**
     * Returns the explicitly written field pattern.
     *
     * @return field pattern, or {@code null} for shorthand or recovery
     */
    @Nullable
    @Contract(pure = true)
    public PatternView pattern() {
        return NodeAccess.child(this.syntax, PatternView.TYPE, 0);
    }

    /**
     * Reports whether the field omits a colon and explicit pattern.
     *
     * @return {@code true} for shorthand syntax
     */
    @Contract(pure = true)
    public boolean isShorthand() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.COLON)) == null;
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
        return NodeAccess.describe("FieldPatternView", this.syntax);
    }
}
