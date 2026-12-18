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

package de.splatgames.aether.xini.syntax.view.script.type;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.entry.TypeReferenceView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Provides typed access to a named, qualified or parameterized script type.
 *
 * <p>The legacy type-reference projection remains available for consumers that need only named types. The view is
 * shallow, immutable, thread-safe and total over recovery.
 *
 * @param syntax wrapped {@code TYPE_REFERENCE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record NamedTypeView(@NotNull SyntaxNode syntax) implements TypeView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<NamedTypeView> TYPE =
            ViewType.of(XiniKind.TYPE_REFERENCE.kind(), NamedTypeView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public NamedTypeView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.TYPE_REFERENCE), "TYPE_REFERENCE");
    }

    /**
     * Returns the compatible named-type projection over the same syntax node.
     *
     * @return non-null reference view
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public TypeReferenceView reference() {
        return new TypeReferenceView(this.syntax);
    }

    /**
     * Returns qualifier identifier tokens in document order.
     *
     * @return a fresh unmodifiable qualifier list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxToken> qualifier() {
        final SyntaxNode qualifier = this.syntax.child(XiniKind.TYPE_QUALIFIER.kind());
        return qualifier == null ? Collections.unmodifiableList(new ArrayList<>())
                : NodeAccess.tokens(qualifier, XiniKind.KINDS.setOf(XiniKind.IDENT));
    }

    /**
     * Returns the terminal type name.
     *
     * @return name token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        return NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT));
    }

    /**
     * Returns direct type arguments in document order.
     *
     * @return a fresh unmodifiable argument list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<TypeView> arguments() {
        final SyntaxNode arguments = this.syntax.child(XiniKind.TYPE_ARGUMENTS.kind());
        return arguments == null ? Collections.unmodifiableList(new ArrayList<>())
                : NodeAccess.children(arguments, TypeView.TYPE);
    }

    /**
     * Returns the number of direct optional markers.
     *
     * @return non-negative question-mark count
     */
    @Override
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int optionalMarks() {
        return NodeAccess.tokens(this.syntax, XiniKind.KINDS.setOf(XiniKind.QUESTION, XiniKind.QUESTION_QUESTION))
                .stream().mapToInt(token -> token.kind().equals(XiniKind.QUESTION_QUESTION.kind()) ? 2 : 1).sum();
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
        return NodeAccess.describe("NamedTypeView", this.syntax);
    }
}
