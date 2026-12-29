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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Lays a prepared {@link ExportDocument} out as text.
 *
 * <p>The sink is the open seam of the export: {@link #json()} and {@link #flatXini()} are the two sinks of the
 * library, and a host may implement the interface to write another format from the same prepared document. A sink
 * receives the result of every policy decision. It never sees a snapshot, a supplier or an unmasked secret that the
 * options did not release.
 *
 * <h2>Contract of every sink</h2>
 * <ul>
 *   <li>The output is deterministic: the same document yields the same text.</li>
 *   <li>Line endings are {@code \n}, and the text ends with exactly one line feed.</li>
 *   <li>The sink refuses with {@code XINI4105} before the text exceeds {@code document.options().maxLength()} and
 *       never returns a part of a text.</li>
 *   <li>It polls the cancellation at least every 1,024 entries and every 1,024 values of a composite.</li>
 *   <li>It renders no value in a diagnostic, and it never reveals a value that the document holds as masked.</li>
 * </ul>
 *
 * <p>The library sinks are immutable and thread-safe; a host implementation states its own thread safety.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniExporter
 */
@ApiStatus.Experimental
public interface ExportSink {

    /**
     * Writes a document.
     *
     * @param document the prepared document
     * @param cancellation the cancellation token
     * @return the text, or the diagnostics that refused it
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @ApiStatus.OverrideOnly
    ExportResult write(@NotNull final ExportDocument document, @NotNull final Cancellation cancellation);

    /**
     * Returns the JSON sink.
     *
     * <p>Sections become objects and keys become members, in document order. A key that is also a section is an
     * object whose first member is {@code "$value"}; a path segment that starts with {@code $} is written with one more
     * {@code $}, so that {@code "$value"} stays unambiguous. Integers are written with all digits, a date or time as
     * ISO-8601, and NaN and the infinities as the strings {@code "NaN"}, {@code "Infinity"} and {@code "-Infinity"}. A
     * value of a script-declared structured type cannot be written and is refused with {@code XINI4103}.
     *
     * <p>A value with a unit, a quantity or a size, is the object {@code {"value": 254, "unit": "mm"}} in its written
     * unit; a duration and a period are ISO-8601 strings. The object always has these two members in this order:
     * {@code value} is the exact amount as a plain decimal number, never rounded, and {@code unit} the unit it counts
     * in, the largest of the units the value was written with in which the amount is readable, else the canonical, as
     * {@link de.splatgames.aether.xini.model.value.XiniQuantity#amount()} and
     * {@link de.splatgames.aether.xini.model.value.XiniValue.Size#amount()} define it. {@code 1.5kg} is
     * {@code {"value": 1.5, "unit": "kg"}}, {@code 1minute30sec} is {@code {"value": 1.5, "unit": "minute"}} and
     * {@code 10MB} is {@code {"value": 10, "unit": "MB"}}; a computed value uses the unit its text shows, for a size
     * of 2000 bytes {@code kB}. The unit follows what the flattened export writes: a unit whose part is zero counts
     * for neither, and zero is given in the smallest written unit, so the JSON of a flattened export that is loaded
     * again equals the JSON of its source. This form does not depend on the base unit of the type, which for a
     * quantity type of the standard library can change in a minor release. Quantities and sizes in lists and maps
     * are such objects too. JSON carries no type, so two quantity types with a unit of the same name give the same
     * object.
     *
     * <p>Integers above 2<sup>53</sup>, such as a {@code long} or {@code u64} near its limit, are exact JSON numbers
     * with all digits. RFC 8259 section 6 counts only the precision of IEEE 754 doubles as interoperable: a reader
     * that parses JSON numbers into doubles, as JavaScript does, rounds such a number without a word.
     *
     * @return the JSON sink
     */
    @NotNull
    static ExportSink json() {
        return JsonSink.INSTANCE;
    }

    /**
     * Returns the flattened-XINI sink.
     *
     * <p>The text is a XINI file that loads to the same paths, types and values without includes, symbols or
     * conditionals: a {@code #xini 1} header, or that of a newer minor version when a script text needs it, one
     * {@code unit} declaration per quantity type in use, the keys that lie before the first section,
     * then one block per section. Each key carries its modifiers, its type annotation and its value in the canonical
     * spelling. A value that has no spelling in a file, such as a named type, is refused with {@code XINI4103}.
     *
     * <p>A quantity or a size keeps the units it was written with, as its text shows them. The built-in
     * {@code duration} follows its own rule: it is written in the largest unit that divides it, so {@code 1.5h} is
     * written as {@code 90min} where {@code 1.5KiB} stays {@code 1.5KiB}.
     *
     * @return the flattened-XINI sink
     */
    @NotNull
    static ExportSink flatXini() {
        return FlatXiniSink.INSTANCE;
    }
}
