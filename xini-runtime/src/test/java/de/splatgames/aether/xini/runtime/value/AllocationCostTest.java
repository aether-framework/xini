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

import com.sun.management.ThreadMXBean;
import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.InProcessExecutor;
import de.splatgames.aether.xini.runtime.eval.TestProgram;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Compares the memory the carriers allocate with the units the language charges for it.
 *
 * <p>The bounds are bytes per unit and the same for all sizes, so an operation that copied a whole collection for a
 * constant charge fails for the large ones. The virtual machine counts the bytes per thread, garbage included, which
 * makes the result independent of the load of the machine.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AllocationCostTest {

    /**
     * Bytes one unit of a newly built value may allocate.
     */
    private static final long BUILD_BYTES_PER_UNIT = 160L;

    /**
     * Bytes one unit of a change may allocate.
     */
    private static final long CHANGE_BYTES_PER_UNIT = 256L;

    /**
     * Per-thread allocation counters of the virtual machine.
     */
    private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();

    /**
     * Receives results, so that no allocation can be optimised away.
     */
    @NotNull
    private static volatile Object sink = "";

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 33, 1_025, 100_000})
    @DisplayName("building a Value of a list allocates in proportion to its charge")
    void buildsDynamicValuesForTheirCharge(final int size) {
        final ExecutionContext context = context();
        final XiniValue model = XiniValue.of(Collections.nCopies(size, XiniValue.of(7)));
        final long bytes = allocated(() -> DynamicValues.of(context, 1_048_576, model));

        // two per Value, the list and its elements, and one plus the elements for the list
        assertThat(context.allocationUnitsUsed()).isEqualTo(8L * (2L + 1L + size + 2L * size));
        assertThat(bytes).isLessThanOrEqualTo(context.allocationUnitsUsed() / 8L * BUILD_BYTES_PER_UNIT);
    }

    @Test
    @DisplayName("a Value that reaches the unit limit stops having allocated no more than its charge")
    void stopsDynamicValuesAtTheLimit() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxAllocationUnits(100_000L)).build();
        final XiniValue model = XiniValue.of(Collections.nCopies(40_000, XiniValue.of(7)));
        final long thread = Thread.currentThread().threadId();
        final long before = THREADS.getThreadAllocatedBytes(thread);

        assertThatExceptionOfType(AllocationLimitExceeded.class)
                .isThrownBy(() -> sink = DynamicValues.of(context, 1_048_576, model));
        final long bytes = THREADS.getThreadAllocatedBytes(thread) - before;

        // the list is charged before its storage exists and each element before it is built; the limit falls between
        // two of them
        assertThat(bytes).isLessThanOrEqualTo(100_000L * BUILD_BYTES_PER_UNIT);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 31, 32, 33, 1_024, 1_025, 100_000, 1_000_000})
    @DisplayName("building a list allocates in proportion to its charge")
    void buildsListsForTheirCharge(final int size) {
        final ExecutionContext context = context();
        final List<Object> elements = Collections.nCopies(size, "x");
        final long bytes = allocated(() -> XiniList.of(context, 1_048_576, elements));

        assertThat(context.allocationUnitsUsed()).isEqualTo(8L * (1L + size));
        assertThat(bytes).isLessThanOrEqualTo(context.allocationUnitsUsed() / 8L * BUILD_BYTES_PER_UNIT);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 31, 32, 33, 1_024, 1_025, 100_000})
    @DisplayName("building a map allocates in proportion to its charge, also when every key repeats")
    void buildsMapsForTheirCharge(final int size) {
        final ExecutionContext context = context();
        final List<Object> keys = keys(size);
        final List<Object> repeated = new ArrayList<>(keys);
        repeated.addAll(keys);
        final List<Object> values = Collections.nCopies(2 * size, "x");
        final long distinctBytes = allocated(() -> XiniMap.of(context, 1_048_576, keys, keys));
        final long repeatedBytes = allocated(() -> XiniMap.of(context, 1_048_576, repeated, values));

        assertThat(context.allocationUnitsUsed()).isEqualTo(8L * (1L + 2L * size) + 8L * (1L + 4L * size));
        assertThat(distinctBytes).isLessThanOrEqualTo((1L + 2L * size) * BUILD_BYTES_PER_UNIT);
        assertThat(repeatedBytes).isLessThanOrEqualTo((1L + 4L * size) * BUILD_BYTES_PER_UNIT);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 31, 32, 33, 1_024, 1_025, 32_768, 100_000, 1_000_000})
    @DisplayName("a changed element allocates in proportion to its charge, whatever the size of the list")
    void changesListsForTheirCharge(final int size) {
        final ExecutionContext context = context();
        final XiniList list = XiniList.of(context, 1_048_576, Collections.nCopies(size, "x"));
        final long bound = Charges.changeUnits(list) * CHANGE_BYTES_PER_UNIT;

        assertThat(allocated(() -> list.with(context, size - 1L, "y"))).isLessThanOrEqualTo(bound);
        assertThat(allocated(() -> list.with(context, 0L, "y"))).isLessThanOrEqualTo(bound);
        assertThat(allocated(() -> list.plus(context, 1_048_576, "y"))).isLessThanOrEqualTo(bound);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 31, 32, 33, 1_024, 1_025, 100_000, 1_000_000})
    @DisplayName("a changed or new key allocates in proportion to its charge, whatever the size of the map")
    void changesMapsForTheirCharge(final int size) {
        final ExecutionContext context = context();
        final Object[] keys = keys(size).toArray();
        final XiniMap map = XiniMap.adopt(keys, keys.clone());
        final long bound = Charges.changeUnits(map) * CHANGE_BYTES_PER_UNIT;

        assertThat(allocated(() -> map.with(context, 1_048_576, 0L, "y"))).isLessThanOrEqualTo(bound);
        assertThat(allocated(() -> map.with(context, 1_048_576, -1L, "y"))).isLessThanOrEqualTo(bound);
        assertThat(allocated(() -> map.with(context, 1_048_576, size / 2L * 7L + 1L, "y")))
                .isLessThanOrEqualTo(bound);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 31, 32, 33, 1_024, 1_025, 32_768, 100_000, 1_000_000})
    @DisplayName("an inserted or a removed element allocates in proportion to its charge, wherever it is")
    void splicesListsForTheirCharge(final int size) {
        final ExecutionContext context = context();
        final XiniList list = XiniList.of(context, 1_048_576, Collections.nCopies(size, "x"));
        final long change = Charges.changeUnits(list);

        assertThat(allocated(() -> list.inserted(context, 1_048_576, size, "y")))
                .isLessThanOrEqualTo(change * CHANGE_BYTES_PER_UNIT);
        for (final int index : new int[]{0, size / 2, size - 1}) {
            assertThat(allocated(() -> list.inserted(context, 1_048_576, index, "y")))
                    .isLessThanOrEqualTo((change + size - index) * CHANGE_BYTES_PER_UNIT);
            assertThat(allocated(() -> list.removed(context, index)))
                    .isLessThanOrEqualTo((change + size - index - 1L) * CHANGE_BYTES_PER_UNIT);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 31, 32, 33, 1_024, 1_025, 100_000})
    @DisplayName("a removed key allocates in proportion to its charge, wherever it is")
    void removesKeysForTheirCharge(final int size) {
        final ExecutionContext context = context();
        final List<Object> keys = keys(size);
        final Object[] owned = keys.toArray();
        final XiniMap map = XiniMap.adopt(owned, owned.clone());
        final long bound = Charges.mapUnits(size - 1L) * CHANGE_BYTES_PER_UNIT;

        for (final int position : new int[]{0, size / 2, size - 1}) {
            assertThat(allocated(() -> map.without(context, keys.get(position)))).isLessThanOrEqualTo(bound);
        }
        assertThat(allocated(() -> map.without(context, 1L))).isZero();
    }

    @Test
    @DisplayName("a script that keeps every version while it inserts and removes pays for what it charges")
    void keepsEveryVersionOfSplices() {
        final ExecutionContext context = context();
        final List<Object> versions = new ArrayList<>(6_000);
        final Object[] owned = keys(2_000).toArray();
        XiniMap map = XiniMap.adopt(owned, owned.clone());
        final long thread = Thread.currentThread().threadId();
        final long before = THREADS.getThreadAllocatedBytes(thread);
        long units = 0L;
        XiniList list = XiniList.empty();
        for (int turn = 0; turn < 2_000; turn++) {
            units += Charges.changeUnits(list) + list.size();
            list = list.inserted(context, 100_000, 0L, (long) turn);
            versions.add(list);
        }
        for (int turn = 0; turn < 2_000; turn++) {
            units += Charges.changeUnits(list) + list.size() - list.size() / 2 - 1L;
            list = list.removed(context, list.size() / 2);
            versions.add(list);
        }
        for (final Object key : owned) {
            units += Charges.mapUnits(map.size() - 1L);
            map = map.without(context, key);
            versions.add(map);
        }
        final long bytes = THREADS.getThreadAllocatedBytes(thread) - before;

        assertThat(bytes).isLessThanOrEqualTo(units * CHANGE_BYTES_PER_UNIT);
        assertThat(versions).hasSize(6_000);
        assertThat(list.isEmpty()).isTrue();
        assertThat(map.isEmpty()).isTrue();
        sink = versions;
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 32, 33, 65_536})
    @DisplayName("a changed field allocates in proportion to its charge, whatever the number of fields")
    void changesFieldsForTheirCharge(final int size) {
        final XiniVariant struct = XiniVariant.struct(
                context(), XiniType.named("Wide"), Collections.nCopies(size, "x"));

        assertThat(allocated(() -> struct.with(size - 1, "y")))
                .isLessThanOrEqualTo(Charges.changeUnits(struct) * CHANGE_BYTES_PER_UNIT);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 31, 32, 33, 1_024, 100_000, 500_000})
    @DisplayName("a doubled or extended string allocates in proportion to its charge")
    void buildsStringsForTheirCharge(final int size) {
        final ExecutionContext context = context();
        final String narrow = "x".repeat(size);
        final String wide = "\u20ac".repeat(size);

        assertThat(allocated(() -> Values.concat(context, 1_048_576, narrow, narrow)))
                .isLessThanOrEqualTo(2L * size * CHANGE_BYTES_PER_UNIT);
        assertThat(allocated(() -> Values.concat(context, 1_048_576, wide, "x")))
                .isLessThanOrEqualTo((size + 1L) * CHANGE_BYTES_PER_UNIT);
        assertThat(context.allocationUnitsUsed()).isEqualTo(8L * (2L * size + size + 1L));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            doubled string       ~ let mut s: string = "ab"; loop { s = s + s; }
            extended string      ~ let mut s: string = "ab"; loop { s = s + "x"; }
            interpolated string  ~ let mut s: string = "ab"; loop { s = "\\{s}\\{1}x"; }
            interpolated digit   ~ let mut s: string = "ab"; loop { s = "\\{7}"; }
            interpolated letter  ~ let mut s: string = "ab"; loop { s = "\\{"a"}"; }
            interpolated decimal ~ let mut s: string = "ab"; loop { s = "\\{1.1}"; }
            interpolated seconds ~ let mut s: string = "ab"; loop { s = "\\{30s}"; }
            interpolated millis  ~ let mut s: string = "ab"; loop { s = "\\{1ms}"; }
            interpolated zero    ~ let mut s: string = "ab"; loop { s = "\\{0s}"; }
            interpolated size    ~ let mut s: string = "ab"; loop { s = "\\{1KiB}"; }
            interpolated bytes   ~ let mut s: string = "ab"; loop { s = "\\{1B}"; }
            interpolated char    ~ let mut s: string = "ab"; loop { s = "\\{'a'}"; }
            interpolated boolean ~ let mut s: string = "ab"; loop { s = "\\{true}"; }
            empty list           ~ let mut v: List<int> = [1]; loop { v = []; }
            list                 ~ let mut v: List<int> = [1]; loop { v = [1, 2, 3]; }
            changed list         ~ let mut v: List<int> = [1, 2, 3]; loop { let w = v; v[1] = 5; }
            empty map            ~ let mut m: Map<string, int> = ["a": 1]; loop { m = [:]; }
            map                  ~ let mut m: Map<string, int> = ["a": 1]; loop { m = ["a": 1, "b": 2]; }
            changed map          ~ let mut m: Map<string, int> = ["a": 1]; loop { let w = m; m["b"] = 2; }
            struct               ~ let mut p: P = P { l: 1, r: 2 }; loop { p = P { l: 3, r: 4 }; }
            changed struct       ~ let mut p: P = P { l: 1, r: 2 }; loop { let q = p; p.l = 3; }
            variant              ~ let mut e: E = E::Off; loop { e = E::On(1); }
            tuple                ~ let mut t: (int, int) = (1, 2); loop { t = (3, 4); }
            option               ~ let mut o: int? = None; loop { o = Some(2); }
            text of a list       ~ let mut s: string = "ab"; loop { s = [1, 2].to_string(); }
            text of an empty list ~ let l: List<int> = []; let mut s: string = "ab"; loop { s = l.to_string(); }
            text of a map        ~ let mut s: string = "ab"; loop { s = ["a": 1].to_string(); }
            text of a unit       ~ let mut s: string = "ab"; loop { s = ().to_string(); }
            text of a tuple      ~ let mut s: string = "ab"; loop { s = (1, ((), 'a')).to_string(); }
            text of a struct     ~ let mut s: string = "ab"; loop { s = P { l: 1, r: 2 }.to_string(); }
            text of a variant    ~ let mut s: string = "ab"; loop { s = E::On(1).to_string(); }
            text of an option    ~ let mut s: string = "ab"; loop { s = Some("\\n").to_string(); }
            name of a type       ~ let mut s: string = "ab"; loop { s = ().type_name(); }
            closure              ~ let n: int = 1; loop { let f = |x: int| x + n; f(1); }
            """)
    @DisplayName("a script that allocates until its limit allocates no more memory than its units allow")
    void runsScriptsForTheirCharge(@NotNull final String kind, @NotNull final String statements) {
        final ScriptLimits limits = ScriptLimits.defaults().withMaxSteps(1_000_000L).withMaxAllocationUnits(100_000L);
        final TestProgram program = new TestProgram().key("a", TestProgram.newer(
                "struct P { l: int, r: int }\nenum E { Off, On(int) }\nfn t() -> int { " + statements + " }"));
        try (InProcessExecutor executor = InProcessExecutor.callerThread(program)) {
            final long bytes = allocated(() -> executor.execute(TestProgram.evaluate("a").withLimits(limits)).single());

            assertThat(TestProgram.show((ScriptOutcome) sink)).as(kind).isEqualTo("XINI3013");
            assertThat(bytes).as(kind).isLessThanOrEqualTo(100_000L * CHANGE_BYTES_PER_UNIT);
        }
    }

    @Test
    @DisplayName("the text of a value held as a long allocates in proportion to its length")
    void writesTextsForTheirCharge() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.sized(32, true),
                List.of(XiniUnit.of("t", 1L), XiniUnit.of("sec", 20L), XiniUnit.of("minute", 1_200L)));
        final XiniType wide = XiniType.quantity("Wide", XiniType.sized(64, false), List.of(XiniUnit.of("w", 1L)));

        assertTextCost(ticks, 0L, 1L, 7L, 20L, -2_400L, 2_147_483_647L);
        assertTextCost(wide, 0L, 1L, -1L);
        assertTextCost(XiniType.DURATION, 0L, 1L, 1_000_000L, 30_000_000_000L, -1L, Long.MIN_VALUE, Long.MAX_VALUE);
        assertTextCost(XiniType.SIZE, 0L, 1L, 1_000L, 1_024L, Long.MAX_VALUE);
        assertTextCost(XiniType.CHAR, 'a', 0x1F600L);
        assertTextCost(XiniType.LONG, 0L, 1L, -1L, Long.MIN_VALUE);
    }

    @Test
    @DisplayName("a script that keeps the old list while it changes the new one pays per change, not per element")
    void sharesWithTheOldList() {
        final ExecutionContext context = context();
        final XiniList original = XiniList.of(context, 100_000, Collections.nCopies(100_000, 0L));
        final long before = THREADS.getThreadAllocatedBytes(Thread.currentThread().threadId());
        XiniList changed = original;
        XiniList kept = original;
        for (int turn = 0; turn < 100_000; turn++) {
            kept = changed;
            changed = changed.with(context, turn, 1L);
        }
        final long bytes = THREADS.getThreadAllocatedBytes(Thread.currentThread().threadId()) - before;

        // a copy in every turn would allocate 40 GB
        assertThat(bytes).isLessThanOrEqualTo(100_000L * Charges.changeUnits(original) * CHANGE_BYTES_PER_UNIT);
        assertThat(changed.asList()).containsOnly(1L);
        assertThat(kept.get(99_998)).isEqualTo(1L);
        assertThat(kept.get(99_999)).isEqualTo(0L);
        assertThat(original.asList()).containsOnly(0L);
    }

    /**
     * Requires that texts allocate no more than their length allows.
     *
     * @param type type of the values
     * @param carriers values to write
     */
    private static void assertTextCost(@NotNull final XiniType type, @NotNull final long... carriers) {
        for (final long carrier : carriers) {
            final Long boxed = carrier;
            assertThat(allocated(() -> Values.text(type, boxed))).as("%s %s", type.name(), boxed)
                    .isLessThanOrEqualTo(Values.text(type, boxed).length() * CHANGE_BYTES_PER_UNIT);
        }
    }

    /**
     * Measures an operation.
     *
     * <p>The first runs load classes and link call sites, so the smallest of eight measurements counts.
     *
     * @param operation operation to run eight times
     * @return bytes one run allocates on the current thread
     */
    private static long allocated(@NotNull final Supplier<Object> operation) {
        final long thread = Thread.currentThread().threadId();
        long smallest = Long.MAX_VALUE;
        for (int run = 0; run < 8; run++) {
            final long before = THREADS.getThreadAllocatedBytes(thread);
            sink = operation.get();
            smallest = Math.min(smallest, THREADS.getThreadAllocatedBytes(thread) - before);
        }
        assertThat(sink).isNotNull();
        return smallest;
    }

    /**
     * Creates distinct keys.
     *
     * @param size number of keys
     * @return the multiples of seven
     */
    @NotNull
    private static List<Object> keys(final int size) {
        final List<Object> keys = new ArrayList<>(size);
        for (long key = 0L; key < size; key++) {
            keys.add(key * 7L);
        }
        return keys;
    }

    /**
     * Creates a context whose allocation budget no test reaches.
     *
     * @return fresh context
     */
    @NotNull
    private static ExecutionContext context() {
        return ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxAllocationUnits(1_000_000_000L))
                .build();
    }
}
