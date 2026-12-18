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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Body of a function over {@code int} that calls built-in functions of lists and maps, together with the result it must
 * have.
 *
 * <p>The result is computed with the collections of the JDK while the text is written, and with none of the code under
 * test. Unlike {@link KnownExpression}, nothing masks the result of a call: the body ends with a value that the
 * built-in functions determine alone, so a wrong one is seen. The kinds a body has run are recorded only when its
 * function has been run and ended as computed.
 *
 * @param text text of the body
 * @param value expected number
 * @param code code of the expected failure, or {@code null} if the body ends with the value
 * @param kinds the kinds of built-in functions the body runs before it ends
 * @author Erik Pförtner
 * @since 0.1.0
 */
record KnownBuiltin(@NotNull String text, long value, @Nullable String code, @NotNull Set<Kind> kinds) {

    /**
     * Value of a lookup that finds nothing.
     */
    private static final long ABSENT = -100L;

    /**
     * Code of an index outside a list.
     */
    @NotNull
    private static final String INDEX = "XINI3004";

    /**
     * Code of {@code unwrap} on an absent value.
     */
    @NotNull
    private static final String UNWRAP = "XINI3007";

    /**
     * Kind of a built-in function a body can run.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {
        /**
         * {@code sorted}.
         */
        SORTED,
        /**
         * {@code sorted_by_key} with keys that are floating-point numbers, {@code NaN} and the zeros among them.
         */
        SORTED_BY_KEY,
        /**
         * {@code sum}.
         */
        SUM,
        /**
         * {@code filter}.
         */
        FILTER,
        /**
         * {@code map}.
         */
        MAP,
        /**
         * {@code fold}.
         */
        FOLD,
        /**
         * {@code merge} of two maps.
         */
        MERGE,
        /**
         * {@code push} on a variable.
         */
        PUSH,
        /**
         * {@code insert} on a variable.
         */
        INSERT,
        /**
         * {@code remove} on a variable.
         */
        REMOVE,
        /**
         * {@code get} with an index that may lie outside the list.
         */
        GET
    }

    /**
     * Writes a body.
     *
     * @param choices source of the decisions
     * @return the body and its result
     */
    @NotNull
    static KnownBuiltin write(@NotNull final ScriptGenerator.Choices choices) {
        final Kind kind = Kind.values()[choices.consumeInt(0, Kind.values().length - 1)];
        return switch (kind) {
            case SORTED -> sorted(choices);
            case SORTED_BY_KEY -> sortedByKey(choices);
            case SUM -> sum(choices);
            case FILTER -> filter(choices);
            case MAP -> map(choices);
            case FOLD -> fold(choices);
            case MERGE -> merge(choices);
            case GET -> get(choices);
            default -> change(choices);
        };
    }

    /**
     * Applies a change of the text, which a test uses to put a wrong function in place of a right one.
     *
     * @param mutation change of the text
     * @return the body with the changed text and the result it had
     */
    @NotNull
    KnownBuiltin mutated(@NotNull final UnaryOperator<String> mutation) {
        return new KnownBuiltin(mutation.apply(this.text), this.value, this.code, this.kinds);
    }

    /**
     * Writes a body that sorts a list and reads one element.
     *
     * @param choices source of the decisions
     * @return the body
     */
    @NotNull
    private static KnownBuiltin sorted(@NotNull final ScriptGenerator.Choices choices) {
        final List<Long> numbers = numbers(choices);
        final int index = choices.consumeInt(-1, numbers.size());
        final List<Long> ordered = new ArrayList<>(numbers);
        ordered.sort(Comparator.naturalOrder());
        return new KnownBuiltin(declare("xs", numbers) + "xs.sorted().get(" + index + ").unwrap_or(" + ABSENT + ")",
                at(ordered, index), null, EnumSet.of(Kind.SORTED));
    }

    /**
     * Writes a body that sorts a list by keys that are floating-point numbers.
     *
     * <p>The keys of the elements below the first limit are {@code NaN}, then come {@code 0.0}, {@code -0.0} and
     * {@code -1.5}. Their order is the total one, in which {@code NaN} is last and {@code -0.0} is before {@code 0.0}.
     *
     * @param choices source of the decisions
     * @return the body
     */
    @NotNull
    private static KnownBuiltin sortedByKey(@NotNull final ScriptGenerator.Choices choices) {
        final List<Long> numbers = numbers(choices);
        final int nan = choices.consumeInt(-5, 5);
        final int zero = choices.consumeInt(-5, 5);
        final int negative = choices.consumeInt(-5, 5);
        final int index = choices.consumeInt(-1, numbers.size());
        final List<Long> ordered = new ArrayList<>(numbers);
        ordered.sort(Comparator.comparingDouble(number -> key(number, nan, zero, negative)));
        final String key = "if x < " + literal(nan) + " { 0.0 / 0.0 } else { if x < " + literal(zero)
                + " { 0.0 } else { if x < " + literal(negative) + " { (-0.0) } else { (-1.5) } } }";
        return new KnownBuiltin(declare("xs", numbers) + "xs.sorted_by_key(|x: int| -> float { " + key + " }).get("
                + index + ").unwrap_or(" + ABSENT + ")", at(ordered, index), null, EnumSet.of(Kind.SORTED_BY_KEY));
    }

    /**
     * Returns the key a body gives an element.
     *
     * @param number the element
     * @param nan limit below which the key is {@code NaN}
     * @param zero limit below which the key is {@code 0.0}
     * @param negative limit below which the key is {@code -0.0}
     * @return the key
     */
    private static double key(final long number, final int nan, final int zero, final int negative) {
        if (number < nan) {
            return Double.NaN;
        }
        if (number < zero) {
            return 0.0D;
        }
        return number < negative ? -0.0D : -1.5D;
    }

    /**
     * Writes a body that sums a list.
     *
     * @param choices source of the decisions
     * @return the body
     */
    @NotNull
    private static KnownBuiltin sum(@NotNull final ScriptGenerator.Choices choices) {
        final List<Long> numbers = numbers(choices);
        return new KnownBuiltin(declare("xs", numbers) + "xs.sum()",
                numbers.stream().mapToLong(Long::longValue).sum(), null, EnumSet.of(Kind.SUM));
    }

    /**
     * Writes a body that keeps the elements above a limit and reads one of them.
     *
     * @param choices source of the decisions
     * @return the body
     */
    @NotNull
    private static KnownBuiltin filter(@NotNull final ScriptGenerator.Choices choices) {
        final List<Long> numbers = numbers(choices);
        final int limit = choices.consumeInt(-5, 5);
        final int index = choices.consumeInt(-1, numbers.size());
        final List<Long> kept = numbers.stream().filter(number -> number > limit).toList();
        return new KnownBuiltin(declare("xs", numbers) + "xs.filter(|x: int| -> boolean { x > " + literal(limit)
                + " }).get(" + index + ").unwrap_or(" + ABSENT + ")", at(kept, index), null,
                EnumSet.of(Kind.FILTER));
    }

    /**
     * Writes a body that maps a list and reads one element.
     *
     * @param choices source of the decisions
     * @return the body
     */
    @NotNull
    private static KnownBuiltin map(@NotNull final ScriptGenerator.Choices choices) {
        final List<Long> numbers = numbers(choices);
        final int factor = choices.consumeInt(-3, 3);
        final int index = choices.consumeInt(-1, numbers.size());
        final List<Long> mapped = numbers.stream().map(number -> number * factor + 1L).toList();
        return new KnownBuiltin(declare("xs", numbers) + "xs.map(|x: int| -> int { x * " + literal(factor)
                + " + 1 }).get(" + index + ").unwrap_or(" + ABSENT + ")", at(mapped, index), null,
                EnumSet.of(Kind.MAP));
    }

    /**
     * Writes a body that folds a list with an operation that depends on the order.
     *
     * @param choices source of the decisions
     * @return the body
     */
    @NotNull
    private static KnownBuiltin fold(@NotNull final ScriptGenerator.Choices choices) {
        final List<Long> numbers = numbers(choices);
        final int start = choices.consumeInt(-5, 5);
        long result = start;
        for (final long number : numbers) {
            result = result * 3L - number;
        }
        return new KnownBuiltin(declare("xs", numbers) + "xs.fold(" + literal(start)
                + ", |a: int, x: int| -> int { a * 3 - x })", result, null, EnumSet.of(Kind.FOLD));
    }

    /**
     * Writes a body that merges two maps and reads the value at a position.
     *
     * @param choices source of the decisions
     * @return the body
     */
    @NotNull
    private static KnownBuiltin merge(@NotNull final ScriptGenerator.Choices choices) {
        final Map<String, Long> first = entries(choices);
        final Map<String, Long> second = entries(choices);
        final Map<String, Long> merged = new LinkedHashMap<>(first);
        merged.putAll(second);
        final int index = choices.consumeInt(-1, merged.size());
        return new KnownBuiltin("let a: Map<string, int> = " + map(first) + "; let b: Map<string, int> = "
                + map(second) + "; a.merge(b).values().get(" + index + ").unwrap_or(" + ABSENT + ")",
                at(List.copyOf(merged.values()), index), null, EnumSet.of(Kind.MERGE));
    }

    /**
     * Writes a body that reads an element, or unwraps what it found.
     *
     * @param choices source of the decisions
     * @return the body
     */
    @NotNull
    private static KnownBuiltin get(@NotNull final ScriptGenerator.Choices choices) {
        final List<Long> numbers = numbers(choices);
        final int index = choices.consumeInt(-1, numbers.size());
        final boolean unwrap = choices.consumeInt(0, 1) == 1;
        final boolean inside = index >= 0 && index < numbers.size();
        if (!unwrap) {
            return new KnownBuiltin(declare("xs", numbers) + "xs.get(" + index + ").unwrap_or(" + ABSENT + ")",
                    at(numbers, index), null, EnumSet.of(Kind.GET));
        }
        return new KnownBuiltin(declare("xs", numbers) + "xs.get(" + index + ").unwrap()",
                inside ? numbers.get(index) : 0L, inside ? null : UNWRAP, EnumSet.of(Kind.GET));
    }

    /**
     * Writes a body that changes a variable with {@code push}, {@code insert} and {@code remove}, and then folds it.
     *
     * <p>The first change that names a position outside the list ends the body with its failure.
     *
     * @param choices source of the decisions
     * @return the body
     */
    @NotNull
    private static KnownBuiltin change(@NotNull final ScriptGenerator.Choices choices) {
        final List<Long> model = new ArrayList<>(numbers(choices));
        final StringBuilder text = new StringBuilder(declare("mut xs", model));
        final Set<Kind> run = EnumSet.noneOf(Kind.class);
        final int count = choices.consumeInt(1, 3);
        String code = null;
        for (int step = 0; step < count && code == null; step++) {
            final int change = choices.consumeInt(0, 2);
            final long number = choices.consumeInt(-5, 5);
            final int index = choices.consumeInt(-1, model.size() + 1);
            if (change == 0) {
                run.add(Kind.PUSH);
                text.append("xs.push(").append(literal(number)).append("); ");
                model.add(number);
            } else if (change == 1) {
                run.add(Kind.INSERT);
                text.append("xs.insert(").append(index).append(", ").append(literal(number)).append("); ");
                if (index < 0 || index > model.size()) {
                    code = INDEX;
                } else {
                    model.add(index, number);
                }
            } else {
                run.add(Kind.REMOVE);
                text.append("xs.remove(").append(index).append("); ");
                if (index < 0 || index >= model.size()) {
                    code = INDEX;
                } else {
                    model.remove(index);
                }
            }
        }
        long result = 0L;
        for (final long number : model) {
            result = result * 7L + number;
        }
        return new KnownBuiltin(text + "xs.fold(0, |a: int, x: int| -> int { a * 7 + x })",
                code == null ? result : 0L, code, run);
    }

    /**
     * Returns the element at a position, or the value of an absent one.
     *
     * @param elements the elements
     * @param index position, which may lie outside
     * @return the element or {@link #ABSENT}
     */
    private static long at(@NotNull final List<Long> elements, final int index) {
        return index < 0 || index >= elements.size() ? ABSENT : elements.get(index);
    }

    /**
     * Chooses the elements of a list.
     *
     * @param choices source of the decisions
     * @return zero to six numbers from {@code -5} to {@code 5}
     */
    @NotNull
    private static List<Long> numbers(@NotNull final ScriptGenerator.Choices choices) {
        final int size = choices.consumeInt(0, 6);
        final List<Long> numbers = new ArrayList<>();
        for (int index = 0; index < size; index++) {
            numbers.add((long) choices.consumeInt(-5, 5));
        }
        return numbers;
    }

    /**
     * Chooses the entries of a map from the keys {@code k0} to {@code k4}.
     *
     * @param choices source of the decisions
     * @return zero to four entries in the order they are written
     */
    @NotNull
    private static Map<String, Long> entries(@NotNull final ScriptGenerator.Choices choices) {
        final int size = choices.consumeInt(0, 4);
        final Map<String, Long> entries = new LinkedHashMap<>();
        for (int index = 0; index < size; index++) {
            final String key = "k" + choices.consumeInt(0, 4);
            final long number = choices.consumeInt(-5, 5);
            // a key that is written twice is not a map the script can write
            entries.putIfAbsent(key, number);
        }
        return entries;
    }

    /**
     * Writes a map.
     *
     * @param entries its entries
     * @return the literal
     */
    @NotNull
    private static String map(@NotNull final Map<String, Long> entries) {
        if (entries.isEmpty()) {
            return "[:]";
        }
        final List<String> parts = new ArrayList<>();
        entries.forEach((key, number) -> parts.add("\"" + key + "\": " + literal(number)));
        return "[" + String.join(", ", parts) + "]";
    }

    /**
     * Writes the declaration of a list.
     *
     * @param name name, possibly with {@code mut} in front
     * @param numbers the elements
     * @return the statement and a space
     */
    @NotNull
    private static String declare(@NotNull final String name, @NotNull final List<Long> numbers) {
        final List<String> parts = new ArrayList<>();
        numbers.forEach(number -> parts.add(literal(number)));
        return "let " + name + ": List<int> = [" + String.join(", ", parts) + "]; ";
    }

    /**
     * Writes an integer.
     *
     * @param number the number
     * @return the literal, in parentheses if negative
     */
    @NotNull
    private static String literal(final long number) {
        return number < 0L ? "(" + number + ")" : Long.toString(number);
    }
}
