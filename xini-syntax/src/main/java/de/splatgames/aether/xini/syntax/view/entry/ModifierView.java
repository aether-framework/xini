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

package de.splatgames.aether.xini.syntax.view.entry;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides total typed access to one contextual modifier.
 *
 * <p>The parser validates argument shape: most modifiers take none, {@code deprecated} takes one quoted message, and
 * {@code open} takes one or more dotted module names or quoted file names. A repeated known modifier remains
 * structurally well formed even though the parser reports repetition. Instances are immutable and thread-safe.
 *
 * @param syntax wrapped {@code MODIFIER} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ModifierView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<ModifierView> TYPE = ViewType.of(XiniKind.MODIFIER.kind(), ModifierView::new);

    /**
     * Validates the wrapped modifier node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModifierView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.MODIFIER), "MODIFIER");
    }

    /**
     * Returns the contextual keyword or unknown bare-word token.
     *
     * @return first modifier token, or {@code null} only for a hand-built recovered node
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        final SyntaxToken keyword = this.token(XiniKindSets.MODIFIERS);
        return keyword == null ? this.token(XiniKind.KEY_TEXT.kind()) : keyword;
    }

    /**
     * Returns the modifier spelling exactly as written.
     *
     * @return token text, or {@code null} when no name token exists
     */
    @Nullable
    @Contract(pure = true)
    public String name() {
        final SyntaxToken token = this.nameToken();
        return token == null ? null : token.text();
    }

    /**
     * Returns the recognized contextual keyword.
     *
     * @return modifier kind, or {@code null} for an unknown word or missing token
     */
    @Nullable
    @Contract(pure = true)
    public XiniKind keyword() {
        final SyntaxToken token = this.nameToken();
        if (token == null || !XiniKindSets.MODIFIERS.contains(token.kind())) {
            return null;
        }
        return XiniKind.of(token.kind());
    }

    /**
     * Reports whether an argument list opener is present.
     *
     * @return {@code true} when the modifier has an opening parenthesis
     */
    @Contract(pure = true)
    public boolean hasArguments() {
        return this.token(XiniKind.L_PAREN.kind()) != null;
    }

    /**
     * Returns parsed arguments in document order.
     *
     * @return a fresh unmodifiable argument list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ModifierArgumentView> arguments() {
        return this.children(ModifierArgumentView.TYPE);
    }

    /**
     * Reports whether the modifier is known and contains no recovery node.
     *
     * @return {@code true} for parser-accepted modifier syntax
     */
    @Contract(pure = true)
    public boolean isWellFormed() {
        return this.keyword() != null && !this.syntax.containsError();
    }

    /**
     * Returns kind and range without source text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("ModifierView", this.syntax);
    }
}
