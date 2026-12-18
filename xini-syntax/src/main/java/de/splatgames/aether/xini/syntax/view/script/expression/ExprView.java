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

import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Represents the closed set of structured script expression views.
 *
 * <p>Views inspect direct children and remain total over recovered syntax: a missing or erroneous operand appears as
 * {@code null} or is absent from a returned list. Every implementation is immutable and thread-safe. Condition syntax
 * shares the literal, parenthesized, prefix and binary node kinds, but condition-only operands are not script
 * expressions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.xini.syntax.view.condition.ConditionExpressionView
 */
public sealed interface ExprView extends AstView
        permits LiteralExprView, TemplateExprView, NameExprView, AnchorExprView, ParenExprView, TupleExprView,
        ListExprView, MapExprView, StructExprView, BlockExprView, IfExprView, MatchExprView, LoopExprView,
        WhileExprView, ForExprView, ClosureExprView, ReturnExprView, BreakExprView, ContinueExprView, PrefixExprView,
        BinaryExprView, FieldExprView, MethodCallExprView, CallExprView, IndexExprView, TryExprView {

    /**
     * Describes every concrete script expression in grammar declaration order.
     */
    @NotNull
    @SuppressWarnings("ClassInitializationDeadlock")
    ViewType<ExprView> TYPE = ViewType.union(
            ViewType.of(XiniKind.LITERAL_EXPR.kind(), LiteralExprView::new),
            ViewType.of(XiniKind.TEMPLATE_EXPR.kind(), TemplateExprView::new),
            ViewType.of(XiniKind.NAME_EXPR.kind(), NameExprView::new),
            ViewType.of(XiniKind.ANCHOR_EXPR.kind(), AnchorExprView::new),
            ViewType.of(XiniKind.PAREN_EXPR.kind(), ParenExprView::new),
            ViewType.of(XiniKind.TUPLE_EXPR.kind(), TupleExprView::new),
            ViewType.of(XiniKind.LIST_EXPR.kind(), ListExprView::new),
            ViewType.of(XiniKind.MAP_EXPR.kind(), MapExprView::new),
            ViewType.of(XiniKind.STRUCT_EXPR.kind(), StructExprView::new),
            ViewType.of(XiniKind.BLOCK_EXPR.kind(), BlockExprView::new),
            ViewType.of(XiniKind.IF_EXPR.kind(), IfExprView::new),
            ViewType.of(XiniKind.MATCH_EXPR.kind(), MatchExprView::new),
            ViewType.of(XiniKind.LOOP_EXPR.kind(), LoopExprView::new),
            ViewType.of(XiniKind.WHILE_EXPR.kind(), WhileExprView::new),
            ViewType.of(XiniKind.FOR_EXPR.kind(), ForExprView::new),
            ViewType.of(XiniKind.CLOSURE_EXPR.kind(), ClosureExprView::new),
            ViewType.of(XiniKind.RETURN_EXPR.kind(), ReturnExprView::new),
            ViewType.of(XiniKind.BREAK_EXPR.kind(), BreakExprView::new),
            ViewType.of(XiniKind.CONTINUE_EXPR.kind(), ContinueExprView::new),
            ViewType.of(XiniKind.PREFIX_EXPR.kind(), PrefixExprView::new),
            ViewType.of(XiniKind.BINARY_EXPR.kind(), BinaryExprView::new),
            ViewType.of(XiniKind.FIELD_EXPR.kind(), FieldExprView::new),
            ViewType.of(XiniKind.METHOD_CALL_EXPR.kind(), MethodCallExprView::new),
            ViewType.of(XiniKind.CALL_EXPR.kind(), CallExprView::new),
            ViewType.of(XiniKind.INDEX_EXPR.kind(), IndexExprView::new),
            ViewType.of(XiniKind.TRY_EXPR.kind(), TryExprView::new));

    /**
     * Reports whether the wrapped expression contains no recovery node.
     *
     * @return {@code true} when the complete subtree contains no error
     */
    @Contract(pure = true)
    default boolean isWellFormed() {
        return !this.syntax().containsError();
    }
}
