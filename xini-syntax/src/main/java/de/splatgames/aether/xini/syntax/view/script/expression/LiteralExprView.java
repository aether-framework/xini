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

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed access to one script or condition literal expression.
 *
 * <p>All lexer literal forms are classified without reading their source text. The view is immutable, thread-safe and
 * total over recovered syntax.
 *
 * @param syntax wrapped {@code LITERAL_EXPR} node
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.xini.syntax.view.condition.ConditionExpressionView
 */
public record LiteralExprView(@NotNull SyntaxNode syntax) implements ExprView {

    /**
     * Classifies literal token forms.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Form {
        /**
     * Integer literal.
     */
        INTEGER,
        /**
     * Decimal floating-point literal.
     */
        DECIMAL,
        /**
     * Duration literal.
     */
        DURATION,
        /**
     * Size literal.
     */
        SIZE,
        /**
     * Unit-bearing literal.
     */
        UNIT,
        /**
     * Boolean true literal.
     */
        TRUE,
        /**
     * Boolean false literal.
     */
        FALSE,
        /**
     * Escaped string literal.
     */
        STRING,
        /**
     * Raw string literal.
     */
        RAW_STRING,
        /**
     * Escaped text-block literal.
     */
        TEXT_BLOCK,
        /**
     * Raw text-block literal.
     */
        RAW_TEXT_BLOCK
    }

    /**
     * Literal token kinds accepted by the expression node.
     */
    @NotNull
    private static final KindSet LITERALS = XiniKind.KINDS.setOf(
            XiniKind.INT_LITERAL, XiniKind.FLOAT_LITERAL, XiniKind.DURATION_LITERAL, XiniKind.SIZE_LITERAL,
            XiniKind.UNIT_LITERAL, XiniKind.TRUE, XiniKind.FALSE, XiniKind.STRING, XiniKind.RAW_STRING,
            XiniKind.TEXT_BLOCK, XiniKind.RAW_TEXT_BLOCK);

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<LiteralExprView> TYPE =
            ViewType.of(XiniKind.LITERAL_EXPR.kind(), LiteralExprView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LiteralExprView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.LITERAL_EXPR),
                "LITERAL_EXPR");
    }

    /**
     * Returns the represented literal token.
     *
     * @return literal token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken token() {
        return NodeAccess.firstToken(this.syntax, LITERALS);
    }

    /**
     * Classifies the represented literal token.
     *
     * @return literal form, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public Form form() {
        final SyntaxToken token = this.token();
        if (token == null) {
            return null;
        }
        return switch (XiniKind.of(token.kind())) {
            case INT_LITERAL -> Form.INTEGER;
            case FLOAT_LITERAL -> Form.DECIMAL;
            case DURATION_LITERAL -> Form.DURATION;
            case SIZE_LITERAL -> Form.SIZE;
            case UNIT_LITERAL -> Form.UNIT;
            case TRUE -> Form.TRUE;
            case FALSE -> Form.FALSE;
            case STRING -> Form.STRING;
            case RAW_STRING -> Form.RAW_STRING;
            case TEXT_BLOCK -> Form.TEXT_BLOCK;
            case RAW_TEXT_BLOCK -> Form.RAW_TEXT_BLOCK;
            default -> null;
        };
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
        return NodeAccess.describe("LiteralExprView", this.syntax);
    }
}
