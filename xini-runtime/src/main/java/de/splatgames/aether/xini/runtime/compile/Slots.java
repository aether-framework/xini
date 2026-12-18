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

import de.splatgames.aether.nodes.runtime.frame.Declaration;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.FrameLayout;
import de.splatgames.aether.nodes.runtime.frame.SlotKind;
import de.splatgames.aether.nodes.runtime.frame.SlotScope;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/**
 * Assigns the locals of one compiled body to the slots of its frame.
 *
 * <p>A local is identified by its index; names repeat, because a later binding may shadow an earlier one in the same
 * block. The object slot {@link #RUN_SLOT} always holds the {@link Run}. Values that no local names, such as the one a
 * {@code match} tests, get temporary slots. A local whose initial value never completes gets no slot, because no code
 * after it runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Slots {

    /**
     * Object slot of the {@link Run} in every frame.
     */
    static final int RUN_SLOT = 0;

    /**
     * Scope that numbers the slots.
     */
    @NotNull
    private final SlotScope scope;

    /**
     * Declared locals by index.
     */
    @NotNull
    private final Map<Integer, Slot> slots = new HashMap<>();

    /**
     * Types of the variables by the index of their local.
     */
    @NotNull
    private final Map<Integer, CheckType> variables = new HashMap<>();

    /**
     * Number of slots taken per kind.
     */
    @NotNull
    private final Map<SlotKind, Integer> used = new EnumMap<>(SlotKind.class);

    /**
     * Number of temporary slots taken.
     */
    private int temporaries;

    /**
     * Creates the slots of one body and reserves that of the run.
     *
     * @param functionName name of the body in internal messages
     * @throws IllegalStateException if the run does not get the slot reserved for it
     */
    Slots(@NotNull final String functionName) {
        this.scope = SlotScope.function(functionName);
        final int slot = this.allocate("run", SlotKind.OBJECT);
        if (slot != RUN_SLOT) {
            throw new IllegalStateException("the run has the slot " + slot);
        }
    }

    /**
     * Gives a local its slot.
     *
     * @param local local bound by the body
     * @param carrier how its values are held, or {@code null} if its initial value never completes
     * @return the slot
     * @throws IllegalArgumentException if the local is already declared or the body has more locals than slots
     */
    @NotNull
    Slot declare(@NotNull final LocalId local, @Nullable final Carrier carrier) {
        if (this.slots.containsKey(local.index())) {
            throw new IllegalArgumentException("the local " + local.index() + " is bound twice");
        }
        final Slot slot = new Slot(carrier, carrier == null ? -1
                : this.allocate(local.name() + '#' + local.index(), carrier.slotKind()));
        this.slots.put(local.index(), slot);
        return slot;
    }

    /**
     * Gives a local bound by a {@code let} its slot and notes its type.
     *
     * @param local local bound by the body
     * @param type type of its initial value, which may be {@code never}
     * @return the slot
     * @throws IllegalArgumentException if the local is already declared or the body has more locals than slots
     */
    @NotNull
    Slot declareVariable(@NotNull final LocalId local, @NotNull final CheckType type) {
        final Slot slot = this.declare(local, type.form() == CheckType.Form.NEVER ? null : Carrier.of(type));
        this.variables.put(local.index(), type);
        return slot;
    }

    /**
     * Returns the type of a variable whose parts are assigned to.
     *
     * @param local local to write
     * @return type of its initial value
     * @throws IllegalArgumentException if no {@code let} of the body has bound the local
     */
    @NotNull
    CheckType variableType(@NotNull final LocalId local) {
        final CheckType type = this.variables.get(local.index());
        if (type == null) {
            throw new IllegalArgumentException("the local " + local.index() + " is no variable of the body");
        }
        return type;
    }

    /**
     * Gives a local its slot if there is one to bind.
     *
     * @param local local bound by the body, or {@code null}
     * @param carrier how its values are held, or {@code null} if it never receives one
     * @return the slot, or {@code null} without a local
     * @throws IllegalArgumentException if the local is already declared or the body has more locals than slots
     */
    @Nullable
    Slot declareOptional(@Nullable final LocalId local, @Nullable final Carrier carrier) {
        return local == null ? null : this.declare(local, carrier);
    }

    /**
     * Takes a slot that no local names, for a value the compiled code keeps between two steps of its own.
     *
     * @param carrier how the value is held
     * @return the slot
     * @throws IllegalArgumentException if no slot of the carrier's kind is left
     */
    @NotNull
    Slot temporary(@NotNull final Carrier carrier) {
        // the name of a local ends with its index, so it cannot be the same
        return new Slot(carrier, this.allocate("temporary#" + this.temporaries++ + '$', carrier.slotKind()));
    }

    /**
     * Finds the slot of a local.
     *
     * @param local local to read or write
     * @return its slot
     * @throws IllegalArgumentException if the body has not bound the local
     */
    @NotNull
    Slot find(@NotNull final LocalId local) {
        final Slot slot = this.slots.get(local.index());
        if (slot == null) {
            throw new IllegalArgumentException("the local " + local.index() + " is used before it is bound");
        }
        return slot;
    }

    /**
     * Ends the assignment.
     *
     * @return the sealed layout of every frame of the body
     */
    @NotNull
    FrameLayout seal() {
        this.scope.close();
        return this.scope.layout();
    }

    /**
     * Takes the next slot of one kind.
     *
     * @param name unique name of the slot
     * @param kind kind of the slot
     * @return its number
     * @throws IllegalArgumentException if no slot of the kind is left
     * @throws IllegalStateException if the name is already taken
     */
    private int allocate(@NotNull final String name, @NotNull final SlotKind kind) {
        if (this.used.merge(kind, 1, Integer::sum) > SlotScope.MAX_SLOTS) {
            throw new IllegalArgumentException("a script body needs more than " + SlotScope.MAX_SLOTS
                    + " slots of one kind");
        }
        return switch (this.scope.declare(name, null, kind)) {
            case final Declaration.Declared declared -> declared.slot();
            case final Declaration.Duplicate _ -> throw new IllegalStateException("a slot name is not unique");
        };
    }

    /**
     * Place of one local in the frame.
     *
     * @param carrier how the values are held, or {@code null} for a local that never receives one
     * @param index slot number of the carrier's slot kind, or -1 without a carrier
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Slot(@Nullable Carrier carrier, int index) {

        /**
         * Stores a boxed value.
         *
         * @param frame frame of the body
         * @param value value as a composite holds it
         * @throws IllegalStateException if the slot never receives a value
         */
        void store(@NotNull final Frame frame, @NotNull final Object value) {
            if (this.carrier == null) {
                throw new IllegalStateException("a value of the type never exists");
            }
            this.carrier.store(frame, this.index, value);
        }
    }
}
