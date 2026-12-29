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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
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
import java.time.Period;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Represents one immutable typed value in the XINI data model.
 *
 * <p>Every data value retains its exact source spelling when one exists. The string view returned by {@link #text()}
 * uses that spelling, except that text values return their decoded content and masked values always return
 * {@link #MASK}. Values built through the static factories have no source spelling and are not adaptable.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=valueBasics :
 * final XiniValue integer = XiniValue.of(8080);
 * final XiniValue text = XiniValue.of("demo");
 * final XiniValue list = XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2)));
 * return List.of(integer.kind(), text.type(), list.text(), list.toJava());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Value set</h2>
 * The permitted subtypes are the value carriers of this version. A later minor release may add permitted subtypes, so
 * a {@code switch} over a value keeps a {@code default} branch.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=valueSwitch :
 * return switch (value) {
 *     case XiniValue.Bool(final boolean item, final String source) -> Boolean.toString(item);
 *     case XiniValue.Int(final BigInteger item, final XiniType type,
 *                        final boolean adaptable, final String source) -> item.toString();
 *     case XiniValue.Real item -> item.text();
 *     case XiniValue.Decimal item -> item.text();
 *     case XiniValue.Text item -> item.value();
 *     case XiniValue.DurationValue item -> item.text();
 *     case XiniValue.PeriodValue item -> item.text();
 *     case XiniValue.Size item -> item.text();
 *     case XiniValue.Quantity item -> item.text();
 *     case XiniValue.Temporal item -> item.text();
 *     case XiniValue.ListValue item -> item.text();
 *     case XiniValue.MapValue item -> item.text();
 *     case XiniValue.Struct item -> item.text();
 *     case XiniValue.Typed item -> item.value();
 *     case XiniValue.Script item -> item.text();
 *     case XiniValue.Secret item -> item.text();
 *     default -> value.text();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Display</h2>
 * {@link Object#toString()} of every value is the text the value would have in a XINI file: {@code 50},
 * {@code "a"}, {@code [1, 2]}, {@code {a = 1}}, {@code 5s}, {@code 64MiB}, {@code 2026-12-17}. A value read from a
 * file shows its source spelling. A masked value is {@code ***}. A script never shows its
 * source, because the script of a {@code secret} key is itself secret: it is
 * {@code ${ <n characters at file:line:column> }}. The text is cut after 256 UTF-16 units and then ends with
 * {@code ...}. The form is meant for people and logs; {@link #text()}, {@link #toJava()} and the record accessors are
 * the views to compute with.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=valueDisplay :
 * final XiniValue list = XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2)));
 * final XiniValue script = new XiniValue.Script(ScriptText.of(" self.base * 2 ", "app.xini", 4, 12));
 * final XiniValue secret = XiniValue.secret(XiniValue.of("hunter2"));
 * return List.of(XiniValue.of(50).toString(), list.toString(), secret.toString(), script.toString());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Source text and equality</h2>
 * Equality is structural and includes source text: two numeric values with the same number but different spellings are
 * distinct because an unchanged save writes those spellings differently. Composite equality, literal rendering and
 * Java conversion are iterative and linear in the number of held values.
 *
 * <h2>Secrets</h2>
 * A {@link Secret} exposes {@code ***} through every untyped or rendering view and has no public method that returns
 * its payload. An application reads the clear value through the typed getters and binding of the configuration API.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=maskedValue :
 * final XiniValue.Secret secret = XiniValue.secret(XiniValue.of("hunter2"));
 * return List.of(secret.toString(), secret.text(), secret.type().name());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Limits and thread safety</h2>
 * Values nest at most {@value #MAX_DEPTH} levels. Composite constructors cache their depth and hash before publishing
 * an instance. Tree traversals are iterative and run in linear time in the expanded value tree. Every implementation is
 * immutable and thread-safe; returned collections are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniType
 */
public sealed interface XiniValue
        permits XiniValue.Bool, XiniValue.Int, XiniValue.Real, XiniValue.Decimal, XiniValue.Text,
                XiniValue.DurationValue, XiniValue.PeriodValue, XiniValue.Size, XiniValue.Quantity,
                XiniValue.Temporal, XiniValue.ListValue, XiniValue.MapValue, XiniValue.Struct,
                XiniValue.Typed, XiniValue.Script, XiniValue.Secret {

    /**
     * The maximum nesting depth of composite values, equal to
     * {@link de.splatgames.aether.xini.syntax.SyntaxLimits#MAX_NESTING_CEILING}.
     */
    int MAX_DEPTH = 512;


    /**
     * The fixed representation of every masked value.
     */
    @NotNull
    String MASK = "***";

    /**
     * Creates a boolean value without source text.
     *
     * @param value the boolean
     * @return a non-adaptable boolean value
     */
    @NotNull
    @Contract(pure = true)
    static Bool of(final boolean value) {
        return new Bool(value, null);
    }

    /**
     * Creates a signed 32-bit integer value without source text.
     *
     * <p>A Java {@code char} argument widens to this overload and becomes its numeric code point value. Use
     * {@link #ofChar(int)} to create a XINI {@code char} value.
     *
     * @param value the integer
     * @return a non-adaptable value of type {@link XiniType#INT}
     */
    @NotNull
    @Contract(pure = true)
    static Int of(final int value) {
        return new Int(BigInteger.valueOf(value), XiniType.INT, false, null);
    }

    /**
     * Creates a signed 64-bit integer value without source text.
     *
     * @param value the integer
     * @return a non-adaptable value of type {@link XiniType#LONG}
     */
    @NotNull
    @Contract(pure = true)
    static Int of(final long value) {
        return new Int(BigInteger.valueOf(value), XiniType.LONG, false, null);
    }

    /**
     * Creates an unbounded integer value without source text.
     *
     * @param value the exact integer
     * @return a non-adaptable value of type {@link XiniType#BIGINT}
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    static Int of(@NotNull final BigInteger value) {
        return new Int(Objects.requireNonNull(value, "value"), XiniType.BIGINT, false, null);
    }

    /**
     * Creates a 32-bit binary floating-point value without source text.
     *
     * @param value the floating-point value
     * @return a non-adaptable value of type {@link XiniType#FLOAT}
     */
    @NotNull
    @Contract(pure = true)
    static Real of(final float value) {
        return new Real(value, XiniType.FLOAT, false, null);
    }

    /**
     * Creates a 64-bit binary floating-point value without source text.
     *
     * @param value the floating-point value
     * @return a non-adaptable value of type {@link XiniType#DOUBLE}
     */
    @NotNull
    @Contract(pure = true)
    static Real of(final double value) {
        return new Real(value, XiniType.DOUBLE, false, null);
    }

    /**
     * Creates an arbitrary-precision decimal value without source text.
     *
     * @param value the decimal, whose scale remains part of equality
     * @return a non-adaptable decimal value
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    static Decimal of(@NotNull final BigDecimal value) {
        return new Decimal(value, null);
    }

    /**
     * Creates a string value without source text.
     *
     * @param value well-formed Unicode scalar text
     * @return a non-adaptable string value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the text contains an unpaired surrogate
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    static Text of(@NotNull final String value) {
        return new Text(value, XiniType.STRING, null);
    }

    /**
     * Creates one XINI character from a Unicode scalar value.
     *
     * @param codePoint the Unicode scalar value
     * @return a non-adaptable character value
     * @throws IllegalArgumentException if the value is outside Unicode or is a surrogate
     */
    @NotNull
    @Contract(pure = true)
    static Text ofChar(final int codePoint) {
        if (!Character.isValidCodePoint(codePoint) || (codePoint >= Character.MIN_SURROGATE
                && codePoint <= Character.MAX_SURROGATE)) {
            throw new IllegalArgumentException("codePoint is not a Unicode scalar value: " + codePoint);
        }
        return new Text(Character.toString(codePoint), XiniType.CHAR, null);
    }

    /**
     * Creates a nanosecond duration value without source text.
     *
     * @param value a duration whose total nanoseconds fit in a signed {@code long}
     * @return a non-adaptable duration value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the total nanoseconds are outside the duration range
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    static DurationValue of(@NotNull final Duration value) {
        return new DurationValue(value, null);
    }

    /**
     * Creates a calendar period with one consistent sign and no source text.
     *
     * @param value the period
     * @return a non-adaptable period value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if positive and negative components are mixed
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    static PeriodValue of(@NotNull final Period value) {
        return new PeriodValue(value, null);
    }

    /**
     * Creates a non-negative byte size without source text.
     *
     * @param bytes the byte count
     * @return a non-adaptable size value
     * @throws IllegalArgumentException if {@code bytes} is negative
     */
    @NotNull
    @Contract(pure = true)
    static Size ofSize(final long bytes) {
        return new Size(BigInteger.valueOf(bytes), null);
    }

    /**
     * Wraps an exact quantity without source text.
     *
     * @param value the quantity
     * @return a non-adaptable quantity value
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    static Quantity of(@NotNull final XiniQuantity value) {
        return new Quantity(value, null);
    }

    /**
     * Creates a supported date or time value without source text.
     *
     * @param value exactly a {@link LocalDate}, {@link LocalTime}, {@link LocalDateTime} or {@link OffsetDateTime}
     * @return a non-adaptable temporal value with the matching type
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the carrier or one of its fields cannot be written as a XINI literal
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    static Temporal of(@NotNull final TemporalAccessor value) {
        Objects.requireNonNull(value, "value");
        final XiniType type;
        if (value.getClass() == LocalDate.class) {
            type = XiniType.DATE;
        } else if (value.getClass() == LocalTime.class) {
            type = XiniType.TIME;
        } else if (value.getClass() == LocalDateTime.class) {
            type = XiniType.DATETIME;
        } else if (value.getClass() == OffsetDateTime.class) {
            type = XiniType.OFFSET_DATETIME;
        } else {
            throw new IllegalArgumentException("unsupported temporal carrier " + value.getClass().getName());
        }
        return new Temporal(value, type, null);
    }

    /**
     * Infers and creates a homogeneous list value without source text.
     *
     * <p>An empty list has type {@code List<string>}.
     *
     * @param elements the elements in order
     * @return a copied immutable list value
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if element types differ, a forbidden special value occurs or nesting is too deep
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    static ListValue of(@NotNull final List<? extends XiniValue> elements) {
        Objects.requireNonNull(elements, "elements");
        final XiniType elementType = elements.isEmpty() ? XiniType.STRING
                : Objects.requireNonNull(elements.getFirst(), "elements[0]").type();
        return new ListValue(elements, XiniType.listOf(elementType), null);
    }

    /**
     * Infers and creates an insertion-ordered homogeneous map value without source text.
     *
     * <p>An empty map has type {@code Map<string, string>}.
     *
     * @param entries the entries in observable order
     * @return a copied immutable map value
     * @throws NullPointerException if the map, a key or a value is {@code null}
     * @throws IllegalArgumentException if value types differ, text is malformed, a forbidden special value occurs or
     *                                  nesting is too deep
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    static MapValue of(@NotNull final Map<String, ? extends XiniValue> entries) {
        Objects.requireNonNull(entries, "entries");
        final XiniType valueType = entries.isEmpty() ? XiniType.STRING
                : Objects.requireNonNull(entries.values().iterator().next(), "entries[0]").type();
        return new MapValue(entries, XiniType.mapOf(valueType), null);
    }

    /**
     * Masks a value, preserving an existing mask instance.
     *
     * @param value the payload to mask
     * @return {@code value} itself when already masked, otherwise a new mask
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static Secret secret(@NotNull final XiniValue value) {
        Objects.requireNonNull(value, "value");
        if (value instanceof Secret secret) {
            return secret;
        }
        return new Secret(value);
    }

    /**
     * Returns the closed value category used for exhaustive dispatch.
     *
     * @return the category fixed by the implementing carrier
     */
    @NotNull
    XiniValueKind kind();

    /**
     * Returns the non-optional XINI type represented by the value.
     *
     * @return the immutable type
     */
    @NotNull
    XiniType type();

    /**
     * Reports whether an unsuffixed numeric literal may adapt to a declared numeric type.
     *
     * @return the retained adaptability flag for integer and real values, otherwise {@code false}
     */
    boolean isAdaptable();

    /**
     * Returns the exact source spelling when the value came from source.
     *
     * @return the unnormalized spelling, or {@code null} for values built or computed in memory
     */
    @Nullable
    String sourceText();

    /**
     * Returns the string view, preserving source spelling except for decoded text and masked values.
     *
     * <p>Composite values without source text are rendered iteratively in time linear in their contents.
     *
     * @return the non-null string view; {@code ***} for a masked value
     */
    @NotNull
    String text();

    /**
     * Returns the closest immutable Java representation without unmasking a secret.
     *
     * <p>Composite conversion is iterative and linear in the held value count. Struct, typed, script and secret values
     * return themselves.
     *
     * @return the Java carrier, never {@code null}
     */
    @NotNull
    Object toJava();

    /**
     * Stores a boolean and optional exact source spelling.
     *
     * @param value the boolean
     * @param sourceText exact source spelling, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Bool(boolean value, @Nullable String sourceText) implements XiniValue {
        /**
         * Returns the boolean category.
         * @return {@link XiniValueKind#BOOLEAN}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.BOOLEAN;
        }
        /**
         * Returns the built-in boolean type.
         * @return {@link XiniType#BOOLEAN}
         */
        @NotNull
        @Override
        public XiniType type() {
            return XiniType.BOOLEAN;
        }
        /**
         * Reports that booleans do not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Returns source spelling or canonical boolean text.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            return this.sourceText != null ? this.sourceText : Boolean.toString(this.value);
        }
        /**
         * Boxes the boolean.
         * @return a {@link Boolean}
         */
        @NotNull
        @Override
        public Object toJava() {
            return this.value;
        }
        /**
         * Returns the bounded XINI literal of this value.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
    }

    /**
     * Stores an exact integer, its concrete integer type, adaptability and optional source spelling.
     *
     * @param value the exact integer
     * @param type a non-optional integer type
     * @param isAdaptable whether an unsuffixed literal may adapt
     * @param sourceText exact source spelling, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Int(@NotNull BigInteger value, @NotNull XiniType type, boolean isAdaptable,
               @Nullable String sourceText) implements XiniValue {
        /**
         * Validates the type and its inclusive bounds.
         * @throws NullPointerException for null components
         * @throws IllegalArgumentException for a non-integer, optional or out-of-range value
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Int {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(type, "type");
            requireType(type, XiniValueKind.INTEGER, "integer");
            final BigInteger minimum = type.minValue();
            final BigInteger maximum = type.maxValue();
            if (minimum != null && (value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0)) {
                throw new IllegalArgumentException(preview(value.toString()) + " is out of range for "
                        + preview(type.name()));
            }
        }
        /**
         * Returns the integer category.
         * @return {@link XiniValueKind#INTEGER}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.INTEGER;
        }
        /**
         * Returns source spelling or signed decimal text.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            return this.sourceText != null ? this.sourceText : this.value.toString();
        }
        /**
         * Returns the narrowest carrier prescribed for the concrete integer type.
         * @return an Integer, Long or BigInteger
         */
        @NotNull
        @Override
        public Object toJava() {
            final BigInteger minimum = this.type.minValue();
            final BigInteger maximum = this.type.maxValue();
            if (minimum != null && minimum.compareTo(BigInteger.valueOf(Integer.MIN_VALUE)) >= 0
                    && maximum.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) <= 0) {
                return this.value.intValueExact();
            }
            if (this.type.equals(XiniType.LONG) || (minimum != null && BigInteger.ZERO.equals(minimum)
                    && maximum.equals(BigInteger.ONE.shiftLeft(32).subtract(BigInteger.ONE)))) {
                return this.value.longValueExact();
            }
            return this.value;
        }
        /**
         * Returns the bounded XINI literal of this value.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
    }

    /**
     * Stores a binary floating-point value, concrete width, adaptability and optional source spelling.
     *
     * @param value the value represented as a Java {@code double}
     * @param type exactly {@link XiniType#FLOAT} or {@link XiniType#DOUBLE}
     * @param isAdaptable whether an unsuffixed literal may adapt
     * @param sourceText exact source spelling, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Real(double value, @NotNull XiniType type, boolean isAdaptable,
                @Nullable String sourceText) implements XiniValue {
        /**
         * Validates the concrete floating-point width.
         * @throws NullPointerException when {@code type} is null
         * @throws IllegalArgumentException for another type or an inexact finite float
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Real {
            Objects.requireNonNull(type, "type");
            if (!type.equals(XiniType.FLOAT) && !type.equals(XiniType.DOUBLE)) {
                throw new IllegalArgumentException("real type must be float or double, got " + type.name());
            }
            if (type.equals(XiniType.FLOAT) && !Double.isNaN(value) && (double) (float) value != value) {
                throw new IllegalArgumentException(value + " is not exactly representable as float");
            }
        }
        /**
         * Returns the floating-point category.
         * @return {@link XiniValueKind#FLOAT}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.FLOAT;
        }
        /**
         * Returns source spelling or a canonical Java-compatible literal.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            if (this.sourceText != null) {
                return this.sourceText;
            }
            if (Double.isNaN(this.value)) {
                return "NaN";
            }
            if (this.value == Double.POSITIVE_INFINITY) {
                return "Infinity";
            }
            if (this.value == Double.NEGATIVE_INFINITY) {
                return "-Infinity";
            }
            return this.type.equals(XiniType.FLOAT) ? Float.toString((float) this.value) : Double.toString(this.value);
        }
        /**
         * Boxes at the declared width.
         * @return a Float or Double
         */
        @NotNull
        @Override
        public Object toJava() {
            if (this.type.equals(XiniType.FLOAT)) {
                return Float.valueOf((float) this.value);
            }
            return Double.valueOf(this.value);
        }
        /**
         * Returns the bounded XINI literal of this value.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
    }

    /**
     * Stores an arbitrary-precision decimal and optional source spelling.
     *
     * @param value the decimal whose scale is significant
     * @param sourceText exact source spelling, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Decimal(@NotNull BigDecimal value, @Nullable String sourceText) implements XiniValue {
        /**
         * Rejects a null decimal.
         * @throws NullPointerException when {@code value} is null
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Decimal {
            Objects.requireNonNull(value, "value");
        }
        /**
         * Returns the decimal category.
         * @return {@link XiniValueKind#DECIMAL}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.DECIMAL;
        }
        /**
         * Returns the built-in decimal type.
         * @return {@link XiniType#DECIMAL}
         */
        @NotNull
        @Override
        public XiniType type() {
            return XiniType.DECIMAL;
        }
        /**
         * Reports that decimals do not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Returns source spelling or scale-preserving decimal text.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            return this.sourceText != null ? this.sourceText : this.value.toString();
        }
        /**
         * Returns the immutable decimal.
         * @return the BigDecimal
         */
        @NotNull
        @Override
        public Object toJava() {
            return this.value;
        }
        /**
         * Returns the bounded XINI literal of this value.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
    }

    /**
     * Stores decoded string or character text and optional source spelling.
     *
     * @param value well-formed decoded text
     * @param type exactly {@link XiniType#STRING} or {@link XiniType#CHAR}
     * @param sourceText exact source spelling, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Text(@NotNull String value, @NotNull XiniType type, @Nullable String sourceText) implements XiniValue {
        /**
         * Validates scalar text and character length.
         * @throws NullPointerException for null required components
         * @throws IllegalArgumentException for another type, malformed text or character text of another length
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Text {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(type, "type");
            if (!type.equals(XiniType.STRING) && !type.equals(XiniType.CHAR)) {
                throw new IllegalArgumentException("text type must be string or char, got " + type.name());
            }
            requireWellFormed(value, "value");
            if (type.equals(XiniType.CHAR) && value.codePointCount(0, value.length()) != 1) {
                throw new IllegalArgumentException("char needs exactly one character");
            }
        }
        /**
         * Returns the text category.
         * @return {@link XiniValueKind#TEXT}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.TEXT;
        }
        /**
         * Reports that text does not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Returns decoded text rather than quoted source spelling.
         * @return the decoded value
         */
        @NotNull
        @Override
        public String text() {
            return this.value;
        }
        /**
         * Returns decoded text.
         * @return the String
         */
        @NotNull
        @Override
        public Object toJava() {
            return this.value;
        }
        /**
         * Returns the bounded XINI literal of this value, quoted and escaped.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
    }

    /**
     * Stores a duration whose total nanoseconds fit a signed 64-bit count.
     *
     * @param value the duration
     * @param sourceText exact source spelling, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record DurationValue(@NotNull Duration value, @Nullable String sourceText) implements XiniValue {
        /**
         * Validates the signed 64-bit nanosecond range.
         * @throws NullPointerException when {@code value} is null
         * @throws IllegalArgumentException when total nanoseconds are out of range
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DurationValue {
            Objects.requireNonNull(value, "value");
            final BigInteger nanos = durationNanos(value);
            if (nanos.compareTo(BigInteger.valueOf(Long.MIN_VALUE)) < 0
                    || nanos.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0) {
                throw new IllegalArgumentException("duration is out of signed 64-bit nanosecond range");
            }
        }
        /**
         * Returns the duration category.
         * @return {@link XiniValueKind#DURATION}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.DURATION;
        }
        /**
         * Returns the built-in duration type.
         * @return {@link XiniType#DURATION}
         */
        @NotNull
        @Override
        public XiniType type() {
            return XiniType.DURATION;
        }
        /**
         * Reports that durations do not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Returns source spelling or the largest exact duration unit.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            return this.sourceText != null ? this.sourceText : UnitTable.DURATION.print(durationNanos(this.value));
        }
        /**
         * Returns the Duration.
         * @return the duration
         */
        @NotNull
        @Override
        public Object toJava() {
            return this.value;
        }
        /**
         * Returns the bounded XINI literal of this value.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
    }

    /**
     * Stores a calendar period with one consistent sign.
     *
     * @param value the period
     * @param sourceText exact source spelling, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record PeriodValue(@NotNull Period value, @Nullable String sourceText) implements XiniValue {
        /**
         * Validates that non-zero components have one sign.
         * @throws NullPointerException when {@code value} is null
         * @throws IllegalArgumentException when positive and negative components are mixed
         */
        @SuppressWarnings("RequireJavadocComplete")
        public PeriodValue {
            Objects.requireNonNull(value, "value");
            final boolean positive = value.getYears() > 0 || value.getMonths() > 0 || value.getDays() > 0;
            final boolean negative = value.getYears() < 0 || value.getMonths() < 0 || value.getDays() < 0;
            if (positive && negative) {
                throw new IllegalArgumentException("period components must have one sign");
            }
        }
        /**
         * Returns the period category.
         * @return {@link XiniValueKind#PERIOD}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.PERIOD;
        }
        /**
         * Returns the built-in period type.
         * @return {@link XiniType#PERIOD}
         */
        @NotNull
        @Override
        public XiniType type() {
            return XiniType.PERIOD;
        }
        /**
         * Reports that periods do not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Returns source spelling or a one-sign ISO-like period literal.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            if (this.sourceText != null) {
                return this.sourceText;
            }
            if (this.value.isZero()) {
                return "P0D";
            }
            final boolean negative = this.value.getYears() < 0 || this.value.getMonths() < 0
                    || this.value.getDays() < 0;
            final StringBuilder result = new StringBuilder();
            if (negative) {
                result.append('-');
            }
            result.append('P');
            appendPeriodPart(result, this.value.getYears(), 'Y');
            appendPeriodPart(result, this.value.getMonths(), 'M');
            appendPeriodPart(result, this.value.getDays(), 'D');
            return result.toString();
        }
        /**
         * Returns the Period.
         * @return the period
         */
        @NotNull
        @Override
        public Object toJava() {
            return this.value;
        }
        /**
         * Returns the bounded XINI literal of this value.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
    }

    /**
     * Stores a non-negative byte count in the signed 64-bit range.
     *
     * @param bytes the byte count
     * @param sourceText exact source spelling, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Size(@NotNull BigInteger bytes, @Nullable String sourceText) implements XiniValue {
        /**
         * Validates the byte range.
         * @throws NullPointerException when {@code bytes} is null
         * @throws IllegalArgumentException when bytes are negative or exceed Long.MAX_VALUE
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Size {
            Objects.requireNonNull(bytes, "bytes");
            if (bytes.signum() < 0 || bytes.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0) {
                throw new IllegalArgumentException(preview(bytes.toString()) + " is out of range for size");
            }
        }
        /**
         * Returns the size category.
         * @return {@link XiniValueKind#SIZE}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.SIZE;
        }
        /**
         * Returns the built-in size type.
         * @return {@link XiniType#SIZE}
         */
        @NotNull
        @Override
        public XiniType type() {
            return XiniType.SIZE;
        }
        /**
         * Reports that sizes do not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Returns source spelling or the largest exact size unit.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            return this.sourceText != null ? this.sourceText : UnitTable.SIZE.print(this.bytes);
        }
        /**
         * Returns the size as one exact amount in one unit.
         *
         * <p>The unit is chosen as {@link XiniQuantity#amount()} chooses it: the largest unit of the source spelling in
         * which the amount is readable, at least one, or below one when the spelling is, with at most three fraction
         * digits or as many as the spelling had, and otherwise the largest unit that divides the count, as
         * {@link #text()} prints a size without source spelling. {@code 10MB} is 10 {@code MB}, {@code 1.5KiB} is 1.5
         * {@code KiB}, {@code 0MB} is 0 {@code MB} and a computed 2000 bytes is 2 {@code kB}. The unit is one the
         * canonical literal of the size names, so that literal read again gives the same amount.
         *
         * @return the exact amount and the name of its unit
         * @since 0.2.0
         */
        @NotNull
        @Contract(pure = true)
        public XiniQuantity.Amount amount() {
            final int index = UnitTable.SIZE.amountIndex(this.bytes, UnitTable.writtenUnits(this.sourceText),
                    UnitTable.amountStyle(this.sourceText));
            return new XiniQuantity.Amount(UnitTable.SIZE.amount(this.bytes, index), UnitTable.SIZE.name(index));
        }
        /**
         * Returns the primitive byte count.
         * @return a boxed Long
         */
        @NotNull
        @Override
        public Object toJava() {
            return this.bytes.longValueExact();
        }
        /**
         * Returns the bounded XINI literal of this value.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
    }

    /**
     * Stores an exact named quantity and optional source spelling.
     *
     * @param value the quantity
     * @param sourceText exact source spelling, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Quantity(@NotNull XiniQuantity value, @Nullable String sourceText) implements XiniValue {
        /**
         * Rejects a null quantity and lets the quantity remember the units of its source spelling.
         * @throws NullPointerException when {@code value} is null
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Quantity {
            Objects.requireNonNull(value, "value");
            if (sourceText != null) {
                value = value.writtenAs(sourceText);
            }
        }
        /**
         * Returns the quantity category.
         * @return {@link XiniValueKind#QUANTITY}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.QUANTITY;
        }
        /**
         * Returns the named quantity type.
         * @return the quantity type
         */
        @NotNull
        @Override
        public XiniType type() {
            return this.value.type();
        }
        /**
         * Reports that quantities do not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Returns source spelling or canonical quantity text.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            return this.sourceText != null ? this.sourceText : this.value.text();
        }
        /**
         * Returns the quantity carrier.
         * @return the XiniQuantity
         */
        @NotNull
        @Override
        public Object toJava() {
            return this.value;
        }
        /**
         * Returns the bounded XINI literal of this value.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
    }

    /**
     * Stores one supported date or time carrier, its exact type and optional source spelling.
     *
     * @param value exactly LocalDate, LocalTime, LocalDateTime or OffsetDateTime
     * @param type the exactly matching built-in temporal type
     * @param sourceText exact source spelling, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Temporal(@NotNull TemporalAccessor value, @NotNull XiniType type,
                    @Nullable String sourceText) implements XiniValue {
        /**
         * Validates carrier/type pairing and literal field ranges.
         * @throws NullPointerException for null components
         * @throws IllegalArgumentException for an unsupported pair, year or offset
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Temporal {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(type, "type");
            final boolean pair = (value.getClass() == LocalDate.class && type.equals(XiniType.DATE))
                    || (value.getClass() == LocalTime.class && type.equals(XiniType.TIME))
                    || (value.getClass() == LocalDateTime.class && type.equals(XiniType.DATETIME))
                    || (value.getClass() == OffsetDateTime.class && type.equals(XiniType.OFFSET_DATETIME));
            if (!pair) {
                throw new IllegalArgumentException("temporal carrier does not match " + type.name());
            }
            final int year = switch (value) {
                case LocalDate date -> date.getYear();
                case LocalDateTime dateTime -> dateTime.getYear();
                case OffsetDateTime offsetDateTime -> offsetDateTime.getYear();
                default -> 0;
            };
            if (year < 0 || year > 9999) {
                throw new IllegalArgumentException("temporal year must be from 0000 through 9999");
            }
            if (value instanceof OffsetDateTime offsetDateTime
                    && offsetDateTime.getOffset().getTotalSeconds() % 60 != 0) {
                throw new IllegalArgumentException("temporal offset must have whole minutes");
            }
        }
        /**
         * Returns the temporal category.
         * @return {@link XiniValueKind#TEMPORAL}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.TEMPORAL;
        }
        /**
         * Reports that temporal values do not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Returns source spelling or the validated carrier text.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            return this.sourceText != null ? this.sourceText : this.value.toString();
        }
        /**
         * Returns the java.time carrier.
         * @return the temporal accessor
         */
        @NotNull
        @Override
        public Object toJava() {
            return this.value;
        }
        /**
         * Returns the bounded XINI literal of this value.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
    }

    /**
     * Stores an insertion-ordered homogeneous list with cached depth and hash.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class ListValue implements XiniValue {
        /**
         * Immutable elements in order.
         */
        @NotNull
        private final @Unmodifiable List<XiniValue> elements;
        /**
         * Non-optional list type.
         */
        @NotNull
        private final XiniType type;
        /**
         * Exact source spelling, or null.
         */
        @Nullable
        private final String sourceText;
        /**
         * Cached value-tree depth.
         */
        private final int depth;
        /**
         * Cached deterministic structural hash.
         */
        private final int hash;

        /**
         * Creates a checked homogeneous list.
         *
         * @param elements elements in order
         * @param type a non-optional list type
         * @param sourceText exact source spelling, or {@code null}
         * @throws NullPointerException if an argument or element is {@code null}
         * @throws IllegalArgumentException if the type, element types, special values or depth violate the contract
         */
        public ListValue(@NotNull final List<? extends XiniValue> elements, @NotNull final XiniType type,
                         @Nullable final String sourceText) {
            Objects.requireNonNull(elements, "elements");
            Objects.requireNonNull(type, "type");
            requireType(type, XiniValueKind.LIST, "list");
            final List<XiniValue> copied = new ArrayList<>(elements.size());
            int copiedIndex = 0;
            for (final XiniValue element : elements) {
                copied.add(Objects.requireNonNull(element, "elements[" + copiedIndex + "]"));
                copiedIndex++;
            }
            this.elements = List.copyOf(copied);
            this.type = type;
            this.sourceText = sourceText;
            final XiniType expected = Objects.requireNonNull(type.elementType(), "type.elementType").nonOptional();
            int maximumDepth = 0;
            int accumulated = mix(1, type.hashCode());
            for (int index = 0; index < this.elements.size(); index++) {
                final XiniValue element = this.elements.get(index);
                requireDataChild(element, "element " + index);
                if (!element.type().equals(expected)) {
                    throw new IllegalArgumentException("element " + index + " has the type " + element.type().name()
                            + ", expected " + expected.name());
                }
                maximumDepth = Math.max(maximumDepth, ValueTrees.depthOf(element));
                accumulated = mix(accumulated, element.hashCode());
            }
            this.depth = maximumDepth + 1;
            requireDepth(this.depth);
            accumulated = mix(accumulated, sourceText == null ? 0 : sourceText.hashCode());
            this.hash = finish(accumulated);
        }

        /**
         * Returns immutable elements in order.
         * @return the elements
         */
        @NotNull
        public @Unmodifiable List<XiniValue> elements() {
            return this.elements;
        }
        /**
         * Returns the list category.
         * @return {@link XiniValueKind#LIST}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.LIST;
        }
        /**
         * Returns the concrete list type.
         * @return the list type
         */
        @NotNull
        @Override
        public XiniType type() {
            return this.type;
        }
        /**
         * Reports that list values do not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Returns exact source spelling when present.
         * @return source text or null
         */
        @Nullable
        @Override
        public String sourceText() {
            return this.sourceText;
        }
        /**
         * Returns source spelling or an iterative canonical list literal.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            if (this.sourceText != null) {
                return this.sourceText;
            }
            final StringBuilder result = new StringBuilder();
            ValueTrees.appendLiteral(result, this);
            return result.toString();
        }
        /**
         * Converts elements iteratively to an immutable Java list.
         * @return the Java list
         */
        @NotNull
        @Override
        public Object toJava() {
            return ValueTrees.toJava(this);
        }
        /**
         * Compares ordered tree structure iteratively.
         * @param other the value to compare
         * @return structural equality
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof ListValue list && this.hash == list.hash
                    && ValueTrees.equal(this, list));
        }
        /**
         * Returns the cached structural hash.
         * @return the hash
         */
        @Override
        public int hashCode() {
            return this.hash;
        }
        /**
         * Returns the bounded XINI literal of this list.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
        /**
         * Returns the cached tree depth.
         * @return the depth
         */
        int depth() {
            return this.depth;
        }
    }

    /**
     * Stores an insertion-ordered homogeneous string-keyed map with cached depth and hash.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class MapValue implements XiniValue {
        /**
         * Immutable insertion-ordered entries.
         */
        @NotNull
        private final @Unmodifiable Map<String, XiniValue> entries;
        /**
         * Non-optional map type.
         */
        @NotNull
        private final XiniType type;
        /**
         * Exact source spelling, or null.
         */
        @Nullable
        private final String sourceText;
        /**
         * Cached value-tree depth.
         */
        private final int depth;
        /**
         * Cached deterministic structural hash.
         */
        private final int hash;

        /**
         * Creates a checked insertion-ordered map.
         *
         * @param entries entries in observable order
         * @param type a non-optional map type
         * @param sourceText exact source spelling, or {@code null}
         * @throws NullPointerException if an argument, key or value is {@code null}
         * @throws IllegalArgumentException if text, type, values, special values or depth violate the contract
         */
        public MapValue(@NotNull final Map<String, ? extends XiniValue> entries, @NotNull final XiniType type,
                        @Nullable final String sourceText) {
            Objects.requireNonNull(entries, "entries");
            Objects.requireNonNull(type, "type");
            requireType(type, XiniValueKind.MAP, "map");
            final LinkedHashMap<String, XiniValue> copied = new LinkedHashMap<>();
            int copiedIndex = 0;
            for (final Map.Entry<String, ? extends XiniValue> entry : entries.entrySet()) {
                final String key = Objects.requireNonNull(entry.getKey(), "entries key");
                final XiniValue value = Objects.requireNonNull(entry.getValue(), "entries[" + copiedIndex + "]");
                requireWellFormed(key, "map key");
                copied.put(key, value);
                copiedIndex++;
            }
            this.entries = Collections.unmodifiableMap(copied);
            this.type = type;
            this.sourceText = sourceText;
            final XiniType expected = Objects.requireNonNull(type.valueType(), "type.valueType").nonOptional();
            int maximumDepth = 0;
            int accumulated = mix(2, type.hashCode());
            int index = 0;
            for (final Map.Entry<String, XiniValue> entry : this.entries.entrySet()) {
                requireDataChild(entry.getValue(), "value of key " + index);
                if (!entry.getValue().type().equals(expected)) {
                    throw new IllegalArgumentException("value of key " + index + " has the type "
                            + entry.getValue().type().name() + ", expected " + expected.name());
                }
                maximumDepth = Math.max(maximumDepth, ValueTrees.depthOf(entry.getValue()));
                accumulated = mix(accumulated, entry.getKey().hashCode());
                accumulated = mix(accumulated, entry.getValue().hashCode());
                index++;
            }
            this.depth = maximumDepth + 1;
            requireDepth(this.depth);
            accumulated = mix(accumulated, sourceText == null ? 0 : sourceText.hashCode());
            this.hash = finish(accumulated);
        }

        /**
         * Returns immutable entries in insertion order.
         * @return the entries
         */
        @NotNull
        public @Unmodifiable Map<String, XiniValue> entries() {
            return this.entries;
        }
        /**
         * Returns the map category.
         * @return {@link XiniValueKind#MAP}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.MAP;
        }
        /**
         * Returns the concrete map type.
         * @return the map type
         */
        @NotNull
        @Override
        public XiniType type() {
            return this.type;
        }
        /**
         * Reports that map values do not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Returns exact source spelling when present.
         * @return source text or null
         */
        @Nullable
        @Override
        public String sourceText() {
            return this.sourceText;
        }
        /**
         * Returns source spelling or an iterative canonical map literal.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            if (this.sourceText != null) {
                return this.sourceText;
            }
            final StringBuilder result = new StringBuilder();
            ValueTrees.appendLiteral(result, this);
            return result.toString();
        }
        /**
         * Converts values iteratively to an immutable ordered Java map.
         * @return the Java map
         */
        @NotNull
        @Override
        public Object toJava() {
            return ValueTrees.toJava(this);
        }
        /**
         * Compares ordered tree structure iteratively.
         * @param other the value to compare
         * @return structural equality
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof MapValue map && this.hash == map.hash
                    && ValueTrees.equal(this, map));
        }
        /**
         * Returns the cached structural hash.
         * @return the hash
         */
        @Override
        public int hashCode() {
            return this.hash;
        }
        /**
         * Returns the bounded XINI literal of this map.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
        /**
         * Returns the cached tree depth.
         * @return the depth
         */
        int depth() {
            return this.depth;
        }
    }

    /**
     * Stores a named script-language variant and ordered data fields with cached depth and hash.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class Struct implements XiniValue {
        /**
         * Named non-built-in declared type.
         */
        @NotNull
        private final XiniType type;
        /**
         * Non-empty variant name.
         */
        @NotNull
        private final String variant;
        /**
         * Immutable fields in declaration order.
         */
        @NotNull
        private final @Unmodifiable List<XiniValue> fields;
        /**
         * Cached value-tree depth.
         */
        private final int depth;
        /**
         * Cached deterministic structural hash.
         */
        private final int hash;

        /**
         * Creates a checked struct or enum variant.
         *
         * @param type a non-optional named type other than path or URI
         * @param variant the non-empty well-formed variant spelling
         * @param fields fields in declaration order
         * @throws NullPointerException if an argument or field is {@code null}
         * @throws IllegalArgumentException if type, variant, special values or depth violate the contract
         */
        public Struct(@NotNull final XiniType type, @NotNull final String variant,
                      @NotNull final List<? extends XiniValue> fields) {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(variant, "variant");
            Objects.requireNonNull(fields, "fields");
            if (type.isOptional() || type.kind() != XiniValueKind.TYPED
                    || type.equals(XiniType.PATH) || type.equals(XiniType.URI)) {
                throw new IllegalArgumentException("struct type must be a non-optional named type, got " + type.name());
            }
            if (variant.isEmpty()) {
                throw new IllegalArgumentException("variant is empty");
            }
            requireWellFormed(variant, "variant");
            final List<XiniValue> copied = new ArrayList<>(fields.size());
            int copiedIndex = 0;
            for (final XiniValue field : fields) {
                copied.add(Objects.requireNonNull(field, "fields[" + copiedIndex + "]"));
                copiedIndex++;
            }
            this.type = type;
            this.variant = variant;
            this.fields = List.copyOf(copied);
            int maximumDepth = 0;
            int accumulated = mix(mix(3, type.hashCode()), variant.hashCode());
            for (int index = 0; index < this.fields.size(); index++) {
                final XiniValue field = this.fields.get(index);
                requireDataChild(field, "field " + index);
                maximumDepth = Math.max(maximumDepth, ValueTrees.depthOf(field));
                accumulated = mix(accumulated, field.hashCode());
            }
            this.depth = maximumDepth + 1;
            requireDepth(this.depth);
            this.hash = finish(mix(accumulated, 0));
        }

        /**
         * Returns the struct's named type.
         * @return the named type
         */
        @NotNull
        @Override
        public XiniType type() {
            return this.type;
        }
        /**
         * Returns the variant spelling.
         * @return the non-empty variant
         */
        @NotNull
        public String variant() {
            return this.variant;
        }
        /**
         * Returns immutable fields in declaration order.
         * @return the fields
         */
        @NotNull
        public @Unmodifiable List<XiniValue> fields() {
            return this.fields;
        }
        /**
         * Returns the struct category.
         * @return {@link XiniValueKind#STRUCT}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.STRUCT;
        }
        /**
         * Reports that structs do not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Reports that computed struct values have no source spelling.
         * @return always null
         */
        @Nullable
        @Override
        public String sourceText() {
            return null;
        }
        /**
         * Returns an iterative variant-and-fields literal.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            final StringBuilder result = new StringBuilder();
            ValueTrees.appendLiteral(result, this);
            return result.toString();
        }
        /**
         * Returns the model carrier because no plain Java carrier exists.
         * @return this value
         */
        @NotNull
        @Override
        public Object toJava() {
            return this;
        }
        /**
         * Compares ordered tree structure iteratively.
         * @param other the value to compare
         * @return structural equality
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof Struct struct && this.hash == struct.hash
                    && ValueTrees.equal(this, struct));
        }
        /**
         * Returns the cached structural hash.
         * @return the hash
         */
        @Override
        public int hashCode() {
            return this.hash;
        }
        /**
         * Returns the bounded XINI literal of this structure.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
        /**
         * Returns the cached tree depth.
         * @return the depth
         */
        int depth() {
            return this.depth;
        }
    }

    /**
     * Stores validated text of a non-optional declared type.
     *
     * @param type a non-optional typed kind
     * @param value well-formed validated text
     * @param sourceText exact source spelling, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Typed(@NotNull XiniType type, @NotNull String value,
                 @Nullable String sourceText) implements XiniValue {
        /**
         * Validates the typed carrier.
         * @throws NullPointerException for null required components
         * @throws IllegalArgumentException for another kind, optional type or malformed text
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Typed {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(value, "value");
            requireType(type, XiniValueKind.TYPED, "typed");
            requireWellFormed(value, "value");
        }
        /**
         * Returns the typed category.
         * @return {@link XiniValueKind#TYPED}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.TYPED;
        }
        /**
         * Reports that typed values do not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Returns source spelling when present, otherwise validated text.
         * @return the string view
         */
        @NotNull
        @Override
        public String text() {
            return this.sourceText != null ? this.sourceText : this.value;
        }
        /**
         * Returns the model carrier because declared types have no universal Java carrier.
         * @return this value
         */
        @NotNull
        @Override
        public Object toJava() {
            return this;
        }
        /**
         * Returns the bounded XINI literal of this value, quoted as text.
         * @return the literal
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
    }

    /**
     * Stores unevaluated script source.
     *
     * @param script the retained source and location
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Script(@NotNull ScriptText script) implements XiniValue {
        /**
         * Rejects null script text.
         * @throws NullPointerException when {@code script} is null
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Script {
            Objects.requireNonNull(script, "script");
        }
        /**
         * Returns the script category.
         * @return {@link XiniValueKind#SCRIPT}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.SCRIPT;
        }
        /**
         * Returns string as the placeholder data type.
         * @return {@link XiniType#STRING}
         */
        @NotNull
        @Override
        public XiniType type() {
            return XiniType.STRING;
        }
        /**
         * Reports that script text does not adapt.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Reports that script values do not retain a value spelling.
         * @return always null
         */
        @Nullable
        @Override
        public String sourceText() {
            return null;
        }
        /**
         * Returns the exact unevaluated script source.
         * @return the script source
         */
        @NotNull
        @Override
        public String text() {
            return this.script.source();
        }
        /**
         * Returns the model carrier because scripts are not executed by this view.
         * @return this value
         */
        @NotNull
        @Override
        public Object toJava() {
            return this;
        }
        /**
         * Returns the length and location of the script in place of its source.
         * @return {@code ${ <n characters at file:line:column> }}
         */
        @NotNull
        @Override
        public String toString() {
            return ValueTrees.display(this);
        }
    }

    /**
     * Masks one value while preserving payload-aware structural equality.
     *
     * <h2>Usage</h2>
     * <!-- @formatter:off -->
     * {@snippet lang=java id=maskedValue :
     * final XiniValue.Secret secret = XiniValue.secret(XiniValue.of("hunter2"));
     * return List.of(secret.toString(), secret.text(), secret.type().name());
     * }
     * <!-- @formatter:on -->
     *
     * <h2>Thread safety</h2>
     * A mask is immutable and thread-safe. Equality traverses the depth-bounded payload iteratively. Its hash observes
     * the payload type but never the payload value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class Secret implements XiniValue {
        /**
         * Payload available only through reveal.
         */
        @NotNull
        private final XiniValue payload;
        /**
         * Cached payload depth.
         */
        private final int depth;
        /**
         * Cached hash of the payload type without the payload value.
         */
        private final int hash;

        /**
         * Stores one unmasked payload without exposing a public constructor.
         *
         * @param payload the non-secret payload
         * @throws IllegalArgumentException if the payload is already secret
         */
        private Secret(@NotNull final XiniValue payload) {
            if (payload instanceof Secret) {
                throw new IllegalArgumentException("a secret cannot wrap another secret");
            }
            this.payload = payload;
            this.depth = ValueTrees.depthOf(payload);
            this.hash = payload.type().hashCode();
        }

        /**
         * Returns the real payload within the value package; other modules go through {@link SecretValues}.
         *
         * @return the non-secret payload
         */
        @NotNull
        XiniValue reveal() {
            return this.payload;
        }
        /**
         * Returns the masked category rather than the payload category.
         * @return {@link XiniValueKind#SECRET}
         */
        @NotNull
        @Override
        public XiniValueKind kind() {
            return XiniValueKind.SECRET;
        }
        /**
         * Returns the payload type without its value.
         * @return the payload type
         */
        @NotNull
        @Override
        public XiniType type() {
            return this.payload.type();
        }
        /**
         * Reports that a masked value never adapts through an untyped view.
         * @return {@code false}
         */
        @Override
        public boolean isAdaptable() {
            return false;
        }
        /**
         * Hides source spelling.
         * @return always null
         */
        @Nullable
        @Override
        public String sourceText() {
            return null;
        }
        /**
         * Returns the fixed mask.
         * @return {@link #MASK}
         */
        @NotNull
        @Override
        public String text() {
            return MASK;
        }
        /**
         * Returns the mask carrier without exposing the payload.
         * @return this value
         */
        @NotNull
        @Override
        public Object toJava() {
            return this;
        }
        /**
         * Compares payloads iteratively so a changed secret is observable.
         *
         * <p>Equality compares the payloads, which the store and the diff of states need to see a changed secret. Code
         * that holds a masked value can therefore test a guess with {@code equals}; a host application that holds the
         * configuration can read the value through the typed getters anyway, so the comparison shows it nothing more.
         *
         * @param other the value to compare
         * @return {@code true} for an equal masked payload
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof Secret secret && ValueTrees.equal(this.payload, secret.payload));
        }
        /**
         * Returns the cached hash of the payload type without inspecting its value.
         * @return the payload type hash
         */
        @Override
        public int hashCode() {
            return this.hash;
        }
        /**
         * Returns the fixed mask.
         * @return {@link #MASK}
         */
        @NotNull
        @Override
        public String toString() {
            return MASK;
        }
        /**
         * Returns cached payload depth.
         * @return the depth
         */
        int depth() {
            return this.depth;
        }
    }

    /**
     * Validates a value carrier's non-optional kind.
     *
     * @param type the type to inspect
     * @param kind required kind
     * @param carrier diagnostic carrier name
     * @throws IllegalArgumentException if the type does not have the required non-optional kind
     */
    private static void requireType(@NotNull final XiniType type, @NotNull final XiniValueKind kind,
                                    @NotNull final String carrier) {
        if (type.kind() != kind || type.isOptional()) {
            throw new IllegalArgumentException(carrier + " value needs a non-optional "
                    + kind.name().toLowerCase(Locale.ROOT) + " type, got " + type.name());
        }
    }

    /**
     * Validates Unicode scalar text without normalizing it.
     *
     * @param text the text to inspect
     * @param what the argument label
     * @throws IllegalArgumentException if the text contains an unpaired surrogate
     */
    private static void requireWellFormed(@NotNull final String text, @NotNull final String what) {
        int index = 0;
        while (index < text.length()) {
            final char unit = text.charAt(index);
            if (Character.isHighSurrogate(unit)) {
                if (index + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(index + 1))) {
                    throw new IllegalArgumentException(what + " contains an unpaired surrogate at offset " + index);
                }
                index += 2;
            } else if (Character.isLowSurrogate(unit)) {
                throw new IllegalArgumentException(what + " contains an unpaired surrogate at offset " + index);
            } else {
                index++;
            }
        }
    }

    /**
     * Rejects script and secret values inside printable data composites.
     *
     * @param value the child value
     * @param position the bounded position label
     * @throws IllegalArgumentException if the child is a script or secret value
     */
    private static void requireDataChild(@NotNull final XiniValue value, @NotNull final String position) {
        if (value instanceof Script || value instanceof Secret) {
            throw new IllegalArgumentException(position + " cannot be a script or secret value");
        }
    }

    /**
     * Rejects a composite depth above the syntax ceiling.
     *
     * @param depth the candidate depth
     * @throws IllegalArgumentException if the candidate exceeds the nesting limit
     */
    private static void requireDepth(final int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("a value nests at most 512 levels");
        }
    }


    /**
     * Produces a bounded text rendering without splitting a surrogate pair.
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
     * Calculates exact total nanoseconds without primitive overflow.
     *
     * @param duration the duration
     * @return total nanoseconds
     */
    @NotNull
    private static BigInteger durationNanos(@NotNull final Duration duration) {
        return BigInteger.valueOf(duration.getSeconds()).multiply(BigInteger.valueOf(1_000_000_000L))
                .add(BigInteger.valueOf(duration.getNano()));
    }

    /**
     * Appends a non-zero period component using a long absolute value.
     *
     * @param out destination builder
     * @param component signed component
     * @param suffix component suffix
     */
    private static void appendPeriodPart(@NotNull final StringBuilder out, final int component, final char suffix) {
        if (component != 0) {
            out.append(Math.abs((long) component)).append(suffix);
        }
    }

    /**
     * Adds one field hash to the deterministic fold.
     *
     * @param hash accumulated hash
     * @param value field hash
     * @return mixed value
     */
    private static int mix(final int hash, final int value) {
        return (hash ^ value) * 0x9E3779B1;
    }

    /**
     * Avalanches the deterministic fold.
     *
     * @param hash accumulated hash
     * @return final hash
     */
    private static int finish(final int hash) {
        return hash ^ (hash >>> 15);
    }
}
