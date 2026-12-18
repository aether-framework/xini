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
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.code.BooleanCode;
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import org.jetbrains.annotations.NotNull;

/**
 * One call expression.
 *
 * <p>The callee is evaluated first, then the arguments from left to right, straight into the frame of the callee. Only
 * then does {@link Unit#call} charge the call.
 *
 * <p>The argument loop stands in {@link #run} itself, although a code object per argument would be simpler: calls nest
 * in arguments, and every object more per level costs native stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Invocation {

    /**
     * Name of the callee and location of the call.
     */
    @NotNull
    private final GuestCallSite site;

    /**
     * Code of the {@link Callee}.
     */
    @NotNull
    private final ObjectCode callee;

    /**
     * Carriers of the arguments.
     */
    @NotNull
    private final Carrier[] carriers;

    /**
     * Code of the arguments, each of the interface its carrier names.
     */
    @NotNull
    private final Object[] arguments;

    /**
     * Creates a call.
     *
     * @param site name of the callee and location of the call
     * @param callee code of the {@link Callee}
     * @param carriers carriers of the arguments, not copied
     * @param arguments code of the arguments, each of the interface its carrier names, not copied
     */
    Invocation(@NotNull final GuestCallSite site, @NotNull final ObjectCode callee,
               @NotNull final Carrier[] carriers, @NotNull final Object[] arguments) {
        this.site = site;
        this.callee = callee;
        this.carriers = carriers;
        this.arguments = arguments;
    }

    /**
     * Evaluates callee and arguments and runs the call.
     *
     * @param frame frame of the caller
     * @param context active execution context
     * @return finished frame of the callee, whose return register holds the result
     */
    @NotNull
    Frame run(@NotNull final Frame frame, @NotNull final ExecutionContext context) {
        final Callee target = (Callee) this.callee.execute(frame, context);
        final Unit unit = target.unit();
        final Run run = Run.of(frame);
        final Frame inner = unit.open(run);
        for (int index = 0; index < this.arguments.length; index++) {
            final Object argument = this.arguments[index];
            final int slot = unit.parameter(index);
            final Carrier carrier = this.carriers[index];
            // A switch would add a class whose initialiser first runs in a script, where the stack may end in it.
            if (carrier == Carrier.LONG) {
                inner.setLong(slot, ((LongCode) argument).executeLong(frame, context));
            } else if (carrier == Carrier.DOUBLE) {
                inner.setDouble(slot, ((DoubleCode) argument).executeDouble(frame, context));
            } else if (carrier == Carrier.BOOLEAN) {
                inner.setLong(slot, ((BooleanCode) argument).executeBoolean(frame, context) ? 1L : 0L);
            } else {
                inner.set(slot, ((ObjectCode) argument).execute(frame, context));
            }
        }
        target.bind(inner);
        unit.call(run, inner, this.site, context);
        return inner;
    }

    /**
     * Evaluates operands of a call that is never reached.
     *
     * @param carriers carriers of the operands
     * @param operands code of the operands, each of the interface its carrier names
     * @param frame active frame
     * @param context active execution context
     */
    static void drop(@NotNull final Carrier[] carriers, @NotNull final Object[] operands, @NotNull final Frame frame,
                     @NotNull final ExecutionContext context) {
        for (int index = 0; index < operands.length; index++) {
            final Carrier carrier = carriers[index];
            if (carrier == Carrier.LONG) {
                final long _ = ((LongCode) operands[index]).executeLong(frame, context);
            } else if (carrier == Carrier.DOUBLE) {
                final double _ = ((DoubleCode) operands[index]).executeDouble(frame, context);
            } else if (carrier == Carrier.BOOLEAN) {
                final boolean _ = ((BooleanCode) operands[index]).executeBoolean(frame, context);
            } else {
                final Object _ = ((ObjectCode) operands[index]).execute(frame, context);
            }
        }
    }
}
