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

package de.splatgames.aether.xini.syntax.view.script.declaration;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides typed access to one script constant declaration.
 *
 * <p>The view exposes syntax only and never evaluates the initializer. It is immutable, thread-safe and total over
 * parser recovery.
 *
 * @param syntax wrapped {@code CONST_DECL} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ConstDeclView(@NotNull SyntaxNode syntax) implements ScriptItemView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<ConstDeclView> TYPE = ViewType.of(XiniKind.CONST_DECL.kind(), ConstDeclView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConstDeclView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.CONST_DECL), "CONST_DECL");
    }

    /**
     * Returns direct attributes in document order.
     *
     * @return a fresh unmodifiable attribute list
     */
    @NotNull
    @Override
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<AttributeView> attributes() {
        return NodeAccess.children(this.syntax, AttributeView.TYPE);
    }

    /**
     * Returns direct library attributes of the form {@code #[name]} in document order.
     *
     * <p>Only library files have them.
     *
     * @return a fresh unmodifiable attribute list
     * @since 0.2.0
     */
    @NotNull
    @ApiStatus.Internal
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<LibraryAttributeView> libraryAttributes() {
        return NodeAccess.children(this.syntax, LibraryAttributeView.TYPE);
    }

    /**
     * Reports whether direct public visibility is present.
     *
     * @return whether {@code pub} is present
     */
    @Contract(pure = true)
    public boolean isPub() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.PUB)) != null;
    }

    /**
     * Returns the constant name.
     *
     * @return name token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT));
    }

    /**
     * Returns the declared constant type.
     *
     * @return type, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public TypeView type() {
        return NodeAccess.child(this.syntax, TypeView.TYPE, 0);
    }

    /**
     * Returns the initializer expression.
     *
     * @return value, or {@code null} under recovery and for a library constant without a value
     */
    @Nullable
    @Contract(pure = true)
    public ExprView value() {
        return NodeAccess.child(this.syntax, ExprView.TYPE, 0);
    }

    /**
     * Returns kind and semantic range without source text.
     *
     * @return bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return NodeAccess.describe("ConstDeclView", this.syntax);
    }
}
