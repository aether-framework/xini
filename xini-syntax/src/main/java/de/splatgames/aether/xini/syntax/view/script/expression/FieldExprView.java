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
 * Provides typed, recovery-tolerant access to one field expr node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code FIELD_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FieldExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Classifies the field-name spelling.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Form {
        /**
         * Identifier or accepted keyword name.
         */
        NAME,
        /**
         * Numeric tuple index.
         */
        TUPLE_INDEX,
        /**
         * Quoted static name.
         */
        QUOTED,
        /**
         * Interpolating template name.
         */
        TEMPLATE
    }

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<FieldExprView> TYPE =
            ViewType.of(XiniKind.FIELD_EXPR.kind(), FieldExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FieldExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.FIELD_EXPR),
                "FIELD_EXPR");
    }

    /**
     * Returns the expression before the dot.
     *
     * @return receiver, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ExprView receiver() {
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxToken token && token.kind().equals(XiniKind.DOT.kind())) {
                return null;
            }
            if (element instanceof SyntaxNode child) {
                return ExprView.TYPE.accepts(child.kind()) ? ExprView.TYPE.cast(child) : null;
            }
        }
        return null;
    }

    /**
     * Returns the token immediately represented behind the dot.
     *
     * @return name token, including a template start, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        boolean afterDot = false;
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxToken token) {
                if (afterDot) {
                    return token;
                }
                afterDot = token.kind().equals(XiniKind.DOT.kind());
            } else if (afterDot && element instanceof SyntaxNode child) {
                return child.firstToken();
            }
        }
        return null;
    }

    /**
     * Classifies the field-name spelling.
     *
     * @return field form, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public Form form() {
        if (this.template() != null) {
            return Form.TEMPLATE;
        }
        final SyntaxToken token = this.nameToken();
        if (token == null) {
            return null;
        }
        final XiniKind kind = XiniKind.of(token.kind());
        if (kind == XiniKind.INT_LITERAL) {
            return Form.TUPLE_INDEX;
        }
        if (kind == XiniKind.STRING || kind == XiniKind.RAW_STRING) {
            return Form.QUOTED;
        }
        return Form.NAME;
    }

    /**
     * Returns an interpolating field-name template.
     *
     * @return template, or {@code null} for another form or recovery
     */
    @Nullable
    @Contract(pure = true)
    public TemplateExprView template() {
        boolean afterDot = false;
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxToken token && token.kind().equals(XiniKind.DOT.kind())) {
                afterDot = true;
            } else if (afterDot && element instanceof SyntaxNode child) {
                return TemplateExprView.TYPE.accepts(child.kind()) ? TemplateExprView.TYPE.cast(child) : null;
            }
        }
        return null;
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
        return NodeAccess.describe("FieldExprView", this.syntax);
    }
}
