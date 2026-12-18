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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Provides typed access to one named-file item import.
 *
 * <p>The view exposes the written path and names without resolving a module. It is immutable, thread-safe and total
 * over parser recovery.
 *
 * @param syntax wrapped {@code USE_DECL} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record UseDeclView(@NotNull SyntaxNode syntax) implements ScriptItemView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<UseDeclView> TYPE = ViewType.of(XiniKind.USE_DECL.kind(), UseDeclView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public UseDeclView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.USE_DECL), "USE_DECL");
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
     * Returns module-path identifier tokens in document order.
     *
     * @return a fresh unmodifiable module list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxToken> module() {
        final SyntaxNode qualifier = this.syntax.child(XiniKind.TYPE_QUALIFIER.kind());
        return qualifier == null ? Collections.unmodifiableList(new ArrayList<>())
                : NodeAccess.tokens(qualifier, XiniKind.KINDS.setOf(XiniKind.IDENT));
    }

    /**
     * Returns the imported item name.
     *
     * @return name token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        return NodeAccess.tokens(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT)).stream()
                .findFirst().orElse(null);
    }

    /**
     * Returns the local alias name.
     *
     * @return alias token, or {@code null} when omitted or erroneous
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken aliasToken() {
        final List<SyntaxToken> names = NodeAccess.tokens(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT));
        return names.size() > 1 ? names.get(1) : null;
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
        return NodeAccess.describe("UseDeclView", this.syntax);
    }
}
