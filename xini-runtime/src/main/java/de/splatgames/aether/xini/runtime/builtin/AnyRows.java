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
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.StructuralText;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Implements the methods that every value has: its text and the name of its type.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class AnyRows {

    /**
     * Cost of the text of a value.
     */
    @NotNull
    private static final BuiltinCost TEXT = new BuiltinCost(BuiltinCost.Steps.VALUES, BuiltinCost.Allocation.STRING);

    /**
     * Cost of the name of a type.
     */
    @NotNull
    private static final BuiltinCost NAME = new BuiltinCost(
            BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.STRING);

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private AnyRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the methods of every value.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(new BuiltinFunction("Any.to_string", TEXT, AnyRows::text),
                new BuiltinFunction("Any.type_name", NAME, AnyRows::typeName));
    }

    /**
     * Compiles the conversion of a value to its structural text.
     *
     * @param call call site with the value
     * @param cost cost of the function
     * @return code that returns the text
     */
    @NotNull
    private static BuiltinCode text(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        Shapes.requireCount(call, 1);
        final StructuralText writer = call.text();
        final ObjectCode value = call.asValue(0);
        // the writer charges every part when it reaches the value that holds it
        final long steps = cost.steps().charge(1L);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final Object carrier = value.execute(frame, context);
            context.step(steps);
            try {
                return writer.write(context, carrier, call.maxLength(frame));
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles the name of the type of a value.
     *
     * <p>The value is computed all the same, with everything that its computation charges or reports.
     *
     * @param call call site with the value
     * @param cost cost of the function
     * @return code that returns the name
     */
    @NotNull
    private static BuiltinCode typeName(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        Shapes.requireCount(call, 1);
        final String name = call.typeName();
        final ObjectCode value = call.asValue(0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final Object _ = value.execute(frame, context);
            context.step(steps);
            charge(context, name, call.maxLength(frame), span);
            return name;
        });
    }

    /**
     * Charges the result of one call.
     *
     * @param context active execution context
     * @param name the result
     * @param maxLength greatest length of a string
     * @param span location of the call
     * @throws XiniTrap if the name is too long, located at the call
     */
    private static void charge(@NotNull final ExecutionContext context, @NotNull final String name,
                               final int maxLength, @NotNull final Span span) {
        try {
            Charges.string(context, name.length(), maxLength);
        } catch (final XiniTrap trap) {
            throw trap.at(span);
        }
    }
}
