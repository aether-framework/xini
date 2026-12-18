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
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides total typed access to an entry type annotation.
 *
 * <p>The parser accepts a name, an optional dotted qualifier ending in {@code ::}, an optional non-empty type-argument
 * list and any number of question marks. Name meaning and generic arity are checked outside the syntax layer. Instances
 * are immutable and thread-safe.
 *
 * @param syntax wrapped {@code TYPE_ANNOTATION} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TypeAnnotationView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<TypeAnnotationView> TYPE = ViewType.of(
            XiniKind.TYPE_ANNOTATION.kind(), TypeAnnotationView::new);

    /**
     * Validates the wrapped annotation node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TypeAnnotationView {
        syntax = ViewSupport.requireKind(
                syntax, XiniKind.KINDS.setOf(XiniKind.TYPE_ANNOTATION), "TYPE_ANNOTATION");
    }

    /**
     * Returns the parsed type reference.
     *
     * @return type reference, or {@code null} when recovery could not build one
     */
    @Nullable
    @Contract(pure = true)
    public TypeReferenceView type() {
        return this.child(TypeReferenceView.TYPE);
    }

    /**
     * Reports whether a type exists and the annotation contains no recovery node.
     *
     * @return {@code true} for parser-accepted type syntax
     */
    @Contract(pure = true)
    public boolean isWellFormed() {
        return this.type() != null && !this.syntax.containsError();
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
        return ViewSupport.describe("TypeAnnotationView", this.syntax);
    }
}
