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

package de.splatgames.aether.xini.runtime.eval;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.LongBinaryOperator;

/**
 * Body of a function over {@code int}, {@code i8} and {@code boolean} together with the result it must have.
 *
 * <p>The result is computed while the text is written, with exact numbers and none of the code under test. An operand
 * is evaluated before the operator and the left one before the right one, so the first failure is the result of the
 * whole body.
 *
 * @param text text of the body
 * @param type type of the result
 * @param value expected number, with one for {@code true} and zero for {@code false}
 * @param code code of the expected failure, or {@code null} if the body ends with the value
 * @author Erik Pförtner
 * @since 0.1.0
 */
record KnownExpression(@NotNull String text, @NotNull Type type, long value, @Nullable String code) {

    /**
     * Largest nesting of operators.
     */
    private static final int DEPTH = 4;

    /**
     * Code of a result outside its type.
     */
    @NotNull
    private static final String OVERFLOW = "XINI3001";

    /**
     * Code of a division by zero.
     */
    @NotNull
    private static final String DIVISION_BY_ZERO = "XINI3002";

    /**
     * Type of an expression.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Type {
        /**
         * 32-bit integer.
         */
        INT("int", Integer.MIN_VALUE, Integer.MAX_VALUE),
        /**
         * 8-bit integer.
         */
        I8("i8", Byte.MIN_VALUE, Byte.MAX_VALUE),
        /**
         * Truth value.
         */
        BOOLEAN("boolean", 0L, 1L);

        /**
         * Name a script writes.
         */
        @NotNull
        private final String text;

        /**
         * Smallest number.
         */
        private final long low;

        /**
         * Largest number.
         */
        private final long high;

        /**
         * Creates a type.
         *
         * @param text name a script writes
         * @param low smallest number
         * @param high largest number
         */
        Type(@NotNull final String text, final long low, final long high) {
            this.text = text;
            this.low = low;
            this.high = high;
        }

        /**
         * Returns the type as a script writes it.
         *
         * @return name of the type
         */
        @NotNull
        String text() {
            return this.text;
        }
    }

    /**
     * Writes a body: one variable of each type, whose values are known, and an expression.
     *
     * @param choices source of the decisions
     * @return the body and its result
     */
    @NotNull
    static KnownExpression write(@NotNull final ScriptGenerator.Choices choices) {
        final KnownExpression number = literal(choices, Type.INT);
        final KnownExpression small = literal(choices, Type.I8);
        final KnownExpression truth = literal(choices, Type.BOOLEAN);
        final List<KnownExpression> variables = List.of(
                new KnownExpression("number", Type.INT, number.value, null),
                new KnownExpression("small", Type.I8, small.value, null),
                new KnownExpression("truth", Type.BOOLEAN, truth.value, null));
        final Type type = Type.values()[choices.consumeInt(0, 2)];
        final KnownExpression result = expression(choices, variables, type, DEPTH);
        return new KnownExpression("let number: int = " + number.text + "; let small: i8 = " + small.text
                + "; let truth: boolean = " + truth.text + "; " + result.text, type, result.value, result.code);
    }

    /**
     * Writes an expression.
     *
     * @param choices source of the decisions
     * @param variables the variables
     * @param type type of the expression
     * @param depth remaining depth
     * @return an expression that stands as an operand
     */
    @NotNull
    private static KnownExpression expression(@NotNull final ScriptGenerator.Choices choices,
                                              @NotNull final List<KnownExpression> variables,
                                              @NotNull final Type type, final int depth) {
        final int choice = choices.consumeInt(0, 9);
        if (depth == 0 || choice == 0) {
            return choices.consumeInt(0, 1) == 0
                    ? variables.stream().filter(each -> each.type == type).findFirst().orElseThrow()
                    : literal(choices, type);
        }
        if (choice == 1) {
            final KnownExpression condition = expression(choices, variables, Type.BOOLEAN, depth - 1);
            final KnownExpression first = expression(choices, variables, type, depth - 1);
            final KnownExpression second = expression(choices, variables, type, depth - 1);
            final KnownExpression taken = condition.code != null ? condition : condition.value == 1L ? first : second;
            return new KnownExpression("(if " + condition.text + " { " + first.text + " } else { " + second.text
                    + " })", type, taken.value, taken.code);
        }
        if (choice == 2) {
            final KnownExpression operand = expression(choices, variables, type, depth - 1);
            return type == Type.BOOLEAN
                    ? new KnownExpression("(!" + operand.text + ")", type, 1L - operand.value, operand.code)
                    : checked("(-" + operand.text + ")", type, -operand.value, operand.code);
        }
        return type == Type.BOOLEAN ? truth(choices, variables, depth - 1)
                : number(choices, variables, type, depth - 1);
    }

    /**
     * Writes a constant.
     *
     * @param choices source of the decisions
     * @param type its type
     * @return the constant
     */
    @NotNull
    private static KnownExpression literal(@NotNull final ScriptGenerator.Choices choices, @NotNull final Type type) {
        if (type == Type.BOOLEAN) {
            final int value = choices.consumeInt(0, 1);
            return new KnownExpression(value == 1 ? "true" : "false", type, value, null);
        }
        final int choice = choices.consumeInt(0, 9);
        if (choice >= 8) {
            return new KnownExpression(type.text + (choice == 8 ? "::MIN" : "::MAX"), type,
                    choice == 8 ? type.low : type.high, null);
        }
        final int value = choices.consumeInt(choice < 5 ? -3 : -127, choice < 5 ? 3 : 127);
        return new KnownExpression(value < 0 ? "(" + value + ")" : Integer.toString(value), type, value, null);
    }

    /**
     * Writes an operation whose result is an integer.
     *
     * @param choices source of the decisions
     * @param variables the variables
     * @param type integer type
     * @param depth depth of the operands
     * @return the operation in parentheses
     */
    @NotNull
    private static KnownExpression number(@NotNull final ScriptGenerator.Choices choices,
                                          @NotNull final List<KnownExpression> variables, @NotNull final Type type,
                                          final int depth) {
        final KnownExpression left = expression(choices, variables, type, depth);
        final KnownExpression right = expression(choices, variables, type, depth);
        final String operator = List.of("+", "-", "*", "/", "%", "+%", "-%", "*%", "+|", "-|", "*|", "&", "|", "^")
                .get(choices.consumeInt(0, 13));
        final String text = "(" + left.text + " " + operator + " " + right.text + ")";
        final String failed = left.code != null ? left.code : right.code;
        final boolean divides = operator.equals("/") || operator.equals("%");
        if (failed != null || (divides && right.value == 0L)) {
            return new KnownExpression(text, type, 0L, failed != null ? failed : DIVISION_BY_ZERO);
        }
        final LongBinaryOperator exact = switch (operator.charAt(0)) {
            case '+' -> (first, second) -> first + second;
            case '-' -> (first, second) -> first - second;
            case '*' -> (first, second) -> first * second;
            case '/' -> (first, second) -> first / second;
            case '%' -> (first, second) -> first % second;
            case '&' -> (first, second) -> first & second;
            case '|' -> (first, second) -> first | second;
            default -> (first, second) -> first ^ second;
        };
        // neither operand has more than 32 bits, so the number is exact
        final long value = exact.applyAsLong(left.value, right.value);
        if (operator.length() == 1) {
            return checked(text, type, value, null);
        }
        final long kept = operator.charAt(1) == '|' ? Math.clamp(value, type.low, type.high)
                : type.low + Math.floorMod(value - type.low, type.high - type.low + 1L);
        return new KnownExpression(text, type, kept, null);
    }

    /**
     * Writes a comparison or a short-circuit operation.
     *
     * @param choices source of the decisions
     * @param variables the variables
     * @param depth depth of the operands
     * @return the operation in parentheses
     */
    @NotNull
    private static KnownExpression truth(@NotNull final ScriptGenerator.Choices choices,
                                         @NotNull final List<KnownExpression> variables, final int depth) {
        final Type operands = Type.values()[choices.consumeInt(0, 2)];
        final KnownExpression left = expression(choices, variables, operands, depth);
        final KnownExpression right = expression(choices, variables, operands, depth);
        final String operator = (operands == Type.BOOLEAN ? List.of("&&", "||", "==", "!=", "&&", "||")
                : List.of("<", "<=", "==", "!=", ">", ">=")).get(choices.consumeInt(0, 5));
        final String text = "(" + left.text + " " + operator + " " + right.text + ")";
        final boolean decided = left.code == null
                && ((operator.equals("&&") && left.value == 0L) || (operator.equals("||") && left.value == 1L));
        if (decided) {
            return new KnownExpression(text, Type.BOOLEAN, left.value, null);
        }
        final boolean value = switch (operator) {
            case "&&", "||" -> right.value == 1L;
            case "<" -> left.value < right.value;
            case "<=" -> left.value <= right.value;
            case "==" -> left.value == right.value;
            case "!=" -> left.value != right.value;
            case ">" -> left.value > right.value;
            default -> left.value >= right.value;
        };
        return new KnownExpression(text, Type.BOOLEAN, value ? 1L : 0L, left.code != null ? left.code : right.code);
    }

    /**
     * Creates an expression whose operator fails outside the type.
     *
     * @param text text of the expression
     * @param type its type
     * @param value exact number
     * @param code code of a failure of an operand, or {@code null}
     * @return the expression
     */
    @NotNull
    private static KnownExpression checked(@NotNull final String text, @NotNull final Type type, final long value,
                                           @Nullable final String code) {
        final boolean fits = value >= type.low && value <= type.high;
        return new KnownExpression(text, type, fits ? value : 0L, code != null || fits ? code : OVERFLOW);
    }
}
