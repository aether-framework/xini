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
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Centralizes deterministic allocation-unit formulas and pre-allocation length checks.
 *
 * <p>Factories call these methods before constructing any guest-controlled text or collection. A configured length
 * violation raises {@code XINI3013}; framework allocation exhaustion propagates unchanged from
 * {@link ExecutionContext#allocate(long)}. Formula methods saturate rather than wrap at {@link Long#MAX_VALUE}.
 *
 * <h2>Thread safety</h2>
 * Operations are stateless and thread-safe. Mutation of an execution context follows that context's confinement
 * contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Charges {

    /**
     * Largest accepted configured collection or string length, leaving eight implementation-reserved array slots.
     */
    public static final int MAX_LENGTH_CEILING = 2_147_483_639;

    /**
     * Greatest number of units a change of one list or map costs.
     *
     * <p>A list or a map shares its untouched parts with the changed one, so a change of a large one copies a bounded
     * number of slots.
     */
    public static final int MAX_CHANGE_UNITS = 16;

    /**
     * Prevents construction of the charging container.
     *
     * @throws AssertionError always
     */
    private Charges() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the allocation units of a UTF-16 string.
     *
     * @param length UTF-16 unit count
     * @return {@code length}
     * @throws IllegalArgumentException if {@code length} is negative
     */
    @Contract(pure = true)
    public static long stringUnits(@Range(from = 0, to = Long.MAX_VALUE) final long length) {
        requireNonNegative(length, "length");
        return length;
    }

    /**
     * Returns the allocation units of a list.
     *
     * @param elements element count
     * @return one plus {@code elements}, saturated at {@link Long#MAX_VALUE}
     * @throws IllegalArgumentException if {@code elements} is negative
     */
    @Contract(pure = true)
    public static long listUnits(@Range(from = 0, to = Long.MAX_VALUE) final long elements) {
        requireNonNegative(elements, "elements");
        return addOneSaturated(elements);
    }

    /**
     * Returns the allocation units of a map.
     *
     * @param entries entry count
     * @return one plus twice {@code entries}, saturated at {@link Long#MAX_VALUE}
     * @throws IllegalArgumentException if {@code entries} is negative
     */
    @Contract(pure = true)
    public static long mapUnits(@Range(from = 0, to = Long.MAX_VALUE) final long entries) {
        requireNonNegative(entries, "entries");
        return entries > (Long.MAX_VALUE - 1L) / 2L ? Long.MAX_VALUE : 1L + 2L * entries;
    }

    /**
     * Returns the allocation units of a tuple, struct, variant or closure.
     *
     * @param fields field or captured-value count
     * @return one plus {@code fields}, saturated at {@link Long#MAX_VALUE}
     * @throws IllegalArgumentException if {@code fields} is negative
     */
    @Contract(pure = true)
    public static long compositeUnits(@Range(from = 0, to = Long.MAX_VALUE) final long fields) {
        requireNonNegative(fields, "fields");
        return addOneSaturated(fields);
    }

    /**
     * Validates and charges allocation of a UTF-16 string.
     *
     * @param context active execution context
     * @param length UTF-16 unit count
     * @param maxLength configured length limit
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalArgumentException if a count is negative or {@code maxLength} is outside the supported range
     * @throws XiniTrap with {@code XINI3013} if {@code length} exceeds {@code maxLength}
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    public static void string(@NotNull final ExecutionContext context, final long length, final int maxLength) {
        requireLengthArguments(length, maxLength, "length");
        Objects.requireNonNull(context, "context");
        if (length > maxLength) {
            throw allocationTrap(context, "a string of " + length + " UTF-16 units is longer than the length limit of "
                    + maxLength);
        }
        context.allocate(stringUnits(length));
    }

    /**
     * Validates and charges allocation of a list.
     *
     * @param context active execution context
     * @param elements element count
     * @param maxLength configured length limit
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalArgumentException if a count is negative or {@code maxLength} is outside the supported range
     * @throws XiniTrap with {@code XINI3013} if {@code elements} exceeds {@code maxLength}
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    public static void list(@NotNull final ExecutionContext context, final long elements, final int maxLength) {
        requireList(context, elements, maxLength);
        context.allocate(listUnits(elements));
    }

    /**
     * Validates and charges allocation of a map.
     *
     * @param context active execution context
     * @param entries entry count
     * @param maxLength configured length limit
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalArgumentException if a count is negative or {@code maxLength} is outside the supported range
     * @throws XiniTrap with {@code XINI3013} if {@code entries} exceeds {@code maxLength}
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    public static void map(@NotNull final ExecutionContext context, final long entries, final int maxLength) {
        requireMap(context, entries, maxLength);
        context.allocate(mapUnits(entries));
    }

    /**
     * Charges allocation of a fixed-arity composite value.
     *
     * @param context active execution context
     * @param fields field or captured-value count
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalArgumentException if {@code fields} is negative
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    public static void composite(@NotNull final ExecutionContext context, final long fields) {
        requireNonNegative(fields, "fields");
        Objects.requireNonNull(context, "context");
        context.allocate(compositeUnits(fields));
    }

    /**
     * Returns the allocation units of a changed copy of a container.
     *
     * <p>A list or a map with {@code n} elements or entries costs {@code 1 + n}, but at most
     * {@link #MAX_CHANGE_UNITS}; {@code n} is the size before the change. A tuple, struct or variant costs what
     * building it costs.
     *
     * @param container {@link XiniList}, {@link XiniMap} or {@link XiniVariant} before the change
     * @return units of one change, at least one
     * @throws NullPointerException if {@code container} is {@code null}
     * @throws IllegalArgumentException if the value has no parts to change
     */
    @Contract(pure = true)
    public static long changeUnits(@NotNull final Object container) {
        return switch (Objects.requireNonNull(container, "container")) {
            case final XiniList list -> Math.min(MAX_CHANGE_UNITS, listUnits(list.size()));
            case final XiniMap map -> Math.min(MAX_CHANGE_UNITS, addOneSaturated(map.size()));
            case final XiniVariant variant -> compositeUnits(variant.arity());
            default -> throw new IllegalArgumentException("a value without parts cannot be changed");
        };
    }

    /**
     * Charges the allocation of one change, which copies every container from a variable down to the changed part.
     *
     * <p>Every form that replaces, adds or removes one part of a container uses this charge before it builds the new
     * containers.
     *
     * @param context active execution context
     * @param containers the containers on the path before the change, in any order
     * @throws NullPointerException if an argument or a container is {@code null}
     * @throws IllegalArgumentException if a value has no parts to change
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    public static void change(@NotNull final ExecutionContext context, @NotNull final List<?> containers) {
        Objects.requireNonNull(context, "context");
        long units = 0L;
        for (final Object container : Objects.requireNonNull(containers, "containers")) {
            units += changeUnits(container);
        }
        context.allocate(units);
    }

    /**
     * Charges the allocation of one change whose innermost container costs more than a replaced part.
     *
     * <p>A built-in method that adds or removes a part of a container that a variable holds uses this charge before it
     * builds anything. Every container outside the innermost one costs {@link #changeUnits(Object)}; the innermost one
     * costs what the method says, such as the elements it moves. The sum saturates at {@link Long#MAX_VALUE}.
     *
     * @param context active execution context
     * @param outer the containers on the path outside the innermost one, before the change, in any order
     * @param innermostUnits units of the innermost container
     * @throws NullPointerException if an argument or a container is {@code null}
     * @throws IllegalArgumentException if {@code innermostUnits} is negative or a value has no parts to change
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    public static void change(@NotNull final ExecutionContext context, @NotNull final List<?> outer,
                              final long innermostUnits) {
        Objects.requireNonNull(context, "context");
        requireNonNegative(innermostUnits, "innermostUnits");
        long units = innermostUnits;
        for (final Object container : Objects.requireNonNull(outer, "outer")) {
            final long part = changeUnits(container);
            units = units > Long.MAX_VALUE - part ? Long.MAX_VALUE : units + part;
        }
        context.allocate(units);
    }

    /**
     * Returns the steps of finding a key in a map.
     *
     * <p>They are the steps that {@code ==} charges for the key and an equal one, so they depend neither on the map nor
     * on whether it has the key: the length of a string, and nothing for every other key. A search may compare the key
     * with several others; their number grows with the logarithm of the size at most and is not charged.
     *
     * @param key key carrier
     * @return number of steps
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Contract(pure = true)
    public static long keySteps(@NotNull final Object key) {
        return Objects.requireNonNull(key, "key") instanceof final String text ? text.length() : 0L;
    }

    /**
     * Charges one search for a key.
     *
     * <p>Every form that looks a key up, or puts one into a map, uses this charge before the search.
     *
     * @param context active execution context
     * @param key key carrier
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.runtime.StepLimitExceeded if the steps are exhausted
     * @see #keySteps(Object)
     */
    public static void key(@NotNull final ExecutionContext context, @NotNull final Object key) {
        Objects.requireNonNull(context, "context");
        final long steps = keySteps(key);
        if (steps > 0L) {
            context.step(steps);
        }
    }

    /**
     * Validates the length of a list without charging it.
     *
     * @param context active execution context
     * @param elements element count
     * @param maxLength configured length limit
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalArgumentException if a count is negative or {@code maxLength} is outside the supported range
     * @throws XiniTrap with {@code XINI3013} if {@code elements} exceeds {@code maxLength}
     */
    public static void requireList(@NotNull final ExecutionContext context, final long elements,
                                   final int maxLength) {
        requireLengthArguments(elements, maxLength, "elements");
        Objects.requireNonNull(context, "context");
        if (elements > maxLength) {
            throw allocationTrap(context, "a list of " + elements + " elements is longer than the length limit of "
                    + maxLength);
        }
    }

    /**
     * Validates the length of a map without charging it.
     *
     * @param context active execution context
     * @param entries entry count
     * @param maxLength configured length limit
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalArgumentException if a count is negative or {@code maxLength} is outside the supported range
     * @throws XiniTrap with {@code XINI3013} if {@code entries} exceeds {@code maxLength}
     */
    public static void requireMap(@NotNull final ExecutionContext context, final long entries,
                                  final int maxLength) {
        requireLengthArguments(entries, maxLength, "entries");
        Objects.requireNonNull(context, "context");
        if (entries > maxLength) {
            throw allocationTrap(context, "a map of " + entries + " entries is longer than the length limit of "
                    + maxLength);
        }
    }

    /**
     * Adds one without overflowing.
     *
     * @param value non-negative value
     * @return saturated successor
     */
    private static long addOneSaturated(final long value) {
        return value == Long.MAX_VALUE ? Long.MAX_VALUE : value + 1L;
    }

    /**
     * Validates a non-negative count.
     *
     * @param value count
     * @param name parameter name
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(final long value, @NotNull final String name) {
        if (value < 0L) {
            throw new IllegalArgumentException(name + " must be non-negative");
        }
    }

    /**
     * Validates a count and configured length limit.
     *
     * @param count guest-controlled count
     * @param maxLength configured limit
     * @param name count parameter name
     * @throws IllegalArgumentException if an argument is outside its supported range
     */
    private static void requireLengthArguments(final long count, final int maxLength, @NotNull final String name) {
        requireNonNegative(count, name);
        if (maxLength < 1 || maxLength > MAX_LENGTH_CEILING) {
            throw new IllegalArgumentException("maxLength must be between 1 and " + MAX_LENGTH_CEILING);
        }
    }

    /**
     * Builds a language allocation-limit trap.
     *
     * @param context active context
     * @param detail bounded explanatory text
     * @return a new trap
     */
    @NotNull
    private static XiniTrap allocationTrap(@NotNull final ExecutionContext context, @NotNull final String detail) {
        return XiniTrap.of(context, XiniRuntimeCodes.ALLOCATION_LIMIT, Arg.text("detail", detail));
    }
}
