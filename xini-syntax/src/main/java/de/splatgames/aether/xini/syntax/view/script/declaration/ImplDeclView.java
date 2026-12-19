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
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides typed access to one inherent implementation declaration.
 *
 * <p>The view exposes the named target and direct methods without resolving either. It is immutable, thread-safe and
 * total over parser recovery.
 *
 * @param syntax wrapped {@code IMPL_DECL} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ImplDeclView(@NotNull SyntaxNode syntax) implements ScriptItemView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<ImplDeclView> TYPE = ViewType.of(XiniKind.IMPL_DECL.kind(), ImplDeclView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ImplDeclView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.IMPL_DECL), "IMPL_DECL");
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
     * Returns the declared type parameters.
     *
     * <p>Only library files have them.
     *
     * @return type parameter list, or {@code null} when absent
     * @since 0.2.0
     */
    @Nullable
    @ApiStatus.Internal
    @Contract(pure = true)
    public TypeParamListView typeParameters() {
        return NodeAccess.child(this.syntax, TypeParamListView.TYPE, 0);
    }

    /**
     * Returns the type that a library implementation is written for.
     *
     * <p>Only library files implement a type expression such as {@code List<T>} or {@code T?}.
     *
     * @return receiver type, or {@code null} under recovery and in every file that is not a library file
     * @since 0.2.0
     */
    @Nullable
    @ApiStatus.Internal
    @Contract(pure = true)
    public TypeView receiver() {
        return NodeAccess.child(this.syntax, TypeView.TYPE, 0);
    }

    /**
     * Returns the constants of a library implementation in document order.
     *
     * @return a fresh unmodifiable constant list, empty in every file that is not a library file
     * @since 0.2.0
     */
    @NotNull
    @ApiStatus.Internal
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ConstDeclView> constants() {
        return NodeAccess.children(this.syntax, ConstDeclView.TYPE);
    }

    /**
     * Returns the implemented type name token.
     *
     * @return type name, or {@code null} under recovery and in a library file, where {@code receiver()} has the type
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken typeNameToken() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT));
    }

    /**
     * Returns implementation methods in document order.
     *
     * @return a fresh unmodifiable method list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<FnDeclView> methods() {
        return NodeAccess.children(this.syntax, FnDeclView.TYPE);
    }

    /**
     * Reports whether a direct right brace closes the implementation body.
     *
     * @return whether the implementation body is closed
     */
    @Contract(pure = true)
    public boolean isClosed() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.R_BRACE)) != null;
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
        return NodeAccess.describe("ImplDeclView", this.syntax);
    }
}
