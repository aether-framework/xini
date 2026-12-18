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
import de.splatgames.aether.nodes.runtime.code.Completion;
import de.splatgames.aether.nodes.runtime.code.StatementCode;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.FrameLayout;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One compiled body: the code and everything needed to run it in a fresh frame.
 *
 * <p>A caller opens a frame, stores arguments into their slots, calls {@link #call} and reads the result from the
 * frame's return register as the {@link #carrier()} says. The body of a computed value is no call; it runs through
 * {@link #execute} alone. A unit is immutable and may run on
 * many threads at once, each with its own frames.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Unit {

    /**
     * Sealed layout of the frames.
     */
    @NotNull
    private final FrameLayout layout;

    /**
     * Slots of the parameters in declaration order; the kind of slot follows from the type of the parameter.
     */
    private final int @NotNull [] parameters;

    /**
     * Body in tail form: it fills the return register and completes with a return, or falls off its end with the result
     * {@code ()}.
     */
    @NotNull
    private final StatementCode body;

    /**
     * Type of the result; {@code never} for a body that cannot return.
     */
    @NotNull
    private final CheckType result;

    /**
     * Carrier of the result, or {@code null} for a body that cannot return.
     */
    @Nullable
    private final Carrier carrier;

    /**
     * Largest number of nested code objects that are active at once while the body runs, calls excluded.
     */
    private final int height;

    /**
     * Whether a {@code return} inside a value expression leaves the body through {@link ReturnJump}.
     */
    private final boolean usesJump;

    /**
     * Creates a compiled body.
     *
     * @param layout sealed frame layout
     * @param parameters slots of the parameters, not copied
     * @param body body in tail form
     * @param result result type
     * @param height largest number of nested code objects
     * @param usesJump whether the body can throw {@link ReturnJump}
     */
    Unit(@NotNull final FrameLayout layout, @NotNull final int[] parameters, @NotNull final StatementCode body,
         @NotNull final CheckType result, final int height, final boolean usesJump) {
        this.layout = layout;
        this.parameters = parameters;
        this.body = body;
        this.result = result;
        this.carrier = result.form() == CheckType.Form.NEVER ? null : Carrier.of(result);
        this.height = height;
        this.usesJump = usesJump;
    }

    /**
     * Opens a frame for one execution.
     *
     * @param run evaluation the frame belongs to
     * @return a frame that holds nothing but the run
     */
    @NotNull
    Frame open(@NotNull final Run run) {
        final Frame frame = new Frame(this.layout, null);
        frame.set(Slots.RUN_SLOT, run);
        return frame;
    }

    /**
     * Returns the slot a caller stores an argument into.
     *
     * @param index position of the parameter
     * @return slot number
     */
    int parameter(final int index) {
        return this.parameters[index];
    }

    /**
     * Charges one call and runs the body.
     *
     * <p>The arguments are already in the frame. The charges follow in a fixed order: the levels of the body, the call
     * depth, one step. A charge that is refused leaves the later ones undone, and whatever ends the call, its levels
     * and its call depth are given back.
     *
     * @param run evaluation the frame belongs to
     * @param frame frame opened by this unit
     * @param site name of the callee and location of the call
     * @param context active execution context
     * @throws de.splatgames.aether.xini.runtime.diagnostic.NestingLimitExceeded if the active bodies would nest too
     *         deep
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if a limit is exceeded or evaluation is cancelled
     */
    void call(@NotNull final Run run, @NotNull final Frame frame, @NotNull final GuestCallSite site,
              @NotNull final ExecutionContext context) {
        run.enter(this.height, context);
        try {
            context.enterCall(site);
            try {
                context.step();
                this.execute(frame, context);
            } finally {
                context.exitCall();
            }
        } finally {
            run.leave(this.height);
        }
    }

    /**
     * Runs the body and leaves its result in the return register of the frame.
     *
     * <p>Nothing is charged here; {@link #call} charges before it comes here.
     *
     * @param frame frame opened by this unit
     * @param context active execution context
     * @throws IllegalStateException if a body that owes a result ended without one
     */
    void execute(@NotNull final Frame frame, @NotNull final ExecutionContext context) {
        final Completion completion = this.usesJump ? this.executeWithJump(frame, context)
                : this.body.execute(frame, context);
        if (completion == Completion.RETURN) {
            return;
        }
        if (completion != Completion.NORMAL || this.result.form() != CheckType.Form.UNIT) {
            throw new IllegalStateException("a compiled body ended without a result: " + completion);
        }
        frame.returnValue(XiniVariant.unit());
    }

    /**
     * Runs a body whose value expressions may return.
     *
     * @param frame frame opened by this unit
     * @param context active execution context
     * @return how the body completed
     */
    @NotNull
    private Completion executeWithJump(@NotNull final Frame frame, @NotNull final ExecutionContext context) {
        try {
            return this.body.execute(frame, context);
        } catch (final ReturnJump _) {
            return Completion.RETURN;
        }
    }

    /**
     * Returns the type of the result.
     *
     * @return the result type, {@code never} for a body that cannot return
     */
    @NotNull
    CheckType result() {
        return this.result;
    }

    /**
     * Returns how the result is held in the return register.
     *
     * @return the carrier, or {@code null} for a body that cannot return
     */
    @Nullable
    Carrier carrier() {
        return this.carrier;
    }

    /**
     * Returns how deep the code of the body nests.
     *
     * @return largest number of code objects of this body that are active at once
     */
    int height() {
        return this.height;
    }
}
