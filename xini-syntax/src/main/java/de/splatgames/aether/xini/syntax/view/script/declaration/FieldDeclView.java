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
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed access to one named structure or variant field declaration.
 *
 * <p>The view is shallow, immutable, thread-safe and total over recovered field syntax. Its description contains no
 * source text.
 *
 * @param syntax wrapped {@code FIELD_DECL} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FieldDeclView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<FieldDeclView> TYPE = ViewType.of(XiniKind.FIELD_DECL.kind(), FieldDeclView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FieldDeclView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.FIELD_DECL), "FIELD_DECL");
    }

    /**
     * Returns the field name.
     *
     * @return name token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT));
    }

    /**
     * Returns the field type.
     *
     * @return type, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public TypeView type() {
        return NodeAccess.child(this.syntax, TypeView.TYPE, 0);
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
        return NodeAccess.describe("FieldDeclView", this.syntax);
    }
}
