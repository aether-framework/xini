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

import de.splatgames.aether.nodes.lex.CharClass;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigInteger;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Describes the type of a value held by a XINI key.
 *
 * <h2>Usage</h2>
 * Built-ins use their diagnostic spelling, while aliases resolve to the same shared instance. Lists, maps and optional
 * types compose without changing the underlying value kind.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=typeBasics :
 * final boolean alias = XiniType.builtIn("i32") == XiniType.INT;
 * final String list = XiniType.listOf(XiniType.INT).name();
 * final String optional = XiniType.INT.optional().name();
 * final String map = XiniType.mapOf(XiniType.listOf(XiniType.LONG)).name();
 * return List.of(alias, list, optional, map);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Type names</h2>
 * Built-in names are case-sensitive. The aliases {@code bool}, {@code i32}, {@code i64}, {@code f32} and {@code f64}
 * resolve to types whose diagnostic names are {@code boolean}, {@code int}, {@code long}, {@code float} and
 * {@code double}. Named types retain their exact NFC script identifier.
 *
 * <h2>Quantity types</h2>
 * A quantity has a non-optional sized integer base type and at least one unit. Exactly one unit has factor one; names
 * and factors are unique, and names do not differ only by ASCII case.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=quantityType :
 * final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
 *         List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200)));
 * final XiniType reordered = XiniType.quantity("Ticks", XiniType.LONG,
 *         List.of(XiniUnit.of("minute", 1_200), XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
 * return List.of(ticks.findUnit("sec").factor(), ticks.baseType(), ticks.equals(reordered));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Equality</h2>
 * Equality is structural. Quantity unit order is retained by {@link #units()} but is not part of equality; equality
 * compares the quantity name, base type and units with their factors, not a file or declaration identity.
 *
 * <h2>Limits</h2>
 * A list or map chain nests at most {@value #MAX_DEPTH} levels. Construction checks a cached depth before building the
 * composite name. Operations over a type are bounded by that depth and use iteration rather than recursion.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Returned collections are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniUnit
 */
public final class XiniType {

    /**
     * The maximum list and map nesting depth, equal to
     * {@link de.splatgames.aether.xini.syntax.SyntaxLimits#MAX_NESTING_CEILING}.
     */
    public static final int MAX_DEPTH = 512;

    /**
     * Scalar representation tag.
     */
    private static final int SCALAR = 1;
    /**
     * List representation tag.
     */
    private static final int LIST = 2;
    /**
     * Map representation tag.
     */
    private static final int MAP = 3;
    /**
     * Named representation tag.
     */
    private static final int NAMED = 4;
    /**
     * Quantity representation tag.
     */
    private static final int QUANTITY = 5;
    /**
     * Multiplicative constant used by deterministic hashes.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * Signed 8-bit integer type.
     */
    @NotNull
    private static final XiniType I8 = scalar("i8", XiniValueKind.INTEGER, signedMin(8), signedMax(8));
    /**
     * Signed 16-bit integer type.
     */
    @NotNull
    private static final XiniType I16 = scalar("i16", XiniValueKind.INTEGER, signedMin(16), signedMax(16));
    /**
     * Signed 32-bit integer type.
     */
    @NotNull
    public static final XiniType INT = scalar("int", XiniValueKind.INTEGER, signedMin(32), signedMax(32));
    /**
     * Signed 64-bit integer type.
     */
    @NotNull
    public static final XiniType LONG = scalar("long", XiniValueKind.INTEGER, signedMin(64), signedMax(64));
    /**
     * Unsigned 8-bit integer type.
     */
    @NotNull
    private static final XiniType U8 = scalar("u8", XiniValueKind.INTEGER, BigInteger.ZERO, unsignedMax(8));
    /**
     * Unsigned 16-bit integer type.
     */
    @NotNull
    private static final XiniType U16 = scalar("u16", XiniValueKind.INTEGER, BigInteger.ZERO, unsignedMax(16));
    /**
     * Unsigned 32-bit integer type.
     */
    @NotNull
    private static final XiniType U32 = scalar("u32", XiniValueKind.INTEGER, BigInteger.ZERO, unsignedMax(32));
    /**
     * Unsigned 64-bit integer type.
     */
    @NotNull
    private static final XiniType U64 = scalar("u64", XiniValueKind.INTEGER, BigInteger.ZERO, unsignedMax(64));

    /**
     * String type.
     */
    @NotNull
    public static final XiniType STRING = scalar("string", XiniValueKind.TEXT, null, null);
    /**
     * Character type.
     */
    @NotNull
    public static final XiniType CHAR = scalar("char", XiniValueKind.TEXT, null, null);
    /**
     * Boolean type.
     */
    @NotNull
    public static final XiniType BOOLEAN = scalar("boolean", XiniValueKind.BOOLEAN, null, null);
    /**
     * 32-bit binary floating-point type.
     */
    @NotNull
    public static final XiniType FLOAT = scalar("float", XiniValueKind.FLOAT, null, null);
    /**
     * 64-bit binary floating-point type.
     */
    @NotNull
    public static final XiniType DOUBLE = scalar("double", XiniValueKind.FLOAT, null, null);
    /**
     * Unbounded integer type.
     */
    @NotNull
    public static final XiniType BIGINT = scalar("bigint", XiniValueKind.INTEGER, null, null);
    /**
     * Arbitrary-precision decimal type.
     */
    @NotNull
    public static final XiniType DECIMAL = scalar("decimal", XiniValueKind.DECIMAL, null, null);
    /**
     * Signed nanosecond duration type.
     */
    @NotNull
    public static final XiniType DURATION = scalar("duration", XiniValueKind.DURATION, null, null);
    /**
     * Calendar period type.
     */
    @NotNull
    public static final XiniType PERIOD = scalar("period", XiniValueKind.PERIOD, null, null);
    /**
     * Non-negative byte-size type.
     */
    @NotNull
    public static final XiniType SIZE = scalar("size", XiniValueKind.SIZE, null, null);
    /**
     * Local date type.
     */
    @NotNull
    public static final XiniType DATE = scalar("date", XiniValueKind.TEMPORAL, null, null);
    /**
     * Local time type.
     */
    @NotNull
    public static final XiniType TIME = scalar("time", XiniValueKind.TEMPORAL, null, null);
    /**
     * Local date-time type.
     */
    @NotNull
    public static final XiniType DATETIME = scalar("datetime", XiniValueKind.TEMPORAL, null, null);
    /**
     * Offset date-time type.
     */
    @NotNull
    public static final XiniType OFFSET_DATETIME = scalar("offsetdatetime", XiniValueKind.TEMPORAL, null, null);
    /**
     * Validated path text type.
     */
    @NotNull
    public static final XiniType PATH = scalar("path", XiniValueKind.TYPED, null, null);
    /**
     * Validated URI text type.
     */
    @NotNull
    public static final XiniType URI = scalar("uri", XiniValueKind.TYPED, null, null);

    /**
     * Accepted built-in spellings in suggestion order.
     */
    @NotNull
    private static final @Unmodifiable List<String> BUILT_IN_NAMES = List.of(
            "string", "char", "bool", "boolean", "i8", "i16", "i32", "int", "i64", "long", "u8", "u16",
            "u32", "u64", "f32", "float", "f64", "double", "bigint", "decimal", "duration", "period", "size",
            "date", "time", "datetime", "offsetdatetime", "path", "uri");

    /**
     * Representation tag.
     */
    private final int form;
    /**
     * Value category.
     */
    @NotNull
    private final XiniValueKind kind;
    /**
     * Name without an optional marker.
     */
    @NotNull
    private final String baseName;
    /**
     * Whether the value may be absent.
     */
    private final boolean optional;
    /**
     * List element or map value type.
     */
    @Nullable
    private final XiniType argument;
    /**
     * Quantity integer base type.
     */
    @Nullable
    private final XiniType baseType;
    /**
     * Quantity units in declaration order.
     */
    @NotNull
    private final @Unmodifiable List<XiniUnit> units;
    /**
     * Quantity units in canonical comparison order.
     */
    @NotNull
    private final @Unmodifiable List<XiniUnit> sortedUnits;
    /**
     * Inclusive integer lower bound.
     */
    @Nullable
    private final BigInteger minValue;
    /**
     * Inclusive integer upper bound.
     */
    @Nullable
    private final BigInteger maxValue;
    /**
     * Cached list or map nesting depth.
     */
    private final int depth;
    /**
     * Cached deterministic structural hash.
     */
    private final int hash;

    /**
     * Stores complete immutable type state and computes its deterministic hash.
     *
     * @param form representation tag
     * @param kind value category
     * @param baseName name without an optional marker
     * @param optional whether the type is optional
     * @param argument list element or map value type
     * @param baseType quantity integer base type
     * @param units units in declaration order
     * @param sortedUnits units in canonical order
     * @param minValue inclusive integer lower bound
     * @param maxValue inclusive integer upper bound
     * @param depth cached nesting depth
     * @throws NullPointerException if a component its form requires is {@code null}
     */
    private XiniType(final int form, @NotNull final XiniValueKind kind, @NotNull final String baseName,
                     final boolean optional, @Nullable final XiniType argument, @Nullable final XiniType baseType,
                     @NotNull final List<XiniUnit> units, @NotNull final List<XiniUnit> sortedUnits,
                     @Nullable final BigInteger minValue, @Nullable final BigInteger maxValue, final int depth) {
        this.form = form;
        this.kind = kind;
        this.baseName = baseName;
        this.optional = optional;
        this.argument = argument;
        this.baseType = baseType;
        this.units = units;
        this.sortedUnits = sortedUnits;
        this.minValue = minValue;
        this.maxValue = maxValue;
        this.depth = depth;
        int accumulated = form;
        accumulated = mix(accumulated, baseName.hashCode());
        accumulated = mix(accumulated, optional ? 1 : 0);
        if (form == LIST || form == MAP) {
            accumulated = mix(accumulated, Objects.requireNonNull(argument, "argument").hashCode());
        } else if (form == QUANTITY) {
            accumulated = mix(accumulated, Objects.requireNonNull(baseType, "baseType").hashCode());
            for (final XiniUnit unit : sortedUnits) {
                accumulated = mix(accumulated, unit.hashCode());
            }
        }
        this.hash = finish(accumulated);
    }

    /**
     * Returns a shared sized integer type.
     *
     * @param bits the width, one of 8, 16, 32 or 64
     * @param signed whether the type is signed
     * @return the shared type for the width and signedness
     * @throws IllegalArgumentException if {@code bits} is not supported
     */
    @NotNull
    @Contract(pure = true)
    public static XiniType sized(final int bits, final boolean signed) {
        if (bits != 8 && bits != 16 && bits != 32 && bits != 64) {
            throw new IllegalArgumentException("bits must be 8, 16, 32 or 64, got " + bits);
        }
        if (signed) {
            return switch (bits) {
                case 8 -> I8;
                case 16 -> I16;
                case 32 -> INT;
                default -> LONG;
            };
        }
        return switch (bits) {
            case 8 -> U8;
            case 16 -> U16;
            case 32 -> U32;
            default -> U64;
        };
    }

    /**
     * Looks up a case-sensitive built-in spelling or alias.
     *
     * @param name the spelling to look up
     * @return the shared type, or {@code null} when the name is not built in
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static XiniType builtIn(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return switch (name) {
            case "string" -> STRING;
            case "char" -> CHAR;
            case "bool", "boolean" -> BOOLEAN;
            case "i8" -> I8;
            case "i16" -> I16;
            case "i32", "int" -> INT;
            case "i64", "long" -> LONG;
            case "u8" -> U8;
            case "u16" -> U16;
            case "u32" -> U32;
            case "u64" -> U64;
            case "f32", "float" -> FLOAT;
            case "f64", "double" -> DOUBLE;
            case "bigint" -> BIGINT;
            case "decimal" -> DECIMAL;
            case "duration" -> DURATION;
            case "period" -> PERIOD;
            case "size" -> SIZE;
            case "date" -> DATE;
            case "time" -> TIME;
            case "datetime" -> DATETIME;
            case "offsetdatetime" -> OFFSET_DATETIME;
            case "path" -> PATH;
            case "uri" -> URI;
            default -> null;
        };
    }

    /**
     * Returns every accepted built-in spelling and alias in suggestion order.
     *
     * @return the immutable 29-name list
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<String> builtInNames() {
        return BUILT_IN_NAMES;
    }

    /**
     * Creates a homogeneous list type.
     *
     * @param element the element type, including an optional type when desired
     * @return a new list type
     * @throws NullPointerException if {@code element} is {@code null}
     * @throws IllegalArgumentException if the result would exceed {@value #MAX_DEPTH} nesting levels
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    public static XiniType listOf(@NotNull final XiniType element) {
        Objects.requireNonNull(element, "element");
        return composite(LIST, XiniValueKind.LIST, element);
    }

    /**
     * Creates a string-keyed homogeneous map type.
     *
     * @param value the map value type, including an optional type when desired
     * @return a new map type
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the result would exceed {@value #MAX_DEPTH} nesting levels
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    public static XiniType mapOf(@NotNull final XiniType value) {
        Objects.requireNonNull(value, "value");
        return composite(MAP, XiniValueKind.MAP, value);
    }

    /**
     * Creates an unresolved declared type, returning a shared built-in when the spelling is built in.
     *
     * <p>{@code List} and {@code Map} name the types that a file declares under these names. They are equal to no
     * result of {@link #listOf(XiniType)} and {@link #mapOf(XiniType)}.
     *
     * @param name a built-in spelling or another NFC script identifier
     * @return the built-in or a new named type
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is not a permitted type name
     */
    @NotNull
    @Contract(pure = true)
    public static XiniType named(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        final XiniType builtIn = builtIn(name);
        if (builtIn != null) {
            return builtIn;
        }
        if (!isTypeName(name)) {
            throw new IllegalArgumentException(preview(name) + " is not a type name");
        }
        return new XiniType(NAMED, XiniValueKind.TYPED, name, false, null, null, List.of(), List.of(), null, null, 0);
    }

    /**
     * Creates a quantity type over a sized integer type.
     *
     * @param name a non-built-in NFC script identifier other than {@code List} or {@code Map}
     * @param baseType one of the eight non-optional sized integer types
     * @param units units in the order written; exactly one has factor one
     * @return a new quantity type retaining unit order
     * @throws NullPointerException if an argument or unit is {@code null}
     * @throws IllegalArgumentException if the name, base type, unit names or factors violate the quantity contract
     */
    @NotNull
    @Contract(value = "null, _, _ -> fail; _, null, _ -> fail; _, _, null -> fail; _, _, _ -> new", pure = true)
    public static XiniType quantity(@NotNull final String name, @NotNull final XiniType baseType,
                                    @NotNull final List<XiniUnit> units) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(baseType, "baseType");
        Objects.requireNonNull(units, "units");
        if (!isTypeName(name) || builtIn(name) != null || "List".equals(name) || "Map".equals(name)) {
            throw new IllegalArgumentException(preview(name) + " cannot name a quantity type");
        }
        if (!isSizedInteger(baseType)) {
            throw new IllegalArgumentException("the base type of a quantity type must be a sized integer type, got "
                    + preview(baseType.name()));
        }
        final List<XiniUnit> copied = new ArrayList<>(units.size());
        int copiedIndex = 0;
        for (final XiniUnit unit : units) {
            copied.add(Objects.requireNonNull(unit, "units[" + copiedIndex + "]"));
            copiedIndex++;
        }
        final List<XiniUnit> immutable = List.copyOf(copied);
        final Map<String, String> exactNames = new HashMap<>();
        final Map<String, String> foldedNames = new HashMap<>();
        for (final XiniUnit unit : immutable) {
            final String previousExact = exactNames.putIfAbsent(unit.name(), unit.name());
            if (previousExact != null) {
                throw new IllegalArgumentException("unit " + preview(unit.name()) + " is listed twice");
            }
            final String folded = unit.name().toLowerCase(Locale.ROOT);
            final String previousFolded = foldedNames.putIfAbsent(folded, unit.name());
            if (previousFolded != null) {
                throw new IllegalArgumentException("units " + preview(previousFolded) + " and " + preview(unit.name())
                        + " differ only by case");
            }
        }
        final Map<BigInteger, String> factors = new HashMap<>();
        int baseCount = 0;
        for (final XiniUnit unit : immutable) {
            final String previous = factors.putIfAbsent(unit.factor(), unit.name());
            if (previous != null) {
                throw new IllegalArgumentException("units " + preview(previous) + " and " + preview(unit.name())
                        + " have the same factor");
            }
            if (unit.isBase()) {
                baseCount++;
            }
        }
        if (baseCount != 1) {
            throw new IllegalArgumentException("a quantity type needs exactly one unit with the factor 1");
        }
        final BigInteger maximum = Objects.requireNonNull(baseType.maxValue, "baseType.maxValue");
        for (final XiniUnit unit : immutable) {
            if (unit.factor().compareTo(maximum) > 0) {
                throw new IllegalArgumentException("factor " + preview(unit.factor().toString()) + " of unit "
                        + preview(unit.name()) + " is out of range for " + preview(baseType.name()));
            }
        }
        final List<XiniUnit> sorted = new ArrayList<>(immutable);
        sorted.sort(Comparator.comparing(XiniUnit::factor).reversed());
        return new XiniType(QUANTITY, XiniValueKind.QUANTITY, name, false, null, baseType, immutable,
                List.copyOf(sorted), null, null, 0);
    }

    /**
     * Returns an equal type that permits absence.
     *
     * @return this instance when already optional, otherwise a new optional type
     */
    @NotNull
    @Contract(pure = true)
    public XiniType optional() {
        if (this.optional) {
            return this;
        }
        return copyWithOptional(true);
    }

    /**
     * Returns an equal type that does not permit absence.
     *
     * @return this instance when already non-optional, otherwise a new non-optional type
     */
    @NotNull
    @Contract(pure = true)
    public XiniType nonOptional() {
        if (!this.optional) {
            return this;
        }
        return copyWithOptional(false);
    }

    /**
     * Reports whether absence is permitted.
     *
     * @return the optional flag
     */
    @Contract(pure = true)
    public boolean isOptional() {
        return this.optional;
    }

    /**
     * Returns the element type of a list, independent of the list's optional flag.
     *
     * @return the element type, or {@code null} for a non-list
     */
    @Nullable
    @Contract(pure = true)
    public XiniType elementType() {
        return this.form == LIST ? this.argument : null;
    }

    /**
     * Returns the value type of a map, independent of the map's optional flag.
     *
     * @return the value type, or {@code null} for a non-map
     */
    @Nullable
    @Contract(pure = true)
    public XiniType valueType() {
        return this.form == MAP ? this.argument : null;
    }

    /**
     * Returns the sized integer type beneath a quantity.
     *
     * @return the quantity base type, or {@code null} for another form
     */
    @Nullable
    @Contract(pure = true)
    public XiniType baseType() {
        return this.baseType;
    }

    /**
     * Returns quantity units in the order supplied to the factory.
     *
     * @return an immutable ordered list, empty for a non-quantity
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<XiniUnit> units() {
        return this.units;
    }

    /**
     * Finds a quantity unit by its case-exact name.
     *
     * <p>The operation is linear in the number of units.
     *
     * @param name the exact unit name
     * @return the matching unit, or {@code null} for an unknown name or non-quantity type
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public XiniUnit findUnit(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        for (final XiniUnit unit : this.units) {
            if (unit.name().equals(name)) {
                return unit;
            }
        }
        return null;
    }

    /**
     * Returns the inclusive lower bound of a sized integer type.
     *
     * @return the lower bound, or {@code null} for every other type
     */
    @Nullable
    @Contract(pure = true)
    public BigInteger minValue() {
        return this.minValue;
    }

    /**
     * Returns the inclusive upper bound of a sized integer type.
     *
     * @return the upper bound, or {@code null} for every other type
     */
    @Nullable
    @Contract(pure = true)
    public BigInteger maxValue() {
        return this.maxValue;
    }

    /**
     * Returns the diagnostic spelling, including a trailing optional marker where applicable.
     *
     * @return the canonical diagnostic name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        if (this.optional) {
            return this.baseName + "?";
        }
        return this.baseName;
    }

    /**
     * Returns the category of values represented by the type.
     *
     * @return the category, unchanged by optionality
     */
    @NotNull
    @Contract(pure = true)
    public XiniValueKind kind() {
        return this.kind;
    }

    /**
     * Compares structural type shape iteratively.
     *
     * @param other the value to compare
     * @return {@code true} for an equal type shape
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof XiniType that)) {
            return false;
        }
        XiniType left = this;
        XiniType right = that;
        while (left != null && right != null) {
            if (left.hash != right.hash || left.form != right.form || left.optional != right.optional
                    || !left.baseName.equals(right.baseName)) {
                return false;
            }
            if (left.form == QUANTITY && (!Objects.equals(left.baseType, right.baseType)
                    || !left.sortedUnits.equals(right.sortedUnits))) {
                return false;
            }
            left = left.argument;
            right = right.argument;
        }
        return left == null && right == null;
    }

    /**
     * Returns the cached deterministic structural hash.
     *
     * @return the structural hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns the diagnostic type name.
     *
     * @return {@link #name()}
     */
    @NotNull
    @Override
    public String toString() {
        return name();
    }

    /**
     * Reports whether text is an NFC script identifier accepted for a declared type.
     *
     * @param text the text to inspect
     * @return {@code true} for a non-underscore script identifier in NFC
     */
    static boolean isTypeName(@NotNull final String text) {
        if (text.isEmpty() || "_".equals(text) || !Normalizer.isNormalized(text, Normalizer.Form.NFC)) {
            return false;
        }
        int index = 0;
        int codePoint = text.codePointAt(index);
        if (isUnpairedAt(text, index, codePoint)
                || !(codePoint == '_' || CharClass.UNICODE_ID_START.contains(codePoint))) {
            return false;
        }
        index += Character.charCount(codePoint);
        while (index < text.length()) {
            codePoint = text.codePointAt(index);
            if (isUnpairedAt(text, index, codePoint) || !CharClass.UNICODE_ID_CONTINUE.contains(codePoint)) {
                return false;
            }
            index += Character.charCount(codePoint);
        }
        return true;
    }

    /**
     * Creates one scalar representation.
     *
     * @param name canonical diagnostic name
     * @param kind value category
     * @param minimum inclusive integer lower bound
     * @param maximum inclusive integer upper bound
     * @return the scalar type
     */
    @NotNull
    private static XiniType scalar(@NotNull final String name, @NotNull final XiniValueKind kind,
                                   @Nullable final BigInteger minimum, @Nullable final BigInteger maximum) {
        return new XiniType(SCALAR, kind, name, false, null, null, List.of(), List.of(), minimum, maximum, 0);
    }

    /**
     * Creates a bounded list or map representation.
     *
     * @param form list or map representation tag
     * @param kind list or map value category
     * @param argument element or value type
     * @return a new composite type
     * @throws IllegalArgumentException if the result exceeds the nesting limit
     */
    @NotNull
    private static XiniType composite(final int form, @NotNull final XiniValueKind kind,
                                      @NotNull final XiniType argument) {
        final int depth = argument.depth + 1;
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("a type nests at most 512 levels");
        }
        final String name = form == LIST ? "List<" + argument.name() + ">"
                : "Map<string, " + argument.name() + ">";
        return new XiniType(form, kind, name, false, argument, null, List.of(), List.of(), null, null, depth);
    }

    /**
     * Copies all structural state while replacing optionality.
     *
     * @param optional whether the result permits absence
     * @return a new type with the requested optionality
     */
    @NotNull
    private XiniType copyWithOptional(final boolean optional) {
        return new XiniType(this.form, this.kind, this.baseName, optional, this.argument, this.baseType, this.units,
                this.sortedUnits, this.minValue, this.maxValue, this.depth);
    }

    /**
     * Reports whether a type is one of the eight non-optional bounded integers.
     *
     * @param type the type to inspect
     * @return {@code true} for a sized integer
     */
    private static boolean isSizedInteger(@NotNull final XiniType type) {
        return !type.optional && type.form == SCALAR && type.kind == XiniValueKind.INTEGER
                && type.minValue != null && type.maxValue != null;
    }

    /**
     * Calculates the minimum of a signed integer width.
     *
     * @param bits the width
     * @return the inclusive lower bound
     */
    @NotNull
    private static BigInteger signedMin(final int bits) {
        return BigInteger.ONE.shiftLeft(bits - 1).negate();
    }

    /**
     * Calculates the maximum of a signed integer width.
     *
     * @param bits the width
     * @return the inclusive upper bound
     */
    @NotNull
    private static BigInteger signedMax(final int bits) {
        return BigInteger.ONE.shiftLeft(bits - 1).subtract(BigInteger.ONE);
    }

    /**
     * Calculates the maximum of an unsigned integer width.
     *
     * @param bits the width
     * @return the inclusive upper bound
     */
    @NotNull
    private static BigInteger unsignedMax(final int bits) {
        return BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE);
    }

    /**
     * Reports whether a surrogate at an offset is unpaired.
     *
     * @param text the complete text
     * @param index the current UTF-16 offset
     * @param codePoint the decoded code point
     * @return {@code true} for an unpaired surrogate
     */
    private static boolean isUnpairedAt(@NotNull final String text, final int index, final int codePoint) {
        return Character.isSurrogate(text.charAt(index)) && Character.charCount(codePoint) == 1;
    }

    /**
     * Produces a bounded error rendering without splitting a surrogate pair.
     *
     * @param text the text to abbreviate
     * @return at most 64 UTF-16 units, followed by an ellipsis when abbreviated
     */
    @NotNull
    private static String preview(@NotNull final String text) {
        if (text.length() <= 64) {
            return text;
        }
        int end = 64;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /**
     * Adds one field hash to the deterministic fold.
     *
     * @param hash the accumulated hash
     * @param value the field hash
     * @return the mixed value
     */
    private static int mix(final int hash, final int value) {
        return (hash ^ value) * HASH_MULTIPLIER;
    }

    /**
     * Avalanches the deterministic fold.
     *
     * @param hash the accumulated hash
     * @return the final hash
     */
    private static int finish(final int hash) {
        return hash ^ (hash >>> 15);
    }
}
