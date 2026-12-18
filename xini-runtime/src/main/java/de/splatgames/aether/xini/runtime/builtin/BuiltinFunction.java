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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares one reviewed built-in function: its name, its deterministic cost and what it does.
 *
 * <p>Names consist of exactly two ASCII identifier segments separated by one dot, for example {@code prelude.min},
 * {@code string.len} or {@code List.push}. The complete name is at most 64 characters.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=builtinRow :
 * final BuiltinFunction half = new BuiltinFunction("integer.half",
 *         new BuiltinCost(BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.NONE),
 *         (call, cost) -> {
 *             final var value = call.asLong(0);
 *             final long steps = cost.steps().charge(0L);
 *             return new BuiltinCode.OfLong((frame, context) -> {
 *                 final long number = value.executeLong(frame, context);
 *                 context.step(steps);
 *                 return number / 2L;
 *             });
 *         });
 * return half.name() + " - " + half.cost().text();
 * }
 * <!-- @formatter:on -->
 *
 * @param name receiver and function name
 * @param cost reviewed deterministic cost
 * @param body compiler of its calls
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record BuiltinFunction(@NotNull String name, @NotNull BuiltinCost cost, @NotNull BuiltinBody body) {

    /**
     * Validates one built-in declaration.
     *
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is longer than 64 characters or has invalid syntax
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BuiltinFunction {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(cost, "cost");
        Objects.requireNonNull(body, "body");
        if (name.length() > 64 || !isName(name)) {
            throw new IllegalArgumentException("invalid built-in name");
        }
    }

    /**
     * Compiles one call of this function.
     *
     * <p>The compiler links each call site once. The returned code charges the {@linkplain #cost() cost} of
     * the function each time it runs.
     *
     * @param call call site with the compiled arguments
     * @return code of the call, in the form of its result
     * @throws NullPointerException if {@code call} is {@code null}
     * @throws IllegalArgumentException if the arguments do not fit the function, which the type checker rules out
     */
    @NotNull
    public BuiltinCode link(@NotNull final BuiltinCall call) {
        Objects.requireNonNull(call, "call");
        return Objects.requireNonNull(this.body.link(call, this.cost), "code");
    }

    /**
     * Checks the two-segment ASCII name grammar.
     *
     * @param name candidate name
     * @return whether it matches the grammar
     */
    private static boolean isName(@NotNull final String name) {
        final int separator = name.indexOf('.');
        return separator > 0 && separator < name.length() - 1 && separator == name.lastIndexOf('.')
                && isSegment(name, 0, separator) && isSegment(name, separator + 1, name.length());
    }

    /**
     * Checks one ASCII identifier segment.
     *
     * @param name complete name
     * @param start inclusive segment start
     * @param end exclusive segment end
     * @return whether the segment is a valid identifier
     */
    private static boolean isSegment(@NotNull final String name, final int start, final int end) {
        final char first = name.charAt(start);
        if (!isLetter(first)) {
            return false;
        }
        for (int index = start + 1; index < end; index++) {
            final char current = name.charAt(index);
            if (!isLetter(current) && (current < '0' || current > '9') && current != '_') {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether one character is an ASCII letter.
     *
     * @param character character to classify
     * @return whether it is in {@code A-Z} or {@code a-z}
     */
    private static boolean isLetter(final char character) {
        return (character >= 'A' && character <= 'Z') || (character >= 'a' && character <= 'z');
    }
}
