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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Applies declared-type rules with an explicit stack over composite values.
 *
 * <p>The walker retains only active composite frames. A failure position is rendered after the first failure rather
 * than for every successful child, and cancellation is checked at a fixed leaf interval.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeConformer {

    /**
     * Number of leaves between cancellation polls.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents construction of the stateless conformer.
     */
    private TypeConformer() {
        throw new AssertionError("no instances");
    }

    /**
     * Conforms a value under one declared type.
     *
     * @param value input value
     * @param type declared type, including optionality
     * @param types named-type resolver
     * @param cancellation cooperative token
     * @return success or the first source-order failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static Conformance conform(@NotNull final XiniValue value, @NotNull final XiniType type,
                               @NotNull final TypeResolver types, @NotNull final Cancellation cancellation) {
        return conform(value, type, types, cancellation, new QuantityCache());
    }

    /**
     * Conforms a value under one declared type while reusing quantity evaluators owned by one larger walk.
     *
     * <p>The cache is mutable and therefore belongs only to its caller's single-threaded walk. Reusing it lets a
     * composite inference evaluate consecutive elements of the same quantity type without rebuilding its unit table.
     *
     * @param value input value
     * @param type declared type, including optionality
     * @param types named-type resolver
     * @param cancellation cooperative token
     * @param quantityCache evaluators confined to the owning walk
     * @return success or the first source-order failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static Conformance conform(@NotNull final XiniValue value, @NotNull final XiniType type,
                               @NotNull final TypeResolver types, @NotNull final Cancellation cancellation,
                               @NotNull final QuantityCache quantityCache) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(types, "types");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(quantityCache, "quantityCache");
        cancellation.checkCancelled();

        final XiniType rootType = type.nonOptional();
        final ArrayDeque<Frame> frames = new ArrayDeque<>();
        XiniValue currentValue = value;
        XiniType currentType = rootType;
        long leaves = 0L;
        while (true) {
            if ((leaves & (CANCELLATION_INTERVAL - 1L)) == 0L) {
                cancellation.checkCancelled();
            }

            if (currentValue instanceof final XiniValue.Secret secret) {
                frames.addLast(Frame.secret(secret, currentType));
                currentValue = secret.reveal();
                continue;
            }
            if (currentValue instanceof XiniValue.Script) {
                final Completion completion = complete(frames, currentValue);
                if (completion.finished()) {
                    return Conformance.conforming(completion.value());
                }
                currentValue = completion.value();
                currentType = completion.type();
                continue;
            }
            if (currentType.kind() == XiniValueKind.LIST && currentValue instanceof final XiniValue.ListValue list) {
                final XiniType element = Objects.requireNonNull(currentType.elementType(), "elementType").nonOptional();
                if (list.elements().isEmpty()) {
                    final XiniValue conformed = new XiniValue.ListValue(List.of(), currentType, list.sourceText());
                    final Completion completion = complete(frames, conformed);
                    if (completion.finished()) {
                        return Conformance.conforming(completion.value());
                    }
                    currentValue = completion.value();
                    currentType = completion.type();
                    continue;
                }
                final Frame frame = Frame.list(list, currentType, element);
                frames.addLast(frame);
                currentValue = frame.nextValue();
                currentType = element;
                continue;
            }
            if (currentType.kind() == XiniValueKind.MAP && currentValue instanceof final XiniValue.MapValue map) {
                final XiniType element = Objects.requireNonNull(currentType.valueType(), "valueType").nonOptional();
                if (map.entries().isEmpty()) {
                    final XiniValue conformed = new XiniValue.MapValue(Map.of(), currentType, map.sourceText());
                    final Completion completion = complete(frames, conformed);
                    if (completion.finished()) {
                        return Conformance.conforming(completion.value());
                    }
                    currentValue = completion.value();
                    currentType = completion.type();
                    continue;
                }
                final Frame frame = Frame.map(map, currentType, element);
                frames.addLast(frame);
                currentValue = frame.nextValue();
                currentType = element;
                continue;
            }

            leaves++;
            final Conformance leaf = conformLeaf(currentValue, currentType, types, quantityCache);
            if (!leaf.conforms()) {
                final Frame secret = firstSecret(frames);
                if (secret != null) {
                    return Conformance.failure(leaf.outcome(), secret.secret(), secret.type(), "", leaf.count());
                }
                return Conformance.failure(leaf.outcome(), Objects.requireNonNull(leaf.offending(), "offending"),
                        Objects.requireNonNull(leaf.expected(), "expected"), at(frames), leaf.count());
            }
            final Completion completion = complete(frames, Objects.requireNonNull(leaf.value(), "value"));
            if (completion.finished()) {
                return Conformance.conforming(completion.value());
            }
            currentValue = completion.value();
            currentType = completion.type();
        }
    }

    /**
     * Propagates one successful child through completed parent frames.
     *
     * @param frames active frames
     * @param value successful child value
     * @return completed root or next child to process
     */
    @NotNull
    private static Completion complete(@NotNull final ArrayDeque<Frame> frames, @NotNull final XiniValue value) {
        XiniValue result = value;
        while (!frames.isEmpty()) {
            final Frame frame = frames.getLast();
            if (frame.secret() != null) {
                frames.removeLast();
                result = XiniValue.secret(result);
                continue;
            }
            frame.accept(result);
            if (frame.hasNext()) {
                return new Completion(false, frame.nextValue(), frame.childType());
            }
            frames.removeLast();
            result = frame.finish();
        }
        return new Completion(true, result, result.type());
    }

    /**
     * Conforms one non-composite, non-secret value.
     *
     * @param original stored leaf
     * @param expected non-optional expected type
     * @param types named-type resolver
     * @param quantityCache last quantity evaluator used by this conformance walk
     * @return leaf result
     */
    @NotNull
    private static Conformance conformLeaf(@NotNull final XiniValue original, @NotNull final XiniType expected,
                                           @NotNull final TypeResolver types,
                                           @NotNull final QuantityCache quantityCache) {
        if (original instanceof XiniValue.Script) {
            return Conformance.conforming(original);
        }
        if (isEmpty(original)) {
            return expected.equals(XiniType.STRING) ? Conformance.conforming(original)
                    : Conformance.failure(Conformance.Outcome.EMPTY, original, expected, "", -1);
        }
        final XiniValue value = unadapt(original);
        if (expected.equals(XiniType.STRING)) {
            return string(value, expected);
        }
        if (expected.equals(XiniType.CHAR)) {
            return character(value, expected);
        }
        if (expected.equals(XiniType.BOOLEAN)) {
            return value instanceof XiniValue.Bool ? Conformance.conforming(value)
                    : mismatch(value, expected);
        }
        if (expected.minValue() != null) {
            return integer(value, expected);
        }
        if (expected.equals(XiniType.BIGINT)) {
            return bigint(value, expected);
        }
        if (expected.equals(XiniType.DECIMAL)) {
            return decimal(value, expected);
        }
        if (expected.equals(XiniType.FLOAT) || expected.equals(XiniType.DOUBLE)) {
            return real(value, expected);
        }
        if (isFixedScalar(expected)) {
            return value.type().equals(expected) ? Conformance.conforming(value) : mismatch(value, expected);
        }
        if (expected.equals(XiniType.PATH) || expected.equals(XiniType.URI)) {
            return typedText(value, expected);
        }
        if (expected.kind() == XiniValueKind.TYPED) {
            return named(value, expected, types);
        }
        if (expected.kind() == XiniValueKind.QUANTITY) {
            return quantity(value, expected, quantityCache);
        }
        return mismatch(value, expected);
    }

    /**
     * Conforms an exact quantity carrier or a bare unit literal of the expected quantity type.
     *
     * @param value candidate leaf
     * @param expected non-optional quantity type
     * @param cache evaluator cache confined to the current walk
     * @return quantity value or a precise unit-literal failure
     */
    @NotNull
    private static Conformance quantity(@NotNull final XiniValue value, @NotNull final XiniType expected,
                                        @NotNull final QuantityCache cache) {
        if (value instanceof XiniValue.Quantity) {
            return value.type().equals(expected) ? Conformance.conforming(value) : mismatch(value, expected);
        }
        if (!LiteralClassifier.isBareText(value)) {
            return mismatch(value, expected);
        }
        final UnitLiteralShape shape = UnitLiteralShape.split(((XiniValue.Text) value).value());
        if (shape == null) {
            return mismatch(value, expected);
        }
        final UnitLiterals.Evaluation evaluation = cache.forType(expected).evaluate(shape);
        return switch (evaluation.outcome()) {
            case VALUE -> Conformance.conforming(new XiniValue.Quantity(
                    XiniQuantity.of(expected, Objects.requireNonNull(evaluation.count(), "evaluation.count")),
                    value.sourceText()));
            case UNKNOWN_UNIT -> Conformance.failure(Conformance.Outcome.UNKNOWN_UNIT, value, expected, "",
                    evaluation.part());
            case NOT_DESCENDING -> Conformance.failure(Conformance.Outcome.UNITS_NOT_DESCENDING, value, expected, "",
                    evaluation.part());
            case FRACTION_NOT_LAST -> Conformance.failure(Conformance.Outcome.FRACTION_NOT_LAST, value, expected, "",
                    evaluation.part());
            case NOT_WHOLE -> failure(Conformance.Outcome.NOT_EXACT, value, expected);
            case OUT_OF_RANGE -> failure(Conformance.Outcome.OUT_OF_RANGE, value, expected);
            case NOT_UNIT_SHAPED, SIGN_NOT_ALLOWED, TOO_MANY_PARTS -> mismatch(value, expected);
        };
    }

    /**
     * Tests the grammar's empty value representation.
     *
     * @param value candidate value
     * @return whether decoded and source text are both empty
     */
    private static boolean isEmpty(@NotNull final XiniValue value) {
        return value instanceof final XiniValue.Text text && text.value().isEmpty()
                && "".equals(text.sourceText());
    }

    /**
     * Restores a sibling-adapted number to the value implied by its own retained spelling.
     *
     * @param value stored value
     * @return independently classified equal number, or the stored value
     */
    @NotNull
    private static XiniValue unadapt(@NotNull final XiniValue value) {
        if (!value.isAdaptable() || value.sourceText() == null
                || (!(value instanceof XiniValue.Int) && !(value instanceof XiniValue.Real))) {
            return value;
        }
        final XiniValue parsed = LiteralClassifier.classify(value.sourceText()).value();
        if (parsed != null && parsed.isAdaptable()
                && (parsed instanceof XiniValue.Int || parsed instanceof XiniValue.Real)
                && sameNumber(value, parsed)) {
            return parsed;
        }
        return value;
    }

    /**
     * Compares adaptable integer and binary-real carriers by their mathematical value.
     *
     * @param first first numeric carrier
     * @param second second numeric carrier
     * @return whether both represent the same number
     */
    private static boolean sameNumber(@NotNull final XiniValue first, @NotNull final XiniValue second) {
        if (first instanceof final XiniValue.Int left && second instanceof final XiniValue.Int right) {
            return left.value().equals(right.value());
        }
        if (first instanceof final XiniValue.Real left && second instanceof final XiniValue.Real right) {
            return Double.compare(left.value(), right.value()) == 0;
        }
        final XiniValue.Int integer = first instanceof final XiniValue.Int item
                ? item : (XiniValue.Int) second;
        final XiniValue.Real real = first instanceof final XiniValue.Real item
                ? item : (XiniValue.Real) second;
        return Double.isFinite(real.value())
                && new BigDecimal(integer.value()).compareTo(new BigDecimal(real.value())) == 0;
    }

    /**
     * Conforms scalar literal content to string.
     *
     * @param value stored scalar
     * @param expected string type
     * @return string or mismatch result
     */
    @NotNull
    private static Conformance string(@NotNull final XiniValue value, @NotNull final XiniType expected) {
        if (value instanceof final XiniValue.Text text) {
            return text.type().equals(XiniType.STRING) ? Conformance.conforming(text)
                    : Conformance.conforming(new XiniValue.Text(text.value(), XiniType.STRING, text.sourceText()));
        }
        final String content = content(value);
        return content == null ? mismatch(value, expected)
                : Conformance.conforming(new XiniValue.Text(content, XiniType.STRING, value.sourceText()));
    }

    /**
     * Conforms scalar literal content to a character.
     *
     * @param value stored scalar
     * @param expected character type
     * @return character, length or mismatch result
     */
    @NotNull
    private static Conformance character(@NotNull final XiniValue value, @NotNull final XiniType expected) {
        final String content = content(value);
        if (content == null) {
            return mismatch(value, expected);
        }
        final int count = content.codePointCount(0, content.length());
        return count == 1
                ? Conformance.conforming(new XiniValue.Text(content, XiniType.CHAR, value.sourceText()))
                : Conformance.failure(Conformance.Outcome.CHAR_LENGTH, value, expected, "", count);
    }

    /**
     * Conforms one sized integer declaration.
     *
     * @param value candidate value
     * @param expected sized integer type
     * @return integer, range or mismatch result
     */
    @NotNull
    private static Conformance integer(@NotNull final XiniValue value, @NotNull final XiniType expected) {
        if (value instanceof final XiniValue.Int integer) {
            if (!integer.isAdaptable()) {
                return integer.type().equals(expected) ? Conformance.conforming(integer) : mismatch(value, expected);
            }
            if (!fits(integer.value(), expected)) {
                return failure(Conformance.Outcome.OUT_OF_RANGE, value, expected);
            }
            return Conformance.conforming(new XiniValue.Int(integer.value(), expected, false, integer.sourceText()));
        }
        final NumberText number = numberText(value);
        if (number != null && number.integer()) {
            if (number.suffix() == LiteralStyle.NO_SUFFIX || (expected.equals(XiniType.LONG)
                    && (number.suffix() == 'L' || number.suffix() == 'l'))) {
                return failure(Conformance.Outcome.OUT_OF_RANGE, value, expected);
            }
        }
        return mismatch(value, expected);
    }

    /**
     * Conforms an arbitrary-precision integer declaration.
     *
     * @param value candidate value
     * @param expected bigint type
     * @return bigint, range or mismatch result
     */
    @NotNull
    private static Conformance bigint(@NotNull final XiniValue value, @NotNull final XiniType expected) {
        if (value instanceof final XiniValue.Int integer) {
            if (!integer.isAdaptable()) {
                return integer.type().equals(expected) ? Conformance.conforming(integer) : mismatch(value, expected);
            }
            return Conformance.conforming(new XiniValue.Int(integer.value(), expected, false, integer.sourceText()));
        }
        final NumberText number = numberText(value);
        if (number != null && number.integer() && number.suffix() == LiteralStyle.NO_SUFFIX) {
            final BigInteger decoded = ConversionTexts.bigInteger(number.text(), number.radix());
            return decoded == null ? failure(Conformance.Outcome.OUT_OF_RANGE, value, expected)
                    : Conformance.conforming(new XiniValue.Int(decoded, expected, false, number.text()));
        }
        return mismatch(value, expected);
    }

    /**
     * Conforms an exact decimal declaration.
     *
     * @param value candidate value
     * @param expected decimal type
     * @return decimal, range or mismatch result
     */
    @NotNull
    private static Conformance decimal(@NotNull final XiniValue value, @NotNull final XiniType expected) {
        if (value instanceof final XiniValue.Decimal decimal) {
            return Conformance.conforming(decimal);
        }
        if ((value instanceof XiniValue.Int || value instanceof XiniValue.Real) && value.isAdaptable()) {
            final XiniConversion.Outcome converted = SecretPayloads.convert(value, expected);
            if (converted instanceof final XiniConversion.Converted success
                    && success.value() instanceof final BigDecimal number) {
                return Conformance.conforming(new XiniValue.Decimal(number, value.sourceText()));
            }
            return converted instanceof XiniConversion.OutOfRange
                    ? failure(Conformance.Outcome.OUT_OF_RANGE, value, expected) : mismatch(value, expected);
        }
        final NumberText number = numberText(value);
        if (number != null && number.suffix() == LiteralStyle.NO_SUFFIX) {
            final BigDecimal decoded;
            if (number.integer() && number.radix() != 10) {
                final BigInteger integer = ConversionTexts.bigInteger(number.text(), number.radix());
                decoded = integer == null ? null : new BigDecimal(integer);
            } else {
                decoded = ConversionTexts.decimal(number.text());
            }
            return decoded == null ? failure(Conformance.Outcome.OUT_OF_RANGE, value, expected)
                    : Conformance.conforming(new XiniValue.Decimal(decoded, number.text()));
        }
        return mismatch(value, expected);
    }

    /**
     * Conforms one binary floating-point declaration.
     *
     * @param value candidate value
     * @param expected float or double type
     * @return real, range, exactness or mismatch result
     */
    @NotNull
    private static Conformance real(@NotNull final XiniValue value, @NotNull final XiniType expected) {
        if (value instanceof final XiniValue.Real real && !real.isAdaptable()) {
            return real.type().equals(expected) ? Conformance.conforming(real) : mismatch(value, expected);
        }
        if ((value instanceof XiniValue.Int || value instanceof XiniValue.Real) && value.isAdaptable()) {
            final XiniConversion.Outcome converted = SecretPayloads.convert(value, expected);
            if (converted instanceof final XiniConversion.Converted success
                    && success.value() instanceof Number number) {
                return Conformance.conforming(new XiniValue.Real(number.doubleValue(), expected, false,
                        value.sourceText()));
            }
            if (converted instanceof XiniConversion.OutOfRange) {
                return failure(value instanceof XiniValue.Int ? Conformance.Outcome.NOT_EXACT
                        : Conformance.Outcome.OUT_OF_RANGE, value, expected);
            }
            return mismatch(value, expected);
        }
        final NumberText number = numberText(value);
        if (number == null) {
            return mismatch(value, expected);
        }
        if (number.integer() && number.suffix() == LiteralStyle.NO_SUFFIX) {
            final BigInteger integer = ConversionTexts.bigInteger(number.text(), number.radix());
            if (integer == null) {
                return failure(Conformance.Outcome.OUT_OF_RANGE, value, expected);
            }
            final double carrier = expected.equals(XiniType.FLOAT)
                    ? (double) integer.floatValue() : integer.doubleValue();
            if (!Double.isFinite(carrier)) {
                return failure(Conformance.Outcome.NOT_EXACT, value, expected);
            }
            final BigDecimal represented = expected.equals(XiniType.FLOAT)
                    ? new BigDecimal((float) carrier) : new BigDecimal(carrier);
            if (new BigDecimal(integer).compareTo(represented) != 0) {
                return failure(Conformance.Outcome.NOT_EXACT, value, expected);
            }
            return Conformance.conforming(new XiniValue.Real(carrier, expected, false, number.text()));
        }
        final char suffix = number.suffix();
        final boolean matchingSuffix = suffix == LiteralStyle.NO_SUFFIX || (expected.equals(XiniType.FLOAT)
                ? suffix == 'F' || suffix == 'f' : suffix == 'D' || suffix == 'd');
        return matchingSuffix ? failure(Conformance.Outcome.OUT_OF_RANGE, value, expected) : mismatch(value, expected);
    }

    /**
     * Conforms text to the platform-independent path or parsed URI type.
     *
     * @param value candidate scalar
     * @param expected path or URI type
     * @return typed text or invalid-text result
     */
    @NotNull
    private static Conformance typedText(@NotNull final XiniValue value, @NotNull final XiniType expected) {
        if (value instanceof final XiniValue.Typed typed && typed.type().equals(expected)) {
            return Conformance.conforming(typed);
        }
        final String content = content(value);
        if (content == null) {
            return mismatch(value, expected);
        }
        final boolean valid = expected.equals(XiniType.PATH) ? !content.isEmpty() && content.indexOf('\0') < 0
                : validUri(content);
        return valid ? Conformance.conforming(new XiniValue.Typed(expected, content, value.sourceText()))
                : failure(Conformance.Outcome.INVALID_TEXT, value, expected);
    }

    /**
     * Tests URI syntax without resolving or opening the reference.
     *
     * @param text candidate URI reference
     * @return whether the JDK URI parser accepts it
     */
    private static boolean validUri(@NotNull final String text) {
        try {
            new URI(text);
            return true;
        } catch (final URISyntaxException ignored) {
            return false;
        }
    }

    /**
     * Conforms a bare variant to one named type.
     *
     * @param value candidate value
     * @param expected named type
     * @param types declaration resolver
     * @return struct, unknown-variant or mismatch result
     */
    @NotNull
    private static Conformance named(@NotNull final XiniValue value, @NotNull final XiniType expected,
                                     @NotNull final TypeResolver types) {
        if (value instanceof final XiniValue.Struct struct && struct.type().equals(expected)) {
            return Conformance.conforming(struct);
        }
        final List<String> variants = types.enumVariants(expected.name());
        if (variants == null || !LiteralClassifier.isBareText(value)) {
            return mismatch(value, expected);
        }
        final String variant = ((XiniValue.Text) value).value();
        if (variants.contains(variant)) {
            return Conformance.conforming(new XiniValue.Struct(expected, variant, List.of()));
        }
        return failure(Conformance.Outcome.UNKNOWN_VARIANT, value, expected);
    }

    /**
     * Returns scalar literal content accepted by string-like declared types.
     *
     * @param value candidate scalar
     * @return decoded or retained content, or {@code null} for a non-text-like value
     */
    @Nullable
    private static String content(@NotNull final XiniValue value) {
        if (value instanceof final XiniValue.Text text) {
            return text.value();
        }
        return switch (value) {
            case XiniValue.Bool _, XiniValue.Real _, XiniValue.DurationValue _, XiniValue.PeriodValue _,
                    XiniValue.Size _, XiniValue.Temporal _ -> sourceOrText(value);
            case XiniValue.Int integer -> integerContent(integer);
            default -> null;
        };
    }

    /**
     * Returns retained source spelling when one exists.
     *
     * @param value literal carrier
     * @return retained source spelling or canonical text
     */
    @NotNull
    private static String sourceOrText(@NotNull final XiniValue value) {
        return value.sourceText() == null ? value.text() : value.sourceText();
    }

    /**
     * Uses source text only when it still describes the integer's exact mathematical value.
     *
     * @param value integer whose source spelling may be retained
     * @return validated source spelling or canonical integer text
     */
    @NotNull
    private static String integerContent(@NotNull final XiniValue.Int value) {
        final String source = value.sourceText();
        if (source == null) {
            return value.value().toString();
        }
        final XiniValue inferred = LiteralClassifier.classify(source).value();
        return inferred instanceof XiniValue.Int && sameNumber(value, inferred) ? source : value.value().toString();
    }

    /**
     * Reports whether a type uses an already typed literal carrier.
     *
     * @param type expected type
     * @return whether exact type equality is the conformance rule
     */
    private static boolean isFixedScalar(@NotNull final XiniType type) {
        return type.equals(XiniType.DURATION) || type.equals(XiniType.PERIOD) || type.equals(XiniType.SIZE)
                || type.equals(XiniType.DATE) || type.equals(XiniType.TIME) || type.equals(XiniType.DATETIME)
                || type.equals(XiniType.OFFSET_DATETIME);
    }

    /**
     * Extracts deferred number shape from bare text.
     *
     * @param value candidate value
     * @return number text facts, or {@code null}
     */
    @Nullable
    private static NumberText numberText(@NotNull final XiniValue value) {
        if (!LiteralClassifier.isBareText(value)) {
            return null;
        }
        final String text = ((XiniValue.Text) value).value();
        final ClassifiedLiteral classified = LiteralClassifier.classify(text);
        if (!classified.isText()) {
            return null;
        }
        final LiteralStyle.Form form = classified.style().form();
        if (form != LiteralStyle.Form.INTEGER && form != LiteralStyle.Form.FLOAT) {
            return null;
        }
        return new NumberText(text, form == LiteralStyle.Form.INTEGER, classified.style().radix(),
                classified.style().suffix());
    }

    /**
     * Tests an integer against inclusive type bounds.
     *
     * @param value integer value
     * @param type sized integer type
     * @return whether the value lies inside both bounds
     */
    private static boolean fits(@NotNull final BigInteger value, @NotNull final XiniType type) {
        return value.compareTo(Objects.requireNonNull(type.minValue(), "minValue")) >= 0
                && value.compareTo(Objects.requireNonNull(type.maxValue(), "maxValue")) <= 0;
    }

    /**
     * Creates a mismatch result at a leaf.
     *
     * @param value offending value
     * @param expected expected type
     * @return mismatch result
     */
    @NotNull
    private static Conformance mismatch(@NotNull final XiniValue value, @NotNull final XiniType expected) {
        return failure(Conformance.Outcome.MISMATCH, value, expected);
    }

    /**
     * Creates a failed leaf result.
     *
     * @param outcome failure category
     * @param value offending value
     * @param expected expected type
     * @return failure result
     */
    @NotNull
    private static Conformance failure(@NotNull final Conformance.Outcome outcome, @NotNull final XiniValue value,
                                       @NotNull final XiniType expected) {
        return Conformance.failure(outcome, value, expected, "", -1);
    }

    /**
     * Finds the outermost active secret frame.
     *
     * @param frames active frames
     * @return secret frame, or {@code null}
     */
    @Nullable
    private static Frame firstSecret(@NotNull final ArrayDeque<Frame> frames) {
        for (final Frame frame : frames) {
            if (frame.secret() != null) {
                return frame;
            }
        }
        return null;
    }

    /**
     * Renders the selected child of each active composite frame.
     *
     * @param frames active frames
     * @return outer-to-inner position
     */
    @NotNull
    private static String at(@NotNull final ArrayDeque<Frame> frames) {
        final StringBuilder result = new StringBuilder();
        for (final Frame frame : frames) {
            frame.appendPosition(result);
        }
        return result.toString();
    }

    /**
     * Reuses the evaluator for consecutive leaves of one quantity type.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class QuantityCache {
        /**
         * Last quantity type requested by the walk.
         */
        @Nullable
        private XiniType type;
        /**
         * Evaluator corresponding to {@link #type}.
         */
        @Nullable
        private UnitLiterals literals;

        /**
         * Creates an initially empty cache.
         */
        QuantityCache() {
        }

        /**
         * Returns an evaluator for one quantity type, rebuilding only when the type changes.
         *
         * @param expected non-optional quantity type
         * @return evaluator for the type
         */
        @NotNull
        private UnitLiterals forType(@NotNull final XiniType expected) {
            if (!expected.equals(this.type)) {
                this.type = expected;
                this.literals = UnitLiterals.of(expected);
            }
            return Objects.requireNonNull(this.literals, "literals");
        }
    }

    /**
     * Holds one active secret, list or map level.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {
        /**
         * Original secret, or {@code null} for composites.
         */
        @Nullable private final XiniValue.Secret secret;
        /**
         * Original list, or {@code null} for other frames.
         */
        @Nullable private final XiniValue.ListValue list;
        /**
         * Original map, or {@code null} for other frames.
         */
        @Nullable private final XiniValue.MapValue map;
        /**
         * Type expected at this level.
         */
        @NotNull private final XiniType type;
        /**
         * Type expected for each child.
         */
        @NotNull private final XiniType childType;
        /**
         * Conformed list children.
         */
        @Nullable private final List<XiniValue> listOutput;
        /**
         * Conformed map children.
         */
        @Nullable private final Map<String, XiniValue> mapOutput;
        /**
         * Map iterator.
         */
        @Nullable private final Iterator<Map.Entry<String, XiniValue>> mapIterator;
        /**
         * Current list index.
         */
        private int index;
        /**
         * Current map entry.
         */
        @Nullable private Map.Entry<String, XiniValue> entry;

        /**
         * Stores one active frame.
         *
         * @param secret original secret
         * @param list original list
         * @param map original map
         * @param type expected type
         * @param childType child type
         * @param listOutput list output
         * @param mapOutput map output
         * @param mapIterator map iterator
         */
        private Frame(@Nullable final XiniValue.Secret secret, @Nullable final XiniValue.ListValue list,
                      @Nullable final XiniValue.MapValue map, @NotNull final XiniType type,
                      @NotNull final XiniType childType, @Nullable final List<XiniValue> listOutput,
                      @Nullable final Map<String, XiniValue> mapOutput,
                      @Nullable final Iterator<Map.Entry<String, XiniValue>> mapIterator) {
            this.secret = secret;
            this.list = list;
            this.map = map;
            this.type = type;
            this.childType = childType;
            this.listOutput = listOutput;
            this.mapOutput = mapOutput;
            this.mapIterator = mapIterator;
        }

        /**
         * Creates a secret wrapper frame.
         *
         * @param secret original mask
         * @param type expected top-level type
         * @return active frame
         */
        @NotNull
        private static Frame secret(@NotNull final XiniValue.Secret secret, @NotNull final XiniType type) {
            return new Frame(secret, null, null, type, type, null, null, null);
        }

        /**
         * Creates a list traversal frame.
         *
         * @param list original list
         * @param type expected list type
         * @param childType expected element type
         * @return active frame
         */
        @NotNull
        private static Frame list(@NotNull final XiniValue.ListValue list, @NotNull final XiniType type,
                                  @NotNull final XiniType childType) {
            return new Frame(null, list, null, type, childType, new ArrayList<>(list.elements().size()),
                    null, null);
        }

        /**
         * Creates a map traversal frame.
         *
         * @param map original map
         * @param type expected map type
         * @param childType expected value type
         * @return active frame
         */
        @NotNull
        private static Frame map(@NotNull final XiniValue.MapValue map, @NotNull final XiniType type,
                                 @NotNull final XiniType childType) {
            final Iterator<Map.Entry<String, XiniValue>> iterator = map.entries().entrySet().iterator();
            final Frame frame = new Frame(null, null, map, type, childType, null, new LinkedHashMap<>(), iterator);
            frame.entry = iterator.next();
            return frame;
        }

        /**
         * Returns the original secret when this is a mask frame.
         *
         * @return secret or {@code null}
         */
        @Nullable
        private XiniValue.Secret secret() {
            return this.secret;
        }

        /**
         * Returns the type expected at this level.
         *
         * @return non-optional expected type
         */
        @NotNull
        private XiniType type() {
            return this.type;
        }

        /**
         * Returns the type expected for the selected child.
         *
         * @return non-optional child type
         */
        @NotNull
        private XiniType childType() {
            return this.childType;
        }

        /**
         * Returns the selected child value.
         *
         * @return next value to conform
         */
        @NotNull
        private XiniValue nextValue() {
            if (this.list != null) {
                return this.list.elements().get(this.index);
            }
            return Objects.requireNonNull(this.entry, "entry").getValue();
        }

        /**
         * Accepts one successfully conformed child.
         *
         * @param value conformed child
         * @throws NullPointerException if {@code value} is {@code null}
         */
        private void accept(@NotNull final XiniValue value) {
            if (this.secret != null) {
                Objects.requireNonNull(value, "value");
            } else if (this.list != null) {
                Objects.requireNonNull(this.listOutput, "listOutput").add(value);
                this.index++;
            } else {
                Objects.requireNonNull(this.mapOutput, "mapOutput").put(
                        Objects.requireNonNull(this.entry, "entry").getKey(), value);
                final Iterator<Map.Entry<String, XiniValue>> iterator =
                        Objects.requireNonNull(this.mapIterator, "mapIterator");
                this.entry = iterator.hasNext() ? iterator.next() : null;
            }
        }

        /**
         * Reports whether another composite child remains.
         *
         * @return whether traversal continues
         */
        private boolean hasNext() {
            return this.list != null ? this.index < this.list.elements().size()
                    : this.map != null && this.entry != null;
        }

        /**
         * Builds the completed value at this frame.
         *
         * @return conformed composite
         * @throws IllegalStateException if called on a secret wrapper frame
         */
        @NotNull
        private XiniValue finish() {
            if (this.secret != null) {
                throw new IllegalStateException("secret completion needs its child value");
            }
            if (this.list != null) {
                return new XiniValue.ListValue(Objects.requireNonNull(this.listOutput, "listOutput"), this.type,
                        this.list.sourceText());
            }
            return new XiniValue.MapValue(Objects.requireNonNull(this.mapOutput, "mapOutput"), this.type,
                    Objects.requireNonNull(this.map, "map").sourceText());
        }

        /**
         * Appends the selected child position after a failure.
         *
         * @param target failure-position builder
         */
        private void appendPosition(@NotNull final StringBuilder target) {
            if (this.list != null) {
                target.append('[').append(this.index).append(']');
            } else if (this.map != null) {
                target.append("[\"").append(ConversionTexts.displayKey(
                        Objects.requireNonNull(this.entry, "entry").getKey())).append("\"]");
            }
        }
    }

    /**
     * Carries either a completed root or the next child and its type.
     *
     * @param finished whether {@code value} is the completed root
     * @param value completed root or next child
     * @param type expected type for a next child
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Completion(boolean finished, @NotNull XiniValue value, @NotNull XiniType type) {
    }

    /**
     * Holds the syntax facts of an out-of-range number-shaped text value.
     *
     * @param text exact source text
     * @param integer whether the shape is integer rather than real
     * @param radix integer radix
     * @param suffix numeric suffix or zero
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NumberText(@NotNull String text, boolean integer, int radix, char suffix) {
    }
}
