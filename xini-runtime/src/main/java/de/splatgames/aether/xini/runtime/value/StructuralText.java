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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Writes the values of one type with their structure, such as {@code [80, 443]} or {@code Point { x: 1, y: 2 }}.
 *
 * <p>The static type decides how a value is read, because one carrier stands for several types: a {@code Long} is an
 * {@code int}, a {@code char} or a {@code duration}. A part is always written by its structure. No method of the
 * script runs, not even a {@code to_string} that a script declares for the type of a part.
 *
 * <p>The text is meant for people. Strings and characters stand between double quotes with the escapes of the language;
 * every other value without parts is written as {@link Values#text} writes it.
 *
 * <h2>Thread safety</h2>
 * Immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see StructuralTexts#of
 */
@ApiStatus.Experimental
public final class StructuralText {

    /**
     * A value without parts, written as it is.
     */
    static final int SCALAR = 0;

    /**
     * A string or a character, written between quotes.
     */
    static final int QUOTED = 1;

    /**
     * A value whose text depends on its type only.
     */
    static final int FIXED = 2;

    /**
     * A section, written as its path between brackets.
     */
    static final int SECTION = 3;

    /**
     * A list.
     */
    static final int LIST = 4;

    /**
     * A map, whose parts are its keys and values in turn.
     */
    static final int MAP = 5;

    /**
     * A value held as a {@link XiniVariant}.
     */
    static final int VARIANT = 6;

    /**
     * Number of values or characters between two polls for cancellation, less one.
     */
    private static final int POLL_MASK = 4_096 - 1;

    /**
     * Shape of the values.
     */
    @NotNull
    private final Shape root;

    /**
     * Creates the writer of one type.
     *
     * @param root shape of the type, with all parts
     */
    StructuralText(@NotNull final Shape root) {
        this.root = root;
    }

    /**
     * Writes a value.
     *
     * <p>One step is charged for every part below the value, before any of the parts is visited, also when the same
     * part is reached again. The value itself is charged by the caller. The length is charged once, when the text is
     * complete; a text that becomes longer than allowed ends the walk at once.
     *
     * @param context active execution context
     * @param carrier value of the type
     * @param maxLength greatest length of a string in UTF-16 code units
     * @return the text
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if the text is too long, without a location
     * @throws de.splatgames.aether.nodes.runtime.StepLimitExceeded if the parts exceed the limit of steps
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if the evaluation is cancelled
     */
    @NotNull
    public String write(@NotNull final ExecutionContext context, @NotNull final Object carrier, final int maxLength) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(carrier, "carrier");
        final StringBuilder text = new StringBuilder();
        Frame top = null;
        Shape shape = this.root;
        Object value = carrier;
        long walked = 0L;
        while (true) {
            if ((walked++ & POLL_MASK) == 0L) {
                context.checkpoint();
            }
            final Frame opened = begin(context, text, shape, value, maxLength, top);
            if (opened != null) {
                top = opened;
            }
            while (top != null && top.next == top.count) {
                append(context, text, top.parts.close, maxLength);
                top = top.parent;
            }
            if (top == null) {
                Charges.string(context, text.length(), maxLength);
                return text.toString();
            }
            append(context, text, top.label(), maxLength);
            value = top.value();
            shape = top.shape();
            top.next++;
        }
    }

    /**
     * Writes a value without parts, or the beginning of one with parts.
     *
     * @param context active execution context
     * @param text the text so far
     * @param shape shape of the value
     * @param value the value
     * @param maxLength greatest length of the text
     * @param parent the value that holds this one, or {@code null}
     * @return the opened value whose parts follow, or {@code null} if the value is complete
     */
    @Nullable
    private static Frame begin(@NotNull final ExecutionContext context, @NotNull final StringBuilder text,
                               @NotNull final Shape shape, @NotNull final Object value, final int maxLength,
                               @Nullable final Frame parent) {
        if (shape.kind == SCALAR) {
            final XiniType type = Objects.requireNonNull(shape.type, "type");
            requireLength(context, text.length() + Values.leastTextLength(value), maxLength);
            append(context, text, Values.text(type, value), maxLength);
            return null;
        }
        if (shape.kind == QUOTED) {
            quote(context, text, value instanceof final String string ? string
                    : Values.text(Objects.requireNonNull(shape.type, "type"), value), maxLength);
            return null;
        }
        if (shape.kind == FIXED) {
            append(context, text, shape.text, maxLength);
            return null;
        }
        if (shape.kind == SECTION) {
            append(context, text, "[" + ((SectionRef) value).path() + "]", maxLength);
            return null;
        }
        final Parts parts = shape.variants.get(shape.kind == VARIANT ? ((XiniVariant) value).tag() : 0);
        final long count = shape.kind == LIST ? ((XiniList) value).size()
                : shape.kind == MAP ? 2L * ((XiniMap) value).size() : ((XiniVariant) value).arity();
        if (count == 0L) {
            append(context, text, shape.kind == MAP ? "[:]" : parts.open + parts.close, maxLength);
            return null;
        }
        context.step(count);
        append(context, text, parts.open, maxLength);
        return new Frame(parent, shape.kind, parts, value, count);
    }

    /**
     * Appends a text that is complete.
     *
     * @param context active execution context
     * @param text the text so far
     * @param part the text to append
     * @param maxLength greatest length of the result
     */
    private static void append(@NotNull final ExecutionContext context, @NotNull final StringBuilder text,
                               @NotNull final String part, final int maxLength) {
        requireLength(context, (long) text.length() + part.length(), maxLength);
        text.append(part);
    }

    /**
     * Appends a string between quotes.
     *
     * @param context active execution context
     * @param text the text so far
     * @param string the string
     * @param maxLength greatest length of the result
     */
    private static void quote(@NotNull final ExecutionContext context, @NotNull final StringBuilder text,
                              @NotNull final String string, final int maxLength) {
        requireLength(context, (long) text.length() + string.length() + 2L, maxLength);
        // what needs an escape is never half of a pair of surrogates
        long length = 2L;
        for (int index = 0; index < string.length(); index++) {
            if ((index & POLL_MASK) == POLL_MASK) {
                context.checkpoint();
            }
            length += Display.escapedLength(string.charAt(index));
        }
        requireLength(context, text.length() + length, maxLength);
        text.append('"');
        if (length == string.length() + 2L) {
            text.append(string);
        } else {
            for (int index = 0; index < string.length(); index++) {
                if ((index & POLL_MASK) == POLL_MASK) {
                    context.checkpoint();
                }
                Display.appendEscaped(text, string.charAt(index));
            }
        }
        text.append('"');
    }

    /**
     * Ends the walk if the text becomes too long.
     *
     * @param context active execution context
     * @param length length that the text has at least
     * @param maxLength greatest length
     * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if the length is greater
     */
    private static void requireLength(@NotNull final ExecutionContext context, final long length,
                                      final int maxLength) {
        if (length > maxLength) {
            Charges.string(context, length, maxLength);
        }
    }

    /**
     * What is known about the values of one type.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    static final class Shape {

        /**
         * Kind of the values, one of the constants of the enclosing class.
         */
        final int kind;

        /**
         * Type of a value without parts, else {@code null}.
         */
        @Nullable
        final XiniType type;

        /**
         * Text of every value if the kind is {@link #FIXED}, else empty.
         */
        @NotNull
        final String text;

        /**
         * Parts of each variant by tag, and one entry for a list or a map.
         */
        @NotNull
        final List<Parts> variants;

        /**
         * Creates a shape.
         *
         * @param kind kind of the values
         * @param type type of a value without parts, or {@code null}
         * @param text text of every value, or an empty text
         * @param variants parts of each variant
         */
        Shape(final int kind, @Nullable final XiniType type, @NotNull final String text,
              @NotNull final List<Parts> variants) {
            this.kind = kind;
            this.type = type;
            this.text = text;
            this.variants = List.copyOf(variants);
        }
    }

    /**
     * The fixed texts around the parts of a value, and the shapes of the parts.
     *
     * <p>The shapes are filled in once, before the first {@link StructuralText} that reaches them exists.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    static final class Parts {

        /**
         * Text before the first part.
         */
        @NotNull
        final String open;

        /**
         * Text before each part, its separator included; empty for a list and a map.
         */
        @NotNull
        final List<String> labels;

        /**
         * Text after the last part.
         */
        @NotNull
        final String close;

        /**
         * Type of each part: of the elements of a list, and of the keys and the values of a map.
         */
        @NotNull
        final List<CheckType> types;

        /**
         * Shape of each part, in the order of the types.
         */
        @NotNull
        final Shape[] shapes;

        /**
         * Creates parts whose shapes are still missing.
         *
         * @param open text before the first part
         * @param labels text before each part
         * @param close text after the last part
         * @param types type of each part
         */
        Parts(@NotNull final String open, @NotNull final List<String> labels, @NotNull final String close,
              @NotNull final List<CheckType> types) {
            this.open = open;
            this.labels = List.copyOf(labels);
            this.close = close;
            this.types = List.copyOf(types);
            this.shapes = new Shape[types.size()];
        }
    }

    /**
     * A value whose parts are being written.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Frame {

        /**
         * The value that holds this one, or {@code null} for the outermost.
         */
        @Nullable
        private final Frame parent;

        /**
         * Kind of the value.
         */
        private final int kind;

        /**
         * Texts and shapes of the parts.
         */
        @NotNull
        private final Parts parts;

        /**
         * The value.
         */
        @NotNull
        private final Object carrier;

        /**
         * Number of parts; a map has two per entry.
         */
        private final long count;

        /**
         * Index of the part that is written next.
         */
        private long next;

        /**
         * Opens a value.
         *
         * @param parent the value that holds this one, or {@code null}
         * @param kind kind of the value
         * @param parts texts and shapes of the parts
         * @param carrier the value
         * @param count number of parts, at least one
         */
        private Frame(@Nullable final Frame parent, final int kind, @NotNull final Parts parts,
                      @NotNull final Object carrier, final long count) {
            this.parent = parent;
            this.kind = kind;
            this.parts = parts;
            this.carrier = carrier;
            this.count = count;
        }

        /**
         * Returns the text before the next part.
         *
         * @return separator, or the name of a field with its separator
         */
        @NotNull
        private String label() {
            if (this.kind == VARIANT) {
                return this.parts.labels.get((int) this.next);
            }
            if (this.next == 0L) {
                return "";
            }
            return this.kind == MAP && (this.next & 1L) == 1L ? ": " : ", ";
        }

        /**
         * Returns the next part.
         *
         * @return carrier of the part
         */
        @NotNull
        private Object value() {
            if (this.kind == LIST) {
                return ((XiniList) this.carrier).get((int) this.next);
            }
            if (this.kind == MAP) {
                final XiniMap map = (XiniMap) this.carrier;
                final int entry = (int) (this.next >> 1);
                return (this.next & 1L) == 0L ? map.keyAt(entry) : map.valueAt(entry);
            }
            return ((XiniVariant) this.carrier).field((int) this.next);
        }

        /**
         * Returns the shape of the next part.
         *
         * @return shape of the element, the key, the value or the field
         */
        @NotNull
        private Shape shape() {
            return this.parts.shapes[this.kind == LIST ? 0 : this.kind == MAP ? (int) (this.next & 1L)
                    : (int) this.next];
        }
    }
}
