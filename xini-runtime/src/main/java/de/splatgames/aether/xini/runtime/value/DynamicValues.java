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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.ValueVariant;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Builds values of the built-in enum {@code Value}, the type of a value whose type is not known statically.
 *
 * <p>Integer types up to 64 bits signed arrive as {@code Int}, {@code u64} as {@code UInt}, both float types as
 * {@code Float}; {@code bool}, {@code char}, {@code string}, {@code duration} and {@code size} as the variant of the
 * same name; a list as {@code List} and a map, whose keys are strings, as {@code Map}, each with its parts converted.
 * Every other value arrives as {@code Other} with its canonical text: without the spelling of its source. A secret
 * value arrives as its real value; the read that returned it has decided whether the reader may see it.
 *
 * <p>Each part is charged right before it is built: two units per {@code Value}, one plus the elements per list, one
 * plus two per entry per map and the UTF-16 length of the text of an {@code Other}. A list or map is charged and
 * checked against the length limit before its storage exists, so a value that reaches a limit stops having built no
 * more than its charge. One step is charged per element and entry walked. The walk keeps its own stack and polls for
 * cancellation, so the depth of a value costs no native stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class DynamicValues {

    /**
     * Number of walked parts between cancellation polls.
     */
    private static final int POLL_MASK = 4_096 - 1;

    /**
     * Prevents instances.
     */
    private DynamicValues() {
        throw new AssertionError("no instances");
    }

    /**
     * Converts a configuration value to a {@code Value}.
     *
     * @param context active evaluation context that is charged
     * @param maxLength maximum length of a list, map or string
     * @param value the configuration value, real and evaluated
     * @return the {@code Value}, a variant of the family {@link XiniVariant.Family#DYNAMIC}
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if a list, map or text is longer than
     *         {@code maxLength}
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if a limit is reached or the run is cancelled
     */
    @NotNull
    public static XiniVariant of(@NotNull final ExecutionContext context, final int maxLength,
                                 @NotNull final XiniValue value) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(value, "value");
        final ArrayDeque<Composite> open = new ArrayDeque<>();
        XiniValue next = real(value);
        long walked = 0L;
        while (true) {
            Object done = enter(context, maxLength, next, open);
            if (done == null) {
                // a composite with parts was opened; its first part is next
                next = real(open.getFirst().parts().getFirst());
            }
            while (done != null) {
                final Composite top = open.peekFirst();
                if (top == null) {
                    return (XiniVariant) done;
                }
                top.slots()[top.filled()] = done;
                top.fill();
                if (top.filled() < top.slots().length) {
                    next = real(top.parts().get(top.filled()));
                    done = null;
                } else {
                    open.removeFirst();
                    done = top.keys() == null
                            ? dynamic(context, ValueVariant.LIST, XiniList.adopt(top.slots()))
                            : dynamic(context, ValueVariant.MAP, XiniMap.adopt(top.keys(), top.slots()));
                }
            }
            context.step(1L);
            if ((++walked & POLL_MASK) == 0L) {
                context.checkpoint();
            }
        }
    }

    /**
     * Builds a scalar or an empty composite, or opens a composite with parts.
     *
     * @param context active evaluation context
     * @param maxLength maximum length of a list, map or string
     * @param value real value
     * @param open stack of open composites
     * @return the built {@code Value}, or {@code null} when a composite with parts was opened
     */
    @Nullable
    private static Object enter(@NotNull final ExecutionContext context, final int maxLength,
                                @NotNull final XiniValue value, @NotNull final ArrayDeque<Composite> open) {
        if (value instanceof final XiniValue.ListValue list) {
            final List<XiniValue> elements = list.elements();
            Charges.list(context, elements.size(), maxLength);
            if (elements.isEmpty()) {
                return dynamic(context, ValueVariant.LIST, XiniList.empty());
            }
            open.addFirst(new Composite(elements, null, new Object[elements.size()]));
            return null;
        }
        if (value instanceof final XiniValue.MapValue map) {
            final Map<String, XiniValue> entries = map.entries();
            Charges.map(context, entries.size(), maxLength);
            if (entries.isEmpty()) {
                return dynamic(context, ValueVariant.MAP, XiniMap.empty());
            }
            open.addFirst(new Composite(new ArrayList<>(entries.values()), entries.keySet().toArray(new String[0]),
                    new Object[entries.size()]));
            return null;
        }
        return scalar(context, maxLength, value);
    }

    /**
     * Builds the {@code Value} of a scalar.
     *
     * @param context active evaluation context
     * @param maxLength maximum length of a string
     * @param value real scalar value
     * @return the {@code Value}
     */
    @NotNull
    private static XiniVariant scalar(@NotNull final ExecutionContext context, final int maxLength,
                                      @NotNull final XiniValue value) {
        switch (value) {
            case final XiniValue.Bool bool -> {
                return dynamic(context, ValueVariant.BOOL, bool.value());
            }
            case final XiniValue.Int integer when IntegerKind.of(integer.type()) != null -> {
                final IntegerKind kind = Objects.requireNonNull(IntegerKind.of(integer.type()));
                final ValueVariant variant = kind.bits() == Long.SIZE && !kind.isSigned()
                        ? ValueVariant.UINT : ValueVariant.INT;
                return dynamic(context, variant, integer.value().longValue());
            }
            case final XiniValue.Real real when FloatKind.of(real.type()) != null -> {
                return dynamic(context, ValueVariant.FLOAT, real.value());
            }
            case final XiniValue.Text text when XiniType.STRING.equals(text.type()) -> {
                return dynamic(context, ValueVariant.TEXT, text.value());
            }
            case final XiniValue.Text text when XiniType.CHAR.equals(text.type()) -> {
                return dynamic(context, ValueVariant.CHAR, (long) text.value().codePointAt(0));
            }
            case final XiniValue.DurationValue duration when fitsNanos(duration) -> {
                return dynamic(context, ValueVariant.DURATION, duration.value().toNanos());
            }
            case final XiniValue.Size size -> {
                return dynamic(context, ValueVariant.SIZE, size.bytes().longValue());
            }
            default -> {
                final String text = canonical(value);
                Charges.string(context, text.length(), maxLength);
                return dynamic(context, ValueVariant.OTHER, text);
            }
        }
    }

    /**
     * Reports whether a duration has a nanosecond count that fits a {@code long}.
     *
     * @param duration duration value
     * @return {@code true} if {@link Duration#toNanos()} does not overflow
     */
    private static boolean fitsNanos(@NotNull final XiniValue.DurationValue duration) {
        final Duration value = duration.value();
        return value.compareTo(Duration.ofNanos(Long.MIN_VALUE)) >= 0
                && value.compareTo(Duration.ofNanos(Long.MAX_VALUE)) <= 0;
    }

    /**
     * Returns the canonical text of a value that arrives as {@code Other}: its text without the spelling of its
     * source.
     *
     * @param value real value
     * @return the canonical text
     */
    @NotNull
    private static String canonical(@NotNull final XiniValue value) {
        return switch (value) {
            case final XiniValue.Int integer -> integer.value().toString();
            case final XiniValue.Real real -> new XiniValue.Real(real.value(), real.type(), false, null).text();
            case final XiniValue.Decimal decimal -> new XiniValue.Decimal(decimal.value(), null).text();
            case final XiniValue.Text text -> text.value();
            case final XiniValue.DurationValue duration -> new XiniValue.DurationValue(duration.value(), null).text();
            case final XiniValue.PeriodValue period -> new XiniValue.PeriodValue(period.value(), null).text();
            case final XiniValue.Quantity quantity -> new XiniValue.Quantity(quantity.value(), null).text();
            case final XiniValue.Temporal temporal ->
                    new XiniValue.Temporal(temporal.value(), temporal.type(), null).text();
            case final XiniValue.Typed typed -> new XiniValue.Typed(typed.type(), typed.value(), null).text();
            default -> value.text();
        };
    }

    /**
     * Unwraps a secret value; the read that returned it has already decided whether the reader may see it.
     *
     * @param value value or secret wrapper
     * @return the real value
     */
    @NotNull
    private static XiniValue real(@NotNull final XiniValue value) {
        XiniValue current = value;
        while (current instanceof final XiniValue.Secret secret) {
            current = SecretPayloads.reveal(secret);
        }
        return current;
    }

    /**
     * Charges and builds one {@code Value}.
     *
     * @param context active evaluation context
     * @param variant variant of {@code Value}
     * @param payload carrier of the payload
     * @return the {@code Value}
     */
    @NotNull
    private static XiniVariant dynamic(@NotNull final ExecutionContext context, @NotNull final ValueVariant variant,
                                       @NotNull final Object payload) {
        Charges.composite(context, 1L);
        return XiniVariant.adopt(XiniVariant.Family.DYNAMIC, null, variant.ordinal(), variant.text(),
                new Object[]{payload});
    }

    /**
     * A list or map whose parts are being converted.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Composite {

        /**
         * Parts in order: the elements of a list or the values of a map.
         */
        @NotNull
        private final List<XiniValue> parts;

        /**
         * Keys of a map, aligned with the parts, or {@code null} for a list.
         */
        @Nullable
        private final String[] keys;

        /**
         * Converted parts, filled in order.
         */
        @NotNull
        private final Object[] slots;

        /**
         * Number of converted parts.
         */
        private int filled;

        /**
         * Opens a composite.
         *
         * @param parts parts in order
         * @param keys keys of a map, or {@code null} for a list
         * @param slots storage of the converted parts
         */
        Composite(@NotNull final List<XiniValue> parts, @Nullable final String[] keys,
                  @NotNull final Object[] slots) {
            this.parts = parts;
            this.keys = keys;
            this.slots = slots;
        }

        /**
         * Returns the parts.
         *
         * @return parts in order
         */
        @NotNull
        List<XiniValue> parts() {
            return this.parts;
        }

        /**
         * Returns the keys of a map.
         *
         * @return keys, or {@code null} for a list
         */
        @Nullable
        String[] keys() {
            return this.keys;
        }

        /**
         * Returns the storage of the converted parts.
         *
         * @return slots
         */
        @NotNull
        Object[] slots() {
            return this.slots;
        }

        /**
         * Returns the number of converted parts.
         *
         * @return converted parts
         */
        int filled() {
            return this.filled;
        }

        /**
         * Counts one more converted part.
         */
        void fill() {
            this.filled++;
        }
    }
}
