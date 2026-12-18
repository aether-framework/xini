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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import org.jetbrains.annotations.NotNull;

import java.util.AbstractList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * Implements the methods of {@code string}.
 *
 * <p>Positions and lengths count characters, steps and units follow the number of UTF-16 units. Nothing is normalised,
 * so a letter and a combining mark are two characters. A text never holds half of a surrogate pair, and neither does a
 * result, because every cut lies next to a whole character or a whole match.
 *
 * <p>A result is charged before it is built. A method whose result is longer than its arguments, or a list, first walks
 * the text to learn the size and then walks it again to build.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StringRows {

    /**
     * Cost of a method that takes one step and allocates nothing.
     */
    @NotNull
    private static final BuiltinCost CONSTANT = Shapes.CONSTANT;

    /**
     * Cost of a method that walks a text and allocates nothing.
     */
    @NotNull
    private static final BuiltinCost WALKED = walked(BuiltinCost.Allocation.NONE);

    /**
     * Cost of a method that walks a text and returns an optional value.
     */
    @NotNull
    private static final BuiltinCost OPTIONAL = walked(BuiltinCost.Allocation.COMPOSITE);

    /**
     * Cost of a method that walks a text and returns one.
     */
    @NotNull
    private static final BuiltinCost TEXT = walked(BuiltinCost.Allocation.STRING);

    /**
     * Cost of a method that walks a text and returns a list of texts.
     */
    @NotNull
    private static final BuiltinCost TEXTS = walked(BuiltinCost.Allocation.TEXTS);

    /**
     * Cost of a method whose work follows the length of its result.
     */
    @NotNull
    private static final BuiltinCost BUILT = new BuiltinCost(
            BuiltinCost.Steps.RESULT_LENGTH, BuiltinCost.Allocation.STRING);

    /**
     * Cost of matching a pattern.
     */
    @NotNull
    private static final BuiltinCost MATCHED = new BuiltinCost(
            BuiltinCost.Steps.PRODUCT, BuiltinCost.Allocation.NONE);

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private StringRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the functions on strings.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                new BuiltinFunction("string.is_empty", CONSTANT, StringRows::isEmpty),
                new BuiltinFunction("string.len", WALKED, StringRows::length),
                new BuiltinFunction("string.char_at", OPTIONAL, StringRows::charAt),
                new BuiltinFunction("string.chars", walked(BuiltinCost.Allocation.LIST), StringRows::chars),
                new BuiltinFunction("string.substring", TEXT, StringRows::substring),
                new BuiltinFunction("string.contains", WALKED, StringRows::contains),
                new BuiltinFunction("string.starts_with", WALKED, (call, cost) -> TextShapes.textsToBoolean(call,
                        (context, maxLength, text, start) -> {
                            context.step(cost.steps().charge(start.length()));
                            return text.startsWith(start);
                        })),
                new BuiltinFunction("string.ends_with", WALKED, (call, cost) -> TextShapes.textsToBoolean(call,
                        (context, maxLength, text, end) -> {
                            context.step(cost.steps().charge(end.length()));
                            return text.endsWith(end);
                        })),
                new BuiltinFunction("string.find", OPTIONAL, StringRows::find),
                new BuiltinFunction("string.matches_glob", MATCHED, StringRows::matchesGlob),
                new BuiltinFunction("string.replace", TEXT, StringRows::replace),
                trim("string.trim", true, true),
                trim("string.trim_start", true, false),
                trim("string.trim_end", false, true),
                new BuiltinFunction("string.to_upper", TEXT, (call, cost) -> TextShapes.textToObject(call,
                        (context, maxLength, text) -> {
                            context.step(cost.steps().charge(text.length()));
                            return TextCase.upper(context, text, maxLength);
                        })),
                new BuiltinFunction("string.to_lower", TEXT, (call, cost) -> TextShapes.textToObject(call,
                        (context, maxLength, text) -> {
                            context.step(cost.steps().charge(text.length()));
                            return TextCase.lower(context, text, maxLength);
                        })),
                new BuiltinFunction("string.repeat", BUILT, StringRows::repeat),
                pad("string.pad_start", true),
                pad("string.pad_end", false),
                new BuiltinFunction("string.split", TEXTS, StringRows::split),
                new BuiltinFunction("string.lines", TEXTS, StringRows::lines),
                new BuiltinFunction("string.parse", walked(BuiltinCost.Allocation.PARSED), StringRows::parse));
    }

    /**
     * Creates the cost of a method that walks a text.
     *
     * @param allocation allocation of the method
     * @return cost of the method
     */
    @NotNull
    private static BuiltinCost walked(@NotNull final BuiltinCost.Allocation allocation) {
        return new BuiltinCost(BuiltinCost.Steps.WALKED, allocation);
    }

    /**
     * Compiles {@code is_empty}.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode isEmpty(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return TextShapes.textToBoolean(call, (context, maxLength, text) -> {
            context.step(cost.steps().charge(0L));
            return text.isEmpty();
        });
    }

    /**
     * Compiles {@code len}.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode length(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return TextShapes.textToLong(call, (context, maxLength, text) -> {
            context.step(cost.steps().charge(text.length()));
            return text.codePointCount(0, text.length());
        });
    }

    /**
     * Compiles {@code char_at}, which has no value outside the text.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode charAt(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return TextShapes.textAndIntToObject(call, (context, maxLength, text, index) -> {
            context.step(cost.steps().charge(text.length()));
            if (index < 0L || index >= text.codePointCount(0, text.length())) {
                return XiniVariant.none();
            }
            return XiniVariant.some(context, (long) text.codePointAt(text.offsetByCodePoints(0, (int) index)));
        });
    }

    /**
     * Compiles {@code chars}.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode chars(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return TextShapes.textToObject(call, (context, maxLength, text) -> {
            context.step(cost.steps().charge(text.length()));
            return XiniList.of(context, maxLength, new Walk<>(text.codePointCount(0, text.length()),
                    text.codePoints().mapToObj(point -> (long) point).iterator()));
        });
    }

    /**
     * Compiles {@code substring}, which checks its end against the text and its start against its end.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode substring(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return TextShapes.textAndLongsToObject(call, XiniType.INT, (context, maxLength, text, start, end) -> {
            context.step(cost.steps().charge(text.length()));
            requirePosition(context, end, text.codePointCount(0, text.length()));
            requirePosition(context, start, end);
            final int from = text.offsetByCodePoints(0, (int) start);
            final int to = text.offsetByCodePoints(from, (int) (end - start));
            Charges.string(context, to - from, maxLength);
            return text.substring(from, to);
        });
    }

    /**
     * Compiles {@code contains}.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode contains(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return TextShapes.textsToBoolean(call, (context, maxLength, text, needle) -> {
            context.step(cost.steps().charge((long) text.length() + needle.length()));
            return indexOf(context, text, needle) >= 0;
        });
    }

    /**
     * Compiles {@code find}, whose result counts characters.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode find(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return TextShapes.textsToObject(call, (context, maxLength, text, needle) -> {
            context.step(cost.steps().charge((long) text.length() + needle.length()));
            final int found = indexOf(context, text, needle);
            return found < 0 ? XiniVariant.none() : XiniVariant.some(context, (long) text.codePointCount(0, found));
        });
    }

    /**
     * Compiles {@code matches_glob}.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode matchesGlob(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return TextShapes.textsToBoolean(call, (context, maxLength, text, pattern) -> {
            final long units = text.length();
            context.step(cost.steps().charge(units * pattern.length() + units + pattern.length()));
            return Glob.matches(context, text, pattern);
        });
    }

    /**
     * Compiles {@code replace}, which replaces the matches from left to right.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode replace(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return TextShapes.textRangeToObject(call, (context, maxLength, text, from, to) -> {
            context.step(cost.steps().charge((long) text.length() + from.length()));
            final TextSearch search = search(context, from);
            long matches = 0L;
            final Cutter counter = new Cutter(context, text, search, from.length(), false);
            while (counter.advance()) {
                matches++;
            }
            matches--;
            final long length = text.length() + matches * ((long) to.length() - from.length());
            Charges.string(context, length, maxLength);
            if (matches == 0L) {
                return text;
            }
            final StringBuilder result = new StringBuilder((int) length);
            final Cutter cutter = new Cutter(context, text, search, from.length(), false);
            cutter.advance();
            result.append(text, cutter.start(), cutter.end());
            while (cutter.advance()) {
                result.append(to).append(text, cutter.start(), cutter.end());
            }
            return result.toString();
        });
    }

    /**
     * Creates the row of a method that removes white space.
     *
     * @param name name of the function
     * @param start whether white space at the start goes
     * @param end whether white space at the end goes
     * @return function row
     */
    @NotNull
    private static BuiltinFunction trim(@NotNull final String name, final boolean start, final boolean end) {
        return new BuiltinFunction(name, TEXT, (call, cost) -> TextShapes.textToObject(call,
                (context, maxLength, text) -> {
                    context.step(cost.steps().charge(text.length()));
                    int from = 0;
                    int to = text.length();
                    while (start && from < to && CharRows.isWhitespace(text.charAt(from))) {
                        from++;
                    }
                    while (end && to > from && CharRows.isWhitespace(text.charAt(to - 1))) {
                        to--;
                    }
                    Charges.string(context, to - from, maxLength);
                    return text.substring(from, to);
                }));
    }

    /**
     * Compiles {@code repeat}, which checks the length of the result before it charges the steps for it.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode repeat(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return TextShapes.textAndIntToObject(call, (context, maxLength, text, count) -> {
            if (count < 0L) {
                context.step(cost.steps().charge(0L));
                throw Shapes.failure(context, "the count " + count + " is negative");
            }
            final long length = text.length() * count;
            Charges.string(context, length, maxLength);
            context.step(cost.steps().charge(length));
            return length == 0L ? "" : text.repeat((int) count);
        });
    }

    /**
     * Creates the row of a method that fills a text up to a number of characters.
     *
     * @param name name of the function
     * @param start whether the padding comes in front of the text
     * @return function row
     */
    @NotNull
    private static BuiltinFunction pad(@NotNull final String name, final boolean start) {
        return new BuiltinFunction(name, BUILT, (call, cost) -> TextShapes.textAndLongsToObject(call, XiniType.CHAR,
                (context, maxLength, text, width, fill) -> {
                    final long missing = Math.max(0L, width - text.codePointCount(0, text.length()));
                    final long length = text.length() + missing * Character.charCount((int) fill);
                    Charges.string(context, length, maxLength);
                    context.step(cost.steps().charge(length));
                    final StringBuilder result = new StringBuilder((int) length);
                    if (!start) {
                        result.append(text);
                    }
                    result.repeat((int) fill, (int) missing);
                    if (start) {
                        result.append(text);
                    }
                    return result.toString();
                }));
    }

    /**
     * Compiles {@code split}.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode split(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return TextShapes.textsToObject(call, (context, maxLength, text, separator) -> {
            context.step(cost.steps().charge((long) text.length() + separator.length()));
            final TextSearch search = search(context, separator);
            return parts(context, maxLength, new Cutter(context, text, search, separator.length(), false),
                    new Cutter(context, text, search, separator.length(), false));
        });
    }

    /**
     * Compiles {@code lines}.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode lines(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return TextShapes.textToObject(call, (context, maxLength, text) -> {
            context.step(cost.steps().charge(text.length()));
            final TextSearch search = new TextSearch(context, "\n");
            return parts(context, maxLength, new Cutter(context, text, search, 1, true),
                    new Cutter(context, text, search, 1, true));
        });
    }

    /**
     * Compiles {@code parse}.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode parse(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        final ScalarParser parser = ScalarParser.of(Shapes.target(call));
        return TextShapes.textToObject(call, (context, maxLength, text) -> {
            context.step(cost.steps().charge(text.length()));
            return parser.parse(context, text, maxLength);
        });
    }

    /**
     * Finds the first match of a text that may be empty.
     *
     * @param context active execution context
     * @param text text to search
     * @param needle text to find
     * @return first UTF-16 unit of the match, or {@code -1} if there is none
     */
    private static int indexOf(@NotNull final ExecutionContext context, @NotNull final String text,
                               @NotNull final String needle) {
        if (needle.isEmpty()) {
            return 0;
        }
        return needle.length() > text.length() ? -1 : new TextSearch(context, needle).next(context, text, 0);
    }

    /**
     * Prepares a search for a text that must not be empty.
     *
     * @param context active execution context
     * @param needle text to search for
     * @return search for the text
     * @throws XiniTrap with {@code XINI3009} if the text is empty
     */
    @NotNull
    private static TextSearch search(@NotNull final ExecutionContext context, @NotNull final String needle) {
        if (needle.isEmpty()) {
            throw Shapes.failure(context, "the text to search for is empty");
        }
        return new TextSearch(context, needle);
    }

    /**
     * Requires a position between the characters of a text.
     *
     * @param context active execution context
     * @param position number of characters in front of the position
     * @param length number of characters of the text
     * @throws XiniTrap with {@code XINI3004} if the position lies outside
     */
    private static void requirePosition(@NotNull final ExecutionContext context, final long position,
                                        final long length) {
        if (position < 0L || position > length) {
            throw XiniTrap.of(context, XiniRuntimeCodes.INDEX_OUT_OF_RANGE, Arg.number("index", position),
                    Arg.number("length", length));
        }
    }

    /**
     * Builds the list of the parts of a text.
     *
     * @param context active execution context
     * @param maxLength largest number of parts
     * @param counter walk that adds up the size of the list
     * @param cutter the same walk once more, which builds the parts
     * @return list of the parts
     */
    @NotNull
    private static XiniList parts(@NotNull final ExecutionContext context, final int maxLength,
                                  @NotNull final Cutter counter, @NotNull final Cutter cutter) {
        int parts = 0;
        long length = 0L;
        while (counter.advance()) {
            parts++;
            length += counter.end() - counter.start();
        }
        context.allocate(length);
        return XiniList.of(context, maxLength, new Walk<>(parts, cutter));
    }

    /**
     * Cuts a text at every match of a search, from left to right.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Cutter implements Iterator<String> {

        /**
         * Active execution context.
         */
        @NotNull
        private final ExecutionContext context;

        /**
         * Text to cut.
         */
        @NotNull
        private final String text;

        /**
         * Search for the text between the parts.
         */
        @NotNull
        private final TextSearch search;

        /**
         * Length of the text between the parts.
         */
        private final int gap;

        /**
         * Whether the parts are lines: a carriage return in front of a line feed belongs to the end of the line, and
         * the end of the last line starts no further one.
         */
        private final boolean lines;

        /**
         * Start of the current part.
         */
        private int start;

        /**
         * End of the current part.
         */
        private int end;

        /**
         * Start of the next part, or {@code -1} after the last one.
         */
        private int following;

        /**
         * Creates a cutter in front of the first part.
         *
         * @param context active execution context
         * @param text text to cut
         * @param search search for the text between the parts
         * @param gap length of the text between the parts
         * @param lines whether the parts are lines
         */
        private Cutter(@NotNull final ExecutionContext context, @NotNull final String text,
                       @NotNull final TextSearch search, final int gap, final boolean lines) {
            this.context = context;
            this.text = text;
            this.search = search;
            this.gap = gap;
            this.lines = lines;
        }

        /**
         * Moves to the next part.
         *
         * @return {@code false} if there is none
         */
        private boolean advance() {
            if (!this.hasNext()) {
                return false;
            }
            this.start = this.following;
            final int found = this.search.next(this.context, this.text, this.start);
            this.end = found < 0 ? this.text.length() : found;
            this.following = found < 0 ? -1 : found + this.gap;
            if (this.lines && found > this.start && this.text.charAt(found - 1) == '\r') {
                this.end--;
            }
            return true;
        }

        /**
         * Returns the start of the current part.
         *
         * @return first UTF-16 unit
         */
        private int start() {
            return this.start;
        }

        /**
         * Returns the end of the current part.
         *
         * @return UTF-16 unit behind the part
         */
        private int end() {
            return this.end;
        }

        /**
         * Reports whether there is a further part.
         *
         * @return {@code false} after the last part
         */
        @Override
        public boolean hasNext() {
            return this.following >= 0 && !(this.lines && this.following == this.text.length());
        }

        /**
         * Builds the next part.
         *
         * @return the part
         * @throws NoSuchElementException after the last part
         */
        @NotNull
        @Override
        public String next() {
            if (!this.advance()) {
                throw new NoSuchElementException("the text has no further part");
            }
            return this.text.substring(this.start, this.end);
        }
    }

    /**
     * Presents elements that are built one by one as a list, which is charged by its size before it is walked once.
     *
     * @param <T> type of the elements
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Walk<T> extends AbstractList<T> {

        /**
         * Number of elements.
         */
        private final int size;

        /**
         * The only walk over the elements.
         */
        @NotNull
        private final Iterator<T> elements;

        /**
         * Creates a list.
         *
         * @param size number of elements
         * @param elements walk that yields as many elements
         */
        private Walk(final int size, @NotNull final Iterator<T> elements) {
            this.size = size;
            this.elements = elements;
        }

        /**
         * Returns the number of elements.
         *
         * @return number of elements
         */
        @Override
        public int size() {
            return this.size;
        }

        /**
         * Returns the only walk.
         *
         * @return the elements in their order
         */
        @NotNull
        @Override
        public Iterator<T> iterator() {
            return this.elements;
        }

        /**
         * Refuses a single element.
         *
         * @param index index of the element
         * @return never
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public T get(final int index) {
            throw new UnsupportedOperationException("the elements are walked once");
        }
    }
}
