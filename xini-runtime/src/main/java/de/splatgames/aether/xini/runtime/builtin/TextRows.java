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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.code.BooleanCode;
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.FloatKind;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.script.type.TypeRules;
import org.jetbrains.annotations.NotNull;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

/**
 * Implements the conversion of a value to its text.
 *
 * <p>The text is the one that interpolation shows for the same value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextRows {

    /**
     * Cost of one step and the length of the text.
     */
    @NotNull
    private static final BuiltinCost TEXT = new BuiltinCost(
            BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.STRING);

    /**
     * Decimal digits that one binary digit is worth, rounded down.
     */
    private static final double DIGITS_PER_BIT = 0.30102999566398;

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private TextRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the methods of every value that has a text.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(new BuiltinFunction("displayable.to_string", TEXT, TextRows::convert));
    }

    /**
     * Compiles the conversion of a value to its text.
     *
     * @param call call site with the value
     * @param cost cost of the function
     * @return code that returns the text
     * @throws IllegalArgumentException if the type of the value has no text
     */
    @NotNull
    private static BuiltinCode convert(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        Shapes.requireCount(call, 1);
        final XiniType type = Shapes.atom(call, 0);
        if (!TypeRules.isDisplayable(call.type(0))) {
            throw Shapes.refused(type);
        }
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        if (Shapes.integerKind(type) != null) {
            final LongCode value = call.asLong(0);
            return new BuiltinCode.OfObject((frame, context) -> {
                final long carrier = value.executeLong(frame, context);
                return text(context, steps, type, carrier, call.maxLength(frame), span);
            });
        }
        if (FloatKind.of(type) != null) {
            final DoubleCode value = call.asDouble(0);
            return new BuiltinCode.OfObject((frame, context) -> {
                final double carrier = value.executeDouble(frame, context);
                return text(context, steps, type, carrier, call.maxLength(frame), span);
            });
        }
        if (XiniType.BOOLEAN.equals(type)) {
            final BooleanCode value = call.asBoolean(0);
            return new BuiltinCode.OfObject((frame, context) -> {
                final boolean carrier = value.executeBoolean(frame, context);
                return text(context, steps, type, carrier, call.maxLength(frame), span);
            });
        }
        final ObjectCode value = call.asObject(0);
        return new BuiltinCode.OfObject((frame, context) -> {
            final Object carrier = value.execute(frame, context);
            return text(context, steps, type, carrier, call.maxLength(frame), span);
        });
    }

    /**
     * Converts one value and charges the conversion.
     *
     * @param context active execution context
     * @param steps steps of the call
     * @param type type of the value
     * @param carrier the value
     * @param maxLength greatest length of a string
     * @param span location of the call
     * @return text of the value
     * @throws XiniTrap if the text is too long, located at the call
     */
    @NotNull
    private static String text(@NotNull final ExecutionContext context, final long steps,
                               @NotNull final XiniType type, @NotNull final Object carrier, final int maxLength,
                               @NotNull final Span span) {
        context.step(steps);
        final String text;
        try {
            final long least = leastLength(carrier);
            if (least > maxLength) {
                // the conversion of a number takes time that grows with the square of its length
                Charges.string(context, least, maxLength);
            }
            text = Values.text(type, carrier);
            Charges.string(context, text.length(), maxLength);
        } catch (final XiniTrap trap) {
            throw trap.at(span);
        }
        return text;
    }

    /**
     * Estimates the length of a text without building it.
     *
     * <p>The result is never greater than the length of the text. For a whole number without a sign it is the number of
     * its digits or one less.
     *
     * @param carrier the value
     * @return lower bound of the length in UTF-16 code units, or 0 for a value whose text is always short
     */
    private static long leastLength(@NotNull final Object carrier) {
        final BigInteger digits = switch (carrier) {
            case final BigInteger number -> number;
            case final BigDecimal number -> number.unscaledValue();
            default -> BigInteger.ZERO;
        };
        return digits.signum() == 0 ? 0L : 1L + (long) ((digits.abs().bitLength() - 1) * DIGITS_PER_BIT);
    }
}
