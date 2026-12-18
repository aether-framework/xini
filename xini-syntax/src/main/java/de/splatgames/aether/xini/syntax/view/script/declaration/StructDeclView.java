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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides typed access to one named-field structure declaration.
 *
 * <p>The view is shallow, immutable, thread-safe and total over parser recovery. Its description contains no source
 * text.
 *
 * @param syntax wrapped {@code STRUCT_DECL} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StructDeclView(@NotNull SyntaxNode syntax) implements ScriptItemView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<StructDeclView> TYPE =
            ViewType.of(XiniKind.STRUCT_DECL.kind(), StructDeclView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StructDeclView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.STRUCT_DECL), "STRUCT_DECL");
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
     * Reports whether direct public visibility is present.
     *
     * @return whether {@code pub} is present
     */
    @Contract(pure = true)
    public boolean isPub() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.PUB)) != null;
    }

    /**
     * Returns the structure name.
     *
     * @return name token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT));
    }

    /**
     * Returns field declarations in document order.
     *
     * @return a fresh unmodifiable field list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<FieldDeclView> fields() {
        return NodeAccess.children(this.syntax, FieldDeclView.TYPE);
    }

    /**
     * Reports whether a direct right brace closes the declaration.
     *
     * @return whether the declaration is closed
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
        return NodeAccess.describe("StructDeclView", this.syntax);
    }
}
