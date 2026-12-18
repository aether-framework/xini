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

package de.splatgames.aether.xini.syntax.view.script.expression;

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed, recovery-tolerant access to one template expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code TEMPLATE_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TemplateExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<TemplateExprView> TYPE =
            ViewType.of(XiniKind.TEMPLATE_EXPR.kind(), TemplateExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TemplateExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.TEMPLATE_EXPR),
                "TEMPLATE_EXPR");
    }

    /**
     * Returns the number of direct text and interpolation parts.
     *
     * @return non-negative part count
     */
    @Contract(pure = true)
    public int partCount() {
        int count = 0;
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if ((element instanceof SyntaxToken token && token.kind().equals(XiniKind.TEMPLATE_TEXT.kind()))
                    || (element instanceof SyntaxNode node && node.kind().equals(XiniKind.INTERPOLATION.kind()))) {
                count++;
            }
        }
        return count;
    }

    /**
     * Returns the text token at one part index.
     *
     * @param part zero-based part index
     * @return text token, or {@code null} when that part is an interpolation
     * @throws IndexOutOfBoundsException if {@code part} is outside the part range
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken textAt(final int part) {
        final SyntaxElement element = this.part(part);
        return element instanceof SyntaxToken token ? token : null;
    }

    /**
     * Returns the interpolation at one part index.
     *
     * @param part zero-based part index
     * @return interpolation, or {@code null} when that part is text
     * @throws IndexOutOfBoundsException if {@code part} is outside the part range
     */
    @Nullable
    @Contract(pure = true)
    public InterpolationView interpolationAt(final int part) {
        final SyntaxElement element = this.part(part);
        return element instanceof SyntaxNode node ? new InterpolationView(node) : null;
    }

    /**
     * Reports whether the template uses a three-unit text-block opener.
     *
     * @return {@code true} for a text-block template
     */
    @Contract(pure = true)
    public boolean isTextBlock() {
        final SyntaxToken start = NodeAccess.firstToken(this.syntax,
                XiniKind.KINDS.setOf(XiniKind.TEMPLATE_START));
        return start != null && start.range().length() == 3;
    }

    /**
     * Reports whether a template-end token is present.
     *
     * @return {@code true} when the lexer retained the closing delimiter
     */
    @Contract(pure = true)
    public boolean isTerminated() {
        final SyntaxToken last = NodeAccess.lastToken(this.syntax);
        return last != null && last.kind().equals(XiniKind.TEMPLATE_END.kind());
    }

    /**
     * Returns one direct template part after validating its public index.
     *
     * @param part zero-based part index
     * @return matching text token or interpolation node
     * @throws IndexOutOfBoundsException if {@code part} is outside the part range
     */
    @NotNull
    private SyntaxElement part(final int part) {
        if (part < 0) {
            throw new IndexOutOfBoundsException("part index is negative: " + part);
        }
        int found = 0;
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if ((element instanceof SyntaxToken token && token.kind().equals(XiniKind.TEMPLATE_TEXT.kind()))
                    || (element instanceof SyntaxNode node && node.kind().equals(XiniKind.INTERPOLATION.kind()))) {
                if (found == part) {
                    return element;
                }
                found++;
            }
        }
        throw new IndexOutOfBoundsException("part index " + part + " outside 0.." + (found - 1));
    }

    /**
     * Returns the kind and semantic range without source text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return NodeAccess.describe("TemplateExprView", this.syntax);
    }
}
