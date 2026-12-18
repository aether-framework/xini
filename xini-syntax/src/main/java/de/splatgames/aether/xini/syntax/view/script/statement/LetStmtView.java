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

package de.splatgames.aether.xini.syntax.view.script.statement;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.PatternView;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed access to one local binding statement.
 *
 * <p>The view is shallow, immutable, thread-safe and total over parser recovery. Its description contains no source
 * text.
 *
 * @param syntax wrapped {@code LET_STMT} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LetStmtView(@NotNull SyntaxNode syntax) implements StmtView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<LetStmtView> TYPE = ViewType.of(XiniKind.LET_STMT.kind(), LetStmtView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LetStmtView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.LET_STMT), "LET_STMT");
    }

    /**
     * Reports whether the binding carries the direct {@code mut} marker.
     *
     * @return whether the binding is mutable
     */
    @Contract(pure = true)
    public boolean isMutable() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.MUT)) != null;
    }

    /**
     * Returns the binding pattern.
     *
     * @return pattern, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public PatternView pattern() {
        return NodeAccess.child(this.syntax, PatternView.TYPE, 0);
    }

    /**
     * Returns the optional type annotation.
     *
     * @return type, or {@code null} when omitted or erroneous
     */
    @Nullable
    @Contract(pure = true)
    public TypeView type() {
        return NodeAccess.child(this.syntax, TypeView.TYPE, 0);
    }

    /**
     * Returns the initializer expression.
     *
     * @return value, or {@code null} under recovery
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
        return NodeAccess.describe("LetStmtView", this.syntax);
    }
}
