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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeRules;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.expression.BlockExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ForExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.IfArmView;
import de.splatgames.aether.xini.syntax.view.script.expression.IfExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MatchArmView;
import de.splatgames.aether.xini.syntax.view.script.expression.MatchExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.WhileExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Where the values of blocks go, read from the syntax.
 *
 * <p>A block without its value is marked at its closing brace only. These questions decide which brace that is and
 * whether the missing value is the result of a function.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class BlockValues {

    /**
     * Value of a result for which no value can be made up.
     */
    static final String UNWRITTEN = "todo()";

    /**
     * Not instantiable.
     */
    private BlockValues() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns a value that can stand where a result of a type is missing, for the author to replace.
     *
     * @param wanted the result type
     * @return the plainest value of the type, or {@link #UNWRITTEN}
     */
    @NotNull
    static String placeholder(@NotNull final CheckType wanted) {
        if (TypeRules.isInteger(wanted)) {
            return "0";
        }
        if (TypeRules.isFloat(wanted)) {
            return "0.0";
        }
        if (wanted.equals(CheckType.BOOLEAN)) {
            return "false";
        }
        if (wanted.equals(CheckType.STRING)) {
            return "\"\"";
        }
        if (wanted.equals(CheckType.DURATION)) {
            return "0s";
        }
        if (wanted.equals(CheckType.SIZE)) {
            return "0B";
        }
        return switch (wanted.form()) {
            case OPTIONAL -> "None";
            case LIST -> "[]";
            default -> UNWRITTEN;
        };
    }

    /**
     * Tells whether an expression is written as a statement and gives no value, such as an {@code if} without
     * {@code else}, a loop, or a choice whose branches all end without a value.
     *
     * <p>A branch that leaves with {@code return} counts, because it gives no value either.
     *
     * @param expression the expression
     * @return {@code true} if no part of it is written to give a value
     */
    static boolean isStatement(@NotNull final ExprView expression) {
        return switch (expression) {
            case final WhileExprView loop -> true;
            case final ForExprView loop -> true;
            case final BlockExprView block -> hasNoValue(block);
            case final IfExprView conditional -> {
                final BlockExprView otherwise = conditional.elseBlock();
                yield otherwise == null || hasNoValue(otherwise) && conditional.arms().stream()
                        .map(IfArmView::block).allMatch(block -> block != null && hasNoValue(block));
            }
            case final MatchExprView match -> !match.arms().isEmpty() && match.arms().stream()
                    .map(MatchArmView::body).allMatch(body -> body instanceof final BlockExprView block
                            && hasNoValue(block));
            default -> false;
        };
    }

    /**
     * Tells whether a block ends without a value.
     *
     * @param block the block
     * @return {@code true} if it has no last expression, or one that is a statement
     */
    private static boolean hasNoValue(@NotNull final BlockExprView block) {
        final ExprView tail = block.tail();
        return tail == null || isStatement(tail);
    }

    /**
     * Returns where the closing brace of a block is.
     *
     * @param block the block
     * @return the span of the brace, or {@code null} if it is not written
     */
    @Nullable
    static Span closingBrace(@NotNull final SyntaxNode block) {
        for (int index = block.elementCount() - 1; index >= 0; index--) {
            final SyntaxElement element = block.element(index);
            if (element.kind().equals(XiniKind.R_BRACE.kind())) {
                return element.span();
            }
        }
        return null;
    }

    /**
     * Tells whether the value of a block is the result of a function or a closure.
     *
     * @param block the block
     * @param function the body of the function being checked, or {@code null} outside one
     * @return {@code true} if the value of the block is returned
     */
    static boolean givesResult(@NotNull final SyntaxNode block, @Nullable final SyntaxNode function) {
        SyntaxNode node = block;
        while (true) {
            if (function != null && node.span().equals(function.span())) {
                return true;
            }
            final SyntaxNode parent = node.parent();
            if (parent == null) {
                return false;
            }
            final XiniKind kind = XiniKind.of(parent.kind());
            if (kind == XiniKind.CLOSURE_EXPR || kind == XiniKind.RETURN_EXPR) {
                return true;
            }
            final boolean passes = switch (kind) {
                case IF_ARM, IF_EXPR, ELSE_ARM, MATCH_ARM, MATCH_EXPR, PAREN_EXPR -> true;
                case BLOCK_EXPR -> {
                    final ExprView tail = new BlockExprView(parent).tail();
                    yield tail != null && tail.syntax().span().equals(node.span());
                }
                default -> false;
            };
            if (!passes) {
                return false;
            }
            node = parent;
        }
    }
}
