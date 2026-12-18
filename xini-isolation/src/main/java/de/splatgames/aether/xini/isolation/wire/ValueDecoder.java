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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonPointer;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Validates a flat value table and resolves it against one quantity catalog.
 *
 * <p>Validation establishes backward-only references and one parent for every non-root node. Resolution can then walk
 * forward without recursion, releasing each child slot after its sole use. Quantity tags are deliberately retained in
 * JSON until a caller supplies the catalog for the current load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueDecoder {

    /**
     * Structurally validated value object.
     */
    @NotNull
    private final JsonObject json;

    /**
     * Validated type table.
     */
    @NotNull
    private final JsonArray types;

    /**
     * Validated post-order node table.
     */
    @NotNull
    private final JsonArray nodes;

    /**
     * Validated root secrecy flag.
     */
    private final boolean secret;

    /**
     * Validates one candidate value without resolving quantity declarations.
     *
     * @param value candidate JSON value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws JsonDecodeException if the candidate violates the wire format
     */
    ValueDecoder(@NotNull final JsonValue value) {
        this.json = WireReads.object(value);
        WireReads.exactMembers(this.json, "secret", "types", "nodes");
        this.secret = WireReads.bool(this.json, "secret");
        this.types = table(this.json, "types", XiniWire.MAX_VALUE_TYPES, "the value has too many types");
        this.nodes = table(this.json, "nodes", XiniWire.MAX_VALUE_NODES, "the value has too many nodes");
        if (this.nodes.isEmpty()) {
            throw new JsonDecodeException("the value has no root node").within("nodes");
        }
        this.validateTypes();
        this.validateNodes();
    }

    /**
     * Returns the validated JSON object unchanged.
     *
     * @return immutable validated object
     */
    @NotNull
    JsonObject json() {
        return this.json;
    }

    /**
     * Returns the validated root secrecy flag.
     *
     * @return whether the eventual root is secret
     */
    boolean isSecret() {
        return this.secret;
    }

    /**
     * Returns the validated expanded node count.
     *
     * @return positive node-table size
     */
    int nodeCount() {
        return this.nodes.size();
    }

    /**
     * Resolves the validated tables into model objects.
     *
     * @param catalog quantity declarations of the current load
     * @param cancellation cooperative cancellation token
     * @return resolved root, wrapped as secret when the root flag is set
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws JsonDecodeException if a quantity is unknown or a model invariant rejects a node
     */
    @NotNull
    XiniValue resolve(@NotNull final QuantityCatalog catalog, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(cancellation, "cancellation");
        final XiniType[] resolvedTypes = this.resolveTypes(catalog);
        final XiniValue[] slots = new XiniValue[this.nodes.size()];
        for (int index = 0; index < this.nodes.size(); index++) {
            if ((index & 4_095) == 0) {
                cancellation.checkCancelled();
            }
            final JsonObject node = WireReads.object(this.nodes.get(index));
            final String kind = WireReads.string(node, "k", 16);
            try {
                slots[index] = this.resolveNode(node, kind, resolvedTypes, slots);
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("nodes");
            } catch (final IllegalArgumentException | ArithmeticException | DateTimeException failure) {
                throw new JsonDecodeException("the node does not form a valid " + kind + " value",
                        JsonPointer.of("nodes", Integer.toString(index)));
            }
        }
        final XiniValue root = Objects.requireNonNull(slots[slots.length - 1], "root");
        return this.secret ? XiniValue.secret(root) : root;
    }

    /**
     * Reads one root table and applies its semantic bound before iteration.
     *
     * @param object containing value object
     * @param member fixed table member
     * @param maximum greatest accepted size
     * @param reason fixed over-limit reason
     * @return bounded array
     * @throws JsonDecodeException if the member is absent, has the wrong kind or is too large
     */
    @NotNull
    private static JsonArray table(@NotNull final JsonObject object, @NotNull final String member,
                                   final int maximum, @NotNull final String reason) {
        final JsonValue value = object.require(member);
        final JsonArray table;
        try {
            table = WireReads.array(value);
        } catch (final JsonDecodeException failure) {
            throw failure.within(member);
        }
        if (table.size() > maximum) {
            throw new JsonDecodeException(reason).within(member);
        }
        return table;
    }

    /**
     * Reads optional source spelling with its semantic length failure.
     *
     * @param node containing node
     * @return source spelling, or {@code null}
     * @throws JsonDecodeException if a present source is not a bounded string
     */
    @Nullable
    private static String source(@NotNull final JsonObject node) {
        final String source = WireReads.optionalString(node, "src", WireReads.MAX_DATA_CHARS);
        if (source != null && source.length() > XiniWire.MAX_LEXEME_CHARS) {
            throw new JsonDecodeException("the source text is too long").within("src");
        }
        return source;
    }

    /**
     * Validates every type entry, its exact schema and its backward reference.
     *
     * @throws JsonDecodeException if an entry is malformed
     */
    private void validateTypes() {
        for (int index = 0; index < this.types.size(); index++) {
            try {
                final JsonObject type = WireReads.object(this.types.get(index));
                final String kind = WireReads.string(type, "k", 16);
                switch (kind) {
                    case "builtin", "named" -> {
                        WireReads.exactMembers(type, "k", "name");
                        WireReads.string(type, "name", XiniWire.MAX_LEXEME_CHARS);
                    }
                    case "quantity" -> {
                        WireReads.exactMembers(type, "k", "name", "file");
                        WireReads.string(type, "name", XiniWire.MAX_LEXEME_CHARS);
                        final String resource = WireReads.string(type, "file", 4_096);
                        parseResource(resource);
                    }
                    case "list", "map", "optional" -> {
                        WireReads.exactMembers(type, "k", "of");
                        WireReads.index(type, "of", index);
                    }
                    default -> throw new JsonDecodeException("the type kind is not part of the format").within("k");
                }
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("types");
            }
        }
    }

    /**
     * Validates node schemas, backward indices and the expanded-tree ownership rule.
     *
     * @throws JsonDecodeException if a node is malformed, shared or disconnected
     */
    private void validateNodes() {
        final boolean[] referenced = new boolean[this.nodes.size()];
        final boolean[] typesUsed = new boolean[this.types.size()];
        for (int index = 0; index < this.nodes.size(); index++) {
            try {
                final JsonObject node = WireReads.object(this.nodes.get(index));
                final String kind = WireReads.string(node, "k", 16);
                this.validateNode(node, kind, index, referenced, typesUsed);
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("nodes");
            }
        }
        for (int index = 0; index < this.nodes.size() - 1; index++) {
            if (!referenced[index]) {
                throw new JsonDecodeException("the node is not part of the value",
                        JsonPointer.of("nodes", Integer.toString(index)));
            }
        }
        if (referenced[this.nodes.size() - 1]) {
            throw new JsonDecodeException("the root node is referenced as a child").within("nodes");
        }
        this.markTypeDependencies(typesUsed);
        for (int index = 0; index < typesUsed.length; index++) {
            if (!typesUsed[index]) {
                throw new JsonDecodeException("the type is not used",
                        JsonPointer.of("types", Integer.toString(index)));
            }
        }
    }

    /**
     * Validates one node and marks its type and child references.
     *
     * @param node node object
     * @param kind fixed kind spelling
     * @param index node's post-order index
     * @param referenced child ownership table
     * @param typesUsed directly used type indices
     * @throws JsonDecodeException if the node violates its kind's schema
     */
    private void validateNode(@NotNull final JsonObject node, @NotNull final String kind, final int index,
                              @NotNull final boolean[] referenced, @NotNull final boolean[] typesUsed) {
        switch (kind) {
            case "bool" -> {
                exactNode(node, "k", "v");
                WireReads.bool(node, "v");
            }
            case "int" -> {
                exactNode(node, "k", "t", "v", "adaptable");
                markType(node, typesUsed);
                WireReads.valueInteger(node, "v");
                WireReads.bool(node, "adaptable");
            }
            case "real" -> {
                exactNode(node, "k", "t", "v", "adaptable");
                markType(node, typesUsed);
                final String text = WireReads.string(node, "v", 32);
                if (!isReal(text)) {
                    throw new JsonDecodeException("the real is not in canonical form").within("v");
                }
                WireReads.bool(node, "adaptable");
            }
            case "decimal" -> {
                exactNode(node, "k", "unscaled", "scale");
                WireReads.valueInteger(node, "unscaled");
                parseInt(WireReads.integer(node, "scale", 11), "scale");
            }
            case "text" -> {
                exactNode(node, "k", "t", "v");
                markType(node, typesUsed);
                WireReads.string(node, "v", WireReads.MAX_DATA_CHARS);
            }
            case "duration" -> {
                exactNode(node, "k", "seconds", "nanos");
                parseLong(WireReads.integer(node, "seconds", 20), "seconds");
                final int nanos = parseInt(WireReads.integer(node, "nanos", 10), "nanos");
                if (nanos < 0 || nanos > 999_999_999) {
                    throw new JsonDecodeException("the duration nanoseconds are out of range").within("nanos");
                }
            }
            case "period" -> {
                exactNode(node, "k", "years", "months", "days");
                parseInt(WireReads.integer(node, "years", 11), "years");
                parseInt(WireReads.integer(node, "months", 11), "months");
                parseInt(WireReads.integer(node, "days", 11), "days");
            }
            case "size" -> {
                exactNode(node, "k", "v");
                WireReads.valueInteger(node, "v");
            }
            case "quantity" -> {
                exactNode(node, "k", "t", "count");
                markQuantityType(node, typesUsed);
                WireReads.valueInteger(node, "count");
            }
            case "temporal" -> {
                exactNode(node, "k", "t", "v");
                markType(node, typesUsed);
                WireReads.string(node, "v", 64);
            }
            case "list" -> {
                exactNode(node, "k", "t", "items");
                markType(node, typesUsed);
                validateChildren(WireReads.array(node, "items", index), index, referenced, "items");
            }
            case "map" -> {
                exactNode(node, "k", "t", "entries");
                markType(node, typesUsed);
                validateEntries(WireReads.array(node, "entries", index), index, referenced);
            }
            case "struct" -> {
                WireReads.exactMembers(node, "k", "t", "variant", "fields");
                markType(node, typesUsed);
                WireReads.string(node, "variant", XiniWire.MAX_LEXEME_CHARS);
                validateChildren(WireReads.array(node, "fields", index), index, referenced, "fields");
            }
            case "typed" -> {
                exactNode(node, "k", "t", "v");
                markType(node, typesUsed);
                WireReads.string(node, "v", WireReads.MAX_DATA_CHARS);
            }
            default -> throw new JsonDecodeException("the node kind is unknown").within("k");
        }
        if (!kind.equals("struct")) {
            source(node);
        }
    }

    /**
     * Validates exact common node members with optional source text.
     *
     * @param node node object
     * @param required required members excluding optional {@code src}
     * @throws JsonDecodeException if an unknown member is present
     */
    private static void exactNode(@NotNull final JsonObject node, @NotNull final String... required) {
        final String[] allowed = new String[required.length + 1];
        System.arraycopy(required, 0, allowed, 0, required.length);
        allowed[required.length] = "src";
        WireReads.exactMembers(node, allowed);
    }

    /**
     * Marks one validated node type index.
     *
     * @param node node object
     * @param used type usage table
     * @throws JsonDecodeException if the index is absent or invalid
     */
    private void markType(@NotNull final JsonObject node, @NotNull final boolean[] used) {
        final int type = WireReads.index(node, "t", this.types.size());
        used[type] = true;
    }

    /**
     * Marks one quantity node type and rejects every non-quantity entry, including optional wrappers.
     *
     * @param node quantity node
     * @param used type usage table
     * @throws JsonDecodeException if the node's type entry is not a direct quantity tag
     */
    private void markQuantityType(@NotNull final JsonObject node, @NotNull final boolean[] used) {
        final int type = WireReads.index(node, "t", this.types.size());
        final JsonObject entry = WireReads.object(this.types.get(type));
        if (!WireReads.string(entry, "k", 16).equals("quantity")) {
            throw new JsonDecodeException("the quantity node requires a quantity type").within("t");
        }
        used[type] = true;
    }

    /**
     * Marks all transitive type dependencies of directly used entries.
     *
     * @param used mutable type usage table
     */
    private void markTypeDependencies(@NotNull final boolean[] used) {
        for (int index = used.length - 1; index >= 0; index--) {
            if (used[index]) {
                final JsonObject type = WireReads.object(this.types.get(index));
                final String kind = WireReads.string(type, "k", 16);
                if (kind.equals("list") || kind.equals("map") || kind.equals("optional")) {
                    used[WireReads.index(type, "of", index)] = true;
                }
            }
        }
    }

    /**
     * Validates one child-index array and records sole ownership.
     *
     * @param children child-index array
     * @param parent exclusive child bound
     * @param referenced ownership table
     * @param member fixed array member name
     * @throws JsonDecodeException if a child is forward, shared or malformed
     */
    private static void validateChildren(@NotNull final JsonArray children, final int parent,
                                         @NotNull final boolean[] referenced, @NotNull final String member) {
        for (int position = 0; position < children.size(); position++) {
            try {
                final int child = structuralIndex(children.get(position), parent);
                markChild(child, referenced);
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(position)).within(member);
            }
        }
    }

    /**
     * Validates ordered map entry pairs, unique keys and child ownership.
     *
     * @param entries entry-pair array
     * @param parent exclusive child bound
     * @param referenced ownership table
     * @throws JsonDecodeException if an entry, key or child is malformed
     */
    private static void validateEntries(@NotNull final JsonArray entries, final int parent,
                                        @NotNull final boolean[] referenced) {
        final Set<String> keys = new HashSet<>(entries.size());
        for (int position = 0; position < entries.size(); position++) {
            try {
                final JsonArray pair = WireReads.array(entries.get(position));
                if (pair.size() != 2) {
                    throw new JsonDecodeException("a map entry does not contain two elements");
                }
                final String key = WireReads.string(pair.get(0), WireReads.MAX_DATA_CHARS);
                if (!keys.add(key)) {
                    throw new JsonDecodeException("a map key occurs more than once").within("0");
                }
                final int child = structuralIndex(pair.get(1), parent);
                markChild(child, referenced);
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(position)).within("entries");
            }
        }
    }

    /**
     * Marks one child and rejects shared occurrences.
     *
     * @param child validated child index
     * @param referenced ownership table
     * @throws JsonDecodeException if the child already has a parent
     */
    private static void markChild(final int child, @NotNull final boolean[] referenced) {
        if (referenced[child]) {
            throw new JsonDecodeException("the node is referenced more than once");
        }
        referenced[child] = true;
    }

    /**
     * Reads a structural integer value below an exclusive bound.
     *
     * @param value candidate JSON value
     * @param bound exclusive upper bound
     * @return checked index
     * @throws JsonDecodeException if the value is not a canonical bounded JSON integer
     */
    private static int structuralIndex(@NotNull final JsonValue value, final int bound) {
        if (!(value instanceof de.splatgames.aether.nodes.json.JsonNumber number)
                || !WireReads.isCanonicalInteger(number.lexeme())) {
            throw new JsonDecodeException("the child index must refer to an earlier node");
        }
        final int parsed;
        try {
            parsed = Integer.parseInt(number.lexeme());
        } catch (final NumberFormatException failure) {
            throw new JsonDecodeException("the child index must refer to an earlier node");
        }
        if (parsed < 0 || parsed >= bound) {
            throw new JsonDecodeException("the child index must refer to an earlier node");
        }
        return parsed;
    }

    /**
     * Resolves type entries forward against the supplied quantity catalog.
     *
     * @param catalog current load's quantity declarations
     * @return resolved model type table
     * @throws JsonDecodeException if a tag is unknown, aliased or invalid
     */
    @NotNull
    private XiniType[] resolveTypes(@NotNull final QuantityCatalog catalog) {
        final XiniType[] result = new XiniType[this.types.size()];
        final int[] depths = new int[this.types.size()];
        final Set<XiniType> unique = new HashSet<>(this.types.size());
        int totalDepth = 0;
        for (int index = 0; index < this.types.size(); index++) {
            final JsonObject entry = WireReads.object(this.types.get(index));
            final String kind = WireReads.string(entry, "k", 16);
            final int depth = typeDepth(entry, kind, depths, index);
            if (totalDepth > XiniWire.MAX_VALUE_TYPE_DEPTH_SUM - depth) {
                throw new JsonDecodeException("the total type depth is too large",
                        JsonPointer.of("types", Integer.toString(index)));
            }
            totalDepth += depth;
            final XiniType type;
            try {
                type = switch (kind) {
                    case "builtin" -> resolveBuiltIn(entry);
                    case "named" -> resolveNamed(entry);
                    case "quantity" -> resolveQuantity(entry, catalog);
                    case "list" -> XiniType.listOf(dependency(entry, result, depths, index, true));
                    case "map" -> XiniType.mapOf(dependency(entry, result, depths, index, true));
                    case "optional" -> optional(entry, result, depths, index);
                    default -> throw new JsonDecodeException("the type kind is not part of the format");
                };
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("types");
            } catch (final IllegalArgumentException failure) {
                throw new JsonDecodeException("the entry does not form a valid type",
                        JsonPointer.of("types", Integer.toString(index)));
            }
            if (!unique.add(type)) {
                throw new JsonDecodeException("the type occurs more than once",
                        JsonPointer.of("types", Integer.toString(index)));
            }
            result[index] = type;
            depths[index] = depth;
        }
        return result;
    }

    /**
     * Calculates one type entry's model nesting depth before constructing its eager model name.
     *
     * @param entry validated type entry
     * @param kind fixed type kind
     * @param depths preceding type depths
     * @param index exclusive dependency bound
     * @return model nesting depth of the entry
     */
    private static int typeDepth(@NotNull final JsonObject entry, @NotNull final String kind,
                                 @NotNull final int[] depths, final int index) {
        if (kind.equals("list") || kind.equals("map")) {
            return depths[WireReads.index(entry, "of", index)] + 1;
        }
        if (kind.equals("optional")) {
            return depths[WireReads.index(entry, "of", index)];
        }
        return 0;
    }

    /**
     * Resolves one canonical built-in type spelling.
     *
     * @param entry validated built-in entry
     * @return canonical built-in type
     * @throws JsonDecodeException if the spelling is unknown or an alias
     */
    @NotNull
    private static XiniType resolveBuiltIn(@NotNull final JsonObject entry) {
        final String name = WireReads.string(entry, "name", XiniWire.MAX_LEXEME_CHARS);
        final XiniType type = XiniType.builtIn(name);
        if (type == null || !type.name().equals(name)) {
            throw new JsonDecodeException("the type is not in canonical spelling").within("name");
        }
        return type;
    }

    /**
     * Resolves one named type while excluding all built-in spellings and aliases.
     *
     * @param entry validated named entry
     * @return declared named type
     * @throws JsonDecodeException if the name denotes or aliases a built-in
     */
    @NotNull
    private static XiniType resolveNamed(@NotNull final JsonObject entry) {
        final String name = WireReads.string(entry, "name", XiniWire.MAX_LEXEME_CHARS);
        if (XiniType.builtIn(name) != null) {
            throw new JsonDecodeException("a named type cannot use a built-in name").within("name");
        }
        return XiniType.named(name);
    }

    /**
     * Resolves one file-scoped quantity tag.
     *
     * @param entry validated quantity entry
     * @param catalog current quantity catalog
     * @return matching complete quantity type
     * @throws JsonDecodeException if the named file does not declare the type
     */
    @NotNull
    private static XiniType resolveQuantity(@NotNull final JsonObject entry,
                                            @NotNull final QuantityCatalog catalog) {
        final String name = WireReads.string(entry, "name", XiniWire.MAX_LEXEME_CHARS);
        final ResourceId file = parseResource(WireReads.string(entry, "file", 4_096));
        final XiniType result = catalog.find(file, name);
        if (result == null) {
            throw new JsonDecodeException("the quantity type is not declared by the named file");
        }
        return result;
    }

    /**
     * Resolves an optional wrapper and rejects optional-of-optional aliases.
     *
     * @param entry validated optional entry
     * @param types preceding resolved types
     * @param depths preceding type depths
     * @param index exclusive dependency bound
     * @return optional wrapper type
     * @throws JsonDecodeException if the dependency is already optional
     */
    @NotNull
    private static XiniType optional(@NotNull final JsonObject entry, @NotNull final XiniType[] types,
                                     @NotNull final int[] depths, final int index) {
        final XiniType underlying = dependency(entry, types, depths, index, false);
        if (underlying.isOptional()) {
            throw new JsonDecodeException("an optional type cannot wrap an optional type").within("of");
        }
        return underlying.optional();
    }

    /**
     * Selects one wrapper dependency and rejects a type depth above the model bound.
     *
     * @param entry wrapper type entry
     * @param types preceding resolved types
     * @param depths preceding type depths
     * @param index exclusive dependency bound
     * @param addsDepth whether the consuming wrapper is a list or map level
     * @return selected dependency
     * @throws JsonDecodeException if a list or map would exceed the model type depth
     */
    @NotNull
    private static XiniType dependency(@NotNull final JsonObject entry, @NotNull final XiniType[] types,
                                       @NotNull final int[] depths, final int index, final boolean addsDepth) {
        final int dependency = WireReads.index(entry, "of", index);
        if (addsDepth && depths[dependency] >= XiniType.MAX_DEPTH) {
            throw new JsonDecodeException("the type nests too deeply").within("of");
        }
        return Objects.requireNonNull(types[dependency], "dependency");
    }

    /**
     * Resolves one node from already completed child slots.
     *
     * @param node validated node object
     * @param kind fixed node kind
     * @param types resolved type table
     * @param slots completed model values by node index
     * @return constructed model value
     * @throws JsonDecodeException if a structural value unexpectedly cannot be read
     */
    @NotNull
    private XiniValue resolveNode(@NotNull final JsonObject node, @NotNull final String kind,
                                  @NotNull final XiniType[] types, @NotNull final XiniValue[] slots) {
        final String source = source(node);
        return switch (kind) {
            case "bool" -> new XiniValue.Bool(WireReads.bool(node, "v"), source);
            case "int" -> new XiniValue.Int(new BigInteger(WireReads.valueInteger(node, "v")),
                    type(node, types), WireReads.bool(node, "adaptable"), source);
            case "real" -> new XiniValue.Real(Double.parseDouble(WireReads.string(node, "v", 32)),
                    type(node, types), WireReads.bool(node, "adaptable"), source);
            case "decimal" -> new XiniValue.Decimal(new BigDecimal(
                    new BigInteger(WireReads.valueInteger(node, "unscaled")),
                    parseInt(WireReads.integer(node, "scale", 11), "scale")), source);
            case "text" -> new XiniValue.Text(WireReads.string(node, "v", WireReads.MAX_DATA_CHARS),
                    type(node, types), source);
            case "duration" -> new XiniValue.DurationValue(Duration.ofSeconds(
                    parseLong(WireReads.integer(node, "seconds", 20), "seconds"),
                    parseInt(WireReads.integer(node, "nanos", 10), "nanos")), source);
            case "period" -> new XiniValue.PeriodValue(Period.of(
                    parseInt(WireReads.integer(node, "years", 11), "years"),
                    parseInt(WireReads.integer(node, "months", 11), "months"),
                    parseInt(WireReads.integer(node, "days", 11), "days")), source);
            case "size" -> new XiniValue.Size(
                    new BigInteger(WireReads.valueInteger(node, "v")), source);
            case "quantity" -> new XiniValue.Quantity(XiniQuantity.of(type(node, types),
                    new BigInteger(WireReads.valueInteger(node, "count"))), source);
            case "temporal" -> new XiniValue.Temporal(temporal(type(node, types),
                    WireReads.string(node, "v", 64)), type(node, types), source);
            case "list" -> new XiniValue.ListValue(children(WireReads.array(node, "items", slots.length), slots),
                    type(node, types), source);
            case "map" -> new XiniValue.MapValue(entries(WireReads.array(node, "entries", slots.length), slots),
                    type(node, types), source);
            case "struct" -> new XiniValue.Struct(type(node, types),
                    WireReads.string(node, "variant", XiniWire.MAX_LEXEME_CHARS),
                    children(WireReads.array(node, "fields", slots.length), slots));
            case "typed" -> new XiniValue.Typed(type(node, types),
                    WireReads.string(node, "v", WireReads.MAX_DATA_CHARS), source);
            default -> throw new JsonDecodeException("the node kind is unknown");
        };
    }

    /**
     * Selects one resolved type by a validated node index.
     *
     * @param node node object
     * @param types resolved type table
     * @return selected type
     */
    @NotNull
    private static XiniType type(@NotNull final JsonObject node, @NotNull final XiniType[] types) {
        return Objects.requireNonNull(types[WireReads.index(node, "t", types.length)], "type");
    }

    /**
     * Consumes sole-owned child slots in source order.
     *
     * @param indices validated child indices
     * @param slots completed value slots
     * @return child values in source order
     */
    @NotNull
    private static List<XiniValue> children(@NotNull final JsonArray indices, @NotNull final XiniValue[] slots) {
        final List<XiniValue> result = new ArrayList<>(indices.size());
        for (int position = 0; position < indices.size(); position++) {
            final int child = structuralIndex(indices.get(position), slots.length);
            result.add(Objects.requireNonNull(slots[child], "child"));
            slots[child] = null;
        }
        return result;
    }

    /**
     * Consumes sole-owned map child slots while preserving entry order.
     *
     * @param encoded validated entry pairs
     * @param slots completed value slots
     * @return insertion-ordered map values
     */
    @NotNull
    private static Map<String, XiniValue> entries(@NotNull final JsonArray encoded, @NotNull final XiniValue[] slots) {
        final Map<String, XiniValue> result = new LinkedHashMap<>();
        for (int position = 0; position < encoded.size(); position++) {
            final JsonArray pair = WireReads.array(encoded.get(position));
            final String key = WireReads.string(pair.get(0), WireReads.MAX_DATA_CHARS);
            final int child = structuralIndex(pair.get(1), slots.length);
            result.put(key, Objects.requireNonNull(slots[child], "child"));
            slots[child] = null;
        }
        return result;
    }

    /**
     * Parses one canonical temporal spelling according to its exact built-in type.
     *
     * @param type resolved node type
     * @param text canonical candidate text
     * @return parsed temporal carrier
     * @throws DateTimeException if the spelling is not accepted by the selected type
     * @throws IllegalArgumentException if the selected type is not temporal
     */
    @NotNull
    private static TemporalAccessor temporal(@NotNull final XiniType type, @NotNull final String text) {
        if (type.equals(XiniType.DATE)) {
            return LocalDate.parse(text);
        }
        if (type.equals(XiniType.TIME)) {
            return LocalTime.parse(text);
        }
        if (type.equals(XiniType.DATETIME)) {
            return LocalDateTime.parse(text);
        }
        if (type.equals(XiniType.OFFSET_DATETIME)) {
            return OffsetDateTime.parse(text);
        }
        throw new IllegalArgumentException("temporal type is not a built-in temporal type");
    }

    /**
     * Parses a bounded resource identifier and replaces parser detail with a fixed reason.
     *
     * @param canonical candidate canonical resource text
     * @return parsed resource identifier
     * @throws JsonDecodeException if the text is not a resource identifier
     */
    @NotNull
    private static ResourceId parseResource(@NotNull final String canonical) {
        try {
            return ResourceId.parse(canonical);
        } catch (final IllegalArgumentException failure) {
            throw new JsonDecodeException("the resource identifier is invalid").within("file");
        }
    }

    /**
     * Parses canonical signed integer text as an {@code int} with fixed failure text.
     *
     * @param text bounded canonical text
     * @param member fixed member name
     * @return primitive value
     * @throws JsonDecodeException if the magnitude is outside {@code int}
     */
    private static int parseInt(@NotNull final String text, @NotNull final String member) {
        try {
            return Integer.parseInt(text);
        } catch (final NumberFormatException failure) {
            throw new JsonDecodeException("the integer is out of range").within(member);
        }
    }

    /**
     * Parses canonical signed integer text as a {@code long} with fixed failure text.
     *
     * @param text bounded canonical text
     * @param member fixed member name
     * @return primitive value
     * @throws JsonDecodeException if the magnitude is outside {@code long}
     */
    private static long parseLong(@NotNull final String text, @NotNull final String member) {
        try {
            return Long.parseLong(text);
        } catch (final NumberFormatException failure) {
            throw new JsonDecodeException("the integer is out of range").within(member);
        }
    }

    /**
     * Checks the exact finite-or-special binary64 grammar and canonical {@link Double#toString(double)} spelling.
     *
     * @param text candidate spelling
     * @return whether parsing and printing preserve the exact text
     */
    private static boolean isReal(@NotNull final String text) {
        if (text.equals("NaN") || text.equals("Infinity") || text.equals("-Infinity")) {
            return true;
        }
        int index = text.startsWith("-") ? 1 : 0;
        final int integerStart = index;
        while (index < text.length() && isDigit(text.charAt(index))) {
            index++;
        }
        if (index == integerStart || index >= text.length() || text.charAt(index) != '.') {
            return false;
        }
        index++;
        final int fractionStart = index;
        while (index < text.length() && isDigit(text.charAt(index))) {
            index++;
        }
        if (index == fractionStart) {
            return false;
        }
        if (index < text.length() && text.charAt(index) == 'E') {
            index++;
            if (index < text.length() && text.charAt(index) == '-') {
                index++;
            }
            final int exponentStart = index;
            while (index < text.length() && isDigit(text.charAt(index))) {
                index++;
            }
            if (index == exponentStart) {
                return false;
            }
        }
        if (index != text.length()) {
            return false;
        }
        try {
            final double value = Double.parseDouble(text);
            return Double.isFinite(value) && Double.toString(value).equals(text);
        } catch (final NumberFormatException failure) {
            return false;
        }
    }

    /**
     * Reports whether a UTF-16 unit is an ASCII decimal digit.
     *
     * @param unit candidate unit
     * @return whether the unit lies between {@code 0} and {@code 9}
     */
    private static boolean isDigit(final char unit) {
        return unit >= '0' && unit <= '9';
    }
}
