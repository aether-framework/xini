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

package de.splatgames.aether.xini.internal.bind;

import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.internal.quantity.QuantityRecords;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Caches one record's canonical constructor and resolved component strategies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordShape {

    /**
     * Exact requested class.
     */
    @NotNull
    private final Class<?> type;

    /**
     * Reachable canonical constructor, or {@code null} for an invalid target.
     */
    @Nullable
    private final MethodHandle constructor;

    /**
     * Declaration-order component shapes.
     */
    @NotNull
    private final List<ComponentShape> components;

    /**
     * Value-free invalid-target reason, or {@code null} when bindable.
     */
    @Nullable
    private final String problem;

    /**
     * Stores one immutable record shape.
     *
     * @param type exact requested class
     * @param constructor reachable constructor, or {@code null}
     * @param components resolved component shapes
     * @param problem invalid-target reason, or {@code null}
     */
    private RecordShape(@NotNull final Class<?> type, @Nullable final MethodHandle constructor,
                        @NotNull final List<ComponentShape> components, @Nullable final String problem) {
        this.type = type;
        this.constructor = constructor;
        this.components = List.copyOf(components);
        this.problem = problem;
    }

    /**
     * Resolves one record shape with Java language access checks intact.
     *
     * @param type requested class
     * @param options binding options
     * @param records quantity records of the bound state
     * @return immutable resolved shape
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static RecordShape of(@NotNull final Class<?> type, @NotNull final BindOptions options,
                          @NotNull final QuantityRecords records) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(records, "records");
        if (!type.isRecord()) {
            return new RecordShape(type, null, List.of(), "not a record");
        }
        final RecordComponent[] reflected = type.getRecordComponents();
        final Class<?>[] parameters = new Class<?>[reflected.length];
        final List<ComponentShape> components = new ArrayList<>(reflected.length);
        for (int index = 0; index < reflected.length; index++) {
            parameters[index] = reflected[index].getType();
            components.add(ComponentShape.of(reflected[index], options, records));
        }
        try {
            final MethodHandle constructor = options.lookup().findConstructor(
                    type, MethodType.methodType(void.class, parameters));
            return new RecordShape(type, constructor, components, null);
        } catch (final IllegalAccessException | NoSuchMethodException failure) {
            return new RecordShape(type, null, components, "not reachable with the lookup");
        }
    }

    /**
     * Returns the exact class.
     *
     * @return requested class
     */
    @NotNull
    Class<?> type() {
        return this.type;
    }

    /**
     * Reports whether the target is a reachable record.
     *
     * @return whether a canonical constructor was resolved
     */
    boolean bindable() {
        return this.constructor != null;
    }

    /**
     * Returns the canonical constructor.
     *
     * @return reachable method handle
     * @throws IllegalStateException if the shape is not bindable
     */
    @NotNull
    MethodHandle constructor() {
        if (this.constructor == null) {
            throw new IllegalStateException("record shape is not bindable");
        }
        return this.constructor;
    }

    /**
     * Returns declaration-order component shapes.
     *
     * @return immutable component list
     */
    @NotNull
    List<ComponentShape> components() {
        return this.components;
    }

    /**
     * Returns the invalid-target reason.
     *
     * @return reason text, or {@code null}
     */
    @Nullable
    String problem() {
        return this.problem;
    }
}
