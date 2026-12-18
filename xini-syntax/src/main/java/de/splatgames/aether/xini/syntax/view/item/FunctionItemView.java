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

package de.splatgames.aether.xini.syntax.view.item;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Provides total typed access to one embedded function item.
 *
 * <p>Function signatures and bodies remain opaque at this syntax layer. Contextual modifiers, the optional writing
 * marker and the declared name are exposed without interpreting the script language. Instances are immutable and
 * thread-safe.
 *
 * @param syntax wrapped {@code FN_ITEM} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FunctionItemView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<FunctionItemView> TYPE = ViewType.of(XiniKind.FN_ITEM.kind(), FunctionItemView::new);

    /**
     * Validates the wrapped function-item node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FunctionItemView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.FN_ITEM), "FN_ITEM");
    }

    /**
     * Returns contextual modifiers attached before the function.
     *
     * @return a fresh unmodifiable list, empty when no modifier list exists
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ModifierView> modifiers() {
        final SyntaxNode list = this.syntax.child(XiniKind.MODIFIER_LIST.kind());
        return list == null ? Collections.unmodifiableList(new ArrayList<>())
                : ViewSupport.children(list, ModifierView.TYPE);
    }

    /**
     * Reports whether the contextual {@code mut} marker is present.
     *
     * @return {@code true} when a direct {@code KW_MUT} token exists
     */
    @Contract(pure = true)
    public boolean isWriting() {
        return this.token(XiniKind.KW_MUT.kind()) != null;
    }

    /**
     * Returns the function name token.
     *
     * @return name token, or {@code null} for a nameless recovered item
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        return this.token(XiniKind.IDENT.kind());
    }

    /**
     * Returns the function name exactly as written.
     *
     * @return name text, or {@code null} when no name token exists
     */
    @Nullable
    @Contract(pure = true)
    public String name() {
        final SyntaxToken token = this.nameToken();
        return token == null ? null : token.text();
    }

    /**
     * Returns the opaque function script.
     *
     * @return body view, or {@code null} for recovered syntax without a body node
     */
    @Nullable
    @Contract(pure = true)
    public ScriptBodyView body() {
        final SyntaxNode body = this.syntax.child(XiniKind.SCRIPT_BODY.kind());
        return body == null ? null : ScriptBodyView.TYPE.cast(body);
    }

    /**
     * Returns kind and range without function source text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("FunctionItemView", this.syntax);
    }
}
