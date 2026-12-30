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
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Classifies one complete unquoted bare value and prints canonical scalar literals.
 *
 * <p>Classification never trims or unquotes. The whole supplied character sequence must match one grammar; otherwise
 * the exact text is retained with no typed value. Attempts run in fixed precedence: boolean, integer, floating point,
 * built-in unit literal, period, date or time, then text. Invalid fields and numeric range failures are text with a
 * context-free finding that a later entry pass may bind to a diagnostic.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=classifyLiteral :
 * final ClassifiedLiteral literal = LiteralClassifier.classify("0xFF_FF");
 * final XiniValue value = literal.value();
 * if (value == null) {
 *     throw new IllegalStateException("text");
 * }
 * return List.of(literal.kind(), value.type().name(), value.toJava(), literal.style().radix());
 * }
 * <!-- @formatter:on -->
 *
 * <p>A declaration conforms adaptable literals but rejects a fixed literal of another type.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=conformValue :
 * final Conformance conformed = LiteralClassifier.conform(
 *         ValueInference.inferBare("19.90", 0).value(), XiniType.DECIMAL);
 * final Conformance rejected = LiteralClassifier.conform(
 *         ValueInference.inferBare("5L", 0).value(), XiniType.INT);
 * return List.of(conformed.value().toJava(), rejected.outcome());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance and thread safety</h2>
 * Each attempt is iterative. Classification takes linear time in the held value text and has no cancellation overload;
 * the caller's source-size limit bounds the text. No regular expression or Unicode case folding is used. The class has
 * no mutable state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassifiedLiteral
 */
@ApiStatus.Experimental
@SuppressWarnings("removal") // the deprecated nested types leave the public API in 1.0, not this code
public final class LiteralClassifier {

    /**
     * The bare spelling that an export writes in place of a redacted value.
     *
     * <p>A XINI file never loads it: the loader refuses the bare value with {@code XINI1033} under every type and
     * without one. A quoted {@code "<redacted>"} and a value read at INI level are ordinary text.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final String REDACTED = "<redacted>";

    /**
     * Prevents construction of the stateless classifier.
     */
    private LiteralClassifier() {
    }

    /**
     * Classifies one complete bare value without trimming or unquoting it.
     *
     * <p>Any non-null character sequence, including U+0000 and unpaired surrogates, returns a result. A result contains
     * at most one context-free finding. Typed values retain the copied text as their exact source spelling.
     *
     * @param text complete lexer-delivered bare text
     * @return the immutable classification result
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalStateException if a validated numeric range is rejected by a framework decoder
     */
    @NotNull
    @Contract(pure = true)
    public static ClassifiedLiteral classify(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        final String source = text.toString();
        if (source.isEmpty()) {
            return plainText(source);
        }
        if (source.equals("true") || source.equals("false")) {
            final LiteralStyle style = new LiteralStyle.Builder(LiteralStyle.Form.BOOLEAN).build();
            return new ClassifiedLiteral(source, new XiniValue.Bool(Boolean.parseBoolean(source), source), style,
                    List.of());
        }
        final ClassifiedLiteral integer = NumberForms.integer(source);
        if (integer != null) {
            return integer;
        }
        final ClassifiedLiteral real = NumberForms.real(source);
        if (real != null) {
            return real;
        }
        final char first = source.charAt(0);
        if ((first >= '0' && first <= '9') || first == '+' || first == '-') {
            final UnitLiteralShape shape = UnitLiteralShape.split(source);
            if (shape != null) {
                final ClassifiedLiteral unit = classifyUnit(source, shape);
                if (unit != null) {
                    return unit;
                }
            }
        }
        final ClassifiedLiteral period = TemporalForms.period(source);
        if (period != null) {
            return period;
        }
        final ClassifiedLiteral temporal = TemporalForms.temporal(source);
        if (temporal != null) {
            return temporal;
        }
        final LiteralFinding near = NearLiterals.find(source);
        if (near != null) {
            return new ClassifiedLiteral(source, null, LiteralStyle.TEXT, List.of(near));
        }
        if (source.length() >= 2 && (source.charAt(0) == ';' || source.charAt(0) == '#')
                && (source.charAt(1) == ' ' || source.charAt(1) == '\t')) {
            return new ClassifiedLiteral(source, null, LiteralStyle.TEXT,
                    List.of(new LiteralFinding(LiteralFinding.Kind.COMMENT_LIKE_VALUE, null,
                            Character.toString(source.charAt(0)))));
        }
        return plainText(source);
    }

    /**
     * Conforms one value to a declared type without a named-type resolver.
     *
     * <p>Optionality permits absence and therefore does not change conformance of a present value. Composite values are
     * traversed iteratively, the first source-order failure ends the walk, and a script value is returned unchanged for
     * the script checker. Fixed numeric literals must already have the declared type. A quantity type conforms bare
     * text only when it is a case-exact, whole, in-range unit literal of that quantity type. Failures distinguish
     * unknown units, non-descending units and a fraction before the final amount.
     *
     * @param value value to conform
     * @param type declared type, including its optional marker
     * @return immutable success or precise failure
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    public static Conformance conform(@NotNull final XiniValue value, @NotNull final XiniType type) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(type, "type");
        return TypeConformer.conform(value, type, TypeResolver.NONE, Cancellation.NONE);
    }

    /**
     * Conforms one value to a declared type with named-type resolution and cancellation.
     *
     * <p>The operation is linear in the held value tree and source texts it classifies. It checks cancellation before
     * work and at least every 1,024 leaves. A named type conforms bare text only when {@code types} exposes enum
     * variants containing that exact text; an unresolved named type yields a mismatch. A quantity type evaluates bare
     * unit-literal text against its own case-exact units and reports precise unit, ordering and fraction outcomes.
     *
     * @param value value to conform
     * @param type declared type, including its optional marker
     * @param types resolver for named types in the declaring file
     * @param cancellation cooperative cancellation token
     * @return immutable success or precise failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    public static Conformance conform(@NotNull final XiniValue value, @NotNull final XiniType type,
                                      @NotNull final TypeResolver types,
                                      @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(types, "types");
        Objects.requireNonNull(cancellation, "cancellation");
        return TypeConformer.conform(value, type, types, cancellation);
    }

    /**
     * Classifies an INI-level bare text value at typed-access time.
     *
     * <p>Only a {@link XiniValue.Text} whose decoded text equals its retained source spelling is classified. A quoted
     * value, leading-zero text, composite, script, secret and source-free text is returned as the identical instance.
     * Applying the operation more than once yields the same value.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=accessIniValue :
     * final XiniValue bare = new XiniValue.Text("8080", XiniType.STRING, "8080");
     * final XiniValue quoted = new XiniValue.Text("8080", XiniType.STRING, "\"8080\"");
     * return List.of(LiteralClassifier.accessValue(bare).kind(), LiteralClassifier.accessValue(quoted).kind());
     * }
     * <!-- @formatter:on -->
     *
     * @param value stored INI-level value
     * @return classified bare literal or the identical input value
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static XiniValue accessValue(@NotNull final XiniValue value) {
        Objects.requireNonNull(value, "value");
        if (!isBareText(value)) {
            return value;
        }
        final XiniValue classified = classify(((XiniValue.Text) value).value()).value();
        return classified == null ? value : classified;
    }

    /**
     * Reports whether a value is unquoted text with an exact retained spelling.
     *
     * @param value candidate value
     * @return whether the value is string text whose decoded text equals its non-null source text
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isBareText(@NotNull final XiniValue value) {
        Objects.requireNonNull(value, "value");
        return value instanceof final XiniValue.Text text && text.type().equals(XiniType.STRING)
                && text.sourceText() != null && text.sourceText().equals(text.value());
    }

    /**
     * Prints the context-free canonical bare literal of a scalar value.
     *
     * <p>Source text is ignored. Composite, decimal, text, quantity, typed, script and secret values return
     * {@code null} because no context-free bare literal reads back as the same value. A printed integer of a type other
     * than {@code int} or {@code long} may classify with a default integer type; an integer outside the inferred 64-bit
     * range
     * classifies as text. A {@code float} NaN or infinity classifies as {@code double}. Every other non-null result
     * classifies to an equal carrier and type.
     *
     * @param value the typed value to print
     * @return the canonical bare literal, or {@code null} when context is required
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String print(@NotNull final XiniValue value) {
        Objects.requireNonNull(value, "value");
        return switch (value) {
            case XiniValue.Bool item -> Boolean.toString(item.value());
            case XiniValue.Int item -> printInteger(item);
            case XiniValue.Real item -> printReal(item);
            case XiniValue.DurationValue item -> UnitLiterals.DURATION.print(durationNanos(item.value()));
            case XiniValue.PeriodValue item -> new XiniValue.PeriodValue(item.value(), null).text();
            case XiniValue.Size item -> UnitLiterals.SIZE.printLike(item.bytes(), item.sourceText());
            case XiniValue.Temporal item -> new XiniValue.Temporal(item.value(), item.type(), null).text();
            case XiniValue.Decimal decimal -> null;
            case XiniValue.Text text -> null;
            case XiniValue.Quantity quantity -> null;
            case XiniValue.ListValue list -> null;
            case XiniValue.MapValue map -> null;
            case XiniValue.Struct struct -> null;
            case XiniValue.Typed typed -> null;
            case XiniValue.Script script -> null;
            case XiniValue.Secret secret -> null;
        };
    }

    /**
     * Evaluates a syntactically recognized built-in unit literal.
     *
     * @param text exact source text
     * @param shape split shape
     * @return a terminal classification, or {@code null} when semantic unit rules make it plain text
     */
    @Nullable
    private static ClassifiedLiteral classifyUnit(@NotNull final String text,
                                                  @NotNull final UnitLiteralShape shape) {
        final UnitLiterals literals;
        final LiteralStyle.Form form;
        final String baseUnit;
        if (shape.category() == UnitLiteralShape.Category.DURATION) {
            literals = UnitLiterals.DURATION;
            form = LiteralStyle.Form.DURATION;
            baseUnit = "nanoseconds";
        } else if (shape.category() == UnitLiteralShape.Category.SIZE) {
            literals = UnitLiterals.SIZE;
            form = LiteralStyle.Form.SIZE;
            baseUnit = "bytes";
        } else {
            return null;
        }
        final UnitLiterals.Evaluation evaluation = literals.evaluate(shape);
        if (evaluation.outcome() == UnitLiterals.Outcome.NOT_DESCENDING
                || evaluation.outcome() == UnitLiterals.Outcome.FRACTION_NOT_LAST
                || evaluation.outcome() == UnitLiterals.Outcome.SIGN_NOT_ALLOWED
                || evaluation.outcome() == UnitLiterals.Outcome.TOO_MANY_PARTS) {
            return null;
        }
        final LiteralStyle style = unitStyle(shape, form);
        if (evaluation.outcome() == UnitLiterals.Outcome.NOT_WHOLE) {
            return new ClassifiedLiteral(text, null, style,
                    List.of(new LiteralFinding(LiteralFinding.Kind.FRACTIONAL_BASE_UNIT, baseUnit, null)));
        }
        if (evaluation.outcome() == UnitLiterals.Outcome.OUT_OF_RANGE) {
            final String subject = form == LiteralStyle.Form.DURATION ? "a duration" : "a size";
            return new ClassifiedLiteral(text, null, style,
                    List.of(new LiteralFinding(LiteralFinding.Kind.NUMBER_OUT_OF_RANGE, subject, null)));
        }
        if (evaluation.outcome() != UnitLiterals.Outcome.VALUE) {
            return null;
        }
        final BigInteger count = Objects.requireNonNull(evaluation.count(), "evaluation.count");
        final XiniValue value = form == LiteralStyle.Form.DURATION
                ? new XiniValue.DurationValue(Duration.ofNanos(count.longValueExact()), text)
                : new XiniValue.Size(count, text);
        return new ClassifiedLiteral(text, value, style, decimalKilobyte(shape)
                ? List.of(new LiteralFinding(LiteralFinding.Kind.DECIMAL_KILOBYTE, null, null)) : List.of());
    }

    /**
     * Returns whether a size is written in {@code KB}, the unit that is 1000 bytes but is often read as 1024.
     *
     * @param shape split shape of a size literal
     * @return whether the unit is {@code KB}
     * @since 0.2.0
     */
    private static boolean decimalKilobyte(@NotNull final UnitLiteralShape shape) {
        return shape.category() == UnitLiteralShape.Category.SIZE && shape.size() == 1 && "KB".equals(shape.unit(0));
    }

    /**
     * Builds style observations for a semantically accepted unit shape.
     *
     * @param shape source shape
     * @param form duration or size form
     * @return observed style
     */
    @NotNull
    private static LiteralStyle unitStyle(@NotNull final UnitLiteralShape shape,
                                          @NotNull final LiteralStyle.Form form) {
        final int last = shape.size() - 1;
        final String source = shape.text();
        final int amountStart = shape.amountStart(last);
        final int amountEnd = shape.unitStart(last);
        final int point = source.indexOf('.', amountStart, amountEnd);
        final int fractionDigits = point < 0 ? 0
                : NumberForms.countDigits(source, point + 1, amountEnd);
        int groupSize = 0;
        if (shape.size() == 1) {
            final int integerEnd = point < 0 ? amountEnd : point;
            groupSize = NumberForms.groupSize(source, amountStart, integerEnd, 10);
        }
        return new LiteralStyle.Builder(form).sign(shape.text()).partCount(shape.size())
                .unit(shape.size() == 1 ? shape.unit(0) : null).fraction(point >= 0)
                .fractionDigits(fractionDigits).groupSize(groupSize)
                .separators(shape.text().indexOf('_') >= 0).build();
    }

    /**
     * Prints an exact integer with the suffix needed to retain a narrow long type.
     *
     * @param value integer value
     * @return decimal literal
     */
    @NotNull
    private static String printInteger(@NotNull final XiniValue.Int value) {
        final boolean narrowLong = value.type().equals(XiniType.LONG)
                && value.value().compareTo(BigInteger.valueOf(Integer.MIN_VALUE)) >= 0
                && value.value().compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) <= 0;
        return value.value().toString() + (narrowLong ? "L" : "");
    }

    /**
     * Prints binary floating-point special values and finite literals.
     *
     * @param value real value
     * @return canonical literal
     */
    @NotNull
    private static String printReal(@NotNull final XiniValue.Real value) {
        if (Double.isNaN(value.value())) {
            return "NaN";
        }
        if (value.value() == Double.POSITIVE_INFINITY) {
            return "Infinity";
        }
        if (value.value() == Double.NEGATIVE_INFINITY) {
            return "-Infinity";
        }
        return value.type().equals(XiniType.FLOAT)
                ? Float.toString((float) value.value()) + "F" : Double.toString(value.value());
    }

    /**
     * Converts a validated duration to its exact nanosecond count.
     *
     * @param value duration
     * @return exact nanoseconds
     */
    @NotNull
    private static BigInteger durationNanos(@NotNull final Duration value) {
        return BigInteger.valueOf(value.getSeconds()).multiply(BigInteger.valueOf(1_000_000_000L))
                .add(BigInteger.valueOf(value.getNano()));
    }

    /**
     * Creates the shared plain-text result shape.
     *
     * @param text exact text
     * @return text classification without findings
     */
    @NotNull
    private static ClassifiedLiteral plainText(@NotNull final String text) {
        return new ClassifiedLiteral(text, null, LiteralStyle.TEXT, List.of());
    }
}
