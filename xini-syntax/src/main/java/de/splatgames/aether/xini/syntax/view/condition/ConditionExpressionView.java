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

package de.splatgames.aether.xini.syntax.view.condition;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Provides typed access to one expression node in the restricted condition language.
 *
 * <p>Operand access is shallow and preserves recovery: incomplete expressions return fewer operands rather than
 * throwing. Symbol spelling remains available to semantic consumers, while descriptions and validation failures omit
 * source text. The view is immutable and thread-safe.
 *
 * @param syntax wrapped condition expression node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ConditionExpressionView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Classifies condition expression node forms.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Form {
        /**
         * Two-operand comparison or logical expression.
         */
        BINARY,
        /**
         * One-operand logical or numeric prefix expression.
         */
        PREFIX,
        /**
         * Parenthesized expression.
         */
        GROUP,
        /**
         * Boolean, integer or string literal.
         */
        LITERAL,
        /**
         * Dotted symbol reference.
         */
        SYMBOL,
        /**
         * Symbol-defined test.
         */
        DEFINED
    }

    /**
     * Direct operator token kinds.
     */
    @NotNull
    private static final KindSet OPERATORS = XiniKind.KINDS.setOf(XiniKind.EQ_EQ, XiniKind.BANG_EQ,
            XiniKind.LT, XiniKind.LT_EQ, XiniKind.GT, XiniKind.GT_EQ, XiniKind.AMP_AMP,
            XiniKind.PIPE_PIPE, XiniKind.BANG, XiniKind.MINUS);

    /**
     * Literal token kinds accepted by the condition subset.
     */
    @NotNull
    private static final KindSet LITERALS = XiniKind.KINDS.setOf(XiniKind.TRUE, XiniKind.FALSE,
            XiniKind.INT_LITERAL, XiniKind.STRING, XiniKind.RAW_STRING);

    /**
     * Describes every condition expression node kind.
     */
    @NotNull
    public static final ViewType<ConditionExpressionView> TYPE =
            ViewType.of(XiniKindSets.CONDITION_EXPRESSIONS, ConditionExpressionView::new);

    /**
     * Validates that the wrapped node is a condition expression without exposing source text.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConditionExpressionView {
        syntax = ViewSupport.requireKind(syntax, XiniKindSets.CONDITION_EXPRESSIONS, "condition expression");
    }

    /**
     * Returns the form represented by the wrapped node kind.
     *
     * @return expression form
     * @throws IllegalStateException if the validated syntax kind becomes unavailable
     */
    @NotNull
    @Contract(pure = true)
    public Form form() {
        return switch (XiniKind.of(this.syntax.kind())) {
            case BINARY_EXPR -> Form.BINARY;
            case PREFIX_EXPR -> Form.PREFIX;
            case PAREN_EXPR -> Form.GROUP;
            case LITERAL_EXPR -> Form.LITERAL;
            case SYMBOL_REF -> Form.SYMBOL;
            case DEFINED_EXPR -> Form.DEFINED;
            default -> throw new IllegalStateException("validated condition expression has an unsupported kind");
        };
    }

    /**
     * Returns the direct operator token of a binary or prefix expression.
     *
     * @return operator token, or {@code null} for another form or recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken operator() {
        return ViewSupport.firstToken(this.syntax, OPERATORS);
    }

    /**
     * Returns direct expression operands in document order.
     *
     * @return a fresh unmodifiable list, possibly shorter under recovery
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ConditionExpressionView> operands() {
        return ViewSupport.children(this.syntax, TYPE);
    }

    /**
     * Returns the token represented by a literal expression.
     *
     * @return literal token, or {@code null} for another form or recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken literal() {
        return this.form() == Form.LITERAL ? ViewSupport.firstToken(this.syntax, LITERALS) : null;
    }

    /**
     * Returns direct identifier tokens of a symbol reference.
     *
     * @return a fresh unmodifiable list, empty for another form
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxToken> symbolParts() {
        return this.form() == Form.SYMBOL
                ? ViewSupport.tokens(this.syntax, XiniKind.KINDS.setOf(XiniKind.IDENT))
                : Collections.unmodifiableList(new ArrayList<>());
    }

    /**
     * Returns a symbol reference reconstructed from its identifier parts.
     *
     * @return dotted symbol name, or {@code null} for another form or an empty recovered symbol
     */
    @Nullable
    @Contract(pure = true)
    public String symbolName() {
        if (this.form() != Form.SYMBOL) {
            return null;
        }
        final List<SyntaxToken> parts = this.symbolParts();
        if (parts.isEmpty()) {
            return null;
        }
        final StringBuilder name = new StringBuilder();
        for (final SyntaxToken part : parts) {
            if (!name.isEmpty()) {
                name.append('.');
            }
            name.append(part.text());
        }
        return name.toString();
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
        return ViewSupport.describe("ConditionExpressionView", this.syntax);
    }
}
