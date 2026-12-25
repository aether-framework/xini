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
package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniMap;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Turns what a host function hands back into the value of the script, or into the trap {@code XINI3018}.
 *
 * <p>An outcome meets the declared result type by one table: a key type {@code T} takes a value of exactly that type,
 * and nothing when {@code T} is optional; {@code ()} takes nothing; {@code Result<T, E>} takes a value as {@code Ok},
 * nothing when {@code T} is {@code ()} or optional, and an error value of type {@code E} as {@code Err}. Every other
 * cell does not fit.
 *
 * <p>A value that fits is admitted before the script sees it: every string, list and map must be within the length
 * limit of the run ({@code XINI3013}), a {@code bigint} or {@code decimal} must have at most
 * {@value XiniConversion#MAX_NUMBER_DIGITS} digits, counted without building its text. The walk is iterative and visits
 * every composite once, however often a value shares it. Then the weight of the value is charged, and {@code Some},
 * {@code Ok} and {@code Err} cost what the script pays for them.
 *
 * <p>The reasons of a failure are texts of XINI. They name types and the class of a thrown exception, never a message,
 * a value or anything else the host wrote.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HostOutcomes {

    /**
     * The smallest number with one digit more than any accepted number has.
     */
    @NotNull
    private static final BigInteger TOO_MANY_DIGITS = BigInteger.TEN.pow(XiniConversion.MAX_NUMBER_DIGITS);

    /**
     * Number of bits of {@link #TOO_MANY_DIGITS}; a number with more bits has too many digits.
     */
    private static final int TOO_MANY_BITS = TOO_MANY_DIGITS.bitLength();

    /**
     * Number of visited values between cancellation polls.
     */
    private static final int POLL_MASK = 4_096 - 1;

    /**
     * Reason of a number that is too long.
     */
    @NotNull
    private static final String DIGITS = "returned a number of more than 4,096 digits";

    /**
     * Prevents construction of the boundary helper.
     *
     * @throws AssertionError always
     */
    private HostOutcomes() {
        throw new AssertionError("no instances");
    }

    /**
     * Initialises the constants of the boundary while the stack is shallow, so a script never runs their initialiser.
     *
     * @return {@code true}
     */
    static boolean warm() {
        return TOO_MANY_BITS > 0;
    }

    /**
     * Turns an outcome into the value of the script.
     *
     * @param context active execution context, inside the frame of the host function
     * @param label name of the function as the script calls it, such as {@code host::lookup}
     * @param result declared result type
     * @param layouts layouts of the declared structs and enums of the result
     * @param maxLength length limit of the run
     * @param outcome what the function returned
     * @return the run-time value: a carrier of the declared type, {@code ()}, {@code Some}, {@code None}, {@code Ok}
     *         or {@code Err}
     * @throws XiniTrap {@code XINI3018} if the outcome does not fit or holds a too long number, {@code XINI3013} if a
     *         string, list or map is longer than the limit
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if the run cannot pay for the value
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    static Object fit(@NotNull final ExecutionContext context, @NotNull final String label,
                      @NotNull final FunctionResultType result, @NotNull final Layouts layouts,
                      final int maxLength, @Nullable final HostResult outcome) {
        if (outcome == null) {
            throw failed(context, label, "returned null");
        }
        final String declared = "declared " + result.name();
        final XiniType valueType = result.valueType();
        return switch (result.kind()) {
            case VALUE -> switch (outcome.kind()) {
                case VALUE -> admitted(context, label, required(valueType), required(outcome.valueOrNull()),
                        layouts.value(), maxLength);
                case NONE -> {
                    if (!required(valueType).isOptional()) {
                        throw failed(context, label, declared + ", returned no value");
                    }
                    yield XiniVariant.none();
                }
                case ERROR -> throw failed(context, label, declared + ", returned an error value");
            };
            case UNIT -> switch (outcome.kind()) {
                case VALUE -> throw failed(context, label, declared + ", returned a value");
                case NONE -> XiniVariant.unit();
                case ERROR -> throw failed(context, label, declared + ", returned an error value");
            };
            case RESULT -> switch (outcome.kind()) {
                case VALUE -> {
                    if (valueType == null) {
                        throw failed(context, label, declared + ", returned a value");
                    }
                    yield XiniVariant.ok(context, admitted(context, label, valueType,
                            required(outcome.valueOrNull()), layouts.value(), maxLength));
                }
                case NONE -> {
                    if (valueType == null) {
                        yield XiniVariant.ok(context, XiniVariant.unit());
                    }
                    if (!valueType.isOptional()) {
                        throw failed(context, label, declared + ", returned no value");
                    }
                    yield XiniVariant.ok(context, XiniVariant.none());
                }
                case ERROR -> XiniVariant.err(context, admitted(context, label, required(result.errorType()),
                        required(outcome.errorOrNull()), layouts.error(), maxLength));
            };
        };
    }

    /**
     * Creates the trap of a host function that threw.
     *
     * @param context active execution context, inside the frame of the host function
     * @param label name of the function as the script calls it
     * @param cause what the function threw, kept as the cause of the trap
     * @return the trap, which names the class of {@code cause} and nothing of its content
     */
    @NotNull
    static XiniTrap thrown(@NotNull final ExecutionContext context, @NotNull final String label,
                           @NotNull final Throwable cause) {
        return new XiniTrap(XiniRuntimeCodes.HOST_FUNCTION_FAILED, XiniRuntimeCodes.HOST_FUNCTION_FAILED.message(
                Arg.code("name", label), Arg.text("reason", "it threw " + cause.getClass().getName())),
                context.captureStackTrace(), cause);
    }

    /**
     * Converts a value of a key type, admits it and charges for it.
     *
     * @param context active execution context
     * @param label name of the function as the script calls it
     * @param type declared key type; an optional one wraps the value in {@code Some}
     * @param value what the host returned
     * @param variants layouts for the declared type
     * @param maxLength length limit of the run
     * @return the run-time value
     * @throws XiniTrap {@code XINI3018} for a value of another type or a too long number, {@code XINI3013} for a too
     *         long string, list or map
     */
    @NotNull
    private static Object admitted(@NotNull final ExecutionContext context, @NotNull final String label,
                                   @NotNull final XiniType type, @NotNull final XiniValue value,
                                   @NotNull final VariantTypes variants, final int maxLength) {
        final XiniType plain = type.nonOptional();
        final Object carrier;
        try {
            carrier = Values.fromModel(value, plain, variants);
        } catch (final IllegalArgumentException mismatch) {
            final String reason = difference(value, plain, variants);
            throw failed(context, label, "declared " + plain.name() + ", " + (reason != null ? reason
                    : "returned a value that does not fit"));
        }
        admit(context, label, carrier, maxLength);
        context.allocate(Values.weight(carrier));
        return type.isOptional() ? XiniVariant.some(context, carrier) : carrier;
    }

    /**
     * Finds what differs between a value of the host and its declared type.
     *
     * <p>The reason names counts and declared types only. It never repeats a name or a text the host wrote, so it is
     * safe to show wherever the diagnostic goes.
     *
     * @param root value of the host
     * @param rootType declared type
     * @param rootVariants layouts for the declared type
     * @return what differs, starting with {@code returned}, or {@code null} when nothing could be named
     */
    @Nullable
    private static String difference(@NotNull final XiniValue root, @NotNull final XiniType rootType,
                                     @NotNull final VariantTypes rootVariants) {
        final ArrayDeque<XiniValue> values = new ArrayDeque<>();
        final ArrayDeque<XiniType> types = new ArrayDeque<>();
        final ArrayDeque<VariantTypes> scopes = new ArrayDeque<>();
        final Set<XiniValue> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        values.push(root);
        types.push(rootType);
        scopes.push(rootVariants);
        while (!values.isEmpty()) {
            final XiniValue value = values.pop();
            final XiniType type = types.pop().nonOptional();
            final VariantTypes variants = scopes.pop();
            if (isComposite(value) && !seen.add(value)) {
                continue;
            }
            final String reason = switch (value) {
                case final XiniValue.Struct struct -> structDifference(struct, type, variants, values, types,
                        scopes);
                case final XiniValue.ListValue list when type.kind() == XiniValueKind.LIST -> {
                    descend(list.elements(), type.elementType(), variants, values, types, scopes);
                    yield elementDifference(list.elements(), type.elementType(), variants, "an element");
                }
                case final XiniValue.MapValue map when type.kind() == XiniValueKind.MAP -> {
                    final List<XiniValue> entries = List.copyOf(map.entries().values());
                    descend(entries, type.valueType(), variants, values, types, scopes);
                    yield elementDifference(entries, type.valueType(), variants, "an entry");
                }
                case final XiniValue.ListValue _, final XiniValue.MapValue _ ->
                        "returned a value of another type";
                default -> fits(value, type, variants) ? null
                        : "returned a value of type " + value.type().name();
            };
            if (reason != null) {
                return reason;
            }
        }
        return null;
    }

    /**
     * Compares a struct or enum value with its declared type.
     *
     * @param struct value of the host
     * @param type declared type
     * @param variants layouts for the declared type
     * @param values work stack of values, receives the composite fields
     * @param types work stack of their types
     * @param scopes work stack of the layouts for these types
     * @return what differs, or {@code null}
     */
    @Nullable
    private static String structDifference(@NotNull final XiniValue.Struct struct, @NotNull final XiniType type,
                                           @NotNull final VariantTypes variants,
                                           @NotNull final ArrayDeque<XiniValue> values,
                                           @NotNull final ArrayDeque<XiniType> types,
                                           @NotNull final ArrayDeque<VariantTypes> scopes) {
        if (type.kind() != XiniValueKind.TYPED || !struct.type().equals(type)) {
            return "returned a value of another type";
        }
        final VariantTypes.Layout layout = variants.layout(type, struct.variant());
        if (layout == null || layout.isStruct() && !struct.variant().equals(type.name())) {
            return "returned a value of the wrong variant";
        }
        final List<XiniValue> fields = struct.fields();
        if (fields.size() != layout.fieldTypes().size()) {
            return "returned " + fields.size() + " fields where " + layout.fieldTypes().size() + " are declared";
        }
        for (int index = 0; index < fields.size(); index++) {
            final XiniValue field = fields.get(index);
            final XiniType declared = layout.fieldTypes().get(index);
            if (isComposite(field)) {
                values.push(field);
                types.push(declared);
                scopes.push(variants.field(type, struct.variant(), index));
            } else if (!fits(field, declared, variants)) {
                return "returned a field of type " + field.type().name() + " where " + declared.name()
                        + " is declared";
            }
        }
        return null;
    }

    /**
     * Compares the scalar elements of a list or the values of a map with their declared type.
     *
     * @param elements the elements
     * @param declared declared type of an element
     * @param variants layouts for the declared type
     * @param noun how the elements are called in the reason
     * @return what differs, or {@code null}
     */
    @Nullable
    private static String elementDifference(@NotNull final List<XiniValue> elements,
                                            @Nullable final XiniType declared,
                                            @NotNull final VariantTypes variants, @NotNull final String noun) {
        for (final XiniValue element : elements) {
            if (declared != null && !isComposite(element) && !fits(element, declared, variants)) {
                return "returned " + noun + " of type " + element.type().name() + " where " + declared.name()
                        + " is declared";
            }
        }
        return null;
    }

    /**
     * Pushes the composite elements of a list or map for the walk.
     *
     * @param elements the elements
     * @param declared declared type of an element
     * @param variants layouts for the declared type
     * @param values work stack of values
     * @param types work stack of their types
     * @param scopes work stack of the layouts for these types
     */
    private static void descend(@NotNull final List<XiniValue> elements, @Nullable final XiniType declared,
                                @NotNull final VariantTypes variants, @NotNull final ArrayDeque<XiniValue> values,
                                @NotNull final ArrayDeque<XiniType> types,
                                @NotNull final ArrayDeque<VariantTypes> scopes) {
        if (declared == null) {
            return;
        }
        for (final XiniValue element : elements) {
            if (isComposite(element)) {
                values.push(element);
                types.push(declared);
                scopes.push(variants);
            }
        }
    }

    /**
     * Reports whether a value is a list, a map, a struct or an enum value.
     *
     * @param value the value
     * @return whether it owns children
     */
    private static boolean isComposite(@NotNull final XiniValue value) {
        return value instanceof XiniValue.ListValue || value instanceof XiniValue.MapValue
                || value instanceof XiniValue.Struct;
    }

    /**
     * Reports whether a scalar converts to a declared type.
     *
     * @param value the scalar
     * @param type declared type
     * @param variants layouts for the declared type
     * @return whether the conversion succeeds
     */
    private static boolean fits(@NotNull final XiniValue value, @NotNull final XiniType type,
                                @NotNull final VariantTypes variants) {
        try {
            Values.fromModel(value, type, variants);
            return true;
        } catch (final IllegalArgumentException mismatch) {
            return false;
        }
    }

    /**
     * Walks a converted value and refuses what the run does not accept.
     *
     * @param context active execution context
     * @param label name of the function as the script calls it
     * @param root converted value
     * @param maxLength length limit of the run
     * @throws XiniTrap {@code XINI3013} for a too long string, list or map, {@code XINI3018} for a too long number
     */
    private static void admit(@NotNull final ExecutionContext context, @NotNull final String label,
                              @NotNull final Object root, final int maxLength) {
        final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        final ArrayDeque<Object> pending = new ArrayDeque<>();
        pending.push(root);
        int visited = 0;
        while (!pending.isEmpty()) {
            final Object node = pending.pop();
            visited++;
            if ((visited & POLL_MASK) == 0) {
                context.checkpoint();
            }
            switch (node) {
                case final String text -> requireText(context, text, maxLength);
                case final XiniList list when seen.add(list) -> {
                    if (list.size() > maxLength) {
                        throw tooLong(context, "a list of " + list.size() + " elements is longer than the length"
                                + " limit of " + maxLength);
                    }
                    for (int index = list.size() - 1; index >= 0; index--) {
                        pending.push(list.get(index));
                    }
                }
                case final XiniMap map when seen.add(map) -> {
                    if (map.size() > maxLength) {
                        throw tooLong(context, "a map of " + map.size() + " entries is longer than the length"
                                + " limit of " + maxLength);
                    }
                    for (int index = map.size() - 1; index >= 0; index--) {
                        pending.push(map.valueAt(index));
                        pending.push(map.keyAt(index));
                    }
                }
                case final XiniVariant variant when seen.add(variant) -> {
                    for (int index = variant.arity() - 1; index >= 0; index--) {
                        pending.push(variant.field(index));
                    }
                }
                case final XiniValue.Int integer when hasTooManyDigits(integer.value()) ->
                        throw failed(context, label, DIGITS);
                case final XiniValue.Decimal decimal when hasTooManyDigits(decimal.value()) ->
                        throw failed(context, label, DIGITS);
                case final XiniValue.Typed typed -> requireText(context, typed.value(), maxLength);
                default -> {
                    // a scalar of a fixed size, or a composite already visited
                }
            }
        }
    }

    /**
     * Refuses a text longer than the length limit.
     *
     * @param context active execution context
     * @param text the text
     * @param maxLength length limit of the run
     * @throws XiniTrap {@code XINI3013} if the text is too long
     */
    private static void requireText(@NotNull final ExecutionContext context, @NotNull final String text,
                                    final int maxLength) {
        if (text.length() > maxLength) {
            throw tooLong(context, "a string of " + text.length() + " UTF-16 units is longer than the length limit of "
                    + maxLength);
        }
    }

    /**
     * Reports whether an integer has more digits than any accepted number, without building its text.
     *
     * @param value the integer
     * @return whether its magnitude has more than {@value XiniConversion#MAX_NUMBER_DIGITS} digits
     */
    static boolean hasTooManyDigits(@NotNull final BigInteger value) {
        // more bits than the limit is too many for either sign; within them, the magnitude is cheap to compare
        return value.bitLength() > TOO_MANY_BITS || value.abs().compareTo(TOO_MANY_DIGITS) >= 0;
    }

    /**
     * Reports whether the plain text of a decimal has more digits than any accepted number, without building it.
     *
     * <p>The plain text of a decimal with a negative scale ends in as many zeros, and the one of a decimal with a scale
     * not below its precision begins with {@code 0.} and as many zeros as are missing.
     *
     * @param value the decimal
     * @return whether its plain text has more than {@value XiniConversion#MAX_NUMBER_DIGITS} digits
     */
    static boolean hasTooManyDigits(@NotNull final BigDecimal value) {
        if (hasTooManyDigits(value.unscaledValue())) {
            return true;
        }
        final long precision = value.precision();
        final long scale = value.scale();
        final long digits = scale <= 0 ? precision - scale : Math.max(precision, scale + 1L);
        return digits > XiniConversion.MAX_NUMBER_DIGITS;
    }

    /**
     * Creates the trap of a value the length limit refuses.
     *
     * @param context active execution context
     * @param detail what is too long, in numbers only
     * @return the trap
     */
    @NotNull
    private static XiniTrap tooLong(@NotNull final ExecutionContext context, @NotNull final String detail) {
        return XiniTrap.of(context, XiniRuntimeCodes.ALLOCATION_LIMIT, Arg.text("detail", detail));
    }

    /**
     * Creates the trap of a host function whose outcome does not fit.
     *
     * @param context active execution context, inside the frame of the host function
     * @param label name of the function as the script calls it
     * @param reason one of the reasons XINI writes
     * @return the trap
     */
    @NotNull
    private static XiniTrap failed(@NotNull final ExecutionContext context, @NotNull final String label,
                                   @NotNull final String reason) {
        return XiniTrap.of(context, XiniRuntimeCodes.HOST_FUNCTION_FAILED, Arg.code("name", label),
                Arg.text("reason", reason));
    }

    /**
     * Returns a part of an outcome that its kind guarantees.
     *
     * @param <T> type of the part
     * @param part value of a {@code VALUE} or {@code ERROR} outcome, or the type of a declared value
     * @return the part
     * @throws IllegalStateException if the part is missing
     */
    @NotNull
    private static <T> T required(@Nullable final T part) {
        if (part == null) {
            throw new IllegalStateException("an outcome or a result type lacks a part its kind guarantees");
        }
        return part;
    }

    /**
     * Layouts of the declared types of a result, whose value and error may name different types.
     *
     * @param value layouts for the value, of a {@code Result} the one of {@code Ok}
     * @param error layouts for the error of a {@code Result}; those of the value for any other result
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Layouts(@NotNull VariantTypes value, @NotNull VariantTypes error) {

        /**
         * Reads the layouts of a result.
         *
         * @param source source of the layouts of declared types
         * @param result declared result type
         * @return its layouts
         */
        @NotNull
        static Layouts of(@NotNull final CompileSource source, @NotNull final CheckType result) {
            if (result.form() != CheckType.Form.RESULT) {
                final VariantTypes only = source.variants(result);
                return new Layouts(only, only);
            }
            return new Layouts(source.variants(result.arguments().get(0)),
                    source.variants(result.arguments().get(1)));
        }
    }
}
