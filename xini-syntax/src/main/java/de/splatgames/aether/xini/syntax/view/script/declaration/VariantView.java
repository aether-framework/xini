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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides typed access to one enumeration variant.
 *
 * <p>The variant form follows its direct delimiter and does not infer missing syntax during recovery. The view is
 * immutable, thread-safe and source-text-free in descriptions.
 *
 * @param syntax wrapped {@code VARIANT} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record VariantView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<VariantView> TYPE = ViewType.of(XiniKind.VARIANT.kind(), VariantView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public VariantView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.VARIANT), "VARIANT");
    }

    /**
     * Returns the variant name.
     *
     * @return name token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT));
    }

    /**
     * Returns the directly written variant form.
     *
     * @return unit, tuple or structure form
     */
    @NotNull
    @Contract(pure = true)
    public Form form() {
        if (NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.L_PAREN)) != null) {
            return Form.TUPLE;
        }
        // one brace is enough, so a variant that lacks the other keeps its fields
        if (NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.L_BRACE, XiniKind.R_BRACE)) != null) {
            return Form.STRUCT;
        }
        return Form.UNIT;
    }

    /**
     * Returns tuple element types in document order.
     *
     * @return a fresh unmodifiable element list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<TypeView> elements() {
        return NodeAccess.children(this.syntax, TypeView.TYPE);
    }

    /**
     * Returns named structure fields in document order.
     *
     * @return a fresh unmodifiable field list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<FieldDeclView> fields() {
        return NodeAccess.children(this.syntax, FieldDeclView.TYPE);
    }

    /**
     * Identifies the three surface forms of an enumeration variant.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Form {
        /**
         * A name without payload syntax.
         */
        UNIT,
        /**
         * A parenthesized positional payload.
         */
        TUPLE,
        /**
         * A braced named-field payload.
         */
        STRUCT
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
        return NodeAccess.describe("VariantView", this.syntax);
    }
}
