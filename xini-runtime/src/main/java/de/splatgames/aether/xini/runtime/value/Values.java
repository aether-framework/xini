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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Converts runtime carriers at the model boundary and supplies common value operations.
 *
 * <p>Composite conversion is iterative. Script results are rejected by cached depth and expanded-weight checks before
 * conversion begins. Weight counts every composite occurrence and every UTF-16 unit of a string occurrence, so a
 * shared large string cannot expand beyond the allocation budget after conversion. Shared runtime composites are
 * memoized by carrier identity and declared type, and cancellation is polled every 4,096 converted nodes.
 * Model-to-runtime conversion is linear in the number of distinct held value nodes and performs no guest charge
 * because the caller already owns the model.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=boundaryConversion :
 * final XiniType type = XiniType.INT.optional();
 * final XiniVariant value = (XiniVariant) Values.fromModel(
 *         XiniValue.of(5), type, VariantTypes.NONE);
 * return value.name() + " " + value.field(0);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Security</h2>
 * Secret and unevaluated script model values never cross this boundary. Opaque scalar model carriers are rebuilt
 * without source spelling. String forms and mismatch exceptions identify classes and types, never carrier values.
 *
 * <h2>Thread safety</h2>
 * Operations are stateless and thread-safe. Execution-context mutation follows the context's confinement contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Values {

    /**
     * Decimal digits that one binary digit is worth, rounded down.
     *
     * @since 0.2.0
     */
    private static final double DIGITS_PER_BIT = 0.30102999566398;


    /**
     * Number of converted nodes between cancellation polls.
     */
    private static final int POLL_MASK = 4_096 - 1;

    /**
     * Prevents construction of the value helper.
     *
     * @throws AssertionError always
     */
    private Values() {
        throw new AssertionError("no instances");
    }

    /**
     * Converts a runtime carrier to a source-free model value.
     *
     * @param context active execution context
     * @param carrier runtime carrier
     * @param type static model type
     * @param variants declared struct and enum layouts
     * @return source-free model value, or {@code null} for an absent optional
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the carrier does not match the type or declared layout
     * @throws XiniTrap with {@code XINI3006} when the result exceeds model depth
     * @throws XiniTrap with {@code XINI3013} when expanded weight exceeds the allocation-unit budget
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @Nullable
    public static XiniValue toModel(@NotNull final ExecutionContext context, @NotNull final Object carrier,
                                    @NotNull final XiniType type, @NotNull final VariantTypes variants) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(carrier, "carrier");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(variants, "variants");
        Object root = carrier;
        XiniType rootType = type;
        if (type.isOptional()) {
            if (!(carrier instanceof final XiniVariant option) || option.family() != XiniVariant.Family.OPTION) {
                throw mismatch(carrier, type);
            }
            if (option.isNone()) {
                return null;
            }
            if (!option.isSome() || option.arity() != 1) {
                throw mismatch(carrier, type);
            }
            root = option.field(0);
            rootType = type.nonOptional();
        }
        final int rootDepth = depth(root);
        if (rootDepth > XiniValue.MAX_DEPTH) {
            throw XiniTrap.of(context, XiniRuntimeCodes.CONVERSION_FAILED,
                    Arg.code("value", "a value nested " + rootDepth + " levels deep"),
                    Arg.type("type", type.name()));
        }
        final long rootWeight = weight(root);
        final long allocationLimit = context.limits().maxAllocationUnits();
        if (rootWeight > allocationLimit) {
            throw XiniTrap.of(context, XiniRuntimeCodes.ALLOCATION_LIMIT,
                    Arg.text("detail", "a result of " + rootWeight + " value nodes exceeds the allocation limit of "
                            + allocationLimit + " units"));
        }
        return toModelIterative(context, root, rootType, variants);
    }

    /**
     * Converts a source-free or parsed model value to a runtime carrier.
     *
     * <p>Composite conversion is iterative and identity-memoized. It performs no guest charge and no cancellation poll;
     * work is linear in the number of distinct model value nodes held by the caller.
     *
     * @param value model value, or {@code null} for absence
     * @param type static model type
     * @param variants declared struct and enum layouts
     * @return runtime carrier, using {@link XiniVariant#none()} or an uncharged {@code Some} for an optional type
     * @throws NullPointerException if {@code type} or {@code variants} is {@code null}
     * @throws IllegalArgumentException if the value is secret, unevaluated, mismatched or has an unknown layout
     */
    @NotNull
    public static Object fromModel(@Nullable final XiniValue value, @NotNull final XiniType type,
                                   @NotNull final VariantTypes variants) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(variants, "variants");
        if (value == null) {
            if (!type.isOptional()) {
                throw new IllegalArgumentException("null model value requires an optional type");
            }
            return XiniVariant.none();
        }
        rejectSpecial(value);
        final XiniType target = type.nonOptional();
        if (!value.type().equals(target)) {
            throw modelMismatch(value, type);
        }
        final Object converted = fromModelIterative(value, target, variants);
        return type.isOptional()
                ? XiniVariant.adopt(XiniVariant.Family.OPTION, null, XiniVariant.SOME_TAG, "Some",
                new Object[]{converted})
                : converted;
    }

    /**
     * Compares two runtime carriers using charged script equality.
     *
     * @param context active execution context
     * @param left left carrier
     * @param right right carrier
     * @return {@code true} when the values are script-equal
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if classes differ, a closure is encountered or a carrier is unsupported
     * @throws de.splatgames.aether.nodes.runtime.StepLimitExceeded if charged comparison exceeds its limit
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    public static boolean equal(@NotNull final ExecutionContext context, @NotNull final Object left,
                                @NotNull final Object right) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        return Walk.scriptEqual(context, left, right);
    }

    /**
     * Charges and concatenates two strings.
     *
     * @param context active execution context
     * @param maxLength configured string-length limit
     * @param left left text
     * @param right right text
     * @return concatenated text
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code maxLength} is invalid
     * @throws XiniTrap with {@code XINI3013} when result length exceeds {@code maxLength}
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    @NotNull
    public static String concat(@NotNull final ExecutionContext context, final int maxLength,
                                @NotNull final String left, @NotNull final String right) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        final long length = (long) left.length() + right.length();
        Charges.string(context, length, maxLength);
        return left.concat(right);
    }

    /**
     * Compares text in Unicode scalar-value order.
     *
     * <p>Well-formed surrogate pairs sort by code point rather than by UTF-16 code unit. The comparison charges one
     * step before each examined UTF-16 unit and one final step for equality or prefix order, so it charges the common
     * prefix length plus one. A proper prefix sorts first.
     *
     * @param context active execution context
     * @param left left text
     * @param right right text
     * @return {@code -1}, {@code 0} or {@code 1}
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.runtime.StepLimitExceeded if the comparison exceeds its step limit
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    public static int compareText(@NotNull final ExecutionContext context, @NotNull final String left,
                                  @NotNull final String right) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        return orderText(context, left, right, true);
    }

    /**
     * Orders two values like {@link #compare(ExecutionContext, XiniType, Object, Object)} without charging steps.
     *
     * <p>The method exists for a sort, which charges all its comparisons before the first one. It still observes
     * cancellation.
     *
     * @param context active execution context
     * @param type type of both values, one that {@code compare} accepts
     * @param left left value
     * @param right right value
     * @return {@code -1}, {@code 0} or {@code 1}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the type is another one or a value is none of the type
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    public static int compareCharged(@NotNull final ExecutionContext context, @NotNull final XiniType type,
                                     @NotNull final Object left, @NotNull final Object right) {
        Objects.requireNonNull(context, "context");
        if (XiniType.STRING.equals(type)) {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
            return orderText(context, ordered(String.class, left, type), ordered(String.class, right, type), false);
        }
        return compare(context, type, left, right);
    }

    /**
     * Compares text in Unicode scalar-value order.
     *
     * @param context active execution context
     * @param left left text
     * @param right right text
     * @param charged whether each examined unit and the end cost a step
     * @return {@code -1}, {@code 0} or {@code 1}
     */
    private static int orderText(@NotNull final ExecutionContext context, @NotNull final String left,
                                 @NotNull final String right, final boolean charged) {
        final int common = Math.min(left.length(), right.length());
        for (int index = 0; index < common; index++) {
            checkpoint(context, index);
            if (charged) {
                context.step(1L);
            }
            final char leftUnit = left.charAt(index);
            final char rightUnit = right.charAt(index);
            if (leftUnit != rightUnit) {
                final int mappedLeft = mapSurrogateUnit(leftUnit);
                final int mappedRight = mapSurrogateUnit(rightUnit);
                return Integer.compare(mappedLeft, mappedRight);
            }
        }
        context.checkpoint();
        if (charged) {
            context.step(1L);
        }
        return Integer.compare(left.length(), right.length());
    }

    /**
     * Returns a carrier's cached expanded weight.
     *
     * <p>Composites cache their expanded weights. A string weighs its number of UTF-16 units, with an empty string
     * weighing one node; every other scalar or closure weighs one node.
     *
     * @param carrier carrier to inspect
     * @return composite weight, string UTF-16-unit weight or one for another scalar or closure
     * @throws NullPointerException if {@code carrier} is {@code null}
     */
    public static long weight(@NotNull final Object carrier) {
        Objects.requireNonNull(carrier, "carrier");
        return switch (carrier) {
            case final XiniList list -> list.weight();
            case final XiniMap map -> map.weight();
            case final XiniVariant variant -> variant.weight();
            case final String text -> Math.max(1L, text.length());
            default -> 1L;
        };
    }

    /**
     * Returns a carrier's cached nesting depth.
     *
     * @param carrier carrier to inspect
     * @return composite depth, or zero for a scalar or closure
     * @throws NullPointerException if {@code carrier} is {@code null}
     */
    public static int depth(@NotNull final Object carrier) {
        Objects.requireNonNull(carrier, "carrier");
        return switch (carrier) {
            case final XiniList list -> list.depth();
            case final XiniMap map -> map.depth();
            case final XiniVariant variant -> variant.depth();
            default -> 0;
        };
    }

    /**
     * Compares two values of an ordered type that is held as an object.
     *
     * <p>Strings are ordered by code point and charged like {@link #compareText(ExecutionContext, String, String)}.
     * {@code bigint} and {@code decimal} are ordered by their numeric value, so {@code 1.0} and {@code 1.00} are equal.
     * Dates and times are ordered by time. Two values of {@code offsetdatetime} are ordered by their instant and, at
     * the same instant, by their local time. For all these types the result is {@code 0} exactly when {@code ==} holds.
     * Only strings charge steps.
     *
     * @param context active execution context
     * @param type type of both values: {@code string}, {@code bigint}, {@code decimal}, {@code date}, {@code time},
     *        {@code datetime} or {@code offsetdatetime}
     * @param left left value
     * @param right right value
     * @return {@code -1}, {@code 0} or {@code 1}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the type is another one or a value is none of the type
     * @throws de.splatgames.aether.nodes.runtime.StepLimitExceeded if the comparison exceeds its step limit
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    public static int compare(@NotNull final ExecutionContext context, @NotNull final XiniType type,
                              @NotNull final Object left, @NotNull final Object right) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        if (type.equals(XiniType.STRING)) {
            return compareText(context, ordered(String.class, left, type), ordered(String.class, right, type));
        }
        if (type.equals(XiniType.BIGINT)) {
            return ordered(XiniValue.Int.class, left, type).value()
                    .compareTo(ordered(XiniValue.Int.class, right, type).value());
        }
        if (type.equals(XiniType.DECIMAL)) {
            return ordered(XiniValue.Decimal.class, left, type).value()
                    .compareTo(ordered(XiniValue.Decimal.class, right, type).value());
        }
        final TemporalAccessor first = ordered(XiniValue.Temporal.class, left, type).value();
        final TemporalAccessor second = ordered(XiniValue.Temporal.class, right, type).value();
        // java.time may return any number that has the sign of the order
        return Integer.signum(switch (first) {
            case final LocalDate date -> date.compareTo((LocalDate) second);
            case final LocalTime time -> time.compareTo((LocalTime) second);
            case final LocalDateTime dateTime -> dateTime.compareTo((LocalDateTime) second);
            case final OffsetDateTime dateTime -> dateTime.compareTo((OffsetDateTime) second);
            default -> throw mismatch(left, type);
        });
    }

    /**
     * Returns the canonical text of a scalar value.
     *
     * <p>The text is what {@code "\{value}"} shows: integers in decimal, floating-point numbers in the shortest form
     * that reads back, a duration, a size or a quantity as one amount of its largest exact unit, a string or a
     * character as itself. A value that keeps the spelling of its source is shown canonically all the same. A decimal
     * with a large exponent keeps its exponent, so the text is never much longer than the value.
     *
     * @param type non-optional scalar type
     * @param carrier runtime value of the type
     * @return canonical text
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the value is none of the type or the type has no text
     */
    @NotNull
    public static String text(@NotNull final XiniType type, @NotNull final Object carrier) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(carrier, "carrier");
        if (type.isOptional() || type.kind() == XiniValueKind.TYPED && !type.equals(XiniType.PATH)
                && !type.equals(XiniType.URI)) {
            throw mismatch(carrier, type);
        }
        // a script pays for the length of the text, so a short one is built without a model value
        final String amount = carrier instanceof final Long count ? UnitTexts.of(type, count) : null;
        if (amount != null) {
            return amount;
        }
        final IntegerKind sized = IntegerKind.of(type);
        if (sized != null && carrier instanceof final Long integer && sized.isCanonical(integer)) {
            return sized.toText(integer);
        }
        // the conversion drops the spelling of the source
        return carrier instanceof final String text && type.equals(XiniType.STRING) ? text
                : toModelScalar(carrier, type).text();
    }

    /**
     * Estimates the length of a text without building it.
     *
     * <p>The result is never greater than the length of {@link #text}. For a whole number without a sign it is the
     * number of its digits or one less.
     *
     * @param carrier runtime value of a scalar type
     * @return lower bound of the length in UTF-16 code units, or 0 for a value whose text is always short
     * @throws NullPointerException if {@code carrier} is {@code null}
     * @since 0.2.0
     */
    public static long leastTextLength(@NotNull final Object carrier) {
        final BigInteger digits = switch (Objects.requireNonNull(carrier, "carrier")) {
            case final BigInteger number -> number;
            case final BigDecimal number -> number.unscaledValue();
            default -> BigInteger.ZERO;
        };
        return digits.signum() == 0 ? 0L : 1L + (long) ((digits.abs().bitLength() - 1) * DIGITS_PER_BIT);
    }

    /**
     * Iteratively converts one runtime carrier graph to model values.
     *
     * @param context active execution context
     * @param root unwrapped runtime root
     * @param type non-optional root type
     * @param variants declared layouts
     * @return converted model root
     */
    @NotNull
    private static XiniValue toModelIterative(@NotNull final ExecutionContext context, @NotNull final Object root,
                                              @NotNull final XiniType type, @NotNull final VariantTypes variants) {
        if (!isRuntimeComposite(root)) {
            context.checkpoint();
            return toModelScalar(root, type);
        }
        final IdentityHashMap<Object, Map<XiniType, XiniValue>> converted = new IdentityHashMap<>();
        final ArrayDeque<ToFrame> pending = new ArrayDeque<>();
        pending.push(new ToFrame(root, type, variants, false));
        long completed = 0L;
        while (!pending.isEmpty()) {
            final ToFrame frame = pending.pop();
            final Map<XiniType, XiniValue> convertedTypes = converted.get(frame.carrier());
            if (convertedTypes != null && convertedTypes.containsKey(frame.type())) {
                continue;
            }
            if (!frame.expanded() && isRuntimeComposite(frame.carrier())) {
                validateRuntimeComposite(context, frame.carrier(), frame.type(), frame.variants());
                pending.push(new ToFrame(frame.carrier(), frame.type(), frame.variants(), true));
                pushRuntimeChildren(context, pending, frame.carrier(), frame.type(), frame.variants());
                continue;
            }
            final XiniValue result = buildModelComposite(
                    context, frame.carrier(), frame.type(), frame.variants(), converted);
            final Map<XiniType, XiniValue> typedResults = convertedTypes == null
                    ? new LinkedHashMap<>() : convertedTypes;
            typedResults.put(frame.type(), result);
            if (convertedTypes == null) {
                converted.put(frame.carrier(), typedResults);
            }
            if ((completed & POLL_MASK) == 0L) {
                context.checkpoint();
            }
            completed++;
        }
        return Objects.requireNonNull(
                Objects.requireNonNull(converted.get(root), "converted root").get(type), "converted root type");
    }

    /**
     * Iteratively converts one model value graph to runtime carriers.
     *
     * @param root model root
     * @param type non-optional root type
     * @param variants declared layouts
     * @return converted runtime root
     */
    @NotNull
    private static Object fromModelIterative(@NotNull final XiniValue root, @NotNull final XiniType type,
                                             @NotNull final VariantTypes variants) {
        if (!isModelComposite(root)) {
            return fromModelScalar(root, type);
        }
        // one value may stand for two declared types of one name, whose resolvers differ
        final IdentityHashMap<VariantTypes, IdentityHashMap<XiniValue, Object>> converted = new IdentityHashMap<>();
        final ArrayDeque<FromFrame> pending = new ArrayDeque<>();
        pending.push(new FromFrame(root, type, variants, false));
        while (!pending.isEmpty()) {
            final FromFrame frame = pending.pop();
            final IdentityHashMap<XiniValue, Object> done = converted.computeIfAbsent(frame.variants(),
                    _ -> new IdentityHashMap<>());
            if (done.containsKey(frame.value())) {
                continue;
            }
            rejectSpecial(frame.value());
            if (!frame.value().type().equals(frame.type())) {
                throw modelMismatch(frame.value(), frame.type());
            }
            if (!frame.expanded() && isModelComposite(frame.value())) {
                validateModelComposite(frame.value(), frame.type(), frame.variants());
                pending.push(new FromFrame(frame.value(), frame.type(), frame.variants(), true));
                pushModelChildren(pending, frame.value(), frame.type(), frame.variants());
                continue;
            }
            final Object result = buildRuntimeComposite(frame.value(), frame.type(), frame.variants(), converted);
            done.put(frame.value(), result);
        }
        return Objects.requireNonNull(converted.get(variants).get(root), "converted root");
    }

    /**
     * Reports whether a runtime carrier owns child carriers.
     *
     * @param carrier carrier to classify
     * @return whether it is one of the three runtime composites
     */
    private static boolean isRuntimeComposite(@NotNull final Object carrier) {
        return carrier instanceof XiniList || carrier instanceof XiniMap || carrier instanceof XiniVariant;
    }

    /**
     * Reports whether a model value owns data children.
     *
     * @param value value to classify
     * @return whether it is a list, map or struct
     */
    private static boolean isModelComposite(@NotNull final XiniValue value) {
        return value instanceof XiniValue.ListValue || value instanceof XiniValue.MapValue
                || value instanceof XiniValue.Struct;
    }

    /**
     * Validates runtime composite shape against a static type and declared layout.
     *
     * @param context active execution context
     * @param carrier runtime composite
     * @param type expected type
     * @param variants declared layouts
     * @throws IllegalArgumentException if shape and type differ
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    private static void validateRuntimeComposite(@NotNull final ExecutionContext context,
                                                 @NotNull final Object carrier, @NotNull final XiniType type,
                                                 @NotNull final VariantTypes variants) {
        if (carrier instanceof XiniList && type.kind() == XiniValueKind.LIST && !type.isOptional()) {
            return;
        }
        if (carrier instanceof final XiniMap map && type.kind() == XiniValueKind.MAP && !type.isOptional()) {
            for (int index = 0; index < map.size(); index++) {
                checkpoint(context, index);
                if (!(map.keyAt(index) instanceof String)) {
                    throw mismatch(carrier, type);
                }
            }
            return;
        }
        if (carrier instanceof final XiniVariant variant && type.kind() == XiniValueKind.TYPED
                && !type.isOptional() && type.equals(variant.type())
                && (variant.family() == XiniVariant.Family.STRUCT || variant.family() == XiniVariant.Family.ENUM)) {
            final VariantTypes.Layout layout = variants.layout(type, variant.name());
            if (layout != null && layout.isStruct() == (variant.family() == XiniVariant.Family.STRUCT)
                    && layout.tag() == variant.tag() && layout.fieldTypes().size() == variant.arity()) {
                return;
            }
        }
        throw mismatch(carrier, type);
    }

    /**
     * Pushes runtime children in reverse traversal order.
     *
     * @param context active execution context
     * @param pending work stack
     * @param carrier validated runtime composite
     * @param type expected type
     * @param variants declared layouts
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    private static void pushRuntimeChildren(@NotNull final ExecutionContext context,
                                            @NotNull final ArrayDeque<ToFrame> pending,
                                            @NotNull final Object carrier, @NotNull final XiniType type,
                                            @NotNull final VariantTypes variants) {
        if (carrier instanceof final XiniList list) {
            final XiniType elementType = Objects.requireNonNull(type.elementType(), "type.elementType").nonOptional();
            for (int index = list.size() - 1; index >= 0; index--) {
                checkpoint(context, index);
                final Object child = list.get(index);
                if (isRuntimeComposite(child)) {
                    pending.push(new ToFrame(child, elementType, variants, false));
                }
            }
        } else if (carrier instanceof final XiniMap map) {
            final XiniType valueType = Objects.requireNonNull(type.valueType(), "type.valueType").nonOptional();
            for (int index = map.size() - 1; index >= 0; index--) {
                checkpoint(context, index);
                final Object child = map.valueAt(index);
                if (isRuntimeComposite(child)) {
                    pending.push(new ToFrame(child, valueType, variants, false));
                }
            }
        } else {
            final XiniVariant variant = (XiniVariant) carrier;
            final VariantTypes.Layout layout = Objects.requireNonNull(variants.layout(type, variant.name()), "layout");
            for (int index = variant.arity() - 1; index >= 0; index--) {
                checkpoint(context, index);
                final Object child = variant.field(index);
                if (isRuntimeComposite(child)) {
                    pending.push(new ToFrame(child, layout.fieldTypes().get(index),
                            variants.field(type, variant.name(), index), false));
                }
            }
        }
    }

    /**
     * Builds a model composite after all children have converted.
     *
     * @param context active execution context
     * @param carrier runtime composite
     * @param type expected type
     * @param variants declared layouts
     * @param converted completed child values by carrier identity and declared type
     * @return model composite
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    private static XiniValue buildModelComposite(@NotNull final ExecutionContext context,
                                                 @NotNull final Object carrier, @NotNull final XiniType type,
                                                 @NotNull final VariantTypes variants,
                                                 @NotNull final IdentityHashMap<Object,
                                                         Map<XiniType, XiniValue>> converted) {
        if (carrier instanceof final XiniList list) {
            final XiniType elementType = Objects.requireNonNull(type.elementType(), "type.elementType").nonOptional();
            final List<XiniValue> children = new ArrayList<>(list.size());
            for (int index = 0; index < list.size(); index++) {
                checkpoint(context, index);
                children.add(convertedOrScalar(converted, list.get(index), elementType));
            }
            return new XiniValue.ListValue(children, type, null);
        }
        if (carrier instanceof final XiniMap map) {
            final XiniType valueType = Objects.requireNonNull(type.valueType(), "type.valueType").nonOptional();
            final LinkedHashMap<String, XiniValue> entries = new LinkedHashMap<>();
            for (int index = 0; index < map.size(); index++) {
                checkpoint(context, index);
                entries.put((String) map.keyAt(index),
                        convertedOrScalar(converted, map.valueAt(index), valueType));
            }
            return new XiniValue.MapValue(entries, type, null);
        }
        final XiniVariant variant = (XiniVariant) carrier;
        final VariantTypes.Layout layout = Objects.requireNonNull(variants.layout(type, variant.name()), "layout");
        final List<XiniValue> fields = new ArrayList<>(variant.arity());
        for (int index = 0; index < variant.arity(); index++) {
            checkpoint(context, index);
            fields.add(convertedOrScalar(converted, variant.field(index), layout.fieldTypes().get(index)));
        }
        final String name = layout.isStruct() ? type.name() : variant.name();
        return new XiniValue.Struct(type, name, fields);
    }

    /**
     * Converts one scalar runtime carrier to a model value.
     *
     * @param carrier scalar carrier
     * @param type expected non-optional type
     * @return source-free model scalar
     * @throws IllegalArgumentException if carrier and type differ
     */
    @NotNull
    private static XiniValue toModelScalar(@NotNull final Object carrier, @NotNull final XiniType type) {
        final IntegerKind sized = IntegerKind.of(type);
        if (sized != null && carrier instanceof final Long integer && sized.isCanonical(integer)) {
            return new XiniValue.Int(sized.toBigInteger(integer), sized.type(), false, null);
        }
        final FloatKind floating = FloatKind.of(type);
        if (floating != null && carrier instanceof final Double real && floating.isCanonical(real)) {
            return new XiniValue.Real(real, type, false, null);
        }
        if (XiniType.BOOLEAN.equals(type) && carrier instanceof final Boolean bool) {
            return XiniValue.of(bool);
        }
        if (XiniType.CHAR.equals(type) && carrier instanceof final Long codePoint && Conversions.fitsChar(codePoint)) {
            return XiniValue.ofChar((int) codePoint.longValue());
        }
        if (XiniType.STRING.equals(type) && carrier instanceof final String text) {
            return XiniValue.of(text);
        }
        if (XiniType.DURATION.equals(type) && carrier instanceof final Long nanos) {
            return XiniValue.of(Duration.ofNanos(nanos));
        }
        if (XiniType.SIZE.equals(type) && carrier instanceof final Long bytes && bytes >= 0L) {
            return XiniValue.ofSize(bytes);
        }
        if (type.kind() == XiniValueKind.QUANTITY && carrier instanceof final Long count) {
            final IntegerKind base = IntegerKind.of(Objects.requireNonNull(type.baseType(), "type.baseType"));
            if (base != null && base.isCanonical(count)) {
                return XiniValue.of(XiniQuantity.of(type, base.toBigInteger(count)));
            }
        }
        if (carrier instanceof final XiniValue opaque && opaque.type().equals(type)) {
            return sourceFreeOpaque(opaque);
        }
        throw mismatch(carrier, type);
    }

    /**
     * Validates model composite shape and its declared layout.
     *
     * @param value model composite
     * @param type expected type
     * @param variants declared layouts
     * @throws IllegalArgumentException if shape or layout is invalid
     */
    private static void validateModelComposite(@NotNull final XiniValue value, @NotNull final XiniType type,
                                               @NotNull final VariantTypes variants) {
        if (value instanceof XiniValue.ListValue && type.kind() == XiniValueKind.LIST) {
            return;
        }
        if (value instanceof XiniValue.MapValue && type.kind() == XiniValueKind.MAP) {
            return;
        }
        if (value instanceof final XiniValue.Struct struct && type.kind() == XiniValueKind.TYPED) {
            final VariantTypes.Layout layout = variants.layout(type, struct.variant());
            if (layout != null && layout.fieldTypes().size() == struct.fields().size()
                    && (!layout.isStruct() || struct.variant().equals(type.name()))) {
                return;
            }
        }
        throw modelMismatch(value, type);
    }

    /**
     * Pushes model children in reverse traversal order.
     *
     * @param pending work stack
     * @param value validated model composite
     * @param type expected type
     * @param variants declared layouts
     */
    private static void pushModelChildren(@NotNull final ArrayDeque<FromFrame> pending,
                                          @NotNull final XiniValue value, @NotNull final XiniType type,
                                          @NotNull final VariantTypes variants) {
        if (value instanceof final XiniValue.ListValue list) {
            final XiniType elementType = Objects.requireNonNull(type.elementType(), "type.elementType").nonOptional();
            for (int index = list.elements().size() - 1; index >= 0; index--) {
                final XiniValue child = list.elements().get(index);
                if (isModelComposite(child)) {
                    pending.push(new FromFrame(child, elementType, variants, false));
                }
            }
        } else if (value instanceof final XiniValue.MapValue map) {
            final XiniType valueType = Objects.requireNonNull(type.valueType(), "type.valueType").nonOptional();
            final List<XiniValue> values = List.copyOf(map.entries().values());
            for (int index = values.size() - 1; index >= 0; index--) {
                final XiniValue child = values.get(index);
                if (isModelComposite(child)) {
                    pending.push(new FromFrame(child, valueType, variants, false));
                }
            }
        } else {
            final XiniValue.Struct struct = (XiniValue.Struct) value;
            final VariantTypes.Layout layout = Objects.requireNonNull(
                    variants.layout(type, struct.variant()), "layout");
            for (int index = struct.fields().size() - 1; index >= 0; index--) {
                final XiniValue child = struct.fields().get(index);
                if (isModelComposite(child)) {
                    pending.push(new FromFrame(child, layout.fieldTypes().get(index),
                            variants.field(type, struct.variant(), index), false));
                }
            }
        }
    }

    /**
     * Builds a runtime composite after all model children have converted.
     *
     * @param value model composite
     * @param type expected type
     * @param variants declared layouts
     * @param converted completed child carriers by resolver and value identity
     * @return runtime composite
     */
    @NotNull
    private static Object buildRuntimeComposite(@NotNull final XiniValue value, @NotNull final XiniType type,
                                                @NotNull final VariantTypes variants,
                                                @NotNull final IdentityHashMap<VariantTypes,
                                                        IdentityHashMap<XiniValue, Object>> converted) {
        if (value instanceof final XiniValue.ListValue list) {
            final XiniType elementType = Objects.requireNonNull(type.elementType(), "type.elementType").nonOptional();
            final Object[] children = new Object[list.elements().size()];
            for (int index = 0; index < children.length; index++) {
                children[index] = convertedOrScalar(converted, list.elements().get(index), elementType, variants);
            }
            return XiniList.adopt(children);
        }
        if (value instanceof final XiniValue.MapValue map) {
            final XiniType valueType = Objects.requireNonNull(type.valueType(), "type.valueType").nonOptional();
            final Object[] keys = new Object[map.entries().size()];
            final Object[] values = new Object[map.entries().size()];
            int index = 0;
            for (final Map.Entry<String, XiniValue> entry : map.entries().entrySet()) {
                keys[index] = entry.getKey();
                values[index] = convertedOrScalar(converted, entry.getValue(), valueType, variants);
                index++;
            }
            return XiniMap.adopt(keys, values);
        }
        final XiniValue.Struct struct = (XiniValue.Struct) value;
        final VariantTypes.Layout layout = Objects.requireNonNull(variants.layout(type, struct.variant()), "layout");
        final Object[] fields = new Object[struct.fields().size()];
        for (int index = 0; index < fields.length; index++) {
            fields[index] = convertedOrScalar(converted, struct.fields().get(index),
                    layout.fieldTypes().get(index), variants.field(type, struct.variant(), index));
        }
        return XiniVariant.adopt(layout.isStruct() ? XiniVariant.Family.STRUCT : XiniVariant.Family.ENUM,
                type, layout.tag(), layout.isStruct() ? type.name() : struct.variant(), fields);
    }

    /**
     * Converts one model scalar to a runtime carrier.
     *
     * @param value model scalar
     * @param type expected non-optional type
     * @return runtime scalar carrier
     * @throws IllegalArgumentException if value and type differ
     */
    @NotNull
    private static Object fromModelScalar(@NotNull final XiniValue value, @NotNull final XiniType type) {
        final IntegerKind sized = IntegerKind.of(type);
        if (sized != null && value instanceof final XiniValue.Int integer) {
            return integer.value().longValue();
        }
        if (FloatKind.of(type) != null && value instanceof final XiniValue.Real real) {
            return real.value();
        }
        if (XiniType.BOOLEAN.equals(type) && value instanceof final XiniValue.Bool bool) {
            return bool.value();
        }
        if (XiniType.STRING.equals(type) && value instanceof final XiniValue.Text text) {
            return text.value();
        }
        if (XiniType.CHAR.equals(type) && value instanceof final XiniValue.Text text) {
            return (long) text.value().codePointAt(0);
        }
        if (XiniType.DURATION.equals(type) && value instanceof final XiniValue.DurationValue duration) {
            return duration.value().toNanos();
        }
        if (XiniType.SIZE.equals(type) && value instanceof final XiniValue.Size size) {
            return size.bytes().longValue();
        }
        if (type.kind() == XiniValueKind.QUANTITY && value instanceof final XiniValue.Quantity quantity
                && quantity.type().equals(type)) {
            // a quantity of another type is refused, even with an equal base: identity is the structure of the type
            return quantity.value().toBigInteger().longValue();
        }
        if (isOpaque(value)) {
            return sourceFreeOpaque(value);
        }
        throw modelMismatch(value, type);
    }

    /**
     * Rebuilds an allowed opaque scalar without source text.
     *
     * @param value opaque model scalar
     * @return source-free opaque value
     * @throws IllegalArgumentException if {@code value} is not an allowed opaque scalar
     */
    @NotNull
    private static XiniValue sourceFreeOpaque(@NotNull final XiniValue value) {
        return switch (value) {
            case final XiniValue.Int integer when XiniType.BIGINT.equals(integer.type()) ->
                    new XiniValue.Int(integer.value(), XiniType.BIGINT, false, null);
            case final XiniValue.Decimal decimal -> new XiniValue.Decimal(decimal.value(), null);
            case final XiniValue.PeriodValue period -> new XiniValue.PeriodValue(period.value(), null);
            case final XiniValue.Temporal temporal ->
                    new XiniValue.Temporal(temporal.value(), temporal.type(), null);
            case final XiniValue.Typed typed -> new XiniValue.Typed(typed.type(), typed.value(), null);
            default -> throw new IllegalArgumentException("unsupported opaque model carrier: "
                    + value.getClass().getName());
        };
    }

    /**
     * Reports whether a model value is an allowed opaque scalar.
     *
     * @param value model value
     * @return whether it can cross unchanged except for source text
     */
    private static boolean isOpaque(@NotNull final XiniValue value) {
        return value instanceof XiniValue.Decimal || value instanceof XiniValue.PeriodValue
                || value instanceof XiniValue.Temporal || value instanceof XiniValue.Typed
                || (value instanceof final XiniValue.Int integer && XiniType.BIGINT.equals(integer.type()));
    }

    /**
     * Rejects secret and unevaluated source values.
     *
     * @param value model value
     * @throws IllegalArgumentException if the value is secret or unevaluated script source
     */
    private static void rejectSpecial(@NotNull final XiniValue value) {
        if (value instanceof XiniValue.Secret) {
            throw new IllegalArgumentException("secret values must be revealed before entering the script runtime");
        }
        if (value instanceof XiniValue.Script) {
            throw new IllegalArgumentException("script source must be evaluated before entering the script runtime");
        }
    }

    /**
     * Returns a memoized model composite or converts one scalar child.
     *
     * @param converted completed model composites by carrier identity and declared type
     * @param child runtime child carrier
     * @param type expected child type
     * @return converted child
     */
    @NotNull
    private static XiniValue convertedOrScalar(
            @NotNull final IdentityHashMap<Object, Map<XiniType, XiniValue>> converted,
            @NotNull final Object child, @NotNull final XiniType type) {
        if (!isRuntimeComposite(child)) {
            return toModelScalar(child, type);
        }
        final Map<XiniType, XiniValue> typedResults = Objects.requireNonNull(
                converted.get(child), "converted child");
        final XiniValue result = Objects.requireNonNull(typedResults.get(type), "converted child type");
        if (!result.type().equals(type)) {
            throw mismatch(child, type);
        }
        return result;
    }

    /**
     * Returns a memoized runtime composite or converts one scalar child.
     *
     * @param converted completed runtime composites by resolver and value identity
     * @param child model child
     * @param type expected child type
     * @param variants layouts for the child type
     * @return converted child
     */
    @NotNull
    private static Object convertedOrScalar(@NotNull final IdentityHashMap<VariantTypes,
                                                    IdentityHashMap<XiniValue, Object>> converted,
                                            @NotNull final XiniValue child, @NotNull final XiniType type,
                                            @NotNull final VariantTypes variants) {
        if (!child.type().equals(type)) {
            throw modelMismatch(child, type);
        }
        return isModelComposite(child)
                ? Objects.requireNonNull(converted.get(variants).get(child), "converted child")
                : fromModelScalar(child, type);
    }

    /**
     * Requires that a value of an ordered type has the class and the type that are compared.
     *
     * @param <T> class of the values
     * @param shape class of the values of the type
     * @param carrier runtime value
     * @param type type of the comparison
     * @return the value
     * @throws IllegalArgumentException if the value is none of the type
     */
    @NotNull
    private static <T> T ordered(@NotNull final Class<T> shape, @NotNull final Object carrier,
                                 @NotNull final XiniType type) {
        if (!shape.isInstance(carrier) || carrier instanceof final XiniValue value && !value.type().equals(type)) {
            throw mismatch(carrier, type);
        }
        return shape.cast(carrier);
    }

    /**
     * Creates a carrier/type mismatch exception without including the carrier value.
     *
     * @param carrier mismatched carrier
     * @param type expected type
     * @return mismatch exception
     */
    @NotNull
    private static IllegalArgumentException mismatch(@NotNull final Object carrier, @NotNull final XiniType type) {
        return new IllegalArgumentException("carrier " + carrier.getClass().getName() + " does not match "
                + type.name());
    }

    /**
     * Creates a model/type mismatch exception without including the value.
     *
     * @param value mismatched model value
     * @param type expected type
     * @return mismatch exception
     */
    @NotNull
    private static IllegalArgumentException modelMismatch(@NotNull final XiniValue value,
                                                          @NotNull final XiniType type) {
        return new IllegalArgumentException("model carrier " + value.getClass().getName() + " does not match "
                + type.name());
    }

    /**
     * Polls cancellation at a fixed interval during one indexed walk.
     *
     * @param context active execution context
     * @param index zero-based or reverse traversal index
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    private static void checkpoint(@NotNull final ExecutionContext context, final int index) {
        if ((index & POLL_MASK) == 0) {
            context.checkpoint();
        }
    }

    /**
     * Maps a UTF-16 unit so comparing at the first difference follows scalar-value order.
     *
     * @param unit differing UTF-16 unit
     * @return scalar-order comparison key
     */
    private static int mapSurrogateUnit(final char unit) {
        if (unit < 0xD800) {
            return unit;
        }
        return unit >= 0xE000 ? unit - 0x800 : unit + 0x2000;
    }

    /**
     * Holds one runtime-to-model conversion frame.
     *
     * @param carrier runtime carrier
     * @param type expected non-optional type
     * @param variants layouts for the type
     * @param expanded whether child frames have been pushed
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ToFrame(@NotNull Object carrier, @NotNull XiniType type, @NotNull VariantTypes variants,
                           boolean expanded) {

        /**
         * Validates frame references.
         *
         * @throws NullPointerException if a reference is {@code null}
         */
        private ToFrame {
            Objects.requireNonNull(carrier, "carrier");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(variants, "variants");
        }
    }

    /**
     * Holds one model-to-runtime conversion frame.
     *
     * @param value model value
     * @param type expected non-optional type
     * @param variants layouts for the type
     * @param expanded whether child frames have been pushed
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FromFrame(@NotNull XiniValue value, @NotNull XiniType type, @NotNull VariantTypes variants,
                             boolean expanded) {

        /**
         * Validates frame references.
         *
         * @throws NullPointerException if a reference is {@code null}
         */
        private FromFrame {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(variants, "variants");
        }
    }
}
