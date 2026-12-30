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
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonWriter;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Writes an {@link ExportDocument} as JSON through the writer of Aether Nodes.
 *
 * <p>The document becomes a path tree ({@link JsonTree}); the tree is walked twice with an explicit stack and no
 * recursion. The first walk only charges an upper bound of every character to the output limit, the second walk drives
 * the writer. The writer is created after the first walk has passed, because it has no accessor for its length and
 * would otherwise grow past the limit before anything could stop it.
 *
 * <p>Scalars: integers of every width with all digits; floats with the shortest decimal that reads back the same
 * float; NaN and the infinities as strings, because JSON has no number for them; a quantity or a size as the object
 * {@code {"value": amount, "unit": "name"}} of {@link XiniQuantity#amount()} or {@link XiniValue.Size#amount()};
 * durations and periods as ISO-8601 strings; dates and times in ISO-8601. A value of a
 * script-declared structured type is refused with {@code XINI4103}.
 *
 * <p>The sink holds no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JsonSink implements ExportSink {

    /**
     * The one instance.
     */
    @NotNull
    static final JsonSink INSTANCE = new JsonSink();

    /**
     * Member name of the amount of a quantity.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String QUANTITY_VALUE = "value";

    /**
     * Member name of the unit of a quantity.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String QUANTITY_UNIT = "unit";

    /**
     * Number of walk steps between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * The stack marker that closes an object.
     */
    @NotNull
    private static final Object END_OBJECT = new Object();

    /**
     * The stack marker that closes an array.
     */
    @NotNull
    private static final Object END_ARRAY = new Object();

    /**
     * Creates the sink.
     */
    private JsonSink() {
        // stateless
    }

    /**
     * Writes a document as JSON.
     *
     * @param document the prepared document
     * @param cancellation the cancellation token
     * @return the JSON text with one final line feed, or the refusal
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public ExportResult write(@NotNull final ExportDocument document, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final XiniExport options = document.options();
        final int limit = options.maxLength();
        for (final ExportEntry entry : document.entries()) {
            if (entry.content() instanceof ExportContent.Source) {
                return ExportResult.refused(List.of(ExportReports.notExportable(entry.path(),
                        XiniValueKind.SCRIPT, ExportReports.JSON_FORMAT)));
            }
        }
        try {
            final JsonTree tree = new JsonTree(new ExportBudget(limit));
            build(document, tree, cancellation);
            final ExportBudget budget = new ExportBudget(limit);
            budget.charge(1);
            walk(tree.root(), new Counting(budget, options.indent()), cancellation);
            final Writing writing = new Writing(options.indent() == 0 ? JsonWriter.compact() : JsonWriter.pretty());
            walk(tree.root(), writing, cancellation);
            final String text = writing.writer.toJson() + "\n";
            if (text.length() > limit) {
                return ExportResult.refused(List.of(ExportReports.tooLarge(limit)));
            }
            return ExportResult.written(text);
        } catch (final ExportBudget.Exceeded exceeded) {
            return ExportResult.refused(List.of(ExportReports.tooLarge(limit)));
        } catch (final NotExportable refusal) {
            return ExportResult.refused(List.of(
                    ExportReports.notExportable(refusal.path, refusal.value.kind(), ExportReports.JSON_FORMAT)));
        }
    }

    /**
     * Inserts the keys and sections of a document into a tree, merged and sorted under the sorted order.
     *
     * @param document the document
     * @param tree the destination
     * @param cancellation the cancellation token
     * @throws IllegalStateException if an entry holds script text, which JSON cannot carry
     */
    private static void build(@NotNull final ExportDocument document, @NotNull final JsonTree tree,
                              @NotNull final Cancellation cancellation) {
        final List<Item> items = new ArrayList<>(document.entries().size() + document.sections().size());
        for (final ExportEntry entry : document.entries()) {
            if (entry.content() instanceof ExportContent.Source) {
                throw new IllegalStateException("script text cannot be exported as JSON");
            }
            items.add(new Item(entry.path(), entry.content()));
        }
        for (final XiniPath section : document.sections()) {
            items.add(new Item(section, null));
        }
        if (document.options().order() == XiniExport.Order.SORTED) {
            items.sort((left, right) -> left.path.compareTo(right.path));
        }
        int steps = 0;
        for (final Item item : items) {
            steps++;
            if (steps % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            tree.insert(item.path, item.content);
        }
    }

    /**
     * Walks a tree with an explicit stack and reports it to the events.
     *
     * @param root the root node
     * @param events the receiver
     * @param cancellation the cancellation token
     * @throws NotExportable if a value has no JSON form
     * @throws ExportBudget.Exceeded if the events charge past the limit
     */
    private static void walk(@NotNull final JsonTree.Node root, @NotNull final Events events,
                             @NotNull final Cancellation cancellation) {
        final Deque<Object> stack = new ArrayDeque<>();
        stack.push(root);
        int steps = 0;
        while (!stack.isEmpty()) {
            steps++;
            if (steps % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final Object task = stack.pop();
            if (task == END_OBJECT) {
                events.endObject();
            } else if (task == END_ARRAY) {
                events.endArray();
            } else if (task instanceof final Name name) {
                events.name(name.text);
            } else if (task instanceof final JsonTree.Node node) {
                walkNode(node, events, stack);
            } else if (task instanceof final Content content) {
                walkContent(content, events, stack);
            } else {
                walkValue((Located) task, events, stack);
            }
        }
    }

    /**
     * Reports one node and pushes its parts.
     *
     * @param node the node
     * @param events the receiver
     * @param stack the task stack
     */
    private static void walkNode(@NotNull final JsonTree.Node node, @NotNull final Events events,
                                 @NotNull final Deque<Object> stack) {
        final ExportContent content = node.content();
        if (node.children().isEmpty()) {
            if (content == null) {
                events.beginObject();
                events.endObject();
            } else {
                stack.push(new Content(content, Objects.requireNonNull(node.path(), "path")));
            }
            return;
        }
        events.beginObject();
        stack.push(END_OBJECT);
        final List<Map.Entry<String, JsonTree.Node>> children = new ArrayList<>(node.children().entrySet());
        for (int index = children.size() - 1; index >= 0; index--) {
            stack.push(children.get(index).getValue());
            stack.push(new Name(children.get(index).getKey()));
        }
        if (content != null) {
            stack.push(new Content(content, Objects.requireNonNull(node.path(), "path")));
            stack.push(new Name(JsonTree.VALUE_MEMBER));
        }
    }

    /**
     * Reports the content of a key.
     *
     * @param content the content and the path of its key
     * @param events the receiver
     * @param stack the task stack
     * @throws IllegalStateException if the content is script text, which JSON cannot carry
     */
    private static void walkContent(@NotNull final Content content, @NotNull final Events events,
                                    @NotNull final Deque<Object> stack) {
        if (content.content instanceof final ExportContent.Value value) {
            stack.push(new Located(value.value(), content.path));
        } else if (content.content instanceof ExportContent.Redacted) {
            events.string(XiniValue.MASK);
        } else {
            throw new IllegalStateException("script text cannot be exported as JSON");
        }
    }

    /**
     * Reports one value and pushes the parts of a composite.
     *
     * @param located the value and the path of its key
     * @param events the receiver
     * @param stack the task stack
     * @throws NotExportable if the value has no JSON form
     */
    private static void walkValue(@NotNull final Located located, @NotNull final Events events,
                                  @NotNull final Deque<Object> stack) {
        final XiniValue value = located.value;
        switch (value) {
            case final XiniValue.Bool bool -> events.bool(bool.value());
            case final XiniValue.Int integer -> events.number(JsonNumber.of(new BigDecimal(integer.value())));
            case final XiniValue.Real real -> walkReal(real, events);
            case final XiniValue.Decimal decimal -> events.number(number(decimal.value(), located));
            case final XiniValue.Text text -> events.string(text.value());
            case final XiniValue.Typed typed -> events.string(typed.value());
            case final XiniValue.DurationValue duration -> events.string(duration.value().toString());
            case final XiniValue.PeriodValue period -> events.string(period.value().toString());
            case final XiniValue.Size size -> walkAmount(size.amount(), events);
            case final XiniValue.Quantity quantity -> walkAmount(quantity.value().amount(), events);
            case final XiniValue.Temporal temporal -> events.string(temporal(temporal));
            case final XiniValue.ListValue list -> {
                events.beginArray();
                stack.push(END_ARRAY);
                final List<XiniValue> elements = list.elements();
                for (int index = elements.size() - 1; index >= 0; index--) {
                    stack.push(new Located(elements.get(index), located.path));
                }
            }
            case final XiniValue.MapValue map -> {
                events.beginObject();
                stack.push(END_OBJECT);
                final List<Map.Entry<String, XiniValue>> entries = new ArrayList<>(map.entries().entrySet());
                for (int index = entries.size() - 1; index >= 0; index--) {
                    stack.push(new Located(entries.get(index).getValue(), located.path));
                    stack.push(new Name(entries.get(index).getKey()));
                }
            }
            case final XiniValue.Struct struct -> throw new NotExportable(located.path, struct);
            case final XiniValue.Script script -> throw new NotExportable(located.path, script);
            case final XiniValue.Secret secret -> throw new NotExportable(located.path, secret);
        }
    }

    /**
     * Reports a quantity or a size as the object of its exact amount and its unit, in this order.
     *
     * <p>The amount is written as a plain decimal, so a whole amount has no fraction and no exponent.
     *
     * @param amount the amount and its unit
     * @param events the receiver
     * @since 0.2.0
     */
    private static void walkAmount(@NotNull final XiniQuantity.Amount amount, @NotNull final Events events) {
        events.beginObject();
        events.name(QUANTITY_VALUE);
        events.number(JsonNumber.parse(amount.value().toPlainString()));
        events.name(QUANTITY_UNIT);
        events.string(amount.unit());
        events.endObject();
    }

    /**
     * Reports a real number.
     *
     * @param real the value
     * @param events the receiver
     */
    private static void walkReal(@NotNull final XiniValue.Real real, @NotNull final Events events) {
        final double value = real.value();
        if (Double.isNaN(value)) {
            events.string("NaN");
        } else if (Double.isInfinite(value)) {
            events.string(value > 0 ? "Infinity" : "-Infinity");
        } else if (real.type().equals(XiniType.FLOAT)) {
            events.number(JsonNumber.parse(Float.toString((float) value)));
        } else {
            events.number(JsonNumber.of(value));
        }
    }

    /**
     * Converts a decimal whose exponent might exceed what JSON numbers allow.
     *
     * @param value the decimal
     * @param located the value and its key
     * @return the JSON number
     * @throws NotExportable if the decimal cannot be a JSON number
     */
    @NotNull
    private static JsonNumber number(@NotNull final BigDecimal value, @NotNull final Located located) {
        try {
            return JsonNumber.of(value);
        } catch (final IllegalArgumentException refused) {
            throw new NotExportable(located.path, located.value);
        }
    }

    /**
     * Formats a date or time in ISO-8601.
     *
     * @param temporal the value
     * @return the ISO text
     */
    @NotNull
    private static String temporal(@NotNull final XiniValue.Temporal temporal) {
        return switch (temporal.value()) {
            case final LocalDate date -> DateTimeFormatter.ISO_LOCAL_DATE.format(date);
            case final LocalTime time -> DateTimeFormatter.ISO_LOCAL_TIME.format(time);
            case final LocalDateTime dateTime -> DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(dateTime);
            case final OffsetDateTime dateTime -> DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(dateTime);
            default -> temporal.value().toString();
        };
    }

    /**
     * One key or section to insert.
     *
     * @param path the path
     * @param content what is written, or {@code null} for a section
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Item(@NotNull XiniPath path, @Nullable ExportContent content) {
    }

    /**
     * A member name waiting on the stack.
     *
     * @param text the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Name(@NotNull String text) {
    }

    /**
     * The content of a key waiting on the stack.
     *
     * @param content the content
     * @param path the path of the key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Content(@NotNull ExportContent content, @NotNull XiniPath path) {
    }

    /**
     * A value waiting on the stack, with the path of the key it belongs to.
     *
     * @param value the value
     * @param path the path of the key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Located(@NotNull XiniValue value, @NotNull XiniPath path) {
    }

    /**
     * The stackless abort of a value without JSON form.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NotExportable extends RuntimeException {

        /**
         * Serialization version of the exception.
         */
        private static final long serialVersionUID = 1L;

        /**
         * The path of the key.
         */
        private final transient XiniPath path;

        /**
         * The value, kept only for its kind.
         */
        private final transient XiniValue value;

        /**
         * Creates the abort without a message and without a stack trace.
         *
         * @param path the path of the key
         * @param value the value, of which only the kind is used
         */
        private NotExportable(@NotNull final XiniPath path, @NotNull final XiniValue value) {
            super(null, null, false, false);
            this.path = path;
            this.value = value;
        }
    }

    /**
     * The receiver of a walk.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Events {

        /**
         * Starts an object.
         */
        void beginObject();

        /**
         * Ends an object.
         */
        void endObject();

        /**
         * Starts an array.
         */
        void beginArray();

        /**
         * Ends an array.
         */
        void endArray();

        /**
         * Names the next member.
         *
         * @param text the member name
         */
        void name(@NotNull final String text);

        /**
         * Reports a string value.
         *
         * @param text the string
         */
        void string(@NotNull final String text);

        /**
         * Reports a number value.
         *
         * @param number the number
         */
        void number(@NotNull final JsonNumber number);

        /**
         * Reports a boolean value.
         *
         * @param value the boolean
         */
        void bool(final boolean value);
    }

    /**
     * The first walk: charges the characters of the document before the writer exists.
     *
     * <p>The count follows the layout of the writer: a separator before every item but the first of a container, and in
     * indented output a line feed and the indentation before every item and before the closing bracket of a
     * non-empty container. Strings are charged with the longest escape each character can take, so the count is exact
     * for text without control characters and never below the real length.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Counting implements Events {

        /**
         * The budget.
         */
        @NotNull
        private final ExportBudget budget;

        /**
         * The per-level indentation, 0 for compact output.
         */
        private final int indent;

        /**
         * Items written so far in each open container, innermost last.
         */
        @NotNull
        private final Deque<int[]> counts = new ArrayDeque<>();

        /**
         * Whether each open container is an object, innermost last.
         */
        @NotNull
        private final Deque<Boolean> objects = new ArrayDeque<>();

        /**
         * Whether a member name waits for its value.
         */
        private boolean namePending;

        /**
         * Creates the counter.
         *
         * @param budget the budget
         * @param indent the per-level indentation
         */
        private Counting(@NotNull final ExportBudget budget, final int indent) {
            this.budget = budget;
            this.indent = indent;
        }

        /**
         * Charges the separator, line feed and indentation that precede an item of the innermost container.
         */
        private void item() {
            final int[] count = this.counts.peek();
            if (count == null) {
                return;
            }
            if (count[0] > 0) {
                this.budget.charge(1);
            }
            count[0]++;
            if (this.indent != 0) {
                this.budget.charge(1L + (long) this.indent * this.counts.size());
            }
        }

        /**
         * Charges what precedes a value: the item prefix in an array, nothing after a member name.
         */
        private void valueStart() {
            if (this.namePending) {
                this.namePending = false;
            } else if (Boolean.FALSE.equals(this.objects.peek())) {
                this.item();
            }
        }

        /**
         * Opens a container.
         *
         * @param object whether it is an object
         */
        private void open(final boolean object) {
            this.valueStart();
            this.budget.charge(1);
            this.counts.push(new int[1]);
            this.objects.push(object);
        }

        /**
         * Closes the innermost container.
         */
        private void close() {
            final int[] count = this.counts.pop();
            this.objects.pop();
            if (count[0] > 0 && this.indent != 0) {
                this.budget.charge(1L + (long) this.indent * this.counts.size());
            }
            this.budget.charge(1);
        }

        /**
         * Charges or writes the start of an object.
         */
        @Override
        public void beginObject() {
            this.open(true);
        }

        /**
         * Charges or writes the end of an object.
         */
        @Override
        public void endObject() {
            this.close();
        }

        /**
         * Charges or writes the start of an array.
         */
        @Override
        public void beginArray() {
            this.open(false);
        }

        /**
         * Charges or writes the end of an array.
         */
        @Override
        public void endArray() {
            this.close();
        }

        /**
         * Charges or writes a member name.
         *
         * @param text the member name
         */
        @Override
        public void name(@NotNull final String text) {
            this.item();
            this.budget.charge(ExportBudget.jsonStringLength(text) + (this.indent == 0 ? 1L : 2L));
            this.namePending = true;
        }

        /**
         * Charges or writes a string value.
         *
         * @param text the string
         */
        @Override
        public void string(@NotNull final String text) {
            this.valueStart();
            this.budget.charge(ExportBudget.jsonStringLength(text));
        }

        /**
         * Charges or writes a number value.
         *
         * @param number the number
         */
        @Override
        public void number(@NotNull final JsonNumber number) {
            this.valueStart();
            this.budget.charge(number.lexeme().length());
        }

        /**
         * Charges or writes a boolean value.
         *
         * @param value the boolean
         */
        @Override
        public void bool(final boolean value) {
            this.valueStart();
            this.budget.charge(value ? 4 : 5);
        }
    }

    /**
     * The second walk: drives the writer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Writing implements Events {

        /**
         * The writer.
         */
        @NotNull
        private final JsonWriter writer;

        /**
         * Creates the adapter.
         *
         * @param writer the writer
         */
        private Writing(@NotNull final JsonWriter writer) {
            this.writer = writer;
        }

        /**
         * Charges or writes the start of an object.
         */
        @Override
        public void beginObject() {
            this.writer.beginObject();
        }

        /**
         * Charges or writes the end of an object.
         */
        @Override
        public void endObject() {
            this.writer.endObject();
        }

        /**
         * Charges or writes the start of an array.
         */
        @Override
        public void beginArray() {
            this.writer.beginArray();
        }

        /**
         * Charges or writes the end of an array.
         */
        @Override
        public void endArray() {
            this.writer.endArray();
        }

        /**
         * Charges or writes a member name.
         *
         * @param text the member name
         */
        @Override
        public void name(@NotNull final String text) {
            this.writer.name(text);
        }

        /**
         * Charges or writes a string value.
         *
         * @param text the string
         */
        @Override
        public void string(@NotNull final String text) {
            this.writer.value(text);
        }

        /**
         * Charges or writes a number value.
         *
         * @param number the number
         */
        @Override
        public void number(@NotNull final JsonNumber number) {
            this.writer.value(number);
        }

        /**
         * Charges or writes a boolean value.
         *
         * @param value the boolean
         */
        @Override
        public void bool(final boolean value) {
            this.writer.value(value);
        }
    }
}
