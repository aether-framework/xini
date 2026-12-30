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

package de.splatgames.aether.xini.schema;

import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.internal.bridge.SchemaTarget;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Collects typed key declarations and validates a loaded configuration section.
 *
 * <p>A schema is immutable and thread-safe when its keys, codecs and predicates are thread-safe. Key order controls
 * validation and template order. Paths are relative to the section passed to {@link #validate(XiniSection)}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=schemaValidateSection :
 * final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\nextra = true\n");
 * final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("port"));
 * final XiniResult<XiniSection> result = schema.validate(config.section("server"), UnknownKeys.WARN);
 * return result.codes();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and cost</h2>
 * Instances are immutable. Concurrent validation is safe when the declared codecs and predicates are thread-safe.
 * Excluding application codec and predicate work, validation visits each declaration once and, when unknown keys are
 * checked, each entry once with work proportional to its path depth; similarity searches use bounded subsets. Template
 * generation is linear in declarations, rule text and spellable default content. Both operations are bounded by the
 * keys and values already retained in memory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniSchema {

    /**
     * Typed declarations in caller order.
     */
    @NotNull
    private final List<XiniKey<?>> keys;

    /**
     * Prefixes below which arbitrary keys are accepted, in caller order.
     */
    @NotNull
    private final List<XiniPath> openPrefixes;

    /**
     * Key paths retained for duplicate detection.
     */
    @NotNull
    private final Set<XiniPath> keyPaths;

    /**
     * Prefixes outside of which no key is checked, in caller order; empty for a schema that checks every key.
     *
     * @since 0.2.0
     */
    @NotNull
    private final List<XiniPath> scope;

    /**
     * Stores one checked immutable schema.
     *
     * @param keys declarations in order
     * @param openPrefixes open prefixes in order
     * @param keyPaths declaration paths
     */
    private XiniSchema(@NotNull final List<XiniKey<?>> keys,
                       @NotNull final List<XiniPath> openPrefixes,
                       @NotNull final Set<XiniPath> keyPaths) {
        this(keys, openPrefixes, keyPaths, List.of());
    }

    /**
     * Stores one checked immutable schema with a scope.
     *
     * @param keys declarations in order
     * @param openPrefixes open prefixes in order
     * @param keyPaths declaration paths
     * @param scope scope prefixes in order, empty for no scope
     * @throws IllegalArgumentException if a declared key lies outside every scope prefix
     * @since 0.2.0
     */
    private XiniSchema(@NotNull final List<XiniKey<?>> keys,
                       @NotNull final List<XiniPath> openPrefixes,
                       @NotNull final Set<XiniPath> keyPaths,
                       @NotNull final List<XiniPath> scope) {
        this.keys = List.copyOf(keys);
        this.openPrefixes = List.copyOf(openPrefixes);
        this.keyPaths = Set.copyOf(keyPaths);
        this.scope = List.copyOf(scope);
        if (!this.scope.isEmpty()) {
            for (final XiniKey<?> key : this.keys) {
                if (!inScope(this.scope, key.path())) {
                    throw new IllegalArgumentException("the declared key `" + key.path()
                            + "` lies outside every scope prefix");
                }
            }
        }
    }

    /**
     * Creates a schema from declarations in validation order.
     *
     * @param keys zero or more distinct key declarations
     * @return an immutable schema
     * @throws NullPointerException if the array or an element is {@code null}
     * @throws IllegalArgumentException if two declarations have the same path
     */
    @NotNull
    public static XiniSchema of(@NotNull final XiniKey<?>... keys) {
        Objects.requireNonNull(keys, "keys");
        final List<XiniKey<?>> declarations = new ArrayList<>(keys.length);
        final Set<XiniPath> paths = new LinkedHashSet<>();
        append(declarations, paths, keys);
        return new XiniSchema(declarations, List.of(), paths);
    }

    /**
     * Returns a schema with declarations appended in validation order.
     *
     * @param keys declarations to append
     * @return a new immutable schema
     * @throws NullPointerException if the array or an element is {@code null}
     * @throws IllegalArgumentException if two declarations have the same path
     */
    @NotNull
    public XiniSchema and(@NotNull final XiniKey<?>... keys) {
        Objects.requireNonNull(keys, "keys");
        final List<XiniKey<?>> declarations = new ArrayList<>(this.keys);
        final Set<XiniPath> paths = new LinkedHashSet<>(this.keyPaths);
        append(declarations, paths, keys);
        return new XiniSchema(declarations, this.openPrefixes, paths, this.scope);
    }

    /**
     * Returns a schema with another schema's keys and open prefixes placed below one prefix.
     *
     * <p>Nested keys are new declarations. The original keys remain relative to their original section when used by a
     * typed getter.
     *
     * @param prefix non-empty relative prefix
     * @param schema schema to nest after this schema
     * @return a new immutable combined schema
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the prefix is malformed or empty, a path is too long, a key is duplicated,
     *                                  the nested schema has a scope, or a nested key lies outside the scope of this
     *                                  schema
     */
    @NotNull
    public XiniSchema nest(@NotNull final String prefix, @NotNull final XiniSchema schema) {
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(schema, "schema");
        if (!schema.scope.isEmpty()) {
            throw new IllegalArgumentException("a schema with a scope cannot be nested; scope the outer schema");
        }
        final XiniPath parsed = nonEmpty(prefix, "a nested schema needs a non-empty prefix");
        final List<XiniKey<?>> declarations = new ArrayList<>(this.keys);
        final Set<XiniPath> paths = new LinkedHashSet<>(this.keyPaths);
        for (final XiniKey<?> key : schema.keys) {
            final XiniKey<?> rebased = key.rebased(parsed);
            add(declarations, paths, rebased);
        }
        final LinkedHashSet<XiniPath> prefixes = new LinkedHashSet<>(this.openPrefixes);
        for (final XiniPath open : schema.openPrefixes) {
            prefixes.add(parsed.resolve(open));
        }
        return new XiniSchema(declarations, List.copyOf(prefixes), paths, this.scope);
    }

    /**
     * Returns a schema that accepts every key strictly below one prefix.
     *
     * <p>A value at the prefix itself remains subject to unknown-key handling. Declared keys below the prefix are still
     * decoded and checked.
     *
     * @param prefix non-empty relative prefix
     * @return a new immutable schema
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IllegalArgumentException if the prefix is malformed or empty
     */
    @NotNull
    public XiniSchema allowAnyBelow(@NotNull final String prefix) {
        Objects.requireNonNull(prefix, "prefix");
        final XiniPath parsed = nonEmpty(prefix, "an open prefix must not be empty");
        final LinkedHashSet<XiniPath> prefixes = new LinkedHashSet<>(this.openPrefixes);
        prefixes.add(parsed);
        return prefixes.size() == this.openPrefixes.size()
                ? this : new XiniSchema(this.keys, List.copyOf(prefixes), this.keyPaths, this.scope);
    }

    /**
     * Returns a copy that checks only the keys below the given prefixes.
     *
     * <p>A key outside every prefix is neither unknown nor checked: {@link UnknownKeys#WARN} and
     * {@link UnknownKeys#ERROR} report {@code XINI5063} only for keys strictly below a prefix. This suits an
     * application that owns some sections of a file shared with others. Every declared key must lie strictly below a
     * prefix, and so must every key a later {@link #and(XiniKey[])} or {@link #nest(String, XiniSchema)} adds.
     * {@link #allowAnyBelow(String)} keeps its meaning inside the scope. A later call replaces the scope. A schema
     * without a scope checks every key.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=schemaScope :
     * final XiniConfig config = Xini.parse("#xini 1\n[app]\nport = 8080\nextra = 1\n[plugin]\nx = 1\n");
     * final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("app.port")).scope("app");
     * return schema.validate(config, UnknownKeys.WARN).codes(); // only app.extra: XINI5063
     * }
     * <!-- @formatter:on -->
     *
     * @param prefixes relative section paths, at least one, none empty
     * @return a new immutable schema with the scope
     * @throws NullPointerException if the array or an element is {@code null}
     * @throws IllegalArgumentException if no prefix is given, a prefix is malformed or empty, or a declared key lies
     *                                  outside every prefix
     * @since 0.2.0
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniSchema scope(@NotNull final String... prefixes) {
        Objects.requireNonNull(prefixes, "prefixes");
        if (prefixes.length == 0) {
            throw new IllegalArgumentException("a scope needs at least one prefix");
        }
        final LinkedHashSet<XiniPath> parsed = new LinkedHashSet<>();
        for (final String prefix : prefixes) {
            parsed.add(nonEmpty(prefix, "a scope prefix must not be empty"));
        }
        return new XiniSchema(this.keys, this.openPrefixes, this.keyPaths, List.copyOf(parsed));
    }

    /**
     * Validates declared keys while accepting undeclared keys.
     *
     * @param section XINI-created section to validate
     * @return the section on success, with any warning diagnostics
     * @throws NullPointerException if {@code section} is {@code null}
     * @throws IllegalArgumentException if the section was not created by XINI or a resolved path is too long
     */
    @NotNull
    public XiniResult<XiniSection> validate(@NotNull final XiniSection section) {
        return this.validate(section, UnknownKeys.ALLOW);
    }

    /**
     * Validates declared keys and applies the selected undeclared-key policy.
     *
     * <p>File-content problems are returned as diagnostics. Computed entries are deferred without evaluating scripts or
     * invoking their codecs and constraints. Diagnostics never include the value of a {@code secret} key. Codecs and
     * constraints run on the caller's thread; an application {@link Error} propagates.
     *
     * @param section XINI-created section to validate
     * @param handling undeclared-key policy
     * @return the section on success, with any warning diagnostics
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the section was not created by XINI or a resolved path is too long
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public XiniResult<XiniSection> validate(@NotNull final XiniSection section,
                                            @NotNull final UnknownKeys handling) {
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(handling, "handling");
        if (!(section instanceof final SchemaTarget target)) {
            throw new IllegalArgumentException("the section was not created by XINI");
        }
        return (XiniResult<XiniSection>) target.validateSchema(this, handling);
    }

    /**
     * Returns declarations in validation order.
     *
     * @return immutable declaration list
     */
    @NotNull
    @Unmodifiable
    public List<XiniKey<?>> keys() {
        return this.keys;
    }

    /**
     * Returns prefixes below which arbitrary descendant keys are accepted.
     *
     * @return immutable prefixes in declaration order
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> openPrefixes() {
        return this.openPrefixes;
    }

    /**
     * Returns the prefixes outside of which no key is checked.
     *
     * @return immutable scope prefixes in declaration order, empty for a schema that checks every key
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> scopePrefixes() {
        return this.scope;
    }

    /**
     * Reports whether a relative path lies strictly below one of the scope prefixes.
     *
     * @param scope scope prefixes
     * @param path relative path
     * @return whether the path lies below a prefix
     * @since 0.2.0
     */
    private static boolean inScope(@NotNull final List<XiniPath> scope, @NotNull final XiniPath path) {
        for (final XiniPath prefix : scope) {
            if (path.length() > prefix.length() && path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Generates a deterministic XINI starter file for this schema.
     *
     * <p>Required and unspellable entries remain comments. A spellable application default is emitted as a live entry,
     * so loading the template reproduces that default. The result uses line feeds and ends in exactly one line feed.
     *
     * <p>A key made by {@link XiniKey#ofQuantity(String, String)} is written with its type annotation. The quantity
     * type of its default is declared once, after the header and before every key, with the base unit first and every
     * other unit as a multiple of it. A later default whose type has the same name but another base type or other units
     * cannot be spelled in that file and stays a comment.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=schemaTemplate :
     * final XiniSchema schema = XiniSchema.of(
     *         XiniKey.ofString("server.host"),
     *         XiniKey.ofInt("server.port").withDefault(8080)
     *                 .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535"));
     * return schema.toTemplate();
     * }
     * <!-- @formatter:on -->
     *
     * @return complete XINI template
     */
    @NotNull
    public String toTemplate() {
        final List<XiniKey<?>> root = new ArrayList<>();
        final Map<XiniPath, List<XiniKey<?>>> sections = new LinkedHashMap<>();
        for (final XiniKey<?> key : this.keys) {
            final XiniPath parent = Objects.requireNonNull(key.path().parent(), "key parent");
            if (parent.isRoot()) {
                root.add(key);
            } else {
                sections.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(key);
            }
        }
        final Map<String, XiniType> units = new LinkedHashMap<>();
        for (final XiniKey<?> key : this.keys) {
            final String quantity = key.quantityName();
            if (quantity != null && key.defaultValue() instanceof final XiniQuantity value
                    && value.type().name().equals(quantity)) {
                units.putIfAbsent(quantity, value.type());
            }
        }
        final StringBuilder result = new StringBuilder("#xini 1\n");
        for (final XiniType type : units.values()) {
            appendUnits(result, type);
        }
        appendBlock(result, null, root, units);
        for (final Map.Entry<XiniPath, List<XiniKey<?>>> section : sections.entrySet()) {
            appendBlock(result, section.getKey(), section.getValue(), units);
        }
        if (!this.openPrefixes.isEmpty()) {
            result.append('\n');
            for (final XiniPath prefix : this.openPrefixes) {
                result.append("; any key below ").append(prefix).append(" is accepted\n");
            }
        }
        return result.toString();
    }

    /**
     * Returns a stable declaration-count summary.
     *
     * @return content-free schema summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniSchema[" + this.keys.size() + " keys, " + this.openPrefixes.size() + " open prefixes"
                + (this.scope.isEmpty() ? "" : ", scope " + this.scope) + "]";
    }

    /**
     * Appends checked declarations from one array.
     *
     * @param target declaration destination
     * @param paths path membership set
     * @param additions declarations to append
     * @throws NullPointerException if an element is {@code null}
     * @throws IllegalArgumentException if a path is duplicated
     */
    private static void append(@NotNull final List<XiniKey<?>> target, @NotNull final Set<XiniPath> paths,
                               @NotNull final XiniKey<?>[] additions) {
        for (int index = 0; index < additions.length; index++) {
            add(target, paths, Objects.requireNonNull(additions[index], "keys[" + index + ']'));
        }
    }

    /**
     * Appends one declaration after checking its path.
     *
     * @param target declaration destination
     * @param paths path membership set
     * @param key declaration to append
     * @throws IllegalArgumentException if the path is duplicated
     */
    private static void add(@NotNull final List<XiniKey<?>> target, @NotNull final Set<XiniPath> paths,
                            @NotNull final XiniKey<?> key) {
        if (!paths.add(key.path())) {
            throw new IllegalArgumentException("duplicate key `" + key.path() + '`');
        }
        target.add(key);
    }

    /**
     * Parses and rejects an empty prefix.
     *
     * @param source source spelling
     * @param emptyMessage exception message for the root
     * @return non-empty parsed path
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if malformed or empty
     */
    @NotNull
    private static XiniPath nonEmpty(@NotNull final String source, @NotNull final String emptyMessage) {
        Objects.requireNonNull(source, "source");
        final XiniPath parsed = XiniPath.parse(source);
        if (parsed.isRoot()) {
            throw new IllegalArgumentException(emptyMessage);
        }
        return parsed;
    }

    /**
     * Appends one root or named section block.
     *
     * @param target output buffer
     * @param section section path, or {@code null} for root keys
     * @param keys keys in declaration order
     * @param units quantity types the template declares, by name
     */
    private static void appendBlock(@NotNull final StringBuilder target, @Nullable final XiniPath section,
                                    @NotNull final List<XiniKey<?>> keys, @NotNull final Map<String, XiniType> units) {
        if (keys.isEmpty()) {
            return;
        }
        if (section != null) {
            target.append('\n').append('[').append(section).append("]\n");
        }
        for (int index = 0; index < keys.size(); index++) {
            if (index > 0) {
                target.append('\n');
            }
            appendKey(target, keys.get(index), units);
        }
    }

    /**
     * Appends the {@code unit} declaration of one quantity type, the base unit first and every other unit as a multiple
     * of it.
     *
     * @param target output buffer
     * @param type quantity type of a default
     */
    private static void appendUnits(@NotNull final StringBuilder target, @NotNull final XiniType type) {
        final List<XiniUnit> units = type.units();
        String base = "";
        for (final XiniUnit unit : units) {
            if (unit.isBase()) {
                base = unit.name();
            }
        }
        target.append("unit ").append(type.name()).append(": ")
                .append(Objects.requireNonNull(type.baseType(), "base type").name()).append(" { ").append(base)
                .append(" = 1");
        for (final XiniUnit unit : units) {
            if (!unit.isBase()) {
                target.append(", ").append(unit.name()).append(" = ").append(unit.factor()).append(base);
            }
        }
        target.append(" }\n");
    }

    /**
     * Appends comments and the entry line for one key.
     *
     * @param target output buffer
     * @param key declaration to render
     * @param units quantity types the template declares, by name
     */
    private static void appendKey(@NotNull final StringBuilder target, @NotNull final XiniKey<?> key,
                                  @NotNull final Map<String, XiniType> units) {
        appendComment(target, key.description());
        for (final String rule : key.ruleDescriptions()) {
            appendComment(target, "must " + rule);
        }
        appendComment(target, key.hint());
        if (key.isRequired()) {
            appendComment(target, "required");
        } else if (key.isOptional() && key.defaultValue() == null) {
            appendComment(target, "optional");
        }
        final String name = XiniPath.of(key.path().last()).toString();
        final String type = key.typeName() == null ? "" : ": " + key.typeName();
        final String quantity = key.quantityName();
        final String literal;
        if (quantity == null) {
            literal = spell(key.typeName(), key.hint(), key.defaultValue());
        } else {
            literal = key.defaultValue() instanceof final XiniQuantity value
                    && value.type().equals(units.get(quantity)) ? value.text() : null;
        }
        if (literal != null) {
            target.append(name).append(type).append(" = ").append(literal).append('\n');
        } else {
            target.append("; ").append(name).append(type).append(" =\n");
            if (key.defaultValue() != null) {
                appendComment(target, "default: set by the application");
            }
        }
    }

    /**
     * Appends one optional comment line.
     *
     * @param target output buffer
     * @param text comment text, or {@code null}
     */
    private static void appendComment(@NotNull final StringBuilder target, @Nullable final String text) {
        if (text != null) {
            target.append("; ").append(text).append('\n');
        }
    }

    /**
     * Spells a default value when its declaration has a supported XINI representation.
     *
     * @param typeName declared template type, or {@code null}
     * @param hint enum hint, or {@code null}
     * @param value default value, or {@code null}
     * @return literal text, or {@code null} when absent or unspellable
     */
    @Nullable
    private static String spell(@Nullable final String typeName, @Nullable final String hint,
                                @Nullable final Object value) {
        if (value == null) {
            return null;
        }
        try {
            if (typeName == null) {
                return value instanceof final Enum<?> constant && hint != null
                        ? stringLiteral(constant.name()) : null;
            }
            if (typeName.startsWith("List<") && typeName.endsWith(">") && value instanceof final List<?> list) {
                return spellList(typeName.substring(5, typeName.length() - 1), list);
            }
            return switch (typeName) {
                case "string" -> value instanceof final String text ? stringLiteral(text) : null;
                case "boolean" -> value instanceof final Boolean bool ? bool.toString() : null;
                case "int" -> value instanceof final Integer integer ? XiniValue.of(integer.intValue()).text() : null;
                case "long" -> value instanceof final Long integer ? XiniValue.of(integer.longValue()).text() : null;
                case "float" -> value instanceof final Float number && Float.isFinite(number.floatValue())
                        ? XiniValue.of(number.floatValue()).text() : null;
                case "double" -> value instanceof final Double number && Double.isFinite(number.doubleValue())
                        ? XiniValue.of(number.doubleValue()).text() : null;
                case "bigint" -> value instanceof final BigInteger integer ? XiniValue.of(integer).text() : null;
                case "decimal" -> value instanceof final BigDecimal decimal ? XiniValue.of(decimal).text() : null;
                case "duration" -> value instanceof final Duration duration ? XiniValue.of(duration).text() : null;
                case "size" -> value instanceof final Long size ? XiniValue.ofSize(size.longValue()).text() : null;
                case "date" -> value instanceof final LocalDate date ? XiniValue.of(date).text() : null;
                case "time" -> value instanceof final LocalTime time ? XiniValue.of(time).text() : null;
                case "datetime" -> value instanceof final LocalDateTime dateTime ? XiniValue.of(dateTime).text() : null;
                case "offsetdatetime" -> value instanceof final OffsetDateTime dateTime
                        ? XiniValue.of(dateTime).text() : null;
                default -> null;
            };
        } catch (final IllegalArgumentException unspellable) {
            return null;
        }
    }

    /**
     * Spells a list without accepting an unspellable element.
     *
     * @param elementType scalar element type
     * @param values default elements
     * @return list literal, or {@code null}
     */
    @Nullable
    private static String spellList(@NotNull final String elementType, @NotNull final List<?> values) {
        final StringBuilder result = new StringBuilder("[");
        for (int index = 0; index < values.size(); index++) {
            final String element = spell(elementType, null, values.get(index));
            if (element == null) {
                return null;
            }
            if (index > 0) {
                result.append(", ");
            }
            result.append(element);
        }
        return result.append(']').toString();
    }

    /**
     * Encodes well-formed Java text as one XINI string literal.
     *
     * @param source string value
     * @return literal, or {@code null} for an unpaired surrogate
     */
    @Nullable
    private static String stringLiteral(@NotNull final String source) {
        final StringBuilder result = new StringBuilder(source.length() + 2).append('"');
        for (int offset = 0; offset < source.length();) {
            final char current = source.charAt(offset);
            if (Character.isSurrogate(current)) {
                if (!Character.isHighSurrogate(current) || offset + 1 >= source.length()
                        || !Character.isLowSurrogate(source.charAt(offset + 1))) {
                    return null;
                }
                result.append(current).append(source.charAt(offset + 1));
                offset += 2;
                continue;
            }
            switch (current) {
                case '\\' -> result.append("\\\\");
                case '"' -> result.append("\\\"");
                case '\b' -> result.append("\\b");
                case '\t' -> result.append("\\t");
                case '\n' -> result.append("\\n");
                case '\f' -> result.append("\\f");
                case '\r' -> result.append("\\r");
                default -> {
                    if (escapedControl(current)) {
                        result.append("\\u{").append(Integer.toHexString(current).toUpperCase(java.util.Locale.ROOT))
                                .append('}');
                    } else {
                        result.append(current);
                    }
                }
            }
            offset++;
        }
        return result.append('"').toString();
    }

    /**
     * Reports whether one BMP code point needs an explicit Unicode escape.
     *
     * @param value code unit known not to be a surrogate
     * @return whether the value is disallowed literally
     */
    private static boolean escapedControl(final char value) {
        return Character.getType(value) == Character.CONTROL || value == 0x0085 || value == 0x2028
                || value == 0x2029 || value == 0x200E || value == 0x200F || value == 0x061C
                || (value >= 0x202A && value <= 0x202E) || (value >= 0x2066 && value <= 0x2069);
    }
}
