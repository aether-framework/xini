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

import de.splatgames.aether.nodes.runtime.frame.Frame;
import org.jetbrains.annotations.NotNull;

/**
 * The value of a closure expression: its code and copies of the captured locals.
 *
 * <p>The values are copied when the closure is created, so a later assignment to a captured local does not reach it,
 * and copied again into the frame of every call, so calls of one closure share nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Closure implements Callee {

    /**
     * Shared code and slot numbers.
     */
    @NotNull
    private final Form form;

    /**
     * Captured values from object slots.
     */
    @NotNull
    private final Object[] objects;

    /**
     * Captured values from primitive slots, as raw bits.
     */
    private final long @NotNull [] primitives;

    /**
     * Creates a closure from the frame around it.
     *
     * @param form shared code and slot numbers
     * @param frame frame that holds the captured locals
     */
    Closure(@NotNull final Form form, @NotNull final Frame frame) {
        this.form = form;
        this.objects = new Object[form.objectSources.length];
        for (int index = 0; index < this.objects.length; index++) {
            this.objects[index] = frame.get(form.objectSources[index]);
        }
        this.primitives = new long[form.primitiveSources.length];
        for (int index = 0; index < this.primitives.length; index++) {
            this.primitives[index] = frame.getLong(form.primitiveSources[index]);
        }
    }

    /**
     * Returns the code of the closure.
     *
     * @return compiled body
     */
    @NotNull
    @Override
    public Unit unit() {
        return this.form.unit;
    }

    /**
     * Copies the captured values into the frame of one call.
     *
     * @param frame frame of the call
     */
    @Override
    public void bind(@NotNull final Frame frame) {
        for (int index = 0; index < this.objects.length; index++) {
            frame.set(this.form.objectSlots[index], this.objects[index]);
        }
        for (int index = 0; index < this.primitives.length; index++) {
            frame.setLong(this.form.primitiveSlots[index], this.primitives[index]);
        }
    }

    /**
     * What all closures of one expression share. The arrays are never changed or handed out.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Form {

        /**
         * Compiled body.
         */
        @NotNull
        private final Unit unit;

        /**
         * Object slots of the surrounding frame to copy from.
         */
        private final int @NotNull [] objectSources;

        /**
         * Object slots of the closure's frame to copy to, in the order of the sources.
         */
        private final int @NotNull [] objectSlots;

        /**
         * Primitive slots of the surrounding frame to copy from.
         */
        private final int @NotNull [] primitiveSources;

        /**
         * Primitive slots of the closure's frame to copy to, in the order of the sources.
         */
        private final int @NotNull [] primitiveSlots;

        /**
         * Creates the shared part of one closure expression.
         *
         * @param unit compiled body
         * @param objectSources object slots to copy from
         * @param objectSlots object slots to copy to
         * @param primitiveSources primitive slots to copy from
         * @param primitiveSlots primitive slots to copy to
         */
        Form(@NotNull final Unit unit, @NotNull final int[] objectSources, @NotNull final int[] objectSlots,
             @NotNull final int[] primitiveSources, @NotNull final int[] primitiveSlots) {
            this.unit = unit;
            this.objectSources = objectSources;
            this.objectSlots = objectSlots;
            this.primitiveSources = primitiveSources;
            this.primitiveSlots = primitiveSlots;
        }
    }
}
