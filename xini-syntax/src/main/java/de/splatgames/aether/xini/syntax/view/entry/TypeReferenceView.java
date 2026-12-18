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

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Provides total typed access to one syntactic type reference.
 *
 * <p>A qualifier is returned as its identifier tokens without dots or {@code ::}. Arguments preserve source order, and
 * repeated question marks are counted rather than interpreted. Instances are immutable and thread-safe.
 *
 * @param syntax wrapped {@code TYPE_REFERENCE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TypeReferenceView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<TypeReferenceView> TYPE = ViewType.of(
            XiniKind.TYPE_REFERENCE.kind(), TypeReferenceView::new);

    /**
     * Validates the wrapped reference node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TypeReferenceView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.TYPE_REFERENCE), "TYPE_REFERENCE");
    }

    /**
     * Returns the identifier tokens of the optional type qualifier.
     *
     * @return a fresh unmodifiable list, empty without a qualifier
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxToken> qualifier() {
        final SyntaxNode qualifier = this.syntax.child(XiniKind.TYPE_QUALIFIER.kind());
        return qualifier == null
                ? Collections.unmodifiableList(new ArrayList<>())
                : ViewSupport.tokens(qualifier, XiniKind.KINDS.setOf(XiniKind.IDENT));
    }

    /**
     * Returns the direct identifier that names the referenced type.
     *
     * @return final direct identifier before arguments, or {@code null} when absent
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        SyntaxToken result = null;
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode node && node.kind().equals(XiniKind.TYPE_ARGUMENTS.kind())) {
                break;
            }
            if (element instanceof SyntaxToken token && token.kind().equals(XiniKind.IDENT.kind())) {
                result = token;
            }
        }
        return result;
    }

    /**
     * Returns the referenced type name exactly as written.
     *
     * @return identifier text, or {@code null} when no name token exists
     */
    @Nullable
    @Contract(pure = true)
    public String name() {
        final SyntaxToken token = this.nameToken();
        return token == null ? null : token.text();
    }

    /**
     * Reports whether an angle-bracketed argument node is present.
     *
     * @return {@code true} when type arguments were written
     */
    @Contract(pure = true)
    public boolean hasArguments() {
        return this.syntax.child(XiniKind.TYPE_ARGUMENTS.kind()) != null;
    }

    /**
     * Returns direct type references nested in the argument list.
     *
     * @return a fresh unmodifiable list in source order
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<TypeReferenceView> arguments() {
        final SyntaxNode arguments = this.syntax.child(XiniKind.TYPE_ARGUMENTS.kind());
        if (arguments == null) {
            return Collections.unmodifiableList(new ArrayList<>());
        }
        final List<TypeReferenceView> result = new ArrayList<>();
        for (int index = 0; index < arguments.elementCount(); index++) {
            final SyntaxElement element = arguments.element(index);
            if (element instanceof SyntaxNode node && TYPE.accepts(node.kind())) {
                result.add(TYPE.cast(node));
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Counts direct optional markers after the name or argument list.
     *
     * @return number of direct question-mark tokens
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int optionalMarks() {
        int count = 0;
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxToken token && token.kind().equals(XiniKind.QUESTION.kind())) {
                count++;
            }
        }
        return count;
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
        return ViewSupport.describe("TypeReferenceView", this.syntax);
    }
}
