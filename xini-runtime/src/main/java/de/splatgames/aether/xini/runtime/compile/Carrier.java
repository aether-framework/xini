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
import de.splatgames.aether.nodes.runtime.frame.SlotKind;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.runtime.value.FloatKind;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Says how compiled code holds a value: which code interface computes it, which kind of slot stores it and which frame
 * register returns it.
 *
 * <p>{@link #of(CheckType)} maps a script type to a carrier for the whole compiler. The built-in functions cannot use
 * it, so {@code Shapes.integerKind} repeats which types are held as an integer. Both change together.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum Carrier {

    /**
     * Sized integers, {@code char}, {@code duration}, {@code size} and quantities, as a canonical {@code long}.
     */
    LONG,

    /**
     * {@code float} and {@code double}; the return register holds the raw bits.
     */
    DOUBLE,

    /**
     * {@code bool}; slots and the return register hold 0 or 1.
     */
    BOOLEAN,

    /**
     * Every other value as an object, the value {@code ()} included; never {@code null}.
     */
    OBJECT;

    /**
     * Chooses the carrier of a type that has values.
     *
     * @param type resolved script type
     * @return its carrier
     * @throws IllegalArgumentException if the type has no values or is not resolved
     */
    @NotNull
    static Carrier of(@NotNull final CheckType type) {
        return switch (type.form()) {
            case ATOM -> ofAtom(Objects.requireNonNull(type.atom(), "atom"));
            case NEVER, VARIABLE, ERROR -> throw new IllegalArgumentException(
                    "no value has the type " + type.name());
            default -> OBJECT;
        };
    }

    /**
     * Chooses the carrier of a scalar, quantity or declared type.
     *
     * @param type atom type
     * @return its carrier
     */
    @NotNull
    private static Carrier ofAtom(@NotNull final XiniType type) {
        if (IntegerKind.of(type) != null || type.equals(XiniType.CHAR) || type.equals(XiniType.DURATION)
                || type.equals(XiniType.SIZE) || type.kind() == XiniValueKind.QUANTITY) {
            return LONG;
        }
        if (FloatKind.of(type) != null) {
            return DOUBLE;
        }
        return type.equals(XiniType.BOOLEAN) ? BOOLEAN : OBJECT;
    }

    /**
     * Returns the kind of slot that stores values of this carrier.
     *
     * @return the slot kind
     */
    @NotNull
    SlotKind slotKind() {
        return this == OBJECT ? SlotKind.OBJECT : SlotKind.PRIMITIVE;
    }

    /**
     * Reads the return register of a finished frame as an object.
     *
     * @param frame frame whose code has returned a value of this carrier
     * @return the returned value
     */
    @NotNull
    Object returned(@NotNull final Frame frame) {
        return switch (this) {
            case LONG -> frame.returnLong();
            case DOUBLE -> Double.longBitsToDouble(frame.returnLong());
            case BOOLEAN -> frame.returnLong() != 0L;
            case OBJECT -> Objects.requireNonNull(frame.returnValue(), "return value");
        };
    }

    /**
     * Writes a converted configuration value to a slot.
     *
     * @param frame frame to write to
     * @param slot slot of the kind {@link #slotKind()}
     * @param value value of this carrier as an object
     */
    void store(@NotNull final Frame frame, final int slot, @NotNull final Object value) {
        switch (this) {
            case LONG -> frame.setLong(slot, (Long) value);
            case DOUBLE -> frame.setDouble(slot, (Double) value);
            case BOOLEAN -> frame.setLong(slot, (Boolean) value ? 1L : 0L);
            case OBJECT -> frame.set(slot, value);
        }
    }
}
