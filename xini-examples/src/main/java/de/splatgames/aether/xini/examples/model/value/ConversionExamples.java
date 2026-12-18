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

package de.splatgames.aether.xini.examples.model.value;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies compiled regions embedded in the conversion API documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConversionExamples {

    /**
     * Prevents construction of the examples holder.
     */
    private ConversionExamples() {
    }

    /**
     * Demonstrates strict conversion and its two strict failure categories.
     *
     * @return one outcome and two failure checks
     */
    @NotNull
    public static List<Object> convertValue() {
        // @formatter:off
        // @start region="convertValue"
        final XiniValue port = XiniValue.of(8080);
        final XiniConversion.Outcome asLong = XiniConversion.convert(port, XiniType.LONG);
        final XiniConversion.Outcome asByte = XiniConversion.convert(port, XiniType.sized(8, false));
        final XiniConversion.Outcome asFlag = XiniConversion.convert(port, XiniType.BOOLEAN);
        return List.of(asLong, asByte instanceof XiniConversion.OutOfRange, asFlag instanceof XiniConversion.Mismatch);
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates exhaustive handling of conversion outcomes.
     *
     * @param value value to read as an integer
     * @return a description of the outcome
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    public static String convertOutcome(@NotNull final XiniValue value) {
        // @formatter:off
        // @start region="convertOutcome"
        return switch (XiniConversion.convert(value, XiniType.INT)) {
            case XiniConversion.Converted(final Object result) -> "value " + result;
            case XiniConversion.Mismatch mismatch -> mismatch.found().name() + " is not " + mismatch.requested().name();
            case XiniConversion.OutOfRange range -> "does not fit " + range.requested().name();
            case XiniConversion.Unparsable text -> "not readable as " + text.requested().name();
        };
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates the narrow text grammar enabled by lenient conversion.
     *
     * @return strict failure followed by three lenient successes
     */
    @NotNull
    public static List<Object> convertLenient() {
        // @formatter:off
        // @start region="convertLenient"
        final XiniValue zip = XiniValue.of("007");
        final XiniConversion.Outcome strict = XiniConversion.convert(zip, XiniType.INT);
        final XiniConversion.Outcome lenient = XiniConversion.convertLenient(zip, XiniType.INT);
        final XiniConversion.Outcome flag = XiniConversion.convertLenient(XiniValue.of(1), XiniType.BOOLEAN);
        final XiniConversion.Outcome wait = XiniConversion.convertLenient(XiniValue.of("30S"), XiniType.DURATION);
        return List.of(strict instanceof XiniConversion.Mismatch, lenient, flag, wait);
        // @end
        // @formatter:on
    }
}
