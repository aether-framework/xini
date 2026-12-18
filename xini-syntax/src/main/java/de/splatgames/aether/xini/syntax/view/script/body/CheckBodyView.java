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

package de.splatgames.aether.xini.syntax.view.script.body;

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBodyView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Provides typed access to a structured section-level check body.
 *
 * <p>The body retains its equals token and expression below the existing script-body node. Opaque and empty bodies have
 * no structured projection. Instances are immutable and thread-safe.
 *
 * @param syntax wrapped {@code SCRIPT_BODY} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record CheckBodyView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<CheckBodyView> TYPE = ViewType.of(XiniKind.SCRIPT_BODY.kind(), CheckBodyView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CheckBodyView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.SCRIPT_BODY), "SCRIPT_BODY");
    }

    /**
     * Finds the structured body of one existing check item.
     *
     * @param item check item to inspect
     * @return structured body, or {@code null} for an opaque or empty body
     * @throws NullPointerException if {@code item} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static CheckBodyView find(@NotNull final CheckItemView item) {
        final ScriptBodyView body = Objects.requireNonNull(item, "item").body();
        if (body == null) {
            return null;
        }
        final SyntaxNode syntax = body.syntax();
        for (int index = 0; index < syntax.elementCount(); index++) {
            final SyntaxElement element = syntax.element(index);
            if (element instanceof SyntaxNode) {
                return new CheckBodyView(syntax);
            }
        }
        return null;
    }

    /**
     * Returns the check expression.
     *
     * @return expression, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView expression() {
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
        return NodeAccess.describe("CheckBodyView", this.syntax);
    }
}
