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

package de.splatgames.aether.xini.model.type;

/**
 * Classifies the value represented by a XINI type or value.
 *
 * <p>The constants correspond, in order, to the carriers {@code Bool}, {@code Int}, {@code Real}, {@code Decimal},
 * {@code Text}, {@code DurationValue}, {@code PeriodValue}, {@code Size}, {@code Quantity}, {@code Temporal},
 * {@code ListValue}, {@code MapValue}, {@code Struct}, {@code Typed}, {@code Script} and {@code Secret} nested in
 * {@link de.splatgames.aether.xini.model.value.XiniValue}. {@link XiniType#kind()} never returns {@link #STRUCT},
 * {@link #SCRIPT} or {@link #SECRET}. A switch intended to remain source-compatible with later minor releases keeps a
 * default branch.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniType#kind()
 */
public enum XiniValueKind {
    /**
     * Boolean data.
     */
    BOOLEAN,
    /**
     * Integral numeric data.
     */
    INTEGER,
    /**
     * Binary floating-point data.
     */
    FLOAT,
    /**
     * Decimal floating-point data.
     */
    DECIMAL,
    /**
     * String or character data.
     */
    TEXT,
    /**
     * Nanosecond duration data.
     */
    DURATION,
    /**
     * Calendar period data.
     */
    PERIOD,
    /**
     * Byte-size data.
     */
    SIZE,
    /**
     * A count in the base units of a named quantity type.
     */
    QUANTITY,
    /**
     * Date or time data.
     */
    TEMPORAL,
    /**
     * Homogeneous list data.
     */
    LIST,
    /**
     * String-keyed homogeneous map data.
     */
    MAP,
    /**
     * A script-language struct or enum variant.
     */
    STRUCT,
    /**
     * Validated text of a declared type.
     */
    TYPED,
    /**
     * Unevaluated script source.
     */
    SCRIPT,
    /**
     * A masked data value.
     */
    SECRET
}
