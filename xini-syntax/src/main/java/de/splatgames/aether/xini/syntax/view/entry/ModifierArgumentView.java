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
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides total typed access to one modifier argument.
 *
 * <p>An argument is either one quoted token or a dotted sequence of bare module-name tokens. Dots are structural and
 * are not returned by {@link #nameTokens()}. Instances are immutable and thread-safe.
 *
 * @param syntax wrapped {@code MODIFIER_ARGUMENT} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ModifierArgumentView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<ModifierArgumentView> TYPE = ViewType.of(
            XiniKind.MODIFIER_ARGUMENT.kind(), ModifierArgumentView::new);

    /**
     * Validates the wrapped argument node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModifierArgumentView {
        syntax = ViewSupport.requireKind(
                syntax, XiniKind.KINDS.setOf(XiniKind.MODIFIER_ARGUMENT), "MODIFIER_ARGUMENT");
    }

    /**
     * Reports whether the argument is represented by a quoted token.
     *
     * @return {@code true} for a string or raw-string argument
     */
    @Contract(pure = true)
    public boolean isQuoted() {
        return this.quotedToken() != null;
    }

    /**
     * Returns the quoted argument token.
     *
     * @return string or raw-string token, or {@code null} for a module name
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken quotedToken() {
        return this.token(XiniKind.KINDS.setOf(XiniKind.STRING, XiniKind.RAW_STRING));
    }

    /**
     * Returns bare module-name segments in document order.
     *
     * @return a fresh unmodifiable list, empty for a quoted argument
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxToken> nameTokens() {
        return ViewSupport.tokens(this.syntax, XiniKind.KINDS.setOf(XiniKind.KEY_TEXT));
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
        return ViewSupport.describe("ModifierArgumentView", this.syntax);
    }
}
