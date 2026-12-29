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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Writes durations, sizes and quantities from the {@code long} that carries them.
 *
 * <p>The text is the one a model value made from a count has: one amount of the largest unit that divides the count
 * exactly, and zero in the base unit. Script code is charged by the length of a text, which can be two characters, so
 * nothing but the text itself is allocated. The model builds the same text from a table of its own, which it does not
 * publish.
 *
 * <p>The arithmetic is unsigned on the magnitude of the count. That covers the smallest {@code long}, whose magnitude
 * has no signed form, and the counts and factors of an unsigned 64-bit quantity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitTexts {

    /**
     * Names of the duration units from the largest to the smallest.
     */
    @NotNull
    private static final String[] DURATION_NAMES = {"h", "min", "s", "ms", "us", "ns"};

    /**
     * Nanoseconds of each duration unit.
     */
    @NotNull
    private static final long[] DURATION_FACTORS = {
        3_600_000_000_000L, 60_000_000_000L, 1_000_000_000L, 1_000_000L, 1_000L, 1L};

    /**
     * Names of the size units from the largest to the smallest.
     */
    @NotNull
    private static final String[] SIZE_NAMES = {
        "PiB", "PB", "TiB", "TB", "GiB", "GB", "MiB", "MB", "KiB", "kB", "KB", "B"};

    /**
     * Bytes of each size unit.
     */
    @NotNull
    private static final long[] SIZE_FACTORS = {
        1_125_899_906_842_624L, 1_000_000_000_000_000L, 1_099_511_627_776L, 1_000_000_000_000L, 1_073_741_824L,
        1_000_000_000L, 1_048_576L, 1_000_000L, 1_024L, 1_000L, 1_000L, 1L};

    /**
     * Prevents construction of the helper.
     *
     * @throws AssertionError always
     */
    private UnitTexts() {
        throw new AssertionError("no instances");
    }

    /**
     * Writes a value whose type has units.
     *
     * @param type non-optional type of the value
     * @param count number of nanoseconds, bytes or base units
     * @return canonical text, or {@code null} if the type has no units or the count is none of its values
     */
    @Nullable
    static String of(@NotNull final XiniType type, final long count) {
        if (type.equals(XiniType.DURATION)) {
            return text(count, DURATION_FACTORS, DURATION_NAMES);
        }
        if (type.equals(XiniType.SIZE)) {
            return count < 0L ? null : text(count, SIZE_FACTORS, SIZE_NAMES);
        }
        final XiniType baseType = type.kind() == XiniValueKind.QUANTITY ? type.baseType() : null;
        final IntegerKind base = baseType == null ? null : IntegerKind.of(baseType);
        // only the unsigned 64-bit carrier uses the sign bit for a positive count
        return base == null || !base.isCanonical(count) ? null
                : text(count < 0L && base != IntegerKind.U64, count, type.units());
    }

    /**
     * Writes a quantity.
     *
     * @param negative whether the count is below zero
     * @param count number of base units, unsigned unless {@code negative}
     * @param units units of the type in any order, one of them the base unit
     * @return canonical text
     */
    @NotNull
    private static String text(final boolean negative, final long count, @NotNull final List<XiniUnit> units) {
        final long magnitude = negative ? -count : count;
        long factor = 0L;
        String name = "";
        for (int index = 0; index < units.size(); index++) {
            final XiniUnit unit = units.get(index);
            // a factor fits its base type, so its low 64 bits are all of it
            final long candidate = unit.factor().longValue();
            if (magnitude == 0L ? candidate == 1L : Long.compareUnsigned(candidate, factor) > 0
                    && Long.remainderUnsigned(magnitude, candidate) == 0L) {
                factor = candidate;
                name = unit.name();
            }
        }
        return text(negative, Long.divideUnsigned(magnitude, factor), name);
    }

    /**
     * Writes a signed count in the largest unit of a descending table that divides it.
     *
     * @param count signed number of base units
     * @param factors factors in descending order, the last of them one
     * @param names name of each unit
     * @return canonical text
     */
    @NotNull
    private static String text(final long count, @NotNull final long[] factors, @NotNull final String[] names) {
        final long magnitude = count < 0L ? -count : count;
        int unit = count == 0L ? factors.length - 1 : 0;
        while (Long.remainderUnsigned(magnitude, factors[unit]) != 0L) {
            unit++;
        }
        return text(count < 0L, Long.divideUnsigned(magnitude, factors[unit]), names[unit]);
    }

    /**
     * Joins the parts of an amount.
     *
     * @param negative whether the amount has a minus sign
     * @param amount unsigned number of units
     * @param name name of the unit
     * @return the text
     */
    @NotNull
    private static String text(final boolean negative, final long amount, @NotNull final String name) {
        final String digits = Long.toUnsignedString(amount);
        return negative ? "-" + digits + name : digits.concat(name);
    }
}
