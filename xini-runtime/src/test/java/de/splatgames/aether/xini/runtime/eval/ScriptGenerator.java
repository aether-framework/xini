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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import de.splatgames.aether.xini.runtime.compile.Program;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Writes script blocks that the checker accepts and whose limits are easily reached.
 *
 * <p>Every expression is asked for with its type, so there are no type errors to sort out later. Loops and recursion
 * may be endless, operands may be extreme, and indices may lie outside. The first choice is always a simple one, so a
 * fuzzer that has run out of bytes ends quickly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptGenerator {

    /**
     * Largest number of UTF-16 units in the items of a block.
     */
    static final int MAX_TEXT = 4_096;

    /**
     * Largest nesting of operators and constructors in one expression.
     */
    private static final int EXPRESSION_DEPTH = 4;

    /**
     * Largest nesting of blocks.
     */
    private static final int BLOCK_DEPTH = 2;

    /**
     * Largest number of statements of one block.
     */
    private static final int STATEMENTS = 4;

    /**
     * Number of expressions after which only the shortest ones are written, which keeps the text within its bound.
     */
    private static final int EXPRESSIONS = 110;

    /**
     * Types that can be shown in a string.
     */
    @NotNull
    private static final List<Type> SCALARS = List.of(Type.INT, Type.STRING, Type.BOOLEAN, Type.I8, Type.FLOAT,
            Type.DURATION);

    /**
     * Types of the pair of an assembled tuple.
     */
    @NotNull
    private static final Type TUPLE = Type.of(Shape.TUPLE, Type.INT, Type.STRING);

    /**
     * Declared struct.
     */
    @NotNull
    private static final Type STRUCT = Type.of(Shape.STRUCT);

    /**
     * Declared enum.
     */
    @NotNull
    private static final Type ENUM = Type.of(Shape.ENUM);

    /**
     * Types of a computed key that are neither a collection nor optional.
     */
    @NotNull
    private static final List<Type> SINGLE = List.of(Type.INT, Type.STRING, Type.BOOLEAN, Type.I8, Type.FLOAT,
            Type.DURATION, STRUCT, ENUM);

    /**
     * Element types that have an order.
     */
    @NotNull
    private static final List<Type> ORDERED = List.of(Type.INT, Type.I8, Type.FLOAT, Type.STRING, Type.DURATION);

    /**
     * Element types that can be added up.
     */
    @NotNull
    private static final List<Type> NUMERIC = List.of(Type.INT, Type.I8, Type.FLOAT);

    /**
     * Built-in functions the programs call; the place to enter those the runtime gains.
     */
    @NotNull
    private static final List<BuiltIn> BUILT_INS = builtIns();

    /**
     * Declarations every block starts with.
     */
    @NotNull
    private static final String DECLARATIONS = """
            struct Pair { left: int, right: string }
            enum Figure { Empty, Circle(int), Box { wide: i8, name: string } }
            """;

    /**
     * Kind of a type of the language.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Shape {
        /**
         * 32-bit integer.
         */
        INT,
        /**
         * 8-bit integer.
         */
        I8,
        /**
         * Binary floating-point number of 32 bits.
         */
        FLOAT,
        /**
         * Truth value.
         */
        BOOLEAN,
        /**
         * Text.
         */
        STRING,
        /**
         * Length of time, the quantity type whose operators the language has.
         */
        DURATION,
        /**
         * List.
         */
        LIST,
        /**
         * Map with string keys.
         */
        MAP,
        /**
         * Tuple of an integer and a string.
         */
        TUPLE,
        /**
         * Optional value.
         */
        OPTION,
        /**
         * The declared struct.
         */
        STRUCT,
        /**
         * The declared enum.
         */
        ENUM
    }

    /**
     * Form of the language that a program may contain.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Form {
        /**
         * Checked arithmetic.
         */
        ARITHMETIC,
        /**
         * Wrapping, saturating and bitwise operators.
         */
        UNCHECKED,
        /**
         * Shift.
         */
        SHIFT,
        /**
         * Operand at the end of its type.
         */
        EXTREME,
        /**
         * Arithmetic on a quantity.
         */
        QUANTITY,
        /**
         * Comparison.
         */
        COMPARISON,
        /**
         * Short-circuit operator.
         */
        LOGIC,
        /**
         * Joined strings.
         */
        CONCATENATION,
        /**
         * Expression inside a string.
         */
        INTERPOLATION,
        /**
         * Element of a list.
         */
        INDEX,
        /**
         * Value of a map.
         */
        LOOKUP,
        /**
         * Field of a struct.
         */
        FIELD,
        /**
         * Component of a tuple.
         */
        COMPONENT,
        /**
         * Struct written as a change of another one.
         */
        UPDATE,
        /**
         * Postfix {@code ?}.
         */
        TRY,
        /**
         * Default of an absent value.
         */
        COALESCE,
        /**
         * Conditional.
         */
        IF,
        /**
         * Conditional with a pattern.
         */
        IF_LET,
        /**
         * Match on an integer.
         */
        MATCH_NUMBER,
        /**
         * Match on an optional value.
         */
        MATCH_OPTION,
        /**
         * Match on an enum.
         */
        MATCH_ENUM,
        /**
         * Match on a tuple.
         */
        MATCH_TUPLE,
        /**
         * Match on a struct.
         */
        MATCH_STRUCT,
        /**
         * Loop with a condition.
         */
        WHILE,
        /**
         * Loop with a pattern.
         */
        WHILE_LET,
        /**
         * Loop over a range.
         */
        FOR_RANGE,
        /**
         * Loop over a list.
         */
        FOR_LIST,
        /**
         * Loop over a map.
         */
        FOR_MAP,
        /**
         * Loop without a condition.
         */
        LOOP,
        /**
         * Loop that gives a value.
         */
        LOOP_VALUE,
        /**
         * Text or list that doubles in every turn.
         */
        GROWTH,
        /**
         * Closure with a captured value.
         */
        CLOSURE,
        /**
         * Function that gets a function.
         */
        FUNCTION_VALUE,
        /**
         * Call of a function.
         */
        CALL,
        /**
         * Call of a function by itself.
         */
        RECURSION,
        /**
         * Call of a method.
         */
        METHOD,
        /**
         * Changed element of a list.
         */
        CHANGE_LIST,
        /**
         * Changed or new value of a map.
         */
        CHANGE_MAP,
        /**
         * Changed field.
         */
        CHANGE_FIELD,
        /**
         * Early return.
         */
        RETURN,
        /**
         * Postfix {@code ?} at the target, whose error nothing handles.
         */
        UNHANDLED,
        /**
         * Built-in method of a string.
         */
        TEXT_METHOD,
        /**
         * Built-in method of a number, {@code min}, {@code max} or {@code to_string}.
         */
        NUMBER_METHOD,
        /**
         * Length of a list.
         */
        LIST_LEN,
        /**
         * Element of a list by {@code get}.
         */
        LIST_GET,
        /**
         * First element of a list.
         */
        LIST_FIRST,
        /**
         * Whether a list has an element.
         */
        LIST_CONTAINS,
        /**
         * Part of a list between two indices.
         */
        LIST_SLICE,
        /**
         * Front of a list.
         */
        LIST_TAKE,
        /**
         * Two lists joined.
         */
        LIST_CONCAT,
        /**
         * Sorted list.
         */
        LIST_SORTED,
        /**
         * Sum of a list.
         */
        LIST_SUM,
        /**
         * Value of a map by {@code get}.
         */
        MAP_GET,
        /**
         * Keys of a map.
         */
        MAP_KEYS,
        /**
         * Value of an optional value that may be absent.
         */
        UNWRAP,
        /**
         * Value of an optional value or a default.
         */
        UNWRAP_OR,
        /**
         * Built-in that changes a variable: {@code push}, {@code insert} or {@code remove}.
         */
        CHANGE_BUILTIN,
        /**
         * Built-in that calls a closure: {@code map}, {@code filter} or {@code fold}.
         */
        FUNCTION_BUILTIN
    }

    /**
     * Source of the decisions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    interface Choices {

        /**
         * Chooses a number.
         *
         * @param low the smallest number
         * @param high the largest number
         * @return a number in the range
         */
        int consumeInt(final int low, final int high);
    }

    /**
     * Takes the decisions from a pseudo-random sequence.
     *
     * @param random the sequence
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record RandomChoices(@NotNull Random random) implements Choices {

        /**
         * Draws the next number of the sequence.
         *
         * @param low the smallest number
         * @param high the largest number
         * @return a number in the range
         */
        @Override
        public int consumeInt(final int low, final int high) {
            return this.random.nextInt(low, high + 1);
        }
    }

    /**
     * Takes the decisions from the fuzzer.
     *
     * @param data the bytes of the fuzzer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record FuzzedChoices(@NotNull FuzzedDataProvider data) implements Choices {

        /**
         * Reads the next number.
         *
         * @param low the smallest number
         * @param high the largest number
         * @return a number in the range, the smallest one when no bytes are left
         */
        @Override
        public int consumeInt(final int low, final int high) {
            return this.data.consumeInt(low, high);
        }
    }

    /**
     * Type of the language.
     *
     * @param shape its kind
     * @param parts types of its elements, values or components
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Type(@NotNull Shape shape, @NotNull List<Type> parts) {

        /**
         * The type {@code int}.
         */
        @NotNull
        static final Type INT = of(Shape.INT);

        /**
         * The type {@code i8}.
         */
        @NotNull
        static final Type I8 = of(Shape.I8);

        /**
         * The type {@code float}.
         */
        @NotNull
        private static final Type FLOAT = of(Shape.FLOAT);

        /**
         * The type {@code boolean}.
         */
        @NotNull
        private static final Type BOOLEAN = of(Shape.BOOLEAN);

        /**
         * The type {@code string}.
         */
        @NotNull
        static final Type STRING = of(Shape.STRING);

        /**
         * The type {@code duration}.
         */
        @NotNull
        private static final Type DURATION = of(Shape.DURATION);

        /**
         * Creates a type.
         *
         * @param shape its kind
         * @param parts types of its parts
         * @return the type
         */
        @NotNull
        private static Type of(@NotNull final Shape shape, @NotNull final Type... parts) {
            return new Type(shape, List.of(parts));
        }

        /**
         * Returns the type as a script writes it.
         *
         * @return text of the type
         */
        @NotNull
        String text() {
            return switch (this.shape) {
                case INT -> "int";
                case I8 -> "i8";
                case FLOAT -> "float";
                case BOOLEAN -> "boolean";
                case STRING -> "string";
                case DURATION -> "duration";
                case LIST -> "List<" + this.parts.getFirst().text() + ">";
                case MAP -> "Map<string, " + this.parts.getFirst().text() + ">";
                case TUPLE -> "(" + this.parts.getFirst().text() + ", " + this.parts.getLast().text() + ")";
                case OPTION -> this.parts.getFirst().text() + "?";
                case STRUCT -> "Pair";
                case ENUM -> "Figure";
            };
        }
    }

    /**
     * Function or method of the language.
     *
     * @param form form the call shows that the program has
     * @param text text of a call with one {@code %s} per argument
     * @param parameters types of the arguments
     * @param result type of the result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BuiltIn(@NotNull Form form, @NotNull String text, @NotNull List<Type> parameters,
                           @NotNull Type result) {
    }

    /**
     * Function of the program.
     *
     * @param name its name
     * @param parameters types of its parameters
     * @param result type of its result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Function(@NotNull String name, @NotNull List<Type> parameters, @NotNull Type result) {
    }

    /**
     * Visible binding.
     *
     * @param name its name
     * @param type its type
     * @param mutable whether the program may assign to it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Local(@NotNull String name, @NotNull Type type, boolean mutable) {
    }

    /**
     * Source of the decisions.
     */
    @NotNull
    private final Choices choices;

    /**
     * Forms written so far.
     */
    @NotNull
    private final Set<Form> forms = EnumSet.noneOf(Form.class);

    /**
     * Functions of the program.
     */
    @NotNull
    private final List<Function> functions = new ArrayList<>();

    /**
     * Visible bindings from the outermost to the innermost.
     */
    @NotNull
    private final List<Local> locals = new ArrayList<>();

    /**
     * Function that is being written.
     */
    @NotNull
    private Function current;

    /**
     * Number of the next binding.
     */
    private int names;

    /**
     * Number of expressions written so far.
     */
    private int expressions;

    /**
     * Number of visible bindings that a closure being written may read and not change, zero outside closures.
     */
    private int captured;

    /**
     * Function with a known result, {@code null} until the program is written.
     */
    @Nullable
    private KnownExpression known;

    /**
     * Function that calls built-in functions with a known result, {@code null} until the program is written.
     */
    @Nullable
    private KnownBuiltin knownBuiltin;

    /**
     * Change of the text of the function with built-in functions, which a test uses to make them wrong.
     */
    @NotNull
    private final UnaryOperator<String> mutation;

    /**
     * Whether the text being written is the body of a closure.
     */
    private boolean inClosure;

    /**
     * Whether the text being written is the body of a loop.
     */
    private boolean inLoop;

    /**
     * Lists the built-in functions the programs call.
     *
     * <p>A receiver is first bound with its type, so that a literal such as {@code []} or {@code 1} gets the type the
     * row stands for.
     *
     * @return the rows
     */
    @NotNull
    private static List<BuiltIn> builtIns() {
        final List<BuiltIn> rows = new ArrayList<>(List.of(
                row(Form.TEXT_METHOD, "{ let w: string = %s; w.len() }", Type.INT, Type.STRING),
                row(Form.TEXT_METHOD, "{ let w: string = %s; w.to_upper() }", Type.STRING, Type.STRING),
                row(Form.TEXT_METHOD, "{ let w: string = %s; w.trim() }", Type.STRING, Type.STRING),
                row(Form.TEXT_METHOD, "{ let w: string = %s; w.contains(%s) }", Type.BOOLEAN, Type.STRING,
                        Type.STRING),
                row(Form.TEXT_METHOD, "{ let w: string = %s; w.repeat(%s) }", Type.STRING, Type.STRING, Type.INT),
                row(Form.TEXT_METHOD, "{ let w: string = %s; w.substring(%s, %s) }", Type.STRING, Type.STRING,
                        Type.INT, Type.INT),
                row(Form.NUMBER_METHOD, "{ let w: int = %s; w.abs() }", Type.INT, Type.INT),
                row(Form.NUMBER_METHOD, "{ let w: i8 = %s; w.abs() }", Type.I8, Type.I8),
                row(Form.NUMBER_METHOD, "{ let w: int = %s; w.div_floor(%s) }", Type.INT, Type.INT, Type.INT),
                row(Form.NUMBER_METHOD, "{ let w: int = %s; w.checked_add(%s) }", Type.of(Shape.OPTION, Type.INT),
                        Type.INT, Type.INT),
                row(Form.NUMBER_METHOD, "{ let w: float = %s; w.sqrt() }", Type.FLOAT, Type.FLOAT),
                row(Form.NUMBER_METHOD, "{ let w: float = %s; w.floor() }", Type.FLOAT, Type.FLOAT),
                row(Form.NUMBER_METHOD, "max(%s, %s)", Type.INT, Type.INT, Type.INT),
                row(Form.NUMBER_METHOD, "min(%s, %s)", Type.DURATION, Type.DURATION, Type.DURATION),
                row(Form.NUMBER_METHOD, "{ let w: int = %s; w.to_string() }", Type.STRING, Type.INT),
                row(Form.MAP_KEYS, "{ let w: Map<string, int> = %s; w.keys() }", Type.of(Shape.LIST, Type.STRING),
                        Type.of(Shape.MAP, Type.INT)),
                row(Form.MAP_KEYS, "{ let w: Map<string, string> = %s; w.keys() }", Type.of(Shape.LIST, Type.STRING),
                        Type.of(Shape.MAP, Type.STRING))));
        for (final Type element : SCALARS) {
            final Type list = Type.of(Shape.LIST, element);
            final Type optional = Type.of(Shape.OPTION, element);
            final String bound = "{ let w: " + list.text() + " = %s; ";
            rows.add(row(Form.LIST_LEN, bound + "w.len() }", Type.INT, list));
            rows.add(row(Form.LIST_GET, bound + "w.get(%s) }", optional, list, Type.INT));
            rows.add(row(Form.LIST_FIRST, bound + "w.first() }", optional, list));
            rows.add(row(Form.LIST_CONTAINS, bound + "w.contains(%s) }", Type.BOOLEAN, list, element));
            rows.add(row(Form.LIST_SLICE, bound + "w.slice(%s, w.len()) }", list, list, Type.INT));
            rows.add(row(Form.LIST_TAKE, bound + "w.take(%s) }", list, list, Type.INT));
            rows.add(row(Form.LIST_CONCAT, bound + "let u: " + list.text() + " = %s; w.concat(u) }", list, list,
                    list));
            rows.add(row(Form.MAP_GET, "{ let w: Map<string, " + element.text() + "> = %s; w.get(%s) }", optional,
                    Type.of(Shape.MAP, element), Type.STRING));
            rows.add(row(Form.UNWRAP, "{ let w: " + optional.text() + " = %s; w.unwrap() }", element, optional));
            rows.add(row(Form.UNWRAP_OR, "{ let w: " + optional.text() + " = %s; w.unwrap_or(%s) }", element,
                    optional, element));
            if (ORDERED.contains(element)) {
                rows.add(row(Form.LIST_SORTED, bound + "w.sorted() }", list, list));
            }
            if (NUMERIC.contains(element)) {
                rows.add(row(Form.LIST_SUM, bound + "w.sum() }", element, list));
            }
        }
        return List.copyOf(rows);
    }

    /**
     * Creates the row of a built-in function.
     *
     * @param form form the call shows
     * @param text text of a call with one {@code %s} per argument
     * @param result type of the result
     * @param parameters types of the arguments
     * @return the row
     */
    @NotNull
    private static BuiltIn row(@NotNull final Form form, @NotNull final String text, @NotNull final Type result,
                               @NotNull final Type... parameters) {
        return new BuiltIn(form, text, List.of(parameters), result);
    }

    /**
     * Creates a generator for one program.
     *
     * @param choices source of the decisions
     */
    ScriptGenerator(@NotNull final Choices choices) {
        this(choices, UnaryOperator.identity());
    }

    /**
     * Creates a generator for one program whose function with built-in functions is changed.
     *
     * @param choices source of the decisions
     * @param mutation change of the text of the function {@code known_builtin}
     */
    ScriptGenerator(@NotNull final Choices choices, @NotNull final UnaryOperator<String> mutation) {
        this.choices = choices;
        this.mutation = mutation;
        this.current = new Function("t", List.of(), this.type(true));
    }

    /**
     * Returns the forms of the written program.
     *
     * @return forms that occur in the text
     */
    @NotNull
    Set<Form> forms() {
        return this.forms;
    }

    /**
     * Returns the function whose error ends the target.
     *
     * @return name of a function with a {@code Result} of the type of {@code t}, or {@code null} if {@code t} itself is
     *         the target
     */
    @Nullable
    String fallible() {
        return this.forms.contains(Form.UNHANDLED) ? "fallible" : null;
    }

    /**
     * Returns the body of the function {@code known} of the written program.
     *
     * @return the body and the result it must have
     */
    @NotNull
    KnownExpression known() {
        return Objects.requireNonNull(this.known, "known");
    }

    /**
     * Returns the body of the function {@code known_builtin} of the written program.
     *
     * @return the body and the result it must have
     */
    @NotNull
    KnownBuiltin knownBuiltin() {
        return Objects.requireNonNull(this.knownBuiltin, "knownBuiltin");
    }

    /**
     * Returns the names of the functions of the written program, the twin of its method included.
     *
     * @return the names
     */
    @NotNull
    List<String> functions() {
        final List<String> all = new ArrayList<>(List.of("twice", "Pair_grow", "known", "known_builtin"));
        if (this.fallible() != null) {
            all.add(this.fallible());
        }
        this.functions.forEach(function -> all.add(function.name()));
        return all;
    }

    /**
     * Returns the type of the result of {@code t}.
     *
     * @return the type
     */
    @NotNull
    Type result() {
        return this.functions.getFirst().result();
    }

    /**
     * Writes the items of a block whose function {@code t} has no parameters and a value a key can have.
     *
     * @return text of the items
     */
    @NotNull
    String program() {
        this.functions.add(this.current);
        final int others = this.choose(3);
        for (int index = 0; index < others; index++) {
            final List<Type> parameters = new ArrayList<>();
            final int count = this.choose(3);
            for (int parameter = 0; parameter < count; parameter++) {
                parameters.add(this.type(false));
            }
            this.functions.add(new Function("f" + index, List.copyOf(parameters), this.type(false)));
        }
        final StringBuilder text = new StringBuilder(DECLARATIONS);
        text.append("fn twice(f: fn(int) -> int, x: int) -> int { f(f(x)) }\n");
        this.current = new Function("grow", List.of(), STRUCT);
        this.locals.add(new Local("by", Type.INT, false));
        this.locals.add(new Local("self", STRUCT, false));
        text.append(Program.methods("Pair", "fn grow(self, by: int) -> Pair { " + this.expression(STRUCT, 2) + " }"))
                .append('\n');
        this.locals.clear();
        for (final Function function : this.functions) {
            this.current = function;
            text.append("fn ").append(function.name()).append('(');
            for (int index = 0; index < function.parameters().size(); index++) {
                final Local parameter = this.local(function.parameters().get(index), false);
                text.append(index == 0 ? "" : ", ").append(parameter.name()).append(": ")
                        .append(parameter.type().text());
            }
            text.append(") -> ").append(function.result().text()).append(" {\n");
            if (function.result().shape() == Shape.STRING && this.choose(3) == 2) {
                // before any statement that can fail: the string then often reaches the result
                text.append(this.growth());
            }
            text.append(this.statements(BLOCK_DEPTH)).append(this.expression(function.result(), EXPRESSION_DEPTH))
                    .append("\n}\n");
            this.locals.clear();
        }
        if (this.choose(5) == 4) {
            text.append(this.unhandled());
        }
        this.known = KnownExpression.write(this.choices);
        this.knownBuiltin = KnownBuiltin.write(this.choices).mutated(this.mutation);
        return text.append("fn known() -> ").append(this.known.type().text()).append(" { ").append(this.known.text())
                .append(" }\nfn known_builtin() -> int { ").append(this.knownBuiltin.text()).append(" }\n")
                .toString();
    }

    /**
     * Writes the function that calls {@code t} or ends with an error.
     *
     * @return the function
     */
    @NotNull
    private String unhandled() {
        // a result that is no optional value keeps the ? of an absent value out of the body
        this.current = new Function("fallible", List.of(), Type.INT);
        final Type error = this.pick(List.of(Type.STRING, Type.INT, ENUM, TUPLE));
        return this.as(Form.UNHANDLED, "fn fallible() -> Result<" + this.result().text() + ", " + error.text()
                + "> { if (" + this.expression(Type.BOOLEAN, 2) + ") { Err(" + this.expression(error, 2)
                + ") } else { Ok(t()) } }\n");
    }

    /**
     * Chooses one of several cases.
     *
     * @param cases number of cases
     * @return a number from zero, excluding {@code cases}
     */
    private int choose(final int cases) {
        return this.choices.consumeInt(0, cases - 1);
    }

    /**
     * Chooses an element.
     *
     * @param elements elements, at least one
     * @param <T> type of the elements
     * @return one of them
     */
    @NotNull
    private <T> T pick(@NotNull final List<T> elements) {
        return elements.get(this.choose(elements.size()));
    }

    /**
     * Notes a form.
     *
     * @param form form the returned text has
     * @param text text
     * @return the text
     */
    @NotNull
    private String as(@NotNull final Form form, @NotNull final String text) {
        this.forms.add(form);
        return text;
    }

    /**
     * Makes a new binding visible.
     *
     * @param type its type
     * @param mutable whether the program may assign to it
     * @return the binding
     */
    @NotNull
    private Local local(@NotNull final Type type, final boolean mutable) {
        final Local local = new Local("v" + this.names++, type, mutable);
        this.locals.add(local);
        return local;
    }

    /**
     * Makes the bindings since a mark invisible.
     *
     * @param mark earlier number of bindings
     */
    private void leave(final int mark) {
        this.locals.subList(mark, this.locals.size()).clear();
    }

    /**
     * Chooses a type.
     *
     * @param ofKey whether a computed key must be able to have it
     * @return the type
     */
    @NotNull
    private Type type(final boolean ofKey) {
        // a computed string shows whether the length limit holds
        if (ofKey && this.choose(4) == 3) {
            return Type.STRING;
        }
        return switch (this.choose(ofKey ? 10 : 14)) {
            case 0, 1, 2, 3 -> this.pick(ofKey ? SINGLE : SCALARS);
            case 4, 5 -> Type.of(Shape.LIST, this.pick(SCALARS));
            case 6 -> Type.of(Shape.LIST, Type.of(Shape.LIST, this.pick(SCALARS)));
            case 7 -> Type.of(Shape.MAP, this.pick(SCALARS));
            case 8 -> Type.of(Shape.MAP, Type.of(Shape.LIST, this.pick(SCALARS)));
            case 9, 10 -> Type.of(Shape.OPTION, this.pick(SCALARS));
            // no key has the type of a tuple
            case 11 -> TUPLE;
            case 12 -> STRUCT;
            default -> ENUM;
        };
    }

    /**
     * Writes an expression.
     *
     * @param type its type
     * @param depth remaining depth
     * @return an expression that stands as an operand
     */
    @NotNull
    private String expression(@NotNull final Type type, final int depth) {
        this.expressions++;
        if (depth <= 0 || this.expressions > EXPRESSIONS) {
            return this.leaf(type);
        }
        return switch (this.choose(4)) {
            case 0 -> this.leaf(type);
            case 1, 2 -> this.own(type, depth - 1);
            default -> this.general(type, depth - 1);
        };
    }

    /**
     * Writes a variable or the shortest values of a type.
     *
     * @param type type of the expression
     * @return the expression
     */
    @NotNull
    private String leaf(@NotNull final Type type) {
        final List<Local> fitting = this.locals.stream().filter(local -> local.type().equals(type)).toList();
        if (!fitting.isEmpty() && this.choose(4) != 0) {
            return this.pick(fitting).name();
        }
        final boolean extreme = this.choose(10) == 9;
        if (extreme && (type.shape() == Shape.INT || type.shape() == Shape.I8 || type.shape() == Shape.DURATION)) {
            return this.as(Form.EXTREME, type.text() + (this.choose(2) == 0 ? "::MAX" : "::MIN"));
        }
        return switch (type.shape()) {
            case INT -> this.pick(List.of("1", "0", "2", "3", "7", "(-1)", "100", "65_536"));
            case I8 -> this.pick(List.of("1", "0", "2", "5", "(-1)", "100"));
            case FLOAT -> this.pick(List.of("1.5F", "0.0F", "(-2.25F)", "1e30F", "0.1F"));
            case BOOLEAN -> this.pick(List.of("true", "false"));
            case STRING -> this.pick(List.of("\"a\"", "\"\"", "\"b\"", "\"longer text\"", "\"\\u{1F600}\""));
            case DURATION -> this.pick(List.of("1s", "0s", "250ms", "1h30min", "(-5s)"));
            case LIST -> this.pick(List.of("[" + this.leaf(type.parts().getFirst()) + "]", "[]"));
            case MAP -> "[\"a\": " + this.leaf(type.parts().getFirst()) + "]";
            case TUPLE -> "(" + this.leaf(Type.INT) + ", " + this.leaf(Type.STRING) + ")";
            case OPTION -> this.choose(3) == 2 ? "None" : "Some(" + this.leaf(type.parts().getFirst()) + ")";
            case STRUCT -> "Pair { left: " + this.leaf(Type.INT) + ", right: " + this.leaf(Type.STRING) + " }";
            case ENUM -> this.pick(List.of("Figure::Empty", "Figure::Circle(" + this.leaf(Type.INT) + ")"));
        };
    }

    /**
     * Writes a form that belongs to the type of its result.
     *
     * @param type type of the expression
     * @param depth depth of the operands
     * @return the expression
     */
    @NotNull
    private String own(@NotNull final Type type, final int depth) {
        return switch (type.shape()) {
            case INT, I8 -> this.number(type, depth);
            case FLOAT -> this.as(Form.ARITHMETIC, this.binary(type, List.of("+", "-", "*", "/", "%"), type, depth));
            case BOOLEAN -> this.condition(depth);
            case STRING -> this.text(depth);
            case DURATION -> this.as(Form.QUANTITY, this.choose(3) == 0
                    ? "(" + this.expression(type, depth) + this.pick(List.of(" * 2L", " / 3L", " * 100_000L", " / 0L"))
                    + ")" : this.binary(type, List.of("+", "-", "%", "+|", "-|", "+%"), type, depth));
            case LIST -> this.sequence(depth, "[", this.choose(5), () ->
                    this.expression(type.parts().getFirst(), depth)) + "]";
            case MAP -> this.sequence(depth, "[\"z\": " + this.leaf(type.parts().getFirst()) + ", ",
                    1 + this.choose(3), () -> this.expression(Type.STRING, Math.min(depth, 1)) + ": "
                            + this.expression(type.parts().getFirst(), depth)) + "]";
            case TUPLE -> "(" + this.expression(Type.INT, depth) + ", " + this.expression(Type.STRING, depth) + ")";
            case OPTION -> "Some(" + this.expression(type.parts().getFirst(), depth) + ")";
            case STRUCT -> this.choose(2) == 0
                    ? "Pair { left: " + this.expression(Type.INT, depth) + ", right: "
                    + this.expression(Type.STRING, depth) + " }"
                    : this.as(Form.UPDATE, "Pair { left: " + this.expression(Type.INT, depth) + ", .."
                            + this.expression(type, depth) + " }");
            case ENUM -> this.choose(2) == 0 ? "Figure::Circle(" + this.expression(Type.INT, depth) + ")"
                    : "Figure::Box { wide: " + this.expression(Type.I8, depth) + ", name: "
                    + this.expression(Type.STRING, depth) + " }";
        };
    }

    /**
     * Writes a list of elements.
     *
     * @param depth depth of the elements
     * @param start text in front
     * @param count number of elements
     * @param element writer of one element
     * @return the text without its end
     */
    @NotNull
    private String sequence(final int depth, @NotNull final String start, final int count,
                            @NotNull final Supplier<String> element) {
        final StringBuilder text = new StringBuilder(start);
        for (int index = 0; index < (depth == 0 ? Math.min(count, 1) : count); index++) {
            text.append(index == 0 ? "" : ", ").append(element.get());
        }
        return text.toString();
    }

    /**
     * Writes an operation with two operands of one type.
     *
     * @param left type of the left operand
     * @param operators possible operators
     * @param right type of the right operand
     * @param depth depth of the operands
     * @return the operation in parentheses
     */
    @NotNull
    private String binary(@NotNull final Type left, @NotNull final List<String> operators, @NotNull final Type right,
                          final int depth) {
        return "(" + this.expression(left, depth) + " " + this.pick(operators) + " " + this.expression(right, depth)
                + ")";
    }

    /**
     * Writes an operation whose result is an integer.
     *
     * @param type integer type
     * @param depth depth of the operands
     * @return the expression
     */
    @NotNull
    private String number(@NotNull final Type type, final int depth) {
        return switch (this.choose(6)) {
            case 0, 1, 2 -> this.as(Form.ARITHMETIC, this.binary(type, List.of("+", "-", "*", "/", "%"), type, depth));
            case 3 -> this.as(Form.UNCHECKED, this.binary(type,
                    List.of("+%", "-%", "*%", "+|", "-|", "*|", "&", "|", "^"), type, depth));
            case 4 -> this.as(Form.SHIFT, "(" + this.expression(type, depth) + this.pick(List.of(" << ", " >> "))
                    + this.pick(List.of("1", "3", "7", "40")) + ")");
            default -> "(" + this.pick(List.of("-", "!")) + this.expression(type, depth) + ")";
        };
    }

    /**
     * Writes a comparison or an operation on truth values.
     *
     * @param depth depth of the operands
     * @return the expression
     */
    @NotNull
    private String condition(final int depth) {
        final int choice = this.choose(6);
        if (choice >= 4) {
            return this.as(Form.LOGIC, choice == 4 ? this.binary(Type.BOOLEAN, List.of("&&", "||"), Type.BOOLEAN, depth)
                    : "(!" + this.expression(Type.BOOLEAN, depth) + ")");
        }
        final Type operand = choice == 3 ? this.type(false) : this.pick(SCALARS);
        final boolean ordered = SCALARS.contains(operand) && operand.shape() != Shape.BOOLEAN;
        return this.as(Form.COMPARISON, "{ let w: " + operand.text() + " = " + this.expression(operand, depth) + "; w "
                + this.pick(ordered ? List.of("<", "==", "!=", "<=", ">", ">=") : List.of("==", "!=")) + " "
                + this.expression(operand, depth) + " }");
    }

    /**
     * Writes a joined or interpolated string.
     *
     * @param depth depth of the operands
     * @return the expression
     */
    @NotNull
    private String text(final int depth) {
        if (this.choose(2) == 0) {
            return this.as(Form.CONCATENATION, this.binary(Type.STRING, List.of("+"), Type.STRING, depth));
        }
        return this.as(Form.INTERPOLATION, "\"n\\{" + this.expression(this.pick(SCALARS), depth) + "}\\{"
                + this.expression(this.pick(SCALARS), Math.min(depth, 1)) + "}\"");
    }

    /**
     * Writes a form that can have any type.
     *
     * @param type type of the expression
     * @param depth depth of the operands
     * @return the expression
     */
    @NotNull
    private String general(@NotNull final Type type, final int depth) {
        final List<BuiltIn> fitting = BUILT_INS.stream().filter(each -> each.result().equals(type)).toList();
        if (!fitting.isEmpty() && this.choose(3) == 0) {
            final BuiltIn called = this.pick(fitting);
            return this.as(called.form(), String.format(Locale.ROOT, called.text(),
                    called.parameters().stream().map(each -> this.expression(each, depth)).toArray()));
        }
        if (this.choose(8) == 0) {
            return this.functional(type, depth);
        }
        final boolean scalar = SCALARS.contains(type);
        return switch (this.choose(scalar ? 12 : 8)) {
            case 0 -> this.as(Form.IF, "if (" + this.expression(Type.BOOLEAN, depth) + ") { "
                    + this.expression(type, depth) + " } else { " + this.expression(type, depth) + " }");
            case 1, 2 -> this.call(type, depth);
            case 3, 4 -> this.match(type, depth);
            case 5 -> this.closure(type, depth);
            case 6 -> this.as(Form.LOOP_VALUE, "{ let w: " + type.text() + " = loop { if ("
                    + this.expression(Type.BOOLEAN, depth) + ") { break " + this.expression(type, depth)
                    + "; } }; w }");
            case 7 -> this.part(type, depth);
            case 8, 9 -> this.element(type, depth);
            case 10 -> this.as(Form.COALESCE, "({ let w: " + type.text() + "? = "
                    + this.expression(Type.of(Shape.OPTION, type), depth) + "; w } ?? " + this.expression(type, depth)
                    + ")");
            default -> this.inClosure || this.current.result().shape() != Shape.OPTION ? this.element(type, depth)
                    : this.as(Form.TRY, "{ let w: " + type.text() + "? = "
                            + this.expression(Type.of(Shape.OPTION, type), depth) + "; w? }");
        };
    }

    /**
     * Writes the read access to an element of a list or a value of a map.
     *
     * @param type type of the element
     * @param depth depth of the operands
     * @return the expression
     */
    @NotNull
    private String element(@NotNull final Type type, final int depth) {
        if (this.choose(3) != 2) {
            return this.as(Form.INDEX, "{ let w: List<" + type.text() + "> = "
                    + this.expression(Type.of(Shape.LIST, type), depth) + "; w[" + this.index(depth) + "] }");
        }
        return this.as(Form.LOOKUP, "{ let w: Map<string, " + type.text() + "> = "
                + this.expression(Type.of(Shape.MAP, type), depth) + "; w["
                + this.pick(List.of("\"a\"", "\"z\"", this.expression(Type.STRING, depth))) + "] }");
    }

    /**
     * Writes an index, which is mostly a small one.
     *
     * @param depth depth of the operands
     * @return an integer
     */
    @NotNull
    private String index(final int depth) {
        return this.choose(4) == 3 ? this.expression(Type.INT, depth) : this.pick(List.of("0", "0", "1"));
    }

    /**
     * Writes the read access to a field or component, or an equal expression for a type none of them has.
     *
     * @param type type of the expression
     * @param depth depth of the operands
     * @return the expression
     */
    @NotNull
    private String part(@NotNull final Type type, final int depth) {
        final boolean number = type.shape() == Shape.INT;
        if (!number && type.shape() != Shape.STRING) {
            final int mark = this.locals.size();
            final String value = this.expression(type, depth);
            final Local local = this.local(type, false);
            final String text = "{ let " + local.name() + ": " + type.text() + " = " + value + "; "
                    + this.expression(type, depth) + " }";
            this.leave(mark);
            return text;
        }
        return this.choose(2) == 0
                ? this.as(Form.FIELD, "(" + this.expression(STRUCT, depth) + ")." + (number ? "left" : "right"))
                : this.as(Form.COMPONENT, "(" + this.expression(TUPLE, depth) + ")." + (number ? "0" : "1"));
    }

    /**
     * Writes a call of a function or method.
     *
     * @param type type of the result
     * @param depth depth of the arguments
     * @return the expression
     */
    @NotNull
    private String call(@NotNull final Type type, final int depth) {
        if (type.shape() == Shape.STRUCT && this.choose(2) == 0) {
            return this.as(Form.METHOD, "(" + this.expression(type, depth) + ").grow("
                    + this.expression(Type.INT, depth) + ")");
        }
        if (type.shape() == Shape.INT && this.choose(3) == 2) {
            final int mark = this.locals.size();
            final int outer = this.captured;
            final boolean nested = this.inClosure;
            this.captured = mark;
            this.inClosure = true;
            final Local parameter = this.local(Type.INT, false);
            final String body = this.expression(Type.INT, depth);
            this.leave(mark);
            this.captured = outer;
            this.inClosure = nested;
            return this.as(Form.FUNCTION_VALUE, "twice(|" + parameter.name() + ": int| (" + body + "), "
                    + this.expression(Type.INT, depth) + ")");
        }
        final List<Function> fitting = this.functions.stream().filter(each -> each.result().equals(type)).toList();
        if (fitting.isEmpty()) {
            return this.own(type, depth);
        }
        final Function called = this.pick(fitting);
        this.forms.add(called.equals(this.current) ? Form.RECURSION : Form.CALL);
        return this.sequence(1, called.name() + "(", called.parameters().size(), new Supplier<>() {

            /**
             * Number of arguments written so far.
             */
            private int written;

            /**
             * Writes the next argument.
             *
             * @return an expression
             */
            @NotNull
            @Override
            public String get() {
                return ScriptGenerator.this.expression(called.parameters().get(this.written++), depth);
            }
        }) + ")";
    }

    /**
     * Writes a closure that is called at once or after a change of what it has captured.
     *
     * @param type type of the result
     * @param depth depth of the operands
     * @return the expression
     */
    @NotNull
    private String closure(@NotNull final Type type, final int depth) {
        final int mark = this.locals.size();
        final int outer = this.captured;
        final boolean nested = this.inClosure;
        final boolean loop = this.inLoop;
        this.captured = mark;
        this.inClosure = true;
        this.inLoop = false;
        final Local parameter = this.local(this.pick(SCALARS), false);
        final String body = this.choose(3) == 2 ? this.statements(0) : "";
        final String value = this.expression(type, depth);
        this.leave(mark);
        this.captured = outer;
        this.inClosure = nested;
        this.inLoop = loop;
        return this.as(Form.CLOSURE, "{ let g = |" + parameter.name() + ": " + parameter.type().text() + "| -> "
                + type.text() + " { " + body + value + " }; g(" + this.expression(parameter.type(), depth) + ") }");
    }

    /**
     * Writes a call of {@code map}, {@code filter} or {@code fold} whose closure may read what is visible.
     *
     * @param type type of the result
     * @param depth depth of the operands
     * @return the expression
     */
    @NotNull
    private String functional(@NotNull final Type type, final int depth) {
        final boolean list = type.shape() == Shape.LIST && SCALARS.contains(type.parts().getFirst());
        final int kind = list ? this.choose(3) : 2;
        final Type element = kind == 1 ? type.parts().getFirst() : this.pick(SCALARS);
        final String receiver = "{ let w: List<" + element.text() + "> = "
                + this.expression(Type.of(Shape.LIST, element), depth) + "; w.";
        final String init = kind == 2 ? this.expression(type, depth) + ", " : "";
        final int mark = this.locals.size();
        final int outer = this.captured;
        final boolean nested = this.inClosure;
        final boolean loop = this.inLoop;
        this.captured = mark;
        this.inClosure = true;
        this.inLoop = false;
        final Local accumulator = kind == 2 ? this.local(type, false) : null;
        final Local parameter = this.local(element, false);
        final String parameters = (accumulator == null ? "" : accumulator.name() + ": " + type.text() + ", ")
                + parameter.name() + ": " + element.text();
        final Type answer = switch (kind) {
            case 0 -> type.parts().getFirst();
            case 1 -> Type.BOOLEAN;
            default -> type;
        };
        final String body = this.expression(answer, depth);
        this.leave(mark);
        this.captured = outer;
        this.inClosure = nested;
        this.inLoop = loop;
        return this.as(Form.FUNCTION_BUILTIN, receiver + List.of("map", "filter", "fold").get(kind) + "(" + init + "|"
                + parameters + "| -> " + answer.text() + " { " + body + " }) }");
    }

    /**
     * Writes a match.
     *
     * @param type type of the result
     * @param depth depth of the operands
     * @return the expression
     */
    @NotNull
    private String match(@NotNull final Type type, final int depth) {
        final int mark = this.locals.size();
        final int kind = this.choose(5);
        final String text = switch (kind) {
            case 0 -> {
                final String head = this.expression(Type.INT, depth);
                final String first = this.expression(type, depth);
                final String last = this.leaf(type);
                final Local bound = this.local(Type.INT, false);
                yield this.as(Form.MATCH_NUMBER, "match (" + head + ") { 1 | 2 => " + first + ", " + bound.name()
                        + " @ 3..=9 => " + this.expression(type, depth) + ", " + bound.name() + " if ("
                        + this.expression(Type.BOOLEAN, depth) + ") => " + this.expression(type, depth) + ", _ => "
                        + last + " }");
            }
            case 1 -> {
                final Type inner = this.pick(SCALARS);
                final String head = this.expression(Type.of(Shape.OPTION, inner), depth);
                final String absent = this.expression(type, depth);
                final Local bound = this.local(inner, false);
                yield this.as(Form.MATCH_OPTION, "{ let w: " + inner.text() + "? = " + head + "; match w { None => "
                        + absent + ", Some(" + bound.name() + ") => " + this.expression(type, depth) + " } }");
            }
            case 2 -> {
                final String head = this.expression(ENUM, depth);
                final String empty = this.expression(type, depth);
                final Local circle = this.local(Type.INT, false);
                final String second = this.expression(type, depth);
                this.leave(mark);
                final Local wide = this.local(Type.I8, false);
                yield this.as(Form.MATCH_ENUM, "match (" + head + ") { Figure::Empty => " + empty
                        + ", Figure::Circle(" + circle.name() + ") => " + second + ", Figure::Box { wide: "
                        + wide.name() + ", .. } => " + this.expression(type, depth) + " }");
            }
            case 3 -> {
                final String head = this.expression(TUPLE, depth);
                final Local number = this.local(Type.INT, false);
                final String first = this.leaf(type);
                final Local string = this.local(Type.STRING, false);
                yield this.as(Form.MATCH_TUPLE, "match (" + head + ") { (" + number.name() + ", \"a\") if ("
                        + number.name() + " > 0) => " + first + ", ("
                        + number.name() + ", " + string.name() + ") => " + this.expression(type, depth) + " }");
            }
            default -> {
                final String head = this.expression(STRUCT, depth);
                final Local number = this.local(Type.INT, false);
                final Local string = this.local(Type.STRING, false);
                yield this.as(Form.MATCH_STRUCT, "match (" + head + ") { Pair { left: " + number.name()
                        + ", right: " + string.name() + " } => " + this.expression(type, depth) + " }");
            }
        };
        this.leave(mark);
        return text;
    }

    /**
     * Writes the statements of a block; their bindings stay visible.
     *
     * @param depth remaining depth of blocks
     * @return the statements
     */
    @NotNull
    private String statements(final int depth) {
        final StringBuilder text = new StringBuilder();
        final int count = this.choose(STATEMENTS + 1);
        for (int index = 0; index < count; index++) {
            text.append(this.expressions > EXPRESSIONS ? "" : this.statement(depth));
        }
        return text.toString();
    }

    /**
     * Writes a block of statements.
     *
     * @param depth remaining depth of blocks
     * @param loop whether the block is the body of a loop
     * @return the block
     */
    @NotNull
    private String block(final int depth, final boolean loop) {
        final int mark = this.locals.size();
        final boolean outer = this.inLoop;
        this.inLoop = loop || outer;
        final String text = "{ " + this.statements(depth) + "}\n";
        this.inLoop = outer;
        this.leave(mark);
        return text;
    }

    /**
     * Writes a statement.
     *
     * @param depth remaining depth of blocks
     * @return the statement
     */
    @NotNull
    private String statement(final int depth) {
        return switch (this.choose(depth > 0 ? 14 : 7)) {
            case 0, 1 -> this.declaration();
            case 2, 3 -> this.assignment();
            case 4, 5 -> this.change();
            case 6 -> this.jump();
            case 7 -> "if (" + this.expression(Type.BOOLEAN, 2) + ") " + this.block(depth - 1, false);
            case 8 -> this.growth();
            default -> this.loop(depth - 1);
        };
    }

    /**
     * Writes a new variable.
     *
     * @return the statement
     */
    @NotNull
    private String declaration() {
        final Type type = this.type(false);
        final String value = this.expression(type, EXPRESSION_DEPTH - 1);
        final boolean mutable = this.choose(4) != 3;
        final Local local = this.local(type, mutable);
        return "let " + (mutable ? "mut " : "") + local.name() + ": " + type.text() + " = " + value + ";\n";
    }

    /**
     * Returns the variables a statement may change here.
     *
     * @param type type of the variables, or of their shape only
     * @return the variables
     */
    @NotNull
    private List<Local> changeable(@NotNull final Predicate<Type> type) {
        return this.locals.subList(this.captured, this.locals.size()).stream()
                .filter(local -> local.mutable() && type.test(local.type())).toList();
    }

    /**
     * Writes an assignment, or a declaration if nothing can be assigned to.
     *
     * @return the statement
     */
    @NotNull
    private String assignment() {
        final List<Local> fitting = this.changeable(_ -> true);
        if (fitting.isEmpty()) {
            return this.declaration();
        }
        final Local target = this.pick(fitting);
        final String operator = switch (target.type().shape()) {
            case INT, I8 -> this.pick(List.of("=", "+=", "-=", "*=", "/=", "%=", "&=", "^="));
            case FLOAT -> this.pick(List.of("=", "+=", "*="));
            case DURATION -> this.pick(List.of("=", "+=", "-="));
            case STRING -> this.pick(List.of("+=", "="));
            default -> "=";
        };
        return target.name() + " " + operator + " " + this.expression(target.type(), EXPRESSION_DEPTH - 1) + ";\n";
    }

    /**
     * Writes a change inside a value, or an assignment if no variable has parts.
     *
     * @return the statement
     */
    @NotNull
    private String change() {
        final List<Local> fitting = this.changeable(type -> type.shape() == Shape.LIST || type.shape() == Shape.MAP
                || type.shape() == Shape.STRUCT);
        if (fitting.isEmpty()) {
            return this.assignment();
        }
        final Local target = this.pick(fitting);
        if (target.type().shape() != Shape.STRUCT && this.choose(3) == 0) {
            return this.as(Form.CHANGE_BUILTIN, this.changeBuiltin(target));
        }
        if (target.type().shape() == Shape.STRUCT) {
            return this.as(Form.CHANGE_FIELD, this.choose(2) == 0
                    ? target.name() + ".left += " + this.expression(Type.INT, 2) + ";\n"
                    : target.name() + ".right = " + this.expression(Type.STRING, 2) + ";\n");
        }
        final Type part = target.type().parts().getFirst();
        final String place = target.type().shape() == Shape.LIST
                ? this.as(Form.CHANGE_LIST, target.name() + "[" + this.index(1) + "]")
                : this.as(Form.CHANGE_MAP, target.name() + "[" + this.expression(Type.STRING, 1) + "]");
        return part.shape() == Shape.LIST && this.choose(2) == 0
                ? place + "[0] = " + this.expression(part.parts().getFirst(), 2) + ";\n"
                : place + " = " + this.expression(part, 2) + ";\n";
    }

    /**
     * Writes a call of {@code push}, {@code insert} or {@code remove} on a variable.
     *
     * @param target a variable that holds a list or a map
     * @return the statement
     */
    @NotNull
    private String changeBuiltin(@NotNull final Local target) {
        final Type part = target.type().parts().getFirst();
        if (target.type().shape() == Shape.MAP) {
            return this.choose(2) == 0
                    ? target.name() + ".insert(" + this.expression(Type.STRING, 1) + ", " + this.expression(part, 2)
                    + ");\n"
                    : target.name() + ".remove(" + this.expression(Type.STRING, 1) + ");\n";
        }
        return switch (this.choose(3)) {
            case 0 -> target.name() + ".push(" + this.expression(part, 2) + ");\n";
            case 1 -> target.name() + ".insert(" + this.index(1) + ", " + this.expression(part, 2) + ");\n";
            default -> target.name() + ".remove(" + this.index(1) + ");\n";
        };
    }

    /**
     * Writes a statement that leaves a loop, a turn or the function under a condition.
     *
     * @return the statement
     */
    @NotNull
    private String jump() {
        final String condition = "if (" + this.expression(Type.BOOLEAN, 2) + ") { ";
        if (this.inLoop && this.choose(3) != 2) {
            return condition + this.pick(List.of("break", "continue")) + "; }\n";
        }
        if (this.inClosure || this.current.name().equals("grow")) {
            return this.declaration();
        }
        return this.as(Form.RETURN, condition + "return " + this.expression(this.current.result(), 2) + "; }\n");
    }

    /**
     * Writes a loop in which a string grows fast, and returns the string if the function can.
     *
     * @return the statements
     */
    @NotNull
    private String growth() {
        final String value = this.pick(List.of("\"growing\"", this.expression(Type.STRING, 1)));
        final Local grown = this.local(Type.STRING, true);
        final int mark = this.locals.size();
        final Local turn = this.local(Type.INT, false);
        this.leave(mark);
        final String change = this.pick(List.of(grown.name() + " + " + grown.name(), grown.name() + " + \"xy\"",
                "\"\\{" + grown.name() + "}\\{" + turn.name() + "}\\{" + grown.name() + "}\""));
        final String last = this.pick(List.of("3", "8", "9", "1000"));
        final boolean returns = !this.inClosure && this.current.result().shape() == Shape.STRING;
        final String result = returns ? "if (" + this.pick(List.of("true", this.expression(Type.BOOLEAN, 1)))
                + ") { return " + grown.name() + "; }\n" : "";
        return this.as(Form.GROWTH, "let mut " + grown.name() + ": string = " + value + ";\nfor " + turn.name()
                + " in 0..=" + last + " { " + grown.name() + " = " + change + "; }\n" + result);
    }

    /**
     * Writes a loop.
     *
     * @param depth remaining depth of blocks in its body
     * @return the statements
     */
    @NotNull
    private String loop(final int depth) {
        final int mark = this.locals.size();
        final String text = switch (this.choose(6)) {
            case 0 -> {
                final String end = this.pick(List.of("3", "9", this.expression(Type.INT, 2)));
                final Local turn = this.local(Type.INT, false);
                yield this.as(Form.FOR_RANGE, "for " + turn.name() + " in " + this.pick(List.of("0", "1")) + "..="
                        + end + " " + this.block(depth, true));
            }
            case 1 -> {
                final Type element = this.pick(SCALARS);
                final String list = this.expression(Type.of(Shape.LIST, element), 3);
                final Local bound = this.local(element, false);
                yield this.as(Form.FOR_LIST, "{ let w: List<" + element.text() + "> = " + list + "; for "
                        + bound.name() + " in w " + this.block(depth, true) + "}\n");
            }
            case 2 -> {
                final Type element = this.pick(SCALARS);
                final String map = this.expression(Type.of(Shape.MAP, element), 3);
                final Local key = this.local(Type.STRING, false);
                final Local value = this.local(element, false);
                yield this.as(Form.FOR_MAP, "{ let w: Map<string, " + element.text() + "> = " + map + "; for ("
                        + key.name() + ", " + value.name() + ") in w " + this.block(depth, true) + "}\n");
            }
            case 3 -> this.as(Form.WHILE, "while (" + this.expression(Type.BOOLEAN, 3) + ") "
                    + this.block(depth, true));
            case 4 -> {
                final Type inner = this.pick(SCALARS);
                final String value = this.expression(Type.of(Shape.OPTION, inner), 2);
                final Local bound = this.local(inner, false);
                final boolean once = this.choose(2) == 0;
                yield this.as(once ? Form.IF_LET : Form.WHILE_LET, (once ? "if" : "while") + " let Some("
                        + bound.name() + ") = ({ let w: " + inner.text() + "? = " + value + "; w }) "
                        + this.block(depth, !once));
            }
            default -> this.as(Form.LOOP, "loop { if (" + this.expression(Type.BOOLEAN, 2) + ") { break; } "
                    + this.block(depth, true) + "}\n");
        };
        this.leave(mark);
        return text;
    }
}
