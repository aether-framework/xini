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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.NotNull;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Decides which decimals a XINI key without a declared type can hold.
 *
 * <p>Such a key reads {@code 1.5} as a {@code double}, so a decimal written there comes back as one. That is right as
 * long as the {@code double} still is the same number. A decimal with more digits, or outside the range of a
 * {@code double}, needs a key that declares {@code decimal}. The scale is not part of the number: {@code 1.50} may come
 * back as {@code 1.5}.
 *
 * <p>The type has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class UntypedDecimals {

    /**
     * Prevents construction of the stateless namespace.
     */
    private UntypedDecimals() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a type is {@code decimal} or a list or map with decimals at its innermost position.
     *
     * @param type any value type
     * @return whether values of the type hold decimals
     */
    static boolean isDecimal(@NotNull final XiniType type) {
        return innermost(type).kind() == XiniValueKind.DECIMAL;
    }

    /**
     * Returns the type without the lists and maps around it.
     *
     * @param type any value type
     * @return non-optional innermost element or value type, or the type itself without its optional flag
     */
    @NotNull
    static XiniType innermost(@NotNull final XiniType type) {
        XiniType current = type.nonOptional();
        while (current.kind() == XiniValueKind.LIST || current.kind() == XiniValueKind.MAP) {
            final XiniType inner = current.kind() == XiniValueKind.LIST ? current.elementType() : current.valueType();
            current = Objects.requireNonNull(inner, "inner type").nonOptional();
        }
        return current;
    }

    /**
     * Returns the type a key without a declared type reads for values of a decimal type.
     *
     * @param type {@code decimal}, or a list or map of decimals
     * @return the same lists and maps around {@code double}
     */
    @NotNull
    static XiniType asDouble(@NotNull final XiniType type) {
        final Deque<XiniValueKind> containers = new ArrayDeque<>();
        XiniType current = type.nonOptional();
        while (current.kind() == XiniValueKind.LIST || current.kind() == XiniValueKind.MAP) {
            containers.push(current.kind());
            final XiniType inner = current.kind() == XiniValueKind.LIST ? current.elementType() : current.valueType();
            current = Objects.requireNonNull(inner, "inner type").nonOptional();
        }
        XiniType result = XiniType.DOUBLE;
        while (!containers.isEmpty()) {
            result = containers.pop() == XiniValueKind.LIST ? XiniType.listOf(result) : XiniType.mapOf(result);
        }
        return result;
    }

    /**
     * Reports whether every decimal of a value is the same number after it was read as a {@code double}.
     *
     * @param value any value; one without decimals always fits
     * @return whether no decimal of the value would become another number
     */
    static boolean fit(@NotNull final XiniValue value) {
        final Deque<XiniValue> pending = new ArrayDeque<>();
        pending.push(value);
        while (!pending.isEmpty()) {
            final XiniValue current = SecretPayloads.unmask(pending.pop());
            if (current instanceof final XiniValue.Decimal decimal && !fits(decimal.value())) {
                return false;
            }
            if (current instanceof final XiniValue.ListValue list) {
                list.elements().forEach(pending::push);
            } else if (current instanceof final XiniValue.MapValue map) {
                map.entries().values().forEach(pending::push);
            }
        }
        return true;
    }

    /**
     * Reports whether a {@code double} written in its shortest form is the given number.
     *
     * <p>The shortest form decides, not the binary value, because it is the text of the file and what a
     * {@code getDecimal} of the key returns.
     *
     * @param value requested number
     * @return whether the number survives
     */
    private static boolean fits(@NotNull final BigDecimal value) {
        final double read = value.doubleValue();
        return Double.isFinite(read) && BigDecimal.valueOf(read).compareTo(value) == 0;
    }
}
