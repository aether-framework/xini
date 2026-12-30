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
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Converts stored XINI values to the Java carrier of a requested XINI type.
 *
 * <p>Strict conversion preserves value kind. Integers may fit another integer width or convert exactly to a binary or
 * decimal number, while real values follow their retained adaptability. Every data value has a string view. Lists and
 * maps convert their values in deterministic order; the first failure identifies its position. Scripts never convert.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=convertValue :
 * final XiniValue port = XiniValue.of(8080);
 * final XiniConversion.Outcome asLong = XiniConversion.convert(port, XiniType.LONG);
 * final XiniConversion.Outcome asByte = XiniConversion.convert(port, XiniType.sized(8, false));
 * final XiniConversion.Outcome asFlag = XiniConversion.convert(port, XiniType.BOOLEAN);
 * return List.of(asLong, asByte instanceof XiniConversion.OutOfRange, asFlag instanceof XiniConversion.Mismatch);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Secrets</h2>
 * A converted secret would be its clear value, so these public methods never convert one: for a
 * {@link XiniValue.Secret} they return a {@link Mismatch} that carries the masked value, an empty position and no
 * nested key or element, and no clear value. An application reads a secret through the typed getters or binding; a
 * codec reads it through {@code XiniNode.revealedValue()}. The library's own typed access converts through
 * {@link SecretValues}. {@link Converted#toString()} reports only the Java carrier class.
 *
 * <h2>Performance</h2>
 * Conversion is iterative and linear in the number of held values plus the lengths of string views that are read. At
 * most {@value #MAX_NUMBER_DIGITS} digits per value are converted to an arbitrary-precision number. The input model is
 * already bounded to {@link XiniValue#MAX_DEPTH} levels, so no cancellation overload is provided.
 *
 * <h2>Thread safety</h2>
 * The converter is stateless. Outcomes and returned scalar carriers are immutable; returned lists and maps are
 * unmodifiable and preserve source order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniValue
 * @see XiniType
 */
public final class XiniConversion {

    /**
     * Maximum digit count converted into an arbitrary-precision number for one value.
     */
    public static final int MAX_NUMBER_DIGITS = 4_096;

    /**
     * Prevents construction of the stateless converter.
     */
    private XiniConversion() {
    }

    /**
     * Converts a value without parsing text across value kinds.
     *
     * <p>Optionality on {@code requested} is ignored. A list or map is converted element by element, and the first
     * failure in source order is returned. Every non-script data value converts to {@link XiniType#STRING} through its
     * string view. A failure is represented by an outcome and never throws.
     *
     * @param value the stored value to convert
     * @param requested the requested type; optionality is ignored
     * @return the converted Java carrier or the first conversion failure; a {@link Mismatch} that carries the masked
     *         value for a secret
     * @throws NullPointerException if {@code value} or {@code requested} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    public static Outcome convert(@NotNull final XiniValue value, @NotNull final XiniType requested) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(requested, "requested");
        if (value instanceof XiniValue.Secret) {
            return refusal(value, requested);
        }
        return conversion(value, requested.nonOptional(), false);
    }

    /**
     * Converts a value using the narrow lenient grammar after strict conversion fails.
     *
     * <p>Lenient conversion accepts every successful strict conversion unchanged. Scalar string views may additionally
     * supply ASCII-case-insensitive booleans, XINI numbers with decimal leading zeros, case-insensitive units, periods,
     * temporal values and a single Unicode scalar for {@code char}. Retained scalar source text is always the string
     * view. A source-free fixed {@code long}, {@code float} or {@code double} retains its width suffix when read
     * leniently. Durations, sizes and quantities require a unit. Lists are never read from delimited text.
     * A stored list is converted element by element.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=convertLenient :
     * final XiniValue zip = XiniValue.of("007");
     * final XiniConversion.Outcome strict = XiniConversion.convert(zip, XiniType.INT);
     * final XiniConversion.Outcome lenient = XiniConversion.convertLenient(zip, XiniType.INT);
     * final XiniConversion.Outcome flag = XiniConversion.convertLenient(XiniValue.of(1), XiniType.BOOLEAN);
     * final XiniConversion.Outcome wait = XiniConversion.convertLenient(XiniValue.of("30S"), XiniType.DURATION);
     * return List.of(strict instanceof XiniConversion.Mismatch, lenient, flag, wait);
     * }
     * <!-- @formatter:on -->
     *
     * @param value the stored value to convert
     * @param requested the requested type; optionality is ignored
     * @return the converted Java carrier or the first conversion failure; a {@link Mismatch} that carries the masked
     *         value for a secret
     * @throws NullPointerException if {@code value} or {@code requested} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    public static Outcome convertLenient(@NotNull final XiniValue value, @NotNull final XiniType requested) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(requested, "requested");
        if (value instanceof XiniValue.Secret) {
            return refusal(value, requested);
        }
        return conversion(value, requested.nonOptional(), true);
    }

    /**
     * Represents the closed set of successful and failed conversion outcomes.
     *
     * <p>Callers can exhaustively inspect an outcome without exceptions.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=convertOutcome :
     * return switch (XiniConversion.convert(value, XiniType.INT)) {
     *     case XiniConversion.Converted(final Object result) -> "value " + result;
     *     case XiniConversion.Mismatch mismatch -> mismatch.found().name() + " is not " + mismatch.requested().name();
     *     case XiniConversion.OutOfRange range -> "does not fit " + range.requested().name();
     *     case XiniConversion.Unparsable text -> "not readable as " + text.requested().name();
     * };
     * }
     * <!-- @formatter:on -->
     *
     * <p>Every implementation is immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Outcome permits Converted, Mismatch, OutOfRange, Unparsable {
    }

    /**
     * Carries a successfully converted Java value.
     *
     * <p>The carrier is {@link Boolean} for {@code boolean}; {@link Integer} for {@code i8}, {@code i16}, {@code int},
     * {@code u8} and {@code u16}; {@link Long} for {@code long}, {@code u32} and {@code size}; {@link BigInteger} for
     * {@code u64} and {@code bigint}; {@link Float}, {@link Double} or {@link BigDecimal} for their numeric types; and
     * {@link String} for {@code string}, {@code char}, {@code path}, {@code uri} and text-backed named types. Duration,
     * Period, quantity and temporal types use their corresponding immutable Java or model carrier. Lists and maps
     * contain carriers of their requested element or value type and are unmodifiable. A struct converts to the
     * original {@link XiniValue.Struct}.
     *
     * @param value the non-null converted carrier
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Converted(@NotNull Object value) implements Outcome {
        /**
         * Rejects a null carrier.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Converted {
            Objects.requireNonNull(value, "value");
        }

        /**
         * Returns the carrier class without rendering the possibly secret value.
         *
         * @return a bounded carrier-class description
         */
        @NotNull
        @Override
        public String toString() {
            return "Converted[" + this.value.getClass().getSimpleName() + "]";
        }
    }

    /**
     * Reports that the stored kind or fixed type cannot become the requested type.
     *
     * @param value the offending value, masked when the input was secret
     * @param requested the non-optional requested type at the failure
     * @param at the display position within the input, or an empty string for the input itself
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Mismatch(@NotNull XiniValue value, @NotNull XiniType requested,
                           @NotNull String at) implements Outcome {
        /**
         * Rejects null record components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Mismatch {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(requested, "requested");
            Objects.requireNonNull(at, "at");
        }

        /**
         * Returns the offending value's stored type.
         *
         * @return the found non-null type
         */
        @NotNull
        @Contract(pure = true)
        public XiniType found() {
            return this.value.type();
        }
    }

    /**
     * Reports that a value of a compatible kind is not representable by the requested type or configured number limit.
     *
     * @param value the offending value, masked when the input was secret
     * @param requested the non-optional requested type at the failure
     * @param at the display position within the input, or an empty string for the input itself
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OutOfRange(@NotNull XiniValue value, @NotNull XiniType requested,
                             @NotNull String at) implements Outcome {
        /**
         * Rejects null record components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OutOfRange {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(requested, "requested");
            Objects.requireNonNull(at, "at");
        }
    }

    /**
     * Reports that a scalar string view does not match the requested lenient grammar.
     *
     * @param value the offending value, masked when the input was secret
     * @param requested the non-optional requested type at the failure
     * @param at the display position within the input, or an empty string for the input itself
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Unparsable(@NotNull XiniValue value, @NotNull XiniType requested,
                             @NotNull String at) implements Outcome {
        /**
         * Rejects null record components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Unparsable {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(requested, "requested");
            Objects.requireNonNull(at, "at");
        }
    }

    /**
     * Names an allocation-free leaf failure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Fault {
        /**
         * Stored and requested types do not match.
         */
        MISMATCH,
        /**
         * A compatible value is outside the requested representation.
         */
        OUT_OF_RANGE,
        /**
         * Text does not match the lenient grammar.
         */
        UNPARSABLE
    }

    /**
     * Converts a value for the library's own typed access, a secret included.
     *
     * @param value input value, masked or not
     * @param requested requested type; optionality is ignored
     * @param lenient whether text grammar is enabled
     * @return the converted carrier, or the first failure with a masked value for a secret
     */
    @NotNull
    static Outcome internal(@NotNull final XiniValue value, @NotNull final XiniType requested,
                            final boolean lenient) {
        return conversion(value, requested.nonOptional(), lenient);
    }

    /**
     * Refuses to convert a secret for a caller that is no part of the library.
     *
     * @param value the secret
     * @param requested the requested type
     * @return a mismatch that carries the masked value
     */
    @NotNull
    private static Outcome refusal(@NotNull final XiniValue value, @NotNull final XiniType requested) {
        return new Mismatch(value, requested.nonOptional(), "");
    }

    /**
     * Converts a normalized top-level value and remasks a failed secret.
     *
     * @param value input value
     * @param requested non-optional requested type
     * @param lenient whether text grammar is enabled
     * @return conversion outcome
     */
    @NotNull
    private static Outcome conversion(@NotNull final XiniValue value, @NotNull final XiniType requested,
                                      final boolean lenient) {
        if (value instanceof XiniValue.Secret secret) {
            return remask(convertUnmasked(secret.reveal(), requested, lenient), value, requested);
        }
        return convertUnmasked(value, requested, lenient);
    }

    /**
     * Selects scalar or iterative composite conversion for an unmasked value.
     *
     * @param value unmasked value
     * @param requested non-optional requested type
     * @param lenient whether text grammar is enabled
     * @return conversion outcome
     */
    @NotNull
    private static Outcome convertUnmasked(@NotNull final XiniValue value, @NotNull final XiniType requested,
                                           final boolean lenient) {
        if (isMatchingComposite(value, requested)) {
            return composite(value, requested, lenient);
        }
        final Object result = leaf(value, requested, lenient);
        return result instanceof Fault fault ? failure(fault, value, requested, "") : new Converted(result);
    }

    /**
     * Walks a matching list or map tree without using the Java call stack.
     *
     * @param value root composite value
     * @param requested matching composite type
     * @param lenient whether leaf text grammar is enabled
     * @return converted composite or first pre-order failure
     * @throws IllegalStateException if the internal frame stack ends without an outcome
     */
    @NotNull
    private static Outcome composite(@NotNull final XiniValue value, @NotNull final XiniType requested,
                                     final boolean lenient) {
        final ArrayDeque<Frame> frames = new ArrayDeque<>();
        frames.push(new Frame(value, requested));
        while (!frames.isEmpty()) {
            final Frame frame = frames.peek();
            if (!frame.advance()) {
                final Object completed = frame.complete();
                frames.pop();
                if (frames.isEmpty()) {
                    return new Converted(completed);
                }
                frames.peek().add(completed);
                continue;
            }
            final XiniValue child = frame.currentValue();
            final XiniType childType = frame.childType();
            if (isMatchingComposite(child, childType)) {
                frames.push(new Frame(child, childType));
                continue;
            }
            final Object converted = leaf(child, childType, lenient);
            if (converted instanceof Fault fault) {
                return failure(fault, child, childType, at(frames));
            }
            frame.add(converted);
        }
        throw new IllegalStateException("composite conversion ended without an outcome");
    }

    /**
     * Dispatches one non-descended value to strict or lenient conversion.
     *
     * @param value value to convert
     * @param requested non-optional requested type
     * @param lenient whether text grammar is enabled
     * @return Java carrier or a fault marker
     */
    @NotNull
    private static Object leaf(@NotNull final XiniValue value, @NotNull final XiniType requested,
                               final boolean lenient) {
        return lenient ? lenientLeaf(value, requested) : strictLeaf(value, requested);
    }

    /**
     * Applies the strict scalar conversion table.
     *
     * @param value value to convert
     * @param requested non-optional requested type
     * @return Java carrier or a fault marker
     */
    @NotNull
    private static Object strictLeaf(@NotNull final XiniValue value, @NotNull final XiniType requested) {
        if (value instanceof XiniValue.Script || value instanceof XiniValue.Secret) {
            return Fault.MISMATCH;
        }
        if (requested.equals(XiniType.STRING)) {
            return view(value);
        }
        return switch (value) {
            case XiniValue.Bool item -> requested.equals(XiniType.BOOLEAN) ? item.value() : Fault.MISMATCH;
            case XiniValue.Int item -> strictInteger(item, requested);
            case XiniValue.Real item -> strictReal(item, requested);
            case XiniValue.Decimal item -> strictDecimal(item, requested);
            case XiniValue.Text item -> requested.equals(XiniType.CHAR)
                    && item.value().codePointCount(0, item.value().length()) == 1 ? item.value() : Fault.MISMATCH;
            case XiniValue.DurationValue item -> requested.equals(XiniType.DURATION) ? item.value() : Fault.MISMATCH;
            case XiniValue.PeriodValue item -> requested.equals(XiniType.PERIOD) ? item.value() : Fault.MISMATCH;
            case XiniValue.Size item -> requested.equals(XiniType.SIZE)
                    ? item.bytes().longValueExact() : Fault.MISMATCH;
            case XiniValue.Quantity item -> requested.equals(item.type()) ? item.value() : Fault.MISMATCH;
            case XiniValue.Temporal item -> requested.equals(item.type()) ? item.value() : Fault.MISMATCH;
            case XiniValue.Typed item -> requested.equals(item.type()) ? item.value() : Fault.MISMATCH;
            case XiniValue.Struct item -> requested.equals(item.type()) ? item : Fault.MISMATCH;
            case XiniValue.ListValue ignored -> Fault.MISMATCH;
            case XiniValue.MapValue ignored -> Fault.MISMATCH;
            case XiniValue.Script ignored -> Fault.MISMATCH;
            case XiniValue.Secret ignored -> Fault.MISMATCH;
        };
    }

    /**
     * Converts one integer through fit or exactness rules.
     *
     * @param value stored integer
     * @param requested requested type
     * @return Java carrier or a fault marker
     */
    @NotNull
    private static Object strictInteger(@NotNull final XiniValue.Int value, @NotNull final XiniType requested) {
        if (requested.kind() == XiniValueKind.INTEGER) {
            return fit(value.value(), requested);
        }
        if (requested.equals(XiniType.FLOAT)) {
            return exactFloat(value.value()) ? Float.valueOf(value.value().floatValue()) : Fault.OUT_OF_RANGE;
        }
        if (requested.equals(XiniType.DOUBLE)) {
            return exactDouble(value.value()) ? Double.valueOf(value.value().doubleValue()) : Fault.OUT_OF_RANGE;
        }
        if (requested.equals(XiniType.DECIMAL)) {
            return new BigDecimal(value.value());
        }
        return Fault.MISMATCH;
    }

    /**
     * Converts one binary floating-point value under adaptability and width rules.
     *
     * @param value stored real
     * @param requested requested type
     * @return Java carrier or a fault marker
     */
    @NotNull
    private static Object strictReal(@NotNull final XiniValue.Real value, @NotNull final XiniType requested) {
        if (!Double.isFinite(value.value())) {
            if (requested.equals(XiniType.FLOAT)
                    && (value.isAdaptable() || value.type().equals(XiniType.FLOAT))) {
                return Float.valueOf((float) value.value());
            }
            return requested.equals(XiniType.DOUBLE) ? Double.valueOf(value.value()) : Fault.MISMATCH;
        }
        if (requested.equals(XiniType.FLOAT)) {
            if (!value.isAdaptable() && value.type().equals(XiniType.DOUBLE)) {
                return Fault.MISMATCH;
            }
            final String text = validatedText(value);
            final float converted = text == null ? (float) value.value() : Float.parseFloat(withoutSeparators(text));
            if (Float.isInfinite(converted) || (converted == 0.0f && value.value() != 0.0)) {
                return Fault.OUT_OF_RANGE;
            }
            return Float.valueOf(converted);
        }
        if (requested.equals(XiniType.DOUBLE)) {
            return Double.valueOf(value.value());
        }
        if (requested.equals(XiniType.DECIMAL)) {
            return writtenDecimal(value);
        }
        return Fault.MISMATCH;
    }

    /**
     * Converts a decimal to itself or a bounded binary64 value.
     *
     * @param value stored decimal
     * @param requested requested type
     * @return Java carrier or a fault marker
     */
    @NotNull
    private static Object strictDecimal(@NotNull final XiniValue.Decimal value, @NotNull final XiniType requested) {
        if (requested.equals(XiniType.DECIMAL)) {
            return value.value();
        }
        if (!requested.equals(XiniType.DOUBLE)) {
            return Fault.MISMATCH;
        }
        final double converted = value.value().doubleValue();
        return Double.isInfinite(converted) || (converted == 0.0 && value.value().signum() != 0)
                ? Fault.OUT_OF_RANGE : Double.valueOf(converted);
    }

    /**
     * Applies strict conversion first, then the scalar lenient grammar.
     *
     * @param value scalar or mismatched composite value
     * @param requested non-optional requested type
     * @return Java carrier or a fault marker
     */
    @NotNull
    private static Object lenientLeaf(@NotNull final XiniValue value, @NotNull final XiniType requested) {
        if (value instanceof XiniValue.Script || requested.kind() == XiniValueKind.LIST
                || requested.kind() == XiniValueKind.MAP) {
            return Fault.MISMATCH;
        }
        final Object strict = strictLeaf(value, requested);
        if (!(strict instanceof Fault)) {
            return strict;
        }
        if (value instanceof XiniValue.ListValue || value instanceof XiniValue.MapValue
                || value instanceof XiniValue.Struct) {
            return Fault.MISMATCH;
        }
        if (value instanceof XiniValue.Quantity quantity && requested.kind() == XiniValueKind.INTEGER) {
            return fit(quantity.value().toBigInteger(), requested);
        }
        if (requested.kind() == XiniValueKind.TYPED) {
            return Fault.MISMATCH;
        }
        final String text = ConversionTexts.trimBlanks(lenientView(value));
        if (requested.equals(XiniType.BOOLEAN)) {
            final Boolean converted = ConversionTexts.bool(text);
            return converted == null ? Fault.UNPARSABLE : converted;
        }
        if (requested.kind() == XiniValueKind.INTEGER || requested.equals(XiniType.FLOAT)
                || requested.equals(XiniType.DOUBLE) || requested.equals(XiniType.DECIMAL)) {
            return lenientNumber(text, requested);
        }
        if (requested.equals(XiniType.DURATION) || requested.equals(XiniType.SIZE)
                || requested.kind() == XiniValueKind.QUANTITY) {
            return lenientUnit(text, requested);
        }
        if (requested.equals(XiniType.CHAR)) {
            return isSingleScalar(text) ? text : Fault.UNPARSABLE;
        }
        if (requested.equals(XiniType.PERIOD)) {
            final ClassifiedLiteral literal = TemporalForms.period(text);
            if (literal != null && literal.value() instanceof XiniValue.PeriodValue period) {
                return period.value();
            }
            return hasRangeFinding(literal) ? Fault.OUT_OF_RANGE : Fault.UNPARSABLE;
        }
        if (requested.kind() == XiniValueKind.TEMPORAL) {
            final ClassifiedLiteral literal = TemporalForms.temporal(text);
            if (literal != null && literal.value() instanceof XiniValue.Temporal temporal
                    && temporal.type().equals(requested)) {
                return temporal.value();
            }
            return Fault.UNPARSABLE;
        }
        return Fault.UNPARSABLE;
    }

    /**
     * Parses one lenient number and maps it through strict numeric conversion.
     *
     * @param text trimmed scalar view
     * @param requested requested numeric type
     * @return Java carrier or a fault marker
     */
    @NotNull
    private static Object lenientNumber(@NotNull final String text, @NotNull final XiniType requested) {
        final String normalized = ConversionTexts.stripLeadingZeros(text);
        if (normalized == null) {
            return Fault.UNPARSABLE;
        }
        ClassifiedLiteral literal = NumberForms.integer(normalized);
        if (literal == null) {
            literal = NumberForms.real(normalized);
        }
        if (literal == null) {
            return Fault.UNPARSABLE;
        }
        if (literal.value() != null) {
            return mapParsed(strictLeaf(literal.value(), requested));
        }
        if (literal.style().form() == LiteralStyle.Form.INTEGER) {
            if (literal.style().suffix() != LiteralStyle.NO_SUFFIX) {
                return Fault.OUT_OF_RANGE;
            }
            final BigInteger integer = ConversionTexts.bigInteger(normalized, literal.style().radix());
            if (integer == null) {
                return Fault.OUT_OF_RANGE;
            }
            final XiniValue.Int value = new XiniValue.Int(integer, XiniType.BIGINT, false, null);
            return mapParsed(strictLeaf(value, requested));
        }
        if (requested.kind() == XiniValueKind.INTEGER) {
            return Fault.UNPARSABLE;
        }
        if (requested.equals(XiniType.FLOAT) || requested.equals(XiniType.DOUBLE)) {
            return Fault.OUT_OF_RANGE;
        }
        if (requested.equals(XiniType.DECIMAL) && literal.style().suffix() == LiteralStyle.NO_SUFFIX) {
            return decimalOrRange(normalized);
        }
        return Fault.OUT_OF_RANGE;
    }

    /**
     * Tests whether text consists of exactly one Unicode scalar value.
     *
     * <p>A lone surrogate has one UTF-16 code point according to {@link String#codePointCount(int, int)}, but it is not
     * a Unicode scalar value and cannot be returned as {@code char} data.
     *
     * @param text candidate text
     * @return whether the text contains one non-surrogate scalar value
     */
    private static boolean isSingleScalar(@NotNull final String text) {
        return text.codePointCount(0, text.length()) == 1
                && (text.length() != 1 || !Character.isSurrogate(text.charAt(0)));
    }

    /**
     * Parses one case-insensitive unit literal against the requested unit table.
     *
     * @param text trimmed scalar view
     * @param requested requested unit-bearing type
     * @return Java carrier or a fault marker
     */
    @NotNull
    private static Object lenientUnit(@NotNull final String text, @NotNull final XiniType requested) {
        final UnitLiteralShape shape = UnitLiteralShape.split(text);
        if (shape == null) {
            return Fault.UNPARSABLE;
        }
        final UnitLiterals literals = UnitLiterals.of(requested);
        final String canonical = ConversionTexts.canonicalUnits(literals, shape);
        if (canonical == null) {
            return Fault.UNPARSABLE;
        }
        final UnitLiterals.Evaluation evaluation = literals.evaluate(canonical);
        if (evaluation.outcome() == UnitLiterals.Outcome.OUT_OF_RANGE) {
            return Fault.OUT_OF_RANGE;
        }
        final BigInteger count = evaluation.count();
        if (count == null) {
            return Fault.UNPARSABLE;
        }
        if (requested.equals(XiniType.DURATION)) {
            return Duration.ofNanos(count.longValueExact());
        }
        if (requested.equals(XiniType.SIZE)) {
            return Long.valueOf(count.longValueExact());
        }
        return XiniQuantity.of(requested, count).writtenAs(canonical);
    }

    /**
     * Fits an integer into a requested integer type and selects its prescribed Java carrier.
     *
     * @param value exact integer
     * @param requested requested integer type
     * @return Java carrier or {@link Fault#OUT_OF_RANGE}
     */
    @NotNull
    private static Object fit(@NotNull final BigInteger value, @NotNull final XiniType requested) {
        final BigInteger minimum = requested.minValue();
        final BigInteger maximum = requested.maxValue();
        if (minimum != null && (value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0)) {
            return Fault.OUT_OF_RANGE;
        }
        return new XiniValue.Int(value, requested, false, null).toJava();
    }

    /**
     * Tests exact binary32 representation of an integer without performing a rounding conversion.
     *
     * @param value exact integer
     * @return whether binary32 represents it finitely and exactly
     */
    private static boolean exactFloat(@NotNull final BigInteger value) {
        return exactBinary(value, 24, 128);
    }

    /**
     * Tests exact binary64 representation of an integer without performing a rounding conversion.
     *
     * @param value exact integer
     * @return whether binary64 represents it finitely and exactly
     */
    private static boolean exactDouble(@NotNull final BigInteger value) {
        return exactBinary(value, 53, 1_024);
    }

    /**
     * Applies the mantissa and exponent test for exact integer representation.
     *
     * @param value exact integer
     * @param precision binary significand width
     * @param maximumBits largest accepted absolute bit length
     * @return whether the value is exactly representable
     */
    private static boolean exactBinary(@NotNull final BigInteger value, final int precision, final int maximumBits) {
        if (value.signum() == 0) {
            return true;
        }
        final BigInteger absolute = value.abs();
        return absolute.bitLength() <= maximumBits
                && absolute.bitLength() - absolute.getLowestSetBit() <= precision;
    }

    /**
     * Returns the data string view used by strict conversion.
     *
     * @param value value to view
     * @return decoded text for text-backed carriers, otherwise the value string view
     */
    @NotNull
    private static String view(@NotNull final XiniValue value) {
        return switch (value) {
            case XiniValue.Text text -> text.value();
            case XiniValue.Typed typed -> typed.value();
            default -> value.text();
        };
    }

    /**
     * Returns the scalar string view for a lenient read.
     *
     * <p>A retained spelling is the string view of a scalar, including a spelling that does not reconstruct its stored
     * carrier. Source-free fixed-width numeric carriers instead use a canonical spelling that retains a literal width
     * suffix, so parsing cannot accidentally make their width adaptable.
     *
     * @param value scalar value to view
     * @return decoded text, retained source text, or width-preserving canonical text
     */
    @NotNull
    private static String lenientView(@NotNull final XiniValue value) {
        if (value instanceof XiniValue.Text || value instanceof XiniValue.Typed) {
            return view(value);
        }
        final String source = value.sourceText();
        return source == null ? canonicalText(value) : source;
    }

    /**
     * Returns canonical text for a source-free scalar.
     *
     * @param value scalar value without retained source text
     * @return text produced from the carrier while retaining literal width where applicable
     */
    @NotNull
    private static String canonicalText(@NotNull final XiniValue value) {
        return switch (value) {
            case XiniValue.Bool item -> new XiniValue.Bool(item.value(), null).text();
            case XiniValue.Int item -> canonicalIntegerText(item);
            case XiniValue.Real item -> canonicalRealText(item);
            case XiniValue.Decimal item -> new XiniValue.Decimal(item.value(), null).text();
            case XiniValue.DurationValue item -> new XiniValue.DurationValue(item.value(), null).text();
            case XiniValue.PeriodValue item -> new XiniValue.PeriodValue(item.value(), null).text();
            case XiniValue.Size item -> new XiniValue.Size(item.bytes(), null).text();
            case XiniValue.Quantity item -> new XiniValue.Quantity(item.value(), null).text();
            case XiniValue.Temporal item -> new XiniValue.Temporal(item.value(), item.type(), null).text();
            case XiniValue.Text _, XiniValue.Typed _, XiniValue.ListValue _, XiniValue.MapValue _,
                    XiniValue.Struct _, XiniValue.Script _, XiniValue.Secret _ -> view(value);
        };
    }

    /**
     * Renders a source-free integer while retaining a fixed {@code long} suffix.
     *
     * @param value integer carrier
     * @return canonical integer spelling
     */
    @NotNull
    private static String canonicalIntegerText(@NotNull final XiniValue.Int value) {
        final String text = new XiniValue.Int(value.value(), value.type(), value.isAdaptable(), null).text();
        return !value.isAdaptable() && value.type().equals(XiniType.LONG) ? text + "L" : text;
    }

    /**
     * Renders a source-free real while retaining a fixed literal-width suffix.
     *
     * @param value real carrier
     * @return canonical real spelling
     */
    @NotNull
    private static String canonicalRealText(@NotNull final XiniValue.Real value) {
        final String text = new XiniValue.Real(value.value(), value.type(), value.isAdaptable(), null).text();
        if (value.isAdaptable()) {
            return text;
        }
        return text + (value.type().equals(XiniType.FLOAT) ? "F" : "D");
    }

    /**
     * Converts a finite real to the decimal its digits say, not to the exact binary value of its carrier.
     *
     * <p>A width suffix or a declared width only chooses the carrier, so {@code 0.1D} is the decimal {@code 0.1}. The
     * retained spelling is used when it denotes the stored value; otherwise the shortest decimal that rounds to the
     * carrier is taken.
     *
     * @param value finite real value
     * @return exact decimal or range marker
     * @since 0.2.0
     */
    @NotNull
    private static Object writtenDecimal(@NotNull final XiniValue.Real value) {
        final String text = value.sourceText();
        final boolean single = value.type().equals(XiniType.FLOAT);
        if (text != null) {
            final ClassifiedLiteral real = NumberForms.real(text);
            if (real != null && real.value() instanceof XiniValue.Real parsed
                    && sameCarrier(parsed.value(), value.value(), single)) {
                final char last = text.charAt(text.length() - 1);
                final boolean suffixed = last == 'f' || last == 'F' || last == 'd' || last == 'D';
                return decimalOrRange(suffixed ? text.substring(0, text.length() - 1) : text);
            }
            final ClassifiedLiteral integer = NumberForms.integer(text);
            if (integer != null && integer.value() instanceof XiniValue.Int parsed
                    && sameCarrier(parsed.value().doubleValue(), value.value(), single)) {
                return new BigDecimal(parsed.value());
            }
        }
        return single ? new BigDecimal(Float.toString((float) value.value())) : BigDecimal.valueOf(value.value());
    }

    /**
     * Tests whether a parsed number rounds to the stored carrier.
     *
     * @param parsed number read from the retained spelling
     * @param stored stored carrier
     * @param single whether the carrier is a binary32 value
     * @return whether both denote the same carrier
     * @since 0.2.0
     */
    private static boolean sameCarrier(final double parsed, final double stored, final boolean single) {
        return Double.compare(single ? (double) (float) parsed : parsed, stored) == 0;
    }

    /**
     * Validates retained real text against the stored adaptable value and declared width.
     *
     * <p>An adaptable {@code float} is validated after its parsed binary64 value is rounded to binary32. This preserves
     * the original decimal spelling for an access that needs decimal scale while still rejecting text that rounds to a
     * different stored float.
     *
     * @param value adaptable real value
     * @return validated source text, or {@code null} when the spelling cannot be trusted
     */
    @Nullable
    private static String validatedText(@NotNull final XiniValue.Real value) {
        final String text = value.sourceText();
        if (text == null) {
            return null;
        }
        final ClassifiedLiteral classified = NumberForms.real(text);
        if (classified == null || !(classified.value() instanceof XiniValue.Real parsed) || !parsed.isAdaptable()) {
            return null;
        }
        final double parsedValue = value.type().equals(XiniType.FLOAT) ? (double) (float) parsed.value()
                : parsed.value();
        return Double.compare(parsedValue, value.value()) == 0 ? text : null;
    }

    /**
     * Converts bounded validated decimal text or returns a range marker.
     *
     * @param text validated decimal text
     * @return exact decimal or range marker
     */
    @NotNull
    private static Object decimalOrRange(@NotNull final String text) {
        final BigDecimal decimal = ConversionTexts.decimal(text);
        return decimal == null ? Fault.OUT_OF_RANGE : decimal;
    }

    /**
     * Removes numeric separators from validated floating-point text.
     *
     * @param text validated source text
     * @return source text without underscores
     */
    @NotNull
    private static String withoutSeparators(@NotNull final String text) {
        if (text.indexOf('_') < 0) {
            return text;
        }
        final StringBuilder result = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character != '_') {
                result.append(character);
            }
        }
        return result.toString();
    }

    /**
     * Maps strict conversion of a parsed number into lenient failure vocabulary.
     *
     * @param result strict leaf result
     * @return carrier, range marker, or unparsable marker
     */
    @NotNull
    private static Object mapParsed(@NotNull final Object result) {
        return result == Fault.MISMATCH ? Fault.UNPARSABLE : result;
    }

    /**
     * Reports whether a temporal classification contains a numeric range finding.
     *
     * @param literal classification, or {@code null}
     * @return whether a range finding is present
     */
    private static boolean hasRangeFinding(@Nullable final ClassifiedLiteral literal) {
        if (literal == null) {
            return false;
        }
        for (final LiteralFinding finding : literal.findings()) {
            if (finding.kind() == LiteralFinding.Kind.NUMBER_OUT_OF_RANGE) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests whether a value and requested type form a traversable matching composite pair.
     *
     * @param value stored value
     * @param requested requested type
     * @return whether both are lists or both are maps
     */
    private static boolean isMatchingComposite(@NotNull final XiniValue value, @NotNull final XiniType requested) {
        return (requested.kind() == XiniValueKind.LIST && value instanceof XiniValue.ListValue)
                || (requested.kind() == XiniValueKind.MAP && value instanceof XiniValue.MapValue);
    }

    /**
     * Creates one public failure record.
     *
     * @param fault failure category
     * @param value offending value
     * @param requested requested type at the failure
     * @param at display position
     * @return corresponding public outcome
     */
    @NotNull
    private static Outcome failure(@NotNull final Fault fault, @NotNull final XiniValue value,
                                   @NotNull final XiniType requested, @NotNull final String at) {
        return switch (fault) {
            case MISMATCH -> new Mismatch(value, requested, at);
            case OUT_OF_RANGE -> new OutOfRange(value, requested, at);
            case UNPARSABLE -> new Unparsable(value, requested, at);
        };
    }

    /**
     * Replaces every failed secret conversion detail with its top-level mask.
     *
     * @param outcome unmasked conversion outcome
     * @param secret original masked input
     * @param requested top-level requested type
     * @return success unchanged or a remasked failure
     */
    @NotNull
    private static Outcome remask(@NotNull final Outcome outcome, @NotNull final XiniValue secret,
                                  @NotNull final XiniType requested) {
        return switch (outcome) {
            case Converted converted -> converted;
            case Mismatch ignored -> new Mismatch(secret, requested, "");
            case OutOfRange ignored -> new OutOfRange(secret, requested, "");
            case Unparsable ignored -> new Unparsable(secret, requested, "");
        };
    }

    /**
     * Builds a display position from the selected children of active composite frames.
     *
     * @param frames active frames with the root at the tail
     * @return concatenated outer-to-inner display position
     */
    @NotNull
    private static String at(@NotNull final ArrayDeque<Frame> frames) {
        final StringBuilder result = new StringBuilder();
        final Iterator<Frame> iterator = frames.descendingIterator();
        while (iterator.hasNext()) {
            iterator.next().appendCurrentStep(result);
        }
        return result.toString();
    }

    /**
     * Holds one active list or map conversion level and its partially built output.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {
        /**
         * List input, or {@code null} for a map frame.
         */
        @Nullable
        private final List<XiniValue> list;
        /**
         * Map input iterator, or {@code null} for a list frame.
         */
        @Nullable
        private final Iterator<Map.Entry<String, XiniValue>> entries;
        /**
         * Requested non-optional child type.
         */
        @NotNull
        private final XiniType childType;
        /**
         * List output, or {@code null} for a map frame.
         */
        @Nullable
        private final List<Object> listOutput;
        /**
         * Map output, or {@code null} for a list frame.
         */
        @Nullable
        private final LinkedHashMap<String, Object> mapOutput;
        /**
         * Next list index.
         */
        private int index;
        /**
         * Current list index, or {@code -1} before the first advance.
         */
        private int currentIndex;
        /**
         * Current child value.
         */
        @Nullable
        private XiniValue currentValue;
        /**
         * Current map key, or {@code null} for a list frame.
         */
        @Nullable
        private String currentKey;

        /**
         * Creates a frame for a known matching composite pair.
         *
         * @param value list or map input
         * @param requested matching list or map type
         * @throws IllegalArgumentException if the pair is not a matching composite
         */
        private Frame(@NotNull final XiniValue value, @NotNull final XiniType requested) {
            this.index = 0;
            this.currentIndex = -1;
            this.currentValue = null;
            this.currentKey = null;
            if (value instanceof XiniValue.ListValue listValue && requested.kind() == XiniValueKind.LIST) {
                this.list = listValue.elements();
                this.entries = null;
                this.childType = Objects.requireNonNull(requested.elementType(), "requested.elementType").nonOptional();
                this.listOutput = new ArrayList<>(this.list.size());
                this.mapOutput = null;
            } else if (value instanceof XiniValue.MapValue mapValue && requested.kind() == XiniValueKind.MAP) {
                this.list = null;
                this.entries = mapValue.entries().entrySet().iterator();
                this.childType = Objects.requireNonNull(requested.valueType(), "requested.valueType").nonOptional();
                this.listOutput = null;
                this.mapOutput = new LinkedHashMap<>();
            } else {
                throw new IllegalArgumentException("frame requires a matching list or map");
            }
        }

        /**
         * Advances to the next child while retaining only its index or key for a possible failure display.
         *
         * @return whether another child is available
         */
        private boolean advance() {
            if (this.list != null) {
                if (this.index >= this.list.size()) {
                    return false;
                }
                this.currentIndex = this.index;
                this.currentValue = this.list.get(this.currentIndex);
                this.currentKey = null;
                this.index++;
                return true;
            }
            final Iterator<Map.Entry<String, XiniValue>> iterator = Objects.requireNonNull(this.entries, "entries");
            if (!iterator.hasNext()) {
                return false;
            }
            final Map.Entry<String, XiniValue> entry = iterator.next();
            this.currentValue = entry.getValue();
            this.currentKey = entry.getKey();
            return true;
        }

        /**
         * Returns the child selected by the latest successful advance.
         *
         * @return current child
         */
        @NotNull
        private XiniValue currentValue() {
            return Objects.requireNonNull(this.currentValue, "currentValue");
        }

        /**
         * Returns the requested type shared by this frame's children.
         *
         * @return non-optional child type
         */
        @NotNull
        private XiniType childType() {
            return this.childType;
        }

        /**
         * Appends the selected list index or map key as a display step after a conversion failure.
         *
         * @param result failure position being rendered
         */
        private void appendCurrentStep(@NotNull final StringBuilder result) {
            if (this.list != null) {
                result.append('[').append(this.currentIndex).append(']');
                return;
            }
            final String key = Objects.requireNonNull(this.currentKey, "currentKey");
            result.append("[\"").append(ConversionTexts.displayKey(key)).append("\"]");
        }

        /**
         * Appends one converted child to the output in source order.
         *
         * @param value converted child carrier
         */
        private void add(@NotNull final Object value) {
            if (this.listOutput != null) {
                this.listOutput.add(value);
            } else {
                Objects.requireNonNull(this.mapOutput, "mapOutput")
                        .put(Objects.requireNonNull(this.currentKey, "currentKey"), value);
            }
        }

        /**
         * Freezes the completed output while preserving map insertion order.
         *
         * @return unmodifiable list or ordered map
         */
        @NotNull
        private Object complete() {
            if (this.listOutput != null) {
                return List.copyOf(this.listOutput);
            }
            return Collections.unmodifiableMap(Objects.requireNonNull(this.mapOutput, "mapOutput"));
        }
    }
}
