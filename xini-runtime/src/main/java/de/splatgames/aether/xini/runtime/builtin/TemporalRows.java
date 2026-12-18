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
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;

import java.time.Period;
import java.time.temporal.ChronoField;
import java.util.List;
import java.util.function.ToLongFunction;

/**
 * Implements the methods that read one field of a date, a time or a period.
 *
 * <p>Fields are read from the value as it is written. Nothing is converted to another time zone.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TemporalRows {

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private TemporalRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the functions on dates, times and periods.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                field("date.year", XiniType.DATE, ChronoField.YEAR),
                field("date.month", XiniType.DATE, ChronoField.MONTH_OF_YEAR),
                field("date.day", XiniType.DATE, ChronoField.DAY_OF_MONTH),
                field("time.hour", XiniType.TIME, ChronoField.HOUR_OF_DAY),
                field("time.minute", XiniType.TIME, ChronoField.MINUTE_OF_HOUR),
                field("time.second", XiniType.TIME, ChronoField.SECOND_OF_MINUTE),
                field("time.nanosecond", XiniType.TIME, ChronoField.NANO_OF_SECOND),
                field("datetime.year", XiniType.DATETIME, ChronoField.YEAR),
                field("datetime.month", XiniType.DATETIME, ChronoField.MONTH_OF_YEAR),
                field("datetime.day", XiniType.DATETIME, ChronoField.DAY_OF_MONTH),
                field("datetime.hour", XiniType.DATETIME, ChronoField.HOUR_OF_DAY),
                field("datetime.minute", XiniType.DATETIME, ChronoField.MINUTE_OF_HOUR),
                field("datetime.second", XiniType.DATETIME, ChronoField.SECOND_OF_MINUTE),
                field("datetime.nanosecond", XiniType.DATETIME, ChronoField.NANO_OF_SECOND),
                field("offsetdatetime.year", XiniType.OFFSET_DATETIME, ChronoField.YEAR),
                field("offsetdatetime.month", XiniType.OFFSET_DATETIME, ChronoField.MONTH_OF_YEAR),
                field("offsetdatetime.day", XiniType.OFFSET_DATETIME, ChronoField.DAY_OF_MONTH),
                field("offsetdatetime.hour", XiniType.OFFSET_DATETIME, ChronoField.HOUR_OF_DAY),
                field("offsetdatetime.minute", XiniType.OFFSET_DATETIME, ChronoField.MINUTE_OF_HOUR),
                field("offsetdatetime.second", XiniType.OFFSET_DATETIME, ChronoField.SECOND_OF_MINUTE),
                field("offsetdatetime.nanosecond", XiniType.OFFSET_DATETIME, ChronoField.NANO_OF_SECOND),
                field("offsetdatetime.offset_seconds", XiniType.OFFSET_DATETIME, ChronoField.OFFSET_SECONDS),
                part("period.years", Period::getYears),
                part("period.months", Period::getMonths),
                part("period.days", Period::getDays));
    }

    /**
     * Creates the row of a method that reads a field of a date or a time.
     *
     * @param name name of the function
     * @param type type of the receiver
     * @param field field to read
     * @return function row
     */
    @NotNull
    private static BuiltinFunction field(@NotNull final String name, @NotNull final XiniType type,
                                         @NotNull final ChronoField field) {
        return reader(name, type, value -> ((XiniValue.Temporal) value).value().getLong(field));
    }

    /**
     * Creates the row of a method that reads one number of a period.
     *
     * @param name name of the function
     * @param part number to read
     * @return function row
     */
    @NotNull
    private static BuiltinFunction part(@NotNull final String name, @NotNull final ToLongFunction<Period> part) {
        return reader(name, XiniType.PERIOD, value -> part.applyAsLong(((XiniValue.PeriodValue) value).value()));
    }

    /**
     * Creates the row of a method that reads a number from a value held as an object.
     *
     * @param name name of the function
     * @param type type of the receiver
     * @param reader work of the method
     * @return function row
     */
    @NotNull
    private static BuiltinFunction reader(@NotNull final String name, @NotNull final XiniType type,
                                          @NotNull final ToLongFunction<Object> reader) {
        return new BuiltinFunction(name, Shapes.CONSTANT, (call, cost) -> {
            final XiniType receiver = Shapes.atom(call, 0);
            if (!receiver.equals(type)) {
                throw Shapes.refused(receiver);
            }
            return Shapes.objectToLong(call, cost, (context, value) -> reader.applyAsLong(value));
        });
    }
}
