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

import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Implements the methods of {@code duration} and {@code size} that give the number behind the value.
 *
 * <p>A duration is held in nanoseconds and a size in bytes. A larger unit drops the fraction toward zero.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitRows {

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private UnitRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the functions on durations and sizes.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                amount("duration.as_nanos", XiniType.DURATION, 1L),
                amount("duration.as_millis", XiniType.DURATION, 1_000_000L),
                amount("duration.as_seconds", XiniType.DURATION, 1_000_000_000L),
                amount("size.as_bytes", XiniType.SIZE, 1L));
    }

    /**
     * Creates the row of a method that counts whole units.
     *
     * @param name name of the function
     * @param type type of the receiver
     * @param unit size of the unit in the base unit of the type
     * @return function row
     */
    @NotNull
    private static BuiltinFunction amount(@NotNull final String name, @NotNull final XiniType type, final long unit) {
        return new BuiltinFunction(name, Shapes.CONSTANT, (call, cost) -> {
            final XiniType receiver = Shapes.atom(call, 0);
            if (!receiver.equals(type)) {
                throw Shapes.refused(receiver);
            }
            return Shapes.longToLong(call, cost, (context, value) -> value / unit);
        });
    }
}
