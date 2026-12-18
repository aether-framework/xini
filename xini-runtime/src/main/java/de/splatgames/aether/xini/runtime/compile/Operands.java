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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.code.BooleanCode;
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

/**
 * Operands that are evaluated from left to right and boxed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Operands {

    /**
     * Compiler of the unit.
     */
    @NotNull
    private final Expressions expressions;

    /**
     * How each value is held.
     */
    @NotNull
    private final Carrier[] carriers;

    /**
     * Code of each operand in the form its carrier asks for.
     */
    @NotNull
    private final Object[] codes;

    /**
     * Number of operands added.
     */
    private int size;

    /**
     * Creates a list without operands.
     *
     * @param expressions compiler of the unit
     * @param capacity greatest number of operands
     */
    Operands(@NotNull final Expressions expressions, final int capacity) {
        this.expressions = expressions;
        this.carriers = new Carrier[capacity];
        this.codes = new Object[capacity];
    }

    /**
     * Compiles the next operand.
     *
     * @param operand expression
     * @param type type its place asks for, or {@code null} if only the expression knows it
     * @throws IllegalArgumentException if the operand does not fit
     */
    void add(@NotNull final HirExpr operand, @Nullable final CheckType type) {
        final Carrier carrier;
        if (Expressions.isNever(operand)) {
            // no value ever arrives, so any form of code will do
            carrier = Carrier.OBJECT;
        } else {
            carrier = this.expressions.carrier(operand);
            if (type != null && Carrier.of(type) != carrier) {
                throw Composites.unfit(type);
            }
        }
        this.add(carrier, this.expressions.value(operand, carrier));
    }

    /**
     * Adds the next operand as code that is already compiled.
     *
     * @param carrier how its value is held
     * @param code code in the form the carrier asks for
     */
    void add(@NotNull final Carrier carrier, @NotNull final Object code) {
        this.carriers[this.size] = carrier;
        this.codes[this.size] = code;
        this.size++;
    }

    /**
     * Returns the number of operands added, which is the number of the next one.
     *
     * @return number of operands
     */
    int size() {
        return this.size;
    }

    /**
     * Evaluates all operands.
     *
     * @param frame frame of the body
     * @param context active execution context
     * @return boxed values in order
     */
    @NotNull
    List<Object> evaluate(@NotNull final Frame frame, @NotNull final ExecutionContext context) {
        final Object[] values = new Object[this.size];
        for (int index = 0; index < values.length; index++) {
            values[index] = this.evaluate(index, frame, context);
        }
        return Arrays.asList(values);
    }

    /**
     * Evaluates the first operand alone.
     *
     * @param frame frame of the body
     * @param context active execution context
     * @return boxed value
     */
    @NotNull
    Object first(@NotNull final Frame frame, @NotNull final ExecutionContext context) {
        return this.evaluate(0, frame, context);
    }

    /**
     * Evaluates one operand.
     *
     * @param index number of the operand
     * @param frame frame of the body
     * @param context active execution context
     * @return boxed value
     */
    @NotNull
    Object evaluate(final int index, @NotNull final Frame frame, @NotNull final ExecutionContext context) {
        final Object code = this.codes[index];
        final Carrier carrier = this.carriers[index];
        // A switch would add a class whose initialiser first runs in a script, where the stack may end in it.
        if (carrier == Carrier.LONG) {
            return ((LongCode) code).executeLong(frame, context);
        }
        if (carrier == Carrier.DOUBLE) {
            return ((DoubleCode) code).executeDouble(frame, context);
        }
        if (carrier == Carrier.BOOLEAN) {
            return ((BooleanCode) code).executeBoolean(frame, context);
        }
        return ((ObjectCode) code).execute(frame, context);
    }
}
