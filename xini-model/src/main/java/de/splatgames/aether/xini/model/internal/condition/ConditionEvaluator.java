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

package de.splatgames.aether.xini.model.internal.condition;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.SymbolType;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.ClassifiedLiteral;
import de.splatgames.aether.xini.model.value.DecodedString;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.LiteralFinding;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.condition.ConditionExpressionView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Checks and evaluates the restricted condition language without recursive calls.
 *
 * <p>The static pass checks every expression in a condition, including operands that dynamic short-circuiting would
 * not visit. The dynamic pass then honors short-circuit operators and reports undefined symbols only at evaluated
 * positions.
 * Malformed recovered shapes yield an error verdict without throwing or duplicating parser diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionEvaluator {

    /**
     * Lowest supported signed integer.
     */
    @NotNull
    private static final BigInteger LONG_MIN = BigInteger.valueOf(Long.MIN_VALUE);
    /**
     * Highest supported signed integer.
     */
    @NotNull
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    /**
     * Prevents construction of the static evaluator.
     */
    private ConditionEvaluator() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks static operand and result types of one well-formed condition.
     *
     * @param condition condition to check
     * @param table current symbols
     * @param reports shared diagnostic factory
     * @param cancellation cooperative token
     * @return {@code true} when no static diagnostic was reported
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static boolean check(@NotNull final ConditionView condition, @NotNull final SymbolDirectives table,
                         @NotNull final ConditionReports reports, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(reports, "reports");
        Objects.requireNonNull(cancellation, "cancellation");
        final ConditionExpressionView root = condition.expression();
        if (root == null) {
            return false;
        }
        final boolean[] reported = {false};
        final ArrayDeque<CheckFrame> stack = new ArrayDeque<>();
        stack.push(new CheckFrame(root));
        StaticType completed = null;
        int visited = 0;
        while (!stack.isEmpty()) {
            if ((visited & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final CheckFrame frame = stack.peek();
            if (completed != null) {
                frame.types.add(completed);
                completed = null;
                continue;
            }
            if (frame.next < frame.operands.size() && !frame.isNegativeInteger()) {
                final ConditionExpressionView operand = frame.operands.get(frame.next);
                frame.next++;
                stack.push(new CheckFrame(operand));
                visited++;
                continue;
            }
            completed = checkFrame(frame, table, reports, reported);
            stack.pop();
            visited++;
        }
        final StaticType result = completed == null ? StaticType.ERROR : completed;
        if (result == StaticType.LONG || result == StaticType.STRING) {
            reports.notBool(condition, root, result.symbolType());
            reported[0] = true;
        }
        return !reported[0];
    }

    /**
     * Evaluates one statically accepted well-formed condition with short-circuiting.
     *
     * @param condition condition to evaluate
     * @param table current symbols
     * @param reports shared diagnostic factory
     * @param cancellation cooperative token
     * @return true, false, or error verdict
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static Verdict evaluate(@NotNull final ConditionView condition, @NotNull final SymbolDirectives table,
                            @NotNull final ConditionReports reports, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(reports, "reports");
        Objects.requireNonNull(cancellation, "cancellation");
        final ConditionExpressionView root = condition.expression();
        if (root == null) {
            return Verdict.ERROR;
        }
        final ArrayDeque<EvalFrame> stack = new ArrayDeque<>();
        stack.push(new EvalFrame(root));
        EvalValue completed = null;
        int visited = 0;
        while (!stack.isEmpty()) {
            if ((visited & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final EvalFrame frame = stack.peek();
            if (completed != null) {
                frame.accept(completed);
                completed = null;
                continue;
            }
            final ConditionExpressionView.Form form = frame.view.form();
            if (form == ConditionExpressionView.Form.LITERAL || form == ConditionExpressionView.Form.SYMBOL
                    || form == ConditionExpressionView.Form.DEFINED || frame.isNegativeInteger()) {
                completed = evaluateLeaf(frame, table, reports);
                stack.pop();
                visited++;
                continue;
            }
            if (form == ConditionExpressionView.Form.GROUP || form == ConditionExpressionView.Form.PREFIX) {
                if (frame.operands.size() != 1) {
                    completed = EvalValue.error();
                    stack.pop();
                } else if (frame.state == 0) {
                    frame.state = 1;
                    stack.push(new EvalFrame(frame.operands.getFirst()));
                } else {
                    completed = evaluateUnary(frame);
                    stack.pop();
                }
                visited++;
                continue;
            }
            if (form != ConditionExpressionView.Form.BINARY || frame.operands.size() != 2
                    || frame.operator == null) {
                completed = EvalValue.error();
                stack.pop();
                visited++;
                continue;
            }
            if (frame.state == 0) {
                frame.state = 1;
                stack.push(new EvalFrame(frame.operands.getFirst()));
                visited++;
                continue;
            }
            if (frame.state == 2) {
                final EvalValue left = Objects.requireNonNull(frame.left, "left");
                if (left.type == StaticType.ERROR) {
                    completed = left;
                    stack.pop();
                } else if (is(frame.operator, XiniKind.AMP_AMP) && !left.booleanValue) {
                    completed = EvalValue.bool(false);
                    stack.pop();
                } else if (is(frame.operator, XiniKind.PIPE_PIPE) && left.booleanValue) {
                    completed = EvalValue.bool(true);
                    stack.pop();
                } else {
                    frame.state = 3;
                    stack.push(new EvalFrame(frame.operands.get(1)));
                }
                visited++;
                continue;
            }
            if (frame.state == 4) {
                completed = evaluateBinary(frame);
                stack.pop();
                visited++;
                continue;
            }
            completed = EvalValue.error();
            stack.pop();
            visited++;
        }
        if (completed == null || completed.type != StaticType.BOOL) {
            return Verdict.ERROR;
        }
        return completed.booleanValue ? Verdict.TRUE : Verdict.FALSE;
    }

    /**
     * Computes the static type of one frame whose children are complete.
     *
     * @param frame completed frame
     * @param table current symbols
     * @param reports shared diagnostic factory
     * @param reported mutable diagnostic flag
     * @return static result type
     */
    @NotNull
    private static StaticType checkFrame(@NotNull final CheckFrame frame, @NotNull final SymbolDirectives table,
                                         @NotNull final ConditionReports reports, @NotNull final boolean[] reported) {
        final ConditionExpressionView.Form form = frame.view.form();
        return switch (form) {
            case LITERAL -> checkLiteral(frame.view, reports, reported);
            case SYMBOL -> {
                final String name = frame.view.symbolName();
                if (name != null && !XiniSymbols.isValidName(name)) {
                    reports.invalidName(frame.view, name);
                    reported[0] = true;
                    yield StaticType.ERROR;
                }
                final SymbolValue value = name == null ? null : table.find(name);
                yield value == null ? StaticType.UNKNOWN : StaticType.of(value.type());
            }
            case DEFINED -> frame.operands.size() == 1 ? StaticType.BOOL : StaticType.ERROR;
            case GROUP -> frame.types.size() == 1 ? frame.types.getFirst() : StaticType.ERROR;
            case PREFIX -> checkPrefix(frame, reports, reported);
            case BINARY -> checkBinary(frame, reports, reported);
        };
    }

    /**
     * Checks one literal expression.
     *
     * @param expression literal expression
     * @param reports shared diagnostic factory
     * @param reported mutable diagnostic flag
     * @return literal static type
     */
    @NotNull
    private static StaticType checkLiteral(@NotNull final ConditionExpressionView expression,
                                           @NotNull final ConditionReports reports, @NotNull final boolean[] reported) {
        final SyntaxToken literal = expression.literal();
        if (literal == null) {
            return StaticType.ERROR;
        }
        if (is(literal, XiniKind.TRUE) || is(literal, XiniKind.FALSE)) {
            return StaticType.BOOL;
        }
        if (is(literal, XiniKind.STRING) || is(literal, XiniKind.RAW_STRING)) {
            final DecodedString decoded = decode(literal);
            if (decoded.outcome() == DecodedString.Outcome.INVALID_ESCAPE) {
                reports.unknownEscape(literal);
                reported[0] = true;
                return StaticType.ERROR;
            }
            return decoded.isDecoded() ? StaticType.STRING : StaticType.ERROR;
        }
        if (is(literal, XiniKind.INT_LITERAL)) {
            if (longValue(literal.text()) == null) {
                reports.integerOutOfRange(literal.span(), literal.text());
                reported[0] = true;
                return StaticType.ERROR;
            }
            return StaticType.LONG;
        }
        return StaticType.ERROR;
    }

    /**
     * Checks one prefix expression, including the special negative-integer shape.
     *
     * @param frame completed prefix frame
     * @param reports shared diagnostic factory
     * @param reported mutable diagnostic flag
     * @return prefix result type
     */
    @NotNull
    private static StaticType checkPrefix(@NotNull final CheckFrame frame, @NotNull final ConditionReports reports,
                                          @NotNull final boolean[] reported) {
        if (frame.operator == null || frame.operands.size() != 1) {
            return StaticType.ERROR;
        }
        if (frame.isNegativeInteger()) {
            final SyntaxToken literal = frame.operands.getFirst().literal();
            if (literal == null || longValue("-" + literal.text()) == null) {
                reports.integerOutOfRange(frame.view.syntax().span(),
                        literal == null ? "-" : "-" + literal.text());
                reported[0] = true;
                return StaticType.ERROR;
            }
            return StaticType.LONG;
        }
        if (!is(frame.operator, XiniKind.BANG) || frame.types.size() != 1) {
            return StaticType.ERROR;
        }
        final StaticType operand = frame.types.getFirst();
        if (operand == StaticType.LONG || operand == StaticType.STRING) {
            reports.operandTypes(frame.operator, frame.operands.getFirst().syntax().span(), operand.symbolType(),
                    null, null);
            reported[0] = true;
            return StaticType.ERROR;
        }
        return operand == StaticType.ERROR ? StaticType.ERROR : StaticType.BOOL;
    }

    /**
     * Checks one binary operator against known child types.
     *
     * @param frame completed binary frame
     * @param reports shared diagnostic factory
     * @param reported mutable diagnostic flag
     * @return binary result type
     */
    @NotNull
    private static StaticType checkBinary(@NotNull final CheckFrame frame, @NotNull final ConditionReports reports,
                                          @NotNull final boolean[] reported) {
        if (frame.operator == null || frame.operands.size() != 2 || frame.types.size() != 2) {
            return StaticType.ERROR;
        }
        final StaticType left = frame.types.getFirst();
        final StaticType right = frame.types.get(1);
        if (left == StaticType.ERROR || right == StaticType.ERROR) {
            return StaticType.ERROR;
        }
        boolean wrong = false;
        if (is(frame.operator, XiniKind.AMP_AMP) || is(frame.operator, XiniKind.PIPE_PIPE)) {
            wrong = (isKnown(left) && left != StaticType.BOOL)
                    || (isKnown(right) && right != StaticType.BOOL);
        } else if (is(frame.operator, XiniKind.EQ_EQ) || is(frame.operator, XiniKind.BANG_EQ)) {
            wrong = isKnown(left) && isKnown(right) && left != right;
        } else if (isOrdered(frame.operator)) {
            wrong = (isKnown(left) && left != StaticType.LONG)
                    || (isKnown(right) && right != StaticType.LONG);
        } else {
            return StaticType.ERROR;
        }
        if (wrong) {
            final StaticType reportLeft = isKnown(left) ? left : right;
            final StaticType reportRight = isKnown(left) && isKnown(right) ? right : null;
            final int leftIndex = isKnown(left) ? 0 : 1;
            reports.operandTypes(frame.operator, frame.operands.get(leftIndex).syntax().span(),
                    reportLeft.symbolType(), reportRight == null ? null : frame.operands.get(1).syntax().span(),
                    reportRight == null ? null : reportRight.symbolType());
            reported[0] = true;
            return StaticType.ERROR;
        }
        return StaticType.BOOL;
    }

    /**
     * Evaluates a leaf expression or negative integer prefix.
     *
     * @param frame leaf frame
     * @param table current symbols
     * @param reports shared diagnostic factory
     * @return evaluated value or defensive error
     */
    @NotNull
    private static EvalValue evaluateLeaf(@NotNull final EvalFrame frame, @NotNull final SymbolDirectives table,
                                          @NotNull final ConditionReports reports) {
        if (frame.isNegativeInteger()) {
            final SyntaxToken literal = frame.operands.getFirst().literal();
            final Long value = literal == null ? null : longValue("-" + literal.text());
            return value == null ? EvalValue.error() : EvalValue.longValue(value);
        }
        return switch (frame.view.form()) {
            case LITERAL -> evaluateLiteral(frame.view);
            case SYMBOL -> {
                final String name = frame.view.symbolName();
                if (name == null) {
                    yield EvalValue.error();
                }
                final SymbolValue value = table.find(name);
                if (!(value instanceof final SymbolValue.Constant constant)) {
                    reports.undefinedSymbol(frame.view, name);
                    yield EvalValue.error();
                }
                yield EvalValue.of(constant);
            }
            case DEFINED -> {
                if (frame.operands.size() != 1) {
                    yield EvalValue.error();
                }
                final String name = frame.operands.getFirst().symbolName();
                yield name == null ? EvalValue.error() : EvalValue.bool(table.isDefined(name));
            }
            case BINARY, PREFIX, GROUP -> EvalValue.error();
        };
    }

    /**
     * Evaluates one literal expression after static checking.
     *
     * @param expression literal expression
     * @return literal value or defensive error
     */
    @NotNull
    private static EvalValue evaluateLiteral(@NotNull final ConditionExpressionView expression) {
        final SyntaxToken literal = expression.literal();
        if (literal == null) {
            return EvalValue.error();
        }
        if (is(literal, XiniKind.TRUE)) {
            return EvalValue.bool(true);
        }
        if (is(literal, XiniKind.FALSE)) {
            return EvalValue.bool(false);
        }
        if (is(literal, XiniKind.INT_LITERAL)) {
            final Long value = longValue(literal.text());
            return value == null ? EvalValue.error() : EvalValue.longValue(value);
        }
        if (is(literal, XiniKind.STRING) || is(literal, XiniKind.RAW_STRING)) {
            final DecodedString decoded = decode(literal);
            return decoded.isDecoded()
                    ? EvalValue.string(Objects.requireNonNull(decoded.value(), "decoded.value")) : EvalValue.error();
        }
        return EvalValue.error();
    }

    /**
     * Evaluates a group or logical prefix after its child returns.
     *
     * @param frame completed unary frame
     * @return evaluated value
     */
    @NotNull
    private static EvalValue evaluateUnary(@NotNull final EvalFrame frame) {
        final EvalValue value = Objects.requireNonNull(frame.left, "left");
        if (frame.view.form() == ConditionExpressionView.Form.GROUP) {
            return value;
        }
        return frame.operator != null && is(frame.operator, XiniKind.BANG) && value.type == StaticType.BOOL
                ? EvalValue.bool(!value.booleanValue) : EvalValue.error();
    }

    /**
     * Evaluates one binary operator after both selected operands return.
     *
     * @param frame completed binary frame
     * @return evaluated boolean or defensive error
     */
    @NotNull
    private static EvalValue evaluateBinary(@NotNull final EvalFrame frame) {
        final EvalValue left = Objects.requireNonNull(frame.left, "left");
        final EvalValue right = Objects.requireNonNull(frame.right, "right");
        if (left.type == StaticType.ERROR || right.type == StaticType.ERROR || frame.operator == null) {
            return EvalValue.error();
        }
        if (is(frame.operator, XiniKind.AMP_AMP)) {
            return left.type == StaticType.BOOL && right.type == StaticType.BOOL
                    ? EvalValue.bool(left.booleanValue && right.booleanValue) : EvalValue.error();
        }
        if (is(frame.operator, XiniKind.PIPE_PIPE)) {
            return left.type == StaticType.BOOL && right.type == StaticType.BOOL
                    ? EvalValue.bool(left.booleanValue || right.booleanValue) : EvalValue.error();
        }
        if (left.type != right.type) {
            return EvalValue.error();
        }
        final int comparison = switch (left.type) {
            case BOOL -> Boolean.compare(left.booleanValue, right.booleanValue);
            case LONG -> Long.compare(left.longValue, right.longValue);
            case STRING -> Objects.requireNonNull(left.stringValue, "left string")
                    .compareTo(Objects.requireNonNull(right.stringValue, "right string"));
            case UNKNOWN, ERROR -> 0;
        };
        if (is(frame.operator, XiniKind.EQ_EQ)) {
            return EvalValue.bool(comparison == 0);
        }
        if (is(frame.operator, XiniKind.BANG_EQ)) {
            return EvalValue.bool(comparison != 0);
        }
        if (left.type != StaticType.LONG) {
            return EvalValue.error();
        }
        if (is(frame.operator, XiniKind.LT)) {
            return EvalValue.bool(comparison < 0);
        }
        if (is(frame.operator, XiniKind.LT_EQ)) {
            return EvalValue.bool(comparison <= 0);
        }
        if (is(frame.operator, XiniKind.GT)) {
            return EvalValue.bool(comparison > 0);
        }
        return is(frame.operator, XiniKind.GT_EQ) ? EvalValue.bool(comparison >= 0) : EvalValue.error();
    }

    /**
     * Decodes a one-line condition string token.
     *
     * @param token string or raw-string token
     * @return decoding result
     */
    @NotNull
    private static DecodedString decode(@NotNull final SyntaxToken token) {
        final StringValueView.Form form = is(token, XiniKind.STRING)
                ? StringValueView.Form.STRING : StringValueView.Form.RAW_STRING;
        return StringLiterals.decode(form, token.text());
    }

    /**
     * Classifies one signed integer spelling for the condition language.
     *
     * @param text complete spelling, optionally with a leading minus
     * @return signed value, or {@code null} when the spelling is not a supported long
     */
    @Nullable
    private static Long longValue(@NotNull final String text) {
        final ClassifiedLiteral classified = LiteralClassifier.classify(text);
        final XiniValue value = classified.value();
        if (value instanceof final XiniValue.Int integer
                && (integer.type().equals(XiniType.LONG) || integer.isAdaptable())
                && integer.value().compareTo(LONG_MIN) >= 0 && integer.value().compareTo(LONG_MAX) <= 0) {
            return integer.value().longValueExact();
        }
        for (final LiteralFinding finding : classified.findings()) {
            if (finding.kind() == LiteralFinding.Kind.NUMBER_OUT_OF_RANGE) {
                return null;
            }
        }
        return null;
    }

    /**
     * Reports whether a static type carries a known runtime category.
     *
     * @param type candidate static type
     * @return whether the type is boolean, long, or string
     */
    private static boolean isKnown(@NotNull final StaticType type) {
        return type == StaticType.BOOL || type == StaticType.LONG || type == StaticType.STRING;
    }

    /**
     * Reports whether a token has one XINI kind.
     *
     * @param token token to inspect
     * @param kind expected kind
     * @return kind equality
     */
    private static boolean is(@NotNull final SyntaxToken token, @NotNull final XiniKind kind) {
        return token.kind().equals(kind.kind());
    }

    /**
     * Reports whether a token is one ordered comparison operator.
     *
     * @param token operator token
     * @return whether the token is less, less-equal, greater, or greater-equal
     */
    private static boolean isOrdered(@NotNull final SyntaxToken token) {
        return is(token, XiniKind.LT) || is(token, XiniKind.LT_EQ)
                || is(token, XiniKind.GT) || is(token, XiniKind.GT_EQ);
    }

    /**
     * Classifies dynamic evaluation outcomes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Verdict {
        /**
         * The condition evaluates to true.
         */
        TRUE,
        /**
         * The condition evaluates to false.
         */
        FALSE,
        /**
         * Evaluation cannot produce a boolean value.
         */
        ERROR
    }

    /**
     * Carries static checker categories, including cascade-suppression states.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum StaticType {
        /**
         * Boolean value.
         */
        BOOL,
        /**
         * Signed long value.
         */
        LONG,
        /**
         * String value.
         */
        STRING,
        /**
         * Undefined symbol not diagnosed during static checking.
         */
        UNKNOWN,
        /**
         * Malformed shape or an already diagnosed child.
         */
        ERROR;

        /**
         * Maps one public symbol type.
         *
         * @param type public symbol type
         * @return checker category
         */
        @NotNull
        private static StaticType of(@NotNull final SymbolType type) {
            return switch (type) {
                case BOOL -> BOOL;
                case LONG -> LONG;
                case STRING -> STRING;
            };
        }

        /**
         * Maps a known checker category back to a public symbol type.
         *
         * @return public symbol type
         * @throws IllegalStateException for unknown or error categories
         */
        @NotNull
        private SymbolType symbolType() {
            return switch (this) {
                case BOOL -> SymbolType.BOOL;
                case LONG -> SymbolType.LONG;
                case STRING -> SymbolType.STRING;
                case UNKNOWN, ERROR -> throw new IllegalStateException("no symbol type for " + this);
            };
        }
    }

    /**
     * Holds one iterative static-check frame and its cached operand list.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CheckFrame {
        /**
         * Expression under inspection.
         */
        @NotNull
        private final ConditionExpressionView view;
        /**
         * Cached shallow operands.
         */
        @NotNull
        private final List<ConditionExpressionView> operands;
        /**
         * Direct operator token.
         */
        @Nullable
        private final SyntaxToken operator;
        /**
         * Completed child types in operand order.
         */
        @NotNull
        private final List<StaticType> types = new ArrayList<>(2);
        /**
         * Index of the next child to visit.
         */
        private int next;

        /**
         * Caches one expression's allocating view accessors exactly once.
         *
         * @param view expression view
         */
        private CheckFrame(@NotNull final ConditionExpressionView view) {
            this.view = view;
            this.operands = view.operands();
            this.operator = view.operator();
        }

        /**
         * Reports whether this frame is a minus applied directly to one integer literal.
         *
         * @return special negative-integer shape
         */
        private boolean isNegativeInteger() {
            return this.view.form() == ConditionExpressionView.Form.PREFIX && this.operator != null
                    && is(this.operator, XiniKind.MINUS) && this.operands.size() == 1
                    && this.operands.getFirst().form() == ConditionExpressionView.Form.LITERAL
                    && this.operands.getFirst().literal() != null
                    && is(Objects.requireNonNull(this.operands.getFirst().literal(), "literal"), XiniKind.INT_LITERAL);
        }
    }

    /**
     * Holds one iterative dynamic-evaluation frame and child state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EvalFrame {
        /**
         * Expression under evaluation.
         */
        @NotNull
        private final ConditionExpressionView view;
        /**
         * Cached shallow operands.
         */
        @NotNull
        private final List<ConditionExpressionView> operands;
        /**
         * Direct operator token.
         */
        @Nullable
        private final SyntaxToken operator;
        /**
         * First completed child.
         */
        @Nullable
        private EvalValue left;
        /**
         * Second completed child.
         */
        @Nullable
        private EvalValue right;
        /**
         * Evaluation state: zero, waiting left, left ready, waiting right, or both ready.
         */
        private int state;

        /**
         * Caches one expression's allocating view accessors exactly once.
         *
         * @param view expression view
         */
        private EvalFrame(@NotNull final ConditionExpressionView view) {
            this.view = view;
            this.operands = view.operands();
            this.operator = view.operator();
        }

        /**
         * Accepts a completed child according to the current waiting state.
         *
         * @param value completed child value
         */
        private void accept(@NotNull final EvalValue value) {
            if (this.state == 1) {
                this.left = value;
                this.state = 2;
            } else if (this.state == 3) {
                this.right = value;
                this.state = 4;
            } else {
                this.left = EvalValue.error();
                this.state = 2;
            }
        }

        /**
         * Reports whether this frame is a minus applied directly to one integer literal.
         *
         * @return special negative-integer shape
         */
        private boolean isNegativeInteger() {
            return this.view.form() == ConditionExpressionView.Form.PREFIX && this.operator != null
                    && is(this.operator, XiniKind.MINUS) && this.operands.size() == 1
                    && this.operands.getFirst().form() == ConditionExpressionView.Form.LITERAL
                    && this.operands.getFirst().literal() != null
                    && is(Objects.requireNonNull(this.operands.getFirst().literal(), "literal"), XiniKind.INT_LITERAL);
        }
    }

    /**
     * Stores one typed dynamic value without boxing scalar payloads.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EvalValue {
        /**
         * Runtime type or error marker.
         */
        @NotNull
        private final StaticType type;
        /**
         * Boolean payload.
         */
        private final boolean booleanValue;
        /**
         * Long payload.
         */
        private final long longValue;
        /**
         * String payload.
         */
        @Nullable
        private final String stringValue;

        /**
         * Stores one selected payload.
         *
         * @param type payload type
         * @param booleanValue boolean payload
         * @param longValue long payload
         * @param stringValue string payload
         */
        private EvalValue(@NotNull final StaticType type, final boolean booleanValue, final long longValue,
                          @Nullable final String stringValue) {
            this.type = type;
            this.booleanValue = booleanValue;
            this.longValue = longValue;
            this.stringValue = stringValue;
        }

        /**
         * Converts one public symbol constant.
         *
         * @param value symbol constant
         * @return evaluator value
         */
        @NotNull
        private static EvalValue of(@NotNull final SymbolValue.Constant value) {
            return switch (value.type()) {
                case BOOL -> bool(value.booleanValue());
                case LONG -> longValue(value.longValue());
                case STRING -> string(value.stringValue());
            };
        }

        /**
         * Creates a boolean evaluator value.
         *
         * @param value payload
         * @return evaluator value
         */
        @NotNull
        private static EvalValue bool(final boolean value) {
            return new EvalValue(StaticType.BOOL, value, 0L, null);
        }

        /**
         * Creates a signed-long evaluator value.
         *
         * @param value payload
         * @return evaluator value
         */
        @NotNull
        private static EvalValue longValue(final long value) {
            return new EvalValue(StaticType.LONG, false, value, null);
        }

        /**
         * Creates a string evaluator value.
         *
         * @param value payload
         * @return evaluator value
         */
        @NotNull
        private static EvalValue string(@NotNull final String value) {
            return new EvalValue(StaticType.STRING, false, 0L, value);
        }

        /**
         * Creates a defensive malformed-shape marker.
         *
         * @return evaluator error
         */
        @NotNull
        private static EvalValue error() {
            return new EvalValue(StaticType.ERROR, false, 0L, null);
        }
    }
}
