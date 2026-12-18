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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Period;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Encodes an expanded model value into flat post-order node and type tables.
 *
 * <p>The explicit frame stack follows every occurrence of a shared child. It therefore charges the expanded tree
 * rather than Java object identity and stops before appending the first node beyond the configured bound. Type
 * dependencies are
 * interned before their users so every table reference points backward.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueEncoder {

    /**
     * Bit length above which an integer certainly has more than 4,096 decimal digits.
     */
    private static final int DEFINITELY_TOO_MANY_DIGITS = 13_607;

    /**
     * Greatest node count accepted by this encoder instance.
     */
    private final int nodeLimit;

    /**
     * Quantity declarations used to tag quantity types with their declaring files.
     */
    @NotNull
    private final QuantityCatalog catalog;

    /**
     * Encoded nodes in post-order.
     */
    @NotNull
    private final List<JsonValue> nodes = new ArrayList<>();

    /**
     * Encoded types in dependency-first order.
     */
    @NotNull
    private final List<JsonValue> types = new ArrayList<>();

    /**
     * Type indices assigned in first-use order after dependencies.
     */
    @NotNull
    private final Map<XiniType, Integer> typeIndices = new HashMap<>();

    /**
     * Model nesting depth recorded for every assigned type entry.
     */
    @NotNull
    private final Map<XiniType, Integer> typeDepths = new HashMap<>();

    /**
     * Sum of all assigned type-entry depths.
     */
    private int totalTypeDepth;

    /**
     * Creates the public encoder configuration.
     *
     * @param catalog quantity declaration catalog
     * @throws NullPointerException if {@code catalog} is {@code null}
     */
    ValueEncoder(@NotNull final QuantityCatalog catalog) {
        this(catalog, XiniWire.MAX_VALUE_NODES);
    }

    /**
     * Creates an encoder with a smaller deterministic node bound for limit tests.
     *
     * @param catalog quantity declaration catalog
     * @param nodeLimit greatest accepted expanded node count
     * @throws NullPointerException if {@code catalog} is {@code null}
     * @throws IllegalArgumentException if {@code nodeLimit} is below one or above the public protocol limit
     */
    ValueEncoder(@NotNull final QuantityCatalog catalog, final int nodeLimit) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        if (nodeLimit < 1 || nodeLimit > XiniWire.MAX_VALUE_NODES) {
            throw new IllegalArgumentException("nodeLimit must be in [1, 4194304]");
        }
        this.nodeLimit = nodeLimit;
    }

    /**
     * Encodes one value iteratively.
     *
     * @param value root model value
     * @return structurally valid flat wire value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the value has an unsupported kind, exceeds a bound or uses an unknown
     *         quantity
     */
    @NotNull
    WireValue encode(@NotNull final XiniValue value) {
        Objects.requireNonNull(value, "value");
        final boolean secret = value instanceof XiniValue.Secret;
        final XiniValue root = secret ? SecretPayloads.reveal((XiniValue.Secret) value) : value;
        final ArrayDeque<ValueFrame> stack = new ArrayDeque<>();
        stack.push(new ValueFrame(root));
        while (!stack.isEmpty()) {
            final ValueFrame frame = stack.peek();
            final XiniValue child = frame.nextChild();
            if (child != null) {
                if (child instanceof XiniValue.Secret) {
                    throw new IllegalArgumentException("a secret value can only be a root");
                }
                stack.push(new ValueFrame(child));
                continue;
            }
            if (this.nodes.size() >= this.nodeLimit) {
                throw new IllegalArgumentException("the value has more than " + this.nodeLimit + " nodes");
            }
            final int index = this.nodes.size();
            this.nodes.add(this.encodeNode(frame));
            stack.pop();
            if (!stack.isEmpty()) {
                stack.peek().addChild(index);
            }
        }
        final JsonObject json = JsonObject.builder()
                .put("secret", secret)
                .put("types", JsonArray.of(this.types))
                .put("nodes", JsonArray.of(this.nodes))
                .build();
        return new WireValue(json, secret, this.nodes.size());
    }

    /**
     * Encodes one completed frame after all of its children have node indices.
     *
     * @param frame completed value frame
     * @return immutable node object
     * @throws IllegalArgumentException if a scalar or source spelling exceeds a wire bound
     */
    @NotNull
    private JsonObject encodeNode(@NotNull final ValueFrame frame) {
        final XiniValue value = frame.value();
        if (value instanceof XiniValue.Script) {
            throw new IllegalArgumentException("a script value cannot cross the isolation boundary");
        }
        if (value instanceof XiniValue.Secret) {
            throw new IllegalArgumentException("a secret value can only be a root");
        }
        final JsonObject.Builder builder = JsonObject.builder();
        switch (value) {
            case XiniValue.Bool bool -> builder.put("k", "bool").put("v", bool.value());
            case XiniValue.Int integer -> builder.put("k", "int")
                    .put("t", this.typeIndex(integer.type()))
                    .put("v", decimal(integer.value()))
                    .put("adaptable", integer.isAdaptable());
            case XiniValue.Real real -> builder.put("k", "real")
                    .put("t", this.typeIndex(real.type()))
                    .put("v", realText(real.value()))
                    .put("adaptable", real.isAdaptable());
            case XiniValue.Decimal decimal -> {
                final BigDecimal number = decimal.value();
                builder.put("k", "decimal")
                        .put("unscaled", decimal(number.unscaledValue()))
                        .put("scale", Integer.toString(number.scale()));
            }
            case XiniValue.Text text -> builder.put("k", "text")
                    .put("t", this.typeIndex(text.type()))
                    .put("v", text.value());
            case XiniValue.DurationValue duration -> {
                final Duration number = duration.value();
                builder.put("k", "duration")
                        .put("seconds", Long.toString(number.getSeconds()))
                        .put("nanos", Integer.toString(number.getNano()));
            }
            case XiniValue.PeriodValue period -> {
                final Period number = period.value();
                builder.put("k", "period")
                        .put("years", Integer.toString(number.getYears()))
                        .put("months", Integer.toString(number.getMonths()))
                        .put("days", Integer.toString(number.getDays()));
            }
            case XiniValue.Size size -> builder.put("k", "size").put("v", decimal(size.bytes()));
            case XiniValue.Quantity quantity -> {
                final XiniQuantity number = quantity.value();
                builder.put("k", "quantity")
                        .put("t", this.typeIndex(number.type()))
                        .put("count", decimal(number.toBigInteger()));
            }
            case XiniValue.Temporal temporal -> builder.put("k", "temporal")
                    .put("t", this.typeIndex(temporal.type()))
                    .put("v", temporal.value().toString());
            case XiniValue.ListValue list -> builder.put("k", "list")
                    .put("t", this.typeIndex(list.type()))
                    .put("items", indices(frame.children()));
            case XiniValue.MapValue map -> builder.put("k", "map")
                    .put("t", this.typeIndex(map.type()))
                    .put("entries", mapEntries(map, frame.children()));
            case XiniValue.Struct struct -> builder.put("k", "struct")
                    .put("t", this.typeIndex(struct.type()))
                    .put("variant", struct.variant())
                    .put("fields", indices(frame.children()));
            case XiniValue.Typed typed -> builder.put("k", "typed")
                    .put("t", this.typeIndex(typed.type()))
                    .put("v", typed.value());
            case XiniValue.Script ignored -> throw new IllegalArgumentException(
                    "a script value cannot cross the isolation boundary");
            case XiniValue.Secret ignored -> throw new IllegalArgumentException("a secret value can only be a root");
        }
        final String source = value.sourceText();
        if (source != null) {
            if (source.length() > XiniWire.MAX_LEXEME_CHARS) {
                throw new IllegalArgumentException("the source text has more than 65536 characters");
            }
            builder.put("src", source);
        }
        return builder.build();
    }

    /**
     * Converts child node indices to a compact JSON integer array.
     *
     * @param children child indices in source order
     * @return immutable JSON array
     */
    @NotNull
    private static JsonArray indices(@NotNull final List<Integer> children) {
        final int[] values = new int[children.size()];
        for (int index = 0; index < children.size(); index++) {
            values[index] = children.get(index);
        }
        return JsonArray.ofInts(values);
    }

    /**
     * Encodes map keys beside their corresponding post-order child indices.
     *
     * @param map insertion-ordered map value
     * @param children child indices in matching order
     * @return immutable ordered entry-pair array
     */
    @NotNull
    private static JsonArray mapEntries(@NotNull final XiniValue.MapValue map,
                                        @NotNull final List<Integer> children) {
        final List<JsonValue> entries = new ArrayList<>(children.size());
        int index = 0;
        for (final String key : map.entries().keySet()) {
            entries.add(JsonArray.of(List.of(new JsonString(key), JsonNumber.of(children.get(index)))));
            index++;
        }
        return JsonArray.of(entries);
    }

    /**
     * Returns the interned index of a type, creating dependency entries iteratively when needed.
     *
     * @param type model type to intern
     * @return structural type-table index
     * @throws IllegalArgumentException if the type table is full or a quantity has no declaring file
     */
    private int typeIndex(@NotNull final XiniType type) {
        final Integer existing = this.typeIndices.get(type);
        if (existing != null) {
            return existing;
        }
        final ArrayDeque<TypeFrame> stack = new ArrayDeque<>();
        stack.push(new TypeFrame(type));
        while (!stack.isEmpty()) {
            final TypeFrame frame = stack.peek();
            final Integer assigned = this.typeIndices.get(frame.type());
            if (assigned != null) {
                stack.pop();
                continue;
            }
            final XiniType dependency = frame.dependency();
            if (dependency != null && !this.typeIndices.containsKey(dependency)) {
                stack.push(new TypeFrame(dependency));
                continue;
            }
            if (this.types.size() >= XiniWire.MAX_VALUE_TYPES) {
                throw new IllegalArgumentException("the value has more than 65536 distinct types");
            }
            final int depth = this.typeDepth(frame.type(), dependency);
            if (this.totalTypeDepth > XiniWire.MAX_VALUE_TYPE_DEPTH_SUM - depth) {
                throw new IllegalArgumentException("the value has a total type depth above 1048576");
            }
            this.totalTypeDepth += depth;
            final int index = this.types.size();
            this.types.add(this.encodeType(frame.type(), dependency));
            this.typeIndices.put(frame.type(), index);
            this.typeDepths.put(frame.type(), depth);
            stack.pop();
        }
        return Objects.requireNonNull(this.typeIndices.get(type), "type index");
    }

    /**
     * Encodes one type whose structural dependency has already been interned.
     *
     * @param type type to encode
     * @param dependency optional list, map or optional dependency
     * @return immutable type entry
     * @throws IllegalArgumentException if a quantity is absent from the catalog
     */
    @NotNull
    private JsonObject encodeType(@NotNull final XiniType type, @Nullable final XiniType dependency) {
        final JsonObject.Builder builder = JsonObject.builder();
        if (type.isOptional()) {
            return builder.put("k", "optional")
                    .put("of", Objects.requireNonNull(this.typeIndices.get(dependency), "dependency"))
                    .build();
        }
        if (type.kind() == XiniValueKind.LIST) {
            return builder.put("k", "list")
                    .put("of", Objects.requireNonNull(this.typeIndices.get(dependency), "dependency"))
                    .build();
        }
        if (type.kind() == XiniValueKind.MAP) {
            return builder.put("k", "map")
                    .put("of", Objects.requireNonNull(this.typeIndices.get(dependency), "dependency"))
                    .build();
        }
        if (type.kind() == XiniValueKind.QUANTITY) {
            final ResourceId declaringFile = this.catalog.declaringFile(type);
            if (declaringFile == null) {
                throw new IllegalArgumentException("a quantity type is not declared by any file of the load");
            }
            return builder.put("k", "quantity").put("name", type.name())
                    .put("file", declaringFile.canonical()).build();
        }
        final XiniType builtIn = XiniType.builtIn(type.name());
        if (builtIn != null && builtIn.equals(type) && builtIn.name().equals(type.name())) {
            return builder.put("k", "builtin").put("name", type.name()).build();
        }
        return builder.put("k", "named").put("name", type.name()).build();
    }

    /**
     * Calculates the model nesting depth of one type after its dependency was interned.
     *
     * @param type assigned model type
     * @param dependency already assigned structural dependency, or {@code null}
     * @return the type's nesting depth
     */
    private int typeDepth(@NotNull final XiniType type, @Nullable final XiniType dependency) {
        if (type.isOptional()) {
            return Objects.requireNonNull(this.typeDepths.get(dependency), "dependency depth");
        }
        if (type.kind() == XiniValueKind.LIST || type.kind() == XiniValueKind.MAP) {
            return Objects.requireNonNull(this.typeDepths.get(dependency), "dependency depth") + 1;
        }
        return 0;
    }

    /**
     * Finds the sole structural dependency of an encoded type.
     *
     * @param type candidate type
     * @return dependency, or {@code null} for a leaf
     */
    @Nullable
    private static XiniType dependency(@NotNull final XiniType type) {
        if (type.isOptional()) {
            return type.nonOptional();
        }
        if (type.kind() == XiniValueKind.LIST) {
            return Objects.requireNonNull(type.elementType(), "type.elementType");
        }
        if (type.kind() == XiniValueKind.MAP) {
            return Objects.requireNonNull(type.valueType(), "type.valueType");
        }
        return null;
    }

    /**
     * Renders a bounded canonical decimal integer after a cheap magnitude guard.
     *
     * @param value exact integer
     * @return canonical decimal text
     * @throws IllegalArgumentException if the magnitude exceeds the model digit bound
     */
    @NotNull
    private static String decimal(@NotNull final BigInteger value) {
        if (value.abs().bitLength() > DEFINITELY_TOO_MANY_DIGITS) {
            throw new IllegalArgumentException("the integer has more than 4096 digits");
        }
        final String result = value.toString();
        final int digits = result.charAt(0) == '-' ? result.length() - 1 : result.length();
        if (digits > XiniConversion.MAX_NUMBER_DIGITS) {
            throw new IllegalArgumentException("the integer has more than 4096 digits");
        }
        return result;
    }

    /**
     * Returns the canonical finite or special binary64 spelling.
     *
     * @param value binary64 value
     * @return accepted real grammar text
     */
    @NotNull
    private static String realText(final double value) {
        if (Double.isNaN(value)) {
            return "NaN";
        }
        if (value == Double.POSITIVE_INFINITY) {
            return "Infinity";
        }
        if (value == Double.NEGATIVE_INFINITY) {
            return "-Infinity";
        }
        return Double.toString(value);
    }

    /**
     * Tracks one occurrence while its children are emitted in source order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ValueFrame {

        /**
         * Value occurrence represented by the frame.
         */
        @NotNull
        private final XiniValue value;

        /**
         * Child values in source order.
         */
        @NotNull
        private final List<XiniValue> values;

        /**
         * Completed child node indices.
         */
        @NotNull
        private final List<Integer> children;

        /**
         * Index of the next child occurrence to visit.
         */
        private int next;

        /**
         * Captures one value occurrence and its direct children without recursive descent.
         *
         * @param value non-secret, non-script candidate value
         * @throws NullPointerException if {@code value} is {@code null}
         */
        private ValueFrame(@NotNull final XiniValue value) {
            this.value = Objects.requireNonNull(value, "value");
            this.values = switch (value) {
                case XiniValue.ListValue list -> list.elements();
                case XiniValue.MapValue map -> List.copyOf(map.entries().values());
                case XiniValue.Struct struct -> struct.fields();
                default -> List.of();
            };
            this.children = new ArrayList<>(this.values.size());
        }

        /**
         * Returns the represented value.
         *
         * @return value occurrence
         */
        @NotNull
        private XiniValue value() {
            return this.value;
        }

        /**
         * Returns and advances to the next child occurrence.
         *
         * @return next child, or {@code null} after every child was visited
         */
        @Nullable
        private XiniValue nextChild() {
            if (this.next == this.values.size()) {
                return null;
            }
            return this.values.get(this.next++);
        }

        /**
         * Records one completed child index.
         *
         * @param index post-order node index
         */
        private void addChild(final int index) {
            this.children.add(index);
        }

        /**
         * Returns completed child indices in source order.
         *
         * @return mutable frame-owned child list
         */
        @NotNull
        private List<Integer> children() {
            return this.children;
        }
    }

    /**
     * Retains one type during iterative dependency-first interning.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TypeFrame {

        /**
         * Type represented by the frame.
         */
        @NotNull
        private final XiniType type;

        /**
         * Creates one type frame.
         *
         * @param type represented type
         * @throws NullPointerException if {@code type} is {@code null}
         */
        private TypeFrame(@NotNull final XiniType type) {
            this.type = Objects.requireNonNull(type, "type");
        }

        /**
         * Returns the represented type.
         *
         * @return model type
         */
        @NotNull
        private XiniType type() {
            return this.type;
        }

        /**
         * Returns the dependency that must precede the represented type.
         *
         * @return dependent type, or {@code null} for a leaf
         */
        @Nullable
        private XiniType dependency() {
            return ValueEncoder.dependency(this.type);
        }
    }
}
