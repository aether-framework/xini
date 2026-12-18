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

package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;

/**
 * Implements the methods of {@code char}, whose values are Unicode scalar values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharRows {

    /**
     * Number of ASCII characters.
     */
    private static final int ASCII_END = 128;

    /**
     * Control character {@code NEXT LINE}, which is white space although it is no separator.
     */
    private static final int NEXT_LINE = 0x85;

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private CharRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the functions on characters.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                test("char.is_alphabetic", Character::isAlphabetic),
                test("char.is_digit", Character::isDigit),
                test("char.is_alphanumeric", point -> Character.isAlphabetic(point) || Character.isDigit(point)),
                test("char.is_whitespace", CharRows::isWhitespace),
                test("char.is_ascii", point -> point < ASCII_END),
                map("char.to_upper", Character::toUpperCase),
                map("char.to_lower", Character::toLowerCase));
    }

    /**
     * Reports whether a character has the Unicode property {@code White_Space}.
     *
     * <p>These are the separators, the no-break space included, the controls from tab to carriage return and the next
     * line control. Every function that asks for white space uses the same set.
     *
     * @param point code point
     * @return {@code true} for white space
     */
    static boolean isWhitespace(final int point) {
        return point >= '\t' && point <= '\r' || point == NEXT_LINE || Character.isSpaceChar(point);
    }

    /**
     * Requires a receiver of the type {@code char}.
     *
     * @param call call site
     * @throws IllegalArgumentException if the receiver has another type
     */
    static void requireCharacter(@NotNull final BuiltinCall call) {
        final XiniType type = Shapes.atom(call, 0);
        if (!type.equals(XiniType.CHAR)) {
            throw Shapes.refused(type);
        }
    }

    /**
     * Creates the row of a method that answers a question.
     *
     * @param name name of the function
     * @param test work of the method
     * @return function row
     */
    @NotNull
    private static BuiltinFunction test(@NotNull final String name, @NotNull final IntPredicate test) {
        return new BuiltinFunction(name, Shapes.CONSTANT, (call, cost) -> {
            requireCharacter(call);
            return Shapes.longToBoolean(call, cost, (context, value) -> test.test((int) value));
        });
    }

    /**
     * Creates the row of a method that maps a character to another one.
     *
     * @param name name of the function
     * @param operation work of the method
     * @return function row
     */
    @NotNull
    private static BuiltinFunction map(@NotNull final String name, @NotNull final IntUnaryOperator operation) {
        return new BuiltinFunction(name, Shapes.CONSTANT, (call, cost) -> {
            requireCharacter(call);
            return Shapes.longToLong(call, cost, (context, value) -> operation.applyAsInt((int) value));
        });
    }
}
