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
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies allocation formulas, validation order and exact execution-context charges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ChargesTest {

    @Test
    @DisplayName("unit formulas are exact and saturate instead of wrapping")
    void computesUnits() {
        assertAll(
                () -> assertThat(Charges.stringUnits(5L)).isEqualTo(5L),
                () -> assertThat(Charges.listUnits(9L)).isEqualTo(10L),
                () -> assertThat(Charges.mapUnits(3L)).isEqualTo(7L),
                () -> assertThat(Charges.compositeUnits(4L)).isEqualTo(5L),
                () -> assertThat(Charges.listUnits(Long.MAX_VALUE)).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(Charges.mapUnits(Long.MAX_VALUE)).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(Charges.MAX_LENGTH_CEILING).isEqualTo(ScriptLimits.MAX_LENGTH_CEILING));
    }

    @Test
    @DisplayName("length violations precede framework allocation exhaustion and change no counter")
    void checksLengthBeforeAllocation() {
        final ExecutionContext context = limited(1L);
        final XiniTrap trap = catchThrowableOfType(XiniTrap.class, () -> Charges.list(context, 5L, 4));

        assertAll(
                () -> assertThat(trap.code()).isSameAs(XiniRuntimeCodes.ALLOCATION_LIMIT),
                () -> assertThat(trap.trapMessage().toPlainString()).isEqualTo(
                        "allocation limit exceeded (a list of 5 elements is longer than the length limit of 4)"),
                () -> assertThat(context.allocationUnitsUsed()).isZero());
    }

    @Test
    @DisplayName("accepted charges consume exact units and rejected framework charges preserve counters")
    void chargesContextExactly() {
        final ExecutionContext context = limited(10L);
        Charges.list(context, 9L, 9);

        assertAll(
                () -> assertThat(context.allocationUnitsUsed()).isEqualTo(10L),
                () -> assertThatExceptionOfType(AllocationLimitExceeded.class)
                        .isThrownBy(() -> Charges.composite(context, 0L)),
                () -> assertThat(context.allocationUnitsUsed()).isEqualTo(10L));
    }

    @Test
    @DisplayName("all count and configured length bounds reject API misuse")
    void rejectsInvalidArguments() {
        final ExecutionContext context = ExecutionContext.create();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Charges.stringUnits(-1L)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Charges.list(context, -1L, 1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Charges.map(context, 0L, 0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        Charges.string(context, 0L, Charges.MAX_LENGTH_CEILING + 1)));
    }

    @Test
    @DisplayName("each charge family uses its declared formula")
    void chargesFamilies() {
        final ExecutionContext context = limited(100L);
        Charges.string(context, 4L, 10);
        Charges.list(context, 2L, 10);
        Charges.map(context, 2L, 10);
        Charges.composite(context, 2L);

        assertThat(context.allocationUnitsUsed()).isEqualTo(15L);
    }

    @Test
    @DisplayName("a change of a list or map costs one unit and one per element up to sixteen")
    void computesTheChangeOfACollection() {
        assertAll(
                () -> assertThat(Charges.changeUnits(XiniList.empty())).isEqualTo(1L),
                () -> assertThat(Charges.changeUnits(list(1))).isEqualTo(2L),
                () -> assertThat(Charges.changeUnits(list(14))).isEqualTo(15L),
                () -> assertThat(Charges.changeUnits(list(15))).isEqualTo(16L),
                () -> assertThat(Charges.changeUnits(list(16))).isEqualTo(16L),
                () -> assertThat(Charges.changeUnits(list(100_000))).isEqualTo(16L),
                () -> assertThat(Charges.changeUnits(XiniMap.empty())).isEqualTo(1L),
                () -> assertThat(Charges.changeUnits(map(2))).isEqualTo(3L),
                () -> assertThat(Charges.changeUnits(map(15))).isEqualTo(16L),
                () -> assertThat(Charges.changeUnits(map(16))).isEqualTo(16L),
                () -> assertThat(Charges.changeUnits(map(1_000))).isEqualTo(16L));
    }

    @Test
    @DisplayName("a change of a composite costs what building it costs, and a value without parts has no change")
    void computesTheChangeOfAComposite() {
        final ExecutionContext context = limited(1_000L);

        assertAll(
                () -> assertThat(Charges.changeUnits(XiniVariant.tuple(context, List.of(1L, 2L)))).isEqualTo(3L),
                () -> assertThat(Charges.changeUnits(XiniVariant.tuple(context, Collections.nCopies(40, 1L))))
                        .isEqualTo(41L),
                () -> assertThat(Charges.changeUnits(XiniVariant.none())).isEqualTo(1L),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Charges.changeUnits("text")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Charges.changeUnits(1L)));
    }

    @Test
    @DisplayName("a change charges the sum over its path at once, and nothing if the limit is reached")
    void chargesAPath() {
        final ExecutionContext context = limited(40L);
        Charges.change(context, List.of(map(100), list(3), list(0)));

        assertThat(context.allocationUnitsUsed()).isEqualTo(21L);
        assertThat(context.stepsUsed()).isZero();
        assertThatExceptionOfType(AllocationLimitExceeded.class)
                .isThrownBy(() -> Charges.change(context, List.of(list(3), list(100))));
        assertThat(context.allocationUnitsUsed()).isEqualTo(21L);
    }

    @Test
    @DisplayName("with the default limits a loop that only changes one large container ends at the step limit")
    void leavesPlainLoopsToTheStepLimit() {
        final ScriptLimits limits = ScriptLimits.defaults();

        assertThat(limits.maxSteps() * Charges.MAX_CHANGE_UNITS).isLessThan(limits.maxAllocationUnits());
    }

    @Test
    @DisplayName("finding a key costs the steps of comparing it with an equal key")
    void chargesKeys() {
        final ExecutionContext context = limited(0L);
        Charges.key(context, "a\uD83D\uDE00b");
        Charges.key(context, "");
        Charges.key(context, 7L);
        Charges.key(context, true);

        assertThat(context.stepsUsed()).isEqualTo(4L);
        assertThat(context.allocationUnitsUsed()).isZero();
        for (final Object key : List.of("abc", new String("abc".toCharArray()), 4_711L, false)) {
            final ExecutionContext comparing = limited(0L);
            final Object equal = key instanceof final String text ? new String(text.toCharArray()) : key;
            assertThat(Values.equal(comparing, key, equal)).isTrue();
            assertThat(Charges.keySteps(key)).isEqualTo(comparing.stepsUsed());
        }
    }

    /**
     * Creates a list of zeros.
     *
     * @param size number of elements
     * @return the list
     */
    @NotNull
    private static XiniList list(final int size) {
        return XiniList.of(limited(1_000_000L), 1_000_000, Collections.nCopies(size, 0L));
    }

    /**
     * Creates a map from the first integers to themselves.
     *
     * @param size number of entries
     * @return the map
     */
    @NotNull
    private static XiniMap map(final int size) {
        final List<Long> keys = LongStream.range(0L, size).boxed().toList();
        return XiniMap.of(limited(1_000_000L), 1_000_000, keys, keys);
    }

    /**
     * Creates a context with one explicit allocation-unit budget.
     *
     * @param units allocation-unit limit
     * @return fresh context
     */
    @NotNull
    private static ExecutionContext limited(final long units) {
        return ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxAllocationUnits(units))
                .build();
    }
}
