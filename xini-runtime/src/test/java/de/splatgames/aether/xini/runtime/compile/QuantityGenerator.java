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

package de.splatgames.aether.xini.runtime.compile;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Generates a function whose body computes with quantities, together with its result computed independently.
 *
 * <p>The result is computed in {@link BigInteger} from the factors of the units, then checked against the range of the
 * base type, wrapped modulo its width or clamped to it, as the operator demands. Operands are evaluated from left to
 * right, so the first operand that traps decides the trap. The generator never asks the executor anything.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityGenerator {

    /**
     * Unit declarations before the script block of every program.
     */
    @NotNull
    static final String UNITS = """
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Health: int { hp = 1, heart = 2hp }
            unit Px: u16 { px = 1, tile = 16px }
            unit Big: u64 { bit = 1, word = 8bit }
            """;

    /**
     * Code of an integer outside its range.
     */
    @NotNull
    static final String OVERFLOW = "XINI3001";

    /**
     * Code of a division by zero.
     */
    @NotNull
    static final String DIVISION = "XINI3002";

    /**
     * Depth of the generated expression below its root.
     */
    private static final int DEPTH = 3;

    /**
     * Values of the integer literals, small ones and some that reach the edges of a range.
     */
    @NotNull
    private static final List<Long> SMALL = List.of(0L, 1L, 2L, 3L, 5L, 7L, 20L, -1L, -3L, 100L, 1_000L,
            Long.MAX_VALUE, 4_294_967_296L, 2_147_483_647L);

    /**
     * Values of the bound variables, chosen once per program.
     */
    @NotNull
    private static final List<BigInteger> EDGES = List.of(BigInteger.ZERO, BigInteger.ONE, BigInteger.TWO,
            BigInteger.valueOf(-1L), BigInteger.valueOf(-128L), BigInteger.valueOf(127L), BigInteger.valueOf(65_535L),
            BigInteger.valueOf(4_294_967_295L), BigInteger.valueOf(Integer.MAX_VALUE),
            BigInteger.valueOf(Integer.MIN_VALUE), BigInteger.valueOf(Long.MAX_VALUE),
            BigInteger.valueOf(Long.MIN_VALUE), BigInteger.valueOf(17L), BigInteger.valueOf(-40L));

    /**
     * Operator suffixes of the policies: checked, wrapping and saturating.
     */
    @NotNull
    private static final List<String> POLICIES = List.of("", "%", "|");

    /**
     * Source of the decisions.
     */
    @NotNull
    private final Choices choices;

    /**
     * Forms the program contains.
     */
    @NotNull
    private final Set<Form> forms = EnumSet.noneOf(Form.class);

    /**
     * Number of wrapping operators whose exact result was out of range.
     */
    private int wrapped;

    /**
     * Number of saturating operators whose exact result was out of range.
     */
    private int saturated;

    /**
     * Bound integer variables: {@code i8}, {@code u16}, {@code u32}, {@code int} and {@code long}, in this order.
     */
    @NotNull
    private final BigInteger[] variables = new BigInteger[Variable.values().length];

    /**
     * Creates a generator.
     *
     * @param choices source of the decisions
     */
    QuantityGenerator(@NotNull final Choices choices) {
        this.choices = choices;
        for (final Variable variable : Variable.values()) {
            BigInteger value = EDGES.get(this.choices.below(EDGES.size()));
            if (value.compareTo(variable.low) < 0 || value.compareTo(variable.high) > 0) {
                value = BigInteger.valueOf(this.choices.below(100));
            }
            this.variables[variable.ordinal()] = value;
        }
    }

    /**
     * Returns the bindings that start the body, one per integer variable.
     *
     * @return statements binding {@code a} to {@code e}
     */
    @NotNull
    String bindings() {
        final StringBuilder text = new StringBuilder();
        for (final Variable variable : Variable.values()) {
            text.append("let ").append(variable.text).append(": ").append(variable.kind).append(" = ")
                    .append(this.variables[variable.ordinal()]).append("; ");
        }
        return text.toString();
    }

    /**
     * Generates an expression of a result type chosen by the decisions.
     *
     * @return the expression and its result
     */
    @NotNull
    Known expression() {
        final Type[] types = Type.values();
        return this.of(types[this.choices.below(types.length)], DEPTH);
    }

    /**
     * Applies a policy to an exact result and counts a result that left the range of its type.
     *
     * @param type result type
     * @param text expression
     * @param exact exact result
     * @param policy {@code 0} checked, {@code 1} wrapping, {@code 2} saturating
     * @return the expression with its result or its trap
     */
    @NotNull
    private Known bounded(@NotNull final Type type, @NotNull final String text, @NotNull final BigInteger exact,
                          final int policy) {
        if (exact.compareTo(type.low) < 0 || exact.compareTo(type.high) > 0) {
            if (policy == 1) {
                this.wrapped++;
            } else if (policy == 2) {
                this.saturated++;
            }
        }
        return type.under(text, exact, policy);
    }

    /**
     * Returns how many results left their range and wrapped around, in the operators generated so far.
     *
     * @return the number of wrapping operators whose exact result was out of range
     */
    int wrapped() {
        return this.wrapped;
    }

    /**
     * Returns how many results left their range and were clamped, in the operators generated so far.
     *
     * @return the number of saturating operators whose exact result was out of range
     */
    int saturated() {
        return this.saturated;
    }

    /**
     * Returns the forms the generated expressions contain.
     *
     * @return forms, not copied
     */
    @NotNull
    Set<Form> forms() {
        return this.forms;
    }

    /**
     * Returns the value of a bound variable.
     *
     * @param variable variable
     * @return its value
     */
    @NotNull
    BigInteger value(@NotNull final Variable variable) {
        return this.variables[variable.ordinal()];
    }

    /**
     * Returns a choice below a bound, for decisions the caller makes with the same source.
     *
     * @param bound number of options, positive
     * @return chosen option
     */
    int below(final int bound) {
        return this.choices.below(bound);
    }

    /**
     * Generates an expression of a type.
     *
     * @param type result type
     * @param depth levels the expression may still nest
     * @return the expression and its result
     */
    @NotNull
    Known of(@NotNull final Type type, final int depth) {
        return switch (type) {
            case TICKS, HEALTH, PX, BIG -> this.quantity(type, depth);
            case LONG, INT -> this.integer(type, depth);
            case BOOLEAN -> this.comparison(depth);
        };
    }

    /**
     * Generates a quantity.
     *
     * @param type quantity type
     * @param depth levels the expression may still nest
     * @return the expression and its result
     */
    @NotNull
    private Known quantity(@NotNull final Type type, final int depth) {
        if (depth <= 0) {
            return this.quantityLeaf(type);
        }
        final int choice = this.choices.below(8);
        return switch (choice) {
            case 0 -> this.quantityLeaf(type);
            case 1 -> this.sum(type, depth);
            case 2 -> this.scale(type, depth);
            case 3 -> this.divide(type, depth);
            case 4 -> this.remainder(type, depth);
            default -> type == Type.PX || type == Type.BIG ? this.sum(type, depth) : this.postfix(type, depth);
        };
    }

    /**
     * Generates a unit literal or an associated constant.
     *
     * @param type quantity type
     * @return the expression and its result
     */
    @NotNull
    private Known quantityLeaf(@NotNull final Type type) {
        if (this.choices.below(4) == 0) {
            this.forms.add(Form.CONSTANT);
            return switch (this.choices.below(3)) {
                case 0 -> new Known(type.unitName + "::ZERO", type, BigInteger.ZERO, null);
                case 1 -> new Known(type.unitName + "::MIN", type, type.low, null);
                default -> new Known(type.unitName + "::MAX", type, type.high, null);
            };
        }
        this.forms.add(Form.LITERAL);
        final int unit = this.choices.below(type.units.size());
        final long count = this.choices.below(40);
        return new Known(count + type.units.get(unit), type,
                BigInteger.valueOf(count * type.factors.get(unit)), null);
    }

    /**
     * Generates a sum or a difference under one of the three policies.
     *
     * @param type quantity type
     * @param depth levels the expression may still nest
     * @return the expression and its result
     */
    @NotNull
    private Known sum(@NotNull final Type type, final int depth) {
        final Known left = this.of(type, depth - 1);
        final Known right = this.of(type, depth - 1);
        final boolean plus = this.choices.below(2) == 0;
        final int policy = this.choices.below(3);
        this.forms.add(Form.values()[Form.ADD.ordinal() + policy]);
        final String operator = (plus ? "+" : "-") + POLICIES.get(policy);
        final Known failed = left.first(right);
        if (failed != null) {
            return new Known(left.binary(operator, right), type, null, failed.code);
        }
        final BigInteger exact = plus ? left.value.add(right.value) : left.value.subtract(right.value);
        return this.bounded(type, left.binary(operator, right), exact, policy);
    }

    /**
     * Generates a product of a quantity and a base number, in either order.
     *
     * @param type quantity type
     * @param depth levels the expression may still nest
     * @return the expression and its result
     */
    @NotNull
    private Known scale(@NotNull final Type type, final int depth) {
        final Known quantity = this.of(type, depth - 1);
        final Known number = this.number(type, depth - 1);
        final int drawn = this.choices.below(4);
        final int policy = drawn == 3 ? 0 : drawn;
        final boolean front = policy == 0 && this.choices.below(2) == 0;
        this.forms.add(front ? Form.SCALE_FRONT : Form.values()[Form.SCALE.ordinal() + policy]);
        final Known left = front ? number : quantity;
        final Known right = front ? quantity : number;
        final String text = left.binary("*" + POLICIES.get(policy), right);
        final Known failed = left.first(right);
        if (failed != null) {
            return new Known(text, type, null, failed.code);
        }
        return this.bounded(type, text, quantity.value.multiply(number.value), policy);
    }

    /**
     * Generates a quotient of a quantity and a base number.
     *
     * @param type quantity type
     * @param depth levels the expression may still nest
     * @return the expression and its result
     */
    @NotNull
    private Known divide(@NotNull final Type type, final int depth) {
        final Known left = this.of(type, depth - 1);
        final Known right = this.number(type, depth - 1);
        this.forms.add(Form.DIVIDE);
        final String text = left.binary("/", right);
        final Known failed = left.first(right);
        if (failed != null) {
            return new Known(text, type, null, failed.code);
        }
        if (right.value.signum() == 0) {
            return new Known(text, type, null, DIVISION);
        }
        return type.under(text, left.value.divide(right.value), 0);
    }

    /**
     * Generates a remainder of two quantities.
     *
     * @param type quantity type
     * @param depth levels the expression may still nest
     * @return the expression and its result
     */
    @NotNull
    private Known remainder(@NotNull final Type type, final int depth) {
        final Known left = this.of(type, depth - 1);
        final Known right = this.of(type, depth - 1);
        this.forms.add(Form.REMAINDER);
        final String text = left.binary("%", right);
        final Known failed = left.first(right);
        if (failed != null) {
            return new Known(text, type, null, failed.code);
        }
        if (right.value.signum() == 0) {
            return new Known(text, type, null, DIVISION);
        }
        return new Known(text, type, left.value.remainder(right.value), null);
    }

    /**
     * Generates a postfix unit on a narrower or equal integer, written as a member, an associated call or after a
     * written conversion.
     *
     * @param type {@code Ticks} or {@code Health}
     * @param depth levels the expression may still nest
     * @return the expression and its result
     */
    @NotNull
    private Known postfix(@NotNull final Type type, final int depth) {
        final int unit = this.choices.below(type.units.size());
        final String name = type.units.get(unit);
        final Known receiver = this.receiver(type, depth);
        final int form = this.choices.below(3);
        final String text;
        if (form == 0) {
            this.forms.add(Form.POSTFIX);
            text = receiver.postfix(name);
        } else if (form == 1) {
            this.forms.add(Form.ASSOCIATED);
            text = type.unitName + "::" + name + "(" + receiver.text + ")";
        } else {
            this.forms.add(Form.CONVERSION);
            text = receiver.postfix("to<" + type.base + ">()." + name);
        }
        if (receiver.code != null) {
            return new Known(text, type, null, receiver.code);
        }
        return type.under(text, receiver.value.multiply(BigInteger.valueOf(type.factors.get(unit))), 0);
    }

    /**
     * Generates the receiver of a postfix unit: an {@code int} expression, or a narrower bound variable.
     *
     * @param type {@code Ticks} or {@code Health}
     * @param depth levels the expression may still nest
     * @return the receiver and its value
     */
    @NotNull
    Known receiver(@NotNull final Type type, final int depth) {
        final int choice = this.choices.below(4);
        if (choice == 0) {
            this.forms.add(Form.WIDENING);
            return this.variable(Variable.I8, Type.INT);
        }
        if (choice == 1 && type == Type.TICKS) {
            this.forms.add(Form.WIDENING);
            return this.variable(this.choices.below(2) == 0 ? Variable.U16 : Variable.U32, Type.INT);
        }
        return this.of(Type.INT, depth - 1);
    }

    /**
     * Generates the base number that scales or divides a quantity.
     *
     * @param type quantity type
     * @param depth levels the expression may still nest
     * @return the number and its value
     */
    @NotNull
    private Known number(@NotNull final Type type, final int depth) {
        if (type == Type.PX || type == Type.BIG) {
            final long value = this.choices.below(6) == 0 ? 0L : this.choices.below(300);
            return new Known(Long.toString(value), Type.INT, BigInteger.valueOf(value), null);
        }
        return this.of(type == Type.TICKS ? Type.LONG : Type.INT, depth);
    }

    /**
     * Generates an integer of type {@code long} or {@code int}.
     *
     * @param type {@code LONG} or {@code INT}
     * @param depth levels the expression may still nest
     * @return the expression and its result
     */
    @NotNull
    private Known integer(@NotNull final Type type, final int depth) {
        final Type quantity = type == Type.LONG ? Type.TICKS : Type.HEALTH;
        final int drawn = depth <= 0 ? 0 : this.choices.below(8);
        final int choice = drawn > 4 ? 1 : drawn;
        if (choice == 0) {
            if (this.choices.below(2) == 0) {
                return this.variable(type == Type.LONG ? Variable.LONG : Variable.INT, type);
            }
            final long chosen = SMALL.get(this.choices.below(SMALL.size()));
            final long value = type == Type.INT && (int) chosen != chosen ? 1_000L : chosen;
            return new Known(value < 0L ? "(" + value + ")" : Long.toString(value), type, BigInteger.valueOf(value),
                    null);
        }
        if (choice == 1) {
            final Known left = this.of(type, depth - 1);
            final Known right = this.of(type, depth - 1);
            final int operator = this.choices.below(3);
            final String text = left.binary(List.of("+", "-", "*").get(operator), right);
            final Known failed = left.first(right);
            if (failed != null) {
                return new Known(text, type, null, failed.code);
            }
            final BigInteger exact = operator == 0 ? left.value.add(right.value)
                    : operator == 1 ? left.value.subtract(right.value) : left.value.multiply(right.value);
            return type.under(text, exact, 0);
        }
        if (choice == 2) {
            final Known inner = this.of(quantity, depth - 1);
            this.forms.add(Form.COUNT);
            final String text = inner.postfix("count()");
            return inner.code != null ? new Known(text, type, null, inner.code)
                    : new Known(text, type, inner.value, null);
        }
        final Known left = this.of(quantity, depth - 1);
        final Known right = this.of(quantity, depth - 1);
        this.forms.add(Form.QUOTIENT);
        final String text = left.binary("/", right);
        final Known failed = left.first(right);
        if (failed != null) {
            return new Known(text, type, null, failed.code);
        }
        if (right.value.signum() == 0) {
            return new Known(text, type, null, DIVISION);
        }
        return type.under(text, left.value.divide(right.value), 0);
    }

    /**
     * Generates a comparison of two quantities of one type.
     *
     * @param depth levels the expression may still nest
     * @return the expression and its result, {@code 1} for {@code true}
     */
    @NotNull
    private Known comparison(final int depth) {
        final Type type = List.of(Type.TICKS, Type.HEALTH, Type.PX, Type.BIG).get(this.choices.below(4));
        final Known left = this.of(type, depth - 1);
        final Known right = this.of(type, depth - 1);
        this.forms.add(Form.COMPARE);
        final int operator = this.choices.below(6);
        final String text = left.binary(List.of("<", "<=", ">", ">=", "==", "!=").get(operator), right);
        final Known failed = left.first(right);
        if (failed != null) {
            return new Known(text, Type.BOOLEAN, null, failed.code);
        }
        final int order = left.value.compareTo(right.value);
        final boolean result = switch (operator) {
            case 0 -> order < 0;
            case 1 -> order <= 0;
            case 2 -> order > 0;
            case 3 -> order >= 0;
            case 4 -> order == 0;
            default -> order != 0;
        };
        return new Known(text, Type.BOOLEAN, result ? BigInteger.ONE : BigInteger.ZERO, null);
    }

    /**
     * Refers to a bound variable.
     *
     * @param variable variable
     * @param type type the generator treats it as
     * @return the name and its value
     */
    @NotNull
    private Known variable(@NotNull final Variable variable, @NotNull final Type type) {
        return new Known(variable.text, type, this.variables[variable.ordinal()], null);
    }

    /**
     * Source of the decisions of a generator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Choices {

        /**
         * Chooses one of several options.
         *
         * @param bound number of options, positive
         * @return the option, from zero to one less than the bound
         */
        int below(final int bound);
    }

    /**
     * Result types of the generated expressions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Type {

        /**
         * The quantity {@code Ticks} over {@code long}.
         */
        TICKS("Ticks", "long", 64, true, List.of("t", "sec", "minute"), List.of(1L, 20L, 1_200L)),

        /**
         * The quantity {@code Health} over {@code int}.
         */
        HEALTH("Health", "int", 32, true, List.of("hp", "heart"), List.of(1L, 2L)),

        /**
         * The quantity {@code Px} over {@code u16}.
         */
        PX("Px", "u16", 16, false, List.of("px", "tile"), List.of(1L, 16L)),

        /**
         * The quantity {@code Big} over {@code u64}.
         */
        BIG("Big", "u64", 64, false, List.of("bit", "word"), List.of(1L, 8L)),

        /**
         * The integer {@code long}.
         */
        LONG("long", "long", 64, true, List.of(), List.of()),

        /**
         * The integer {@code int}.
         */
        INT("int", "int", 32, true, List.of(), List.of()),

        /**
         * A comparison.
         */
        BOOLEAN("boolean", "boolean", 1, false, List.of(), List.of());

        /**
         * Name of the type in a script.
         */
        @NotNull
        final String unitName;

        /**
         * Name of the base type.
         */
        @NotNull
        final String base;

        /**
         * Least value.
         */
        @NotNull
        final BigInteger low;

        /**
         * Greatest value.
         */
        @NotNull
        final BigInteger high;

        /**
         * Units of a quantity.
         */
        @NotNull
        final List<String> units;

        /**
         * Factors of the units, in base units.
         */
        @NotNull
        final List<Long> factors;

        /**
         * Number of values, {@code 2^width}.
         */
        @NotNull
        private final BigInteger span;

        /**
         * Creates a type.
         *
         * @param unitName name in a script
         * @param base name of the base type
         * @param width bits of the base type
         * @param signed whether the base type is signed
         * @param units units of a quantity
         * @param factors factors of the units
         */
        Type(@NotNull final String unitName, @NotNull final String base, final int width, final boolean signed,
             @NotNull final List<String> units, @NotNull final List<Long> factors) {
            this.unitName = unitName;
            this.base = base;
            this.span = BigInteger.ONE.shiftLeft(width);
            this.low = signed ? BigInteger.ONE.shiftLeft(width - 1).negate() : BigInteger.ZERO;
            this.high = this.low.add(this.span).subtract(BigInteger.ONE);
            this.units = units;
            this.factors = factors;
        }

        /**
         * Applies a policy to an exact result.
         *
         * @param text expression
         * @param exact exact result
         * @param policy {@code 0} checked, {@code 1} wrapping, {@code 2} saturating
         * @return the expression with its result or its trap
         */
        @NotNull
        Known under(@NotNull final String text, @NotNull final BigInteger exact, final int policy) {
            if (exact.compareTo(this.low) >= 0 && exact.compareTo(this.high) <= 0) {
                return new Known(text, this, exact, null);
            }
            if (policy == 1) {
                return new Known(text, this, exact.subtract(this.low).mod(this.span).add(this.low), null);
            }
            if (policy == 2) {
                return new Known(text, this, exact.signum() < 0 ? this.low : this.high, null);
            }
            return new Known(text, this, null, OVERFLOW);
        }
    }

    /**
     * Bound integer variables of every program.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Variable {

        /**
         * {@code a: i8}.
         */
        I8("a", "i8", -128L, 127L),

        /**
         * {@code b: u16}.
         */
        U16("b", "u16", 0L, 65_535L),

        /**
         * {@code c: u32}.
         */
        U32("c", "u32", 0L, 4_294_967_295L),

        /**
         * {@code d: int}.
         */
        INT("d", "int", Integer.MIN_VALUE, Integer.MAX_VALUE),

        /**
         * {@code e: long}.
         */
        LONG("e", "long", Long.MIN_VALUE, Long.MAX_VALUE);

        /**
         * Name in a script.
         */
        @NotNull
        final String text;

        /**
         * Integer type.
         */
        @NotNull
        final String kind;

        /**
         * Least value.
         */
        @NotNull
        final BigInteger low;

        /**
         * Greatest value.
         */
        @NotNull
        final BigInteger high;

        /**
         * Creates a variable.
         *
         * @param text name in a script
         * @param kind integer type
         * @param low least value
         * @param high greatest value
         */
        Variable(@NotNull final String text, @NotNull final String kind, final long low, final long high) {
            this.text = text;
            this.kind = kind;
            this.low = BigInteger.valueOf(low);
            this.high = BigInteger.valueOf(high);
        }
    }

    /**
     * Forms of quantity expressions the generator writes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Form {

        /**
         * A unit literal such as {@code 3sec}.
         */
        LITERAL,

        /**
         * {@code ::ZERO}, {@code ::MIN} or {@code ::MAX}.
         */
        CONSTANT,

        /**
         * A checked {@code +} or {@code -} of two quantities.
         */
        ADD,

        /**
         * A wrapping {@code +%} or {@code -%}.
         */
        ADD_WRAPPING,

        /**
         * A saturating {@code +|} or {@code -|}.
         */
        ADD_SATURATING,

        /**
         * A checked quantity times a base number.
         */
        SCALE,

        /**
         * A wrapping {@code *%}.
         */
        SCALE_WRAPPING,

        /**
         * A saturating {@code *|}.
         */
        SCALE_SATURATING,

        /**
         * A base number times a quantity.
         */
        SCALE_FRONT,

        /**
         * A quantity divided by a base number.
         */
        DIVIDE,

        /**
         * The remainder of two quantities.
         */
        REMAINDER,

        /**
         * The quotient of two quantities, a base number.
         */
        QUOTIENT,

        /**
         * A comparison of two quantities.
         */
        COMPARE,

        /**
         * {@code count()} of a quantity.
         */
        COUNT,

        /**
         * A postfix unit such as {@code (e).sec}.
         */
        POSTFIX,

        /**
         * A unit called as an associated function, {@code Ticks::sec(e)}.
         */
        ASSOCIATED,

        /**
         * A postfix unit after a written conversion, {@code (e).to<long>().sec}.
         */
        CONVERSION,

        /**
         * A postfix unit whose receiver is a narrower integer than the base.
         */
        WIDENING
    }

    /**
     * An expression with its result.
     *
     * @param text text of the expression
     * @param type its type
     * @param value its result, {@code null} when it traps; {@code 1} or {@code 0} for a comparison
     * @param code code of its trap, {@code null} when it has a result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Known(@NotNull String text, @NotNull Type type, @Nullable BigInteger value, @Nullable String code) {

        /**
         * Writes a binary operation in parentheses.
         *
         * @param operator operator
         * @param right right operand
         * @return text of the operation
         */
        @NotNull
        String binary(@NotNull final String operator, @NotNull final Known right) {
            return "(" + this.text + " " + operator + " " + right.text + ")";
        }

        /**
         * Writes a member after this expression in parentheses.
         *
         * @param member member and its arguments
         * @return text of the member access
         */
        @NotNull
        String postfix(@NotNull final String member) {
            return "(" + this.text + ")." + member;
        }

        /**
         * Returns the operand whose trap decides, the left one first.
         *
         * @param right right operand
         * @return the first operand that traps, {@code null} when neither does
         */
        @Nullable
        Known first(@NotNull final Known right) {
            return this.code != null ? this : right.code != null ? right : null;
        }
    }
}
