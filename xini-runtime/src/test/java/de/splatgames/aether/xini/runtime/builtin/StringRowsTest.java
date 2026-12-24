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

package de.splatgames.aether.xini.runtime.builtin;

import com.sun.management.ThreadMXBean;
import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.nodes.runtime.EvaluationCancelled;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies that the methods of {@code string} pay before they build, and compares them with naive ones.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StringRowsTest {

    /**
     * Largest number of bytes a refused call may allocate.
     */
    private static final long REFUSED_BYTES = 1_000_000L;

    /**
     * Characters of random texts.
     */
    private static final int[] CHARACTERS = {'a', 'b', ' ', '\n', '\r', 0x301, 0x1F600, 0x1F601};

    @Test
    @DisplayName("a result above the length limit traps before it is built")
    void refusesLongResults() {
        final String text = "ab".repeat(400_000);
        assertRefused("string.repeat", "XINI3013", "x", 1_000_000_000L);
        assertRefused("string.repeat", "XINI3013", text, 2_147_483_647L);
        assertRefused("string.pad_start", "XINI3013", "x", 2_147_483_647L, (int) 'y');
        assertRefused("string.pad_end", "XINI3013", "x", 2_147_483_647L, 0x1F600);
        assertRefused("string.replace", "XINI3013", text, "a", "a".repeat(300_000));
        assertRefused("string.split", "XINI3013", ",".repeat(1_000_000), ",");
        assertRefused("string.lines", "XINI3013", "\n".repeat(1_000_001));
        assertRefused("string.chars", "XINI3013", "x".repeat(1_000_001));
    }

    @Test
    @DisplayName("a number whose text is longer than the limit traps before the text is built")
    void refusesLongNumbers() {
        final BigInteger number = BigInteger.ONE.shiftLeft(3_700_000);
        assertRefused("displayable.to_string", "XINI3013", number);
        assertRefused("displayable.to_string", "XINI3013", number.negate());
        assertRefused("displayable.to_string", "XINI3013", new BigDecimal(number, 7));
    }

    @Test
    @DisplayName("a result above the allocation limit stops the script before it is built")
    void refusesUnpaidResults() {
        final String text = "a,".repeat(400_000);
        assertUnpaid("string.repeat", "x", 900_000L);
        assertUnpaid("string.pad_start", "x", 900_000L, (int) 'y');
        assertUnpaid("string.pad_end", "x", 900_000L, (int) 'y');
        assertUnpaid("string.replace", text, ",", ";");
        assertUnpaid("string.split", text, ",");
        assertUnpaid("string.split", "a".repeat(800_000), ",");
        assertUnpaid("string.lines", "a\n".repeat(400_000));
        assertUnpaid("string.chars", text);
        assertUnpaid("string.substring", text, 0L, 800_000L);
        assertUnpaid("string.trim", text);
        assertUnpaid("string.trim_start", text);
        assertUnpaid("string.trim_end", text);
        assertUnpaid("string.to_lower", "A".repeat(10_000));
    }

    @Test
    @DisplayName("a result above the step limit stops the script before it is built")
    void refusesUnpaidSteps() {
        for (final TestCall call : List.of(call("x", 900_000L), call("x", 900_000L, (int) 'y'))) {
            final String name = call.count() == 2 ? "string.repeat" : "string.pad_end";
            final BuiltinCode code = link(name, call);
            final ExecutionContext context = ExecutionContext.builder()
                    .limits(ExecutionLimits.DEFAULTS.withMaxSteps(1_000L)).build();
            final long before = allocatedBytes();
            assertThatExceptionOfType(StepLimitExceeded.class).isThrownBy(() -> TestCall.run(code, context));
            assertThat(allocatedBytes() - before).as(name).isLessThan(REFUSED_BYTES);
        }
    }

    @ParameterizedTest
    @DisplayName("a cancelled context stops every walk over a text")
    @ValueSource(strings = {"len", "chars", "lines", "trim", "to_upper", "to_lower"})
    void observesCancellation(@NotNull final String method) {
        final BuiltinCode code = link("string." + method, call("x".repeat(100_000)));
        final ExecutionContext context = ExecutionContext.create();
        context.cancel();
        assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() -> TestCall.run(code, context));
    }

    @Test
    @DisplayName("random texts agree with methods that work on lists of characters")
    void agreesWithNaiveMethods() {
        final Random random = new Random(20_261_214L);
        for (int round = 0; round < 4_000; round++) {
            final String text = text(random, random.nextInt(14));
            final String other = text(random, 1 + random.nextInt(2));
            final String with = text(random, random.nextInt(3));
            final int[] points = text.codePoints().toArray();
            assertThat(run("len", text)).isEqualTo((long) points.length);
            assertThat(elements(run("chars", text)))
                    .isEqualTo(text.codePoints().mapToObj(point -> (long) point).toList());
            final int end = random.nextInt(points.length + 1);
            final int start = random.nextInt(end + 1);
            assertThat(run("substring", text, (long) start, (long) end))
                    .isEqualTo(new String(points, start, end - start));
            final XiniVariant at = (XiniVariant) run("char_at", text, (long) end);
            assertThat(at.isNone() ? -1L : at.field(0)).isEqualTo(end == points.length ? -1L : (long) points[end]);
            final List<String> parts = naiveSplit(text, other);
            assertThat(elements(run("split", text, other))).isEqualTo(parts);
            assertThat(run("replace", text, other, with)).isEqualTo(String.join(with, parts));
            assertThat(run("contains", text, other)).isEqualTo(parts.size() > 1);
            final XiniVariant found = (XiniVariant) run("find", text, other);
            assertThat(found.isNone() ? -1L : found.field(0))
                    .isEqualTo(parts.size() == 1 ? -1L : (long) parts.getFirst().codePoints().count());
            assertThat(run("starts_with", text, other)).isEqualTo(text.indexOf(other) == 0);
            assertThat(run("ends_with", text, other)).isEqualTo(text.endsWith(other));
            assertThat(elements(run("lines", text))).isEqualTo(naiveLines(text));
        }
    }

    @Test
    @DisplayName("the padding counts characters, so a wide one fills one place")
    void padsCharacters() {
        assertThat(run("pad_start", "😀", 3L, 0x1F601)).isEqualTo("😁😁😀");
        assertThat(run("pad_end", "é", 3L, (int) '.')).isEqualTo("é.");
    }

    /**
     * Returns the number of bytes the calling thread has allocated.
     *
     * @return bytes allocated since the thread started
     */
    static long allocatedBytes() {
        final long bytes = ((ThreadMXBean) ManagementFactory.getThreadMXBean()).getCurrentThreadAllocatedBytes();
        assertThat(bytes).as("the virtual machine counts allocations").isNotNegative();
        return bytes;
    }

    /**
     * Requires a trap that comes before the result is built.
     *
     * @param name name of the function
     * @param code code of the trap
     * @param values arguments of the call
     */
    private static void assertRefused(@NotNull final String name, @NotNull final String code,
                                      @NotNull final Object... values) {
        final BuiltinCode linked = link(name, call(values));
        final ExecutionContext context = ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS
                .withMaxSteps(Long.MAX_VALUE).withMaxAllocationUnits(Long.MAX_VALUE)).build();
        // the first call also loads classes, which is no part of the result
        assertThatExceptionOfType(XiniTrap.class).as(name).isThrownBy(() -> TestCall.run(linked, context))
                .satisfies(trap -> assertThat(trap.location()).isEqualTo(TestCall.SPAN));
        final long before = allocatedBytes();
        assertThatExceptionOfType(XiniTrap.class).as(name).isThrownBy(() -> TestCall.run(linked, context))
                .satisfies(trap -> assertThat(trap.code().id()).isEqualTo(code))
                .satisfies(trap -> assertThat(trap.location()).isEqualTo(TestCall.SPAN));
        assertThat(allocatedBytes() - before).as(name).isLessThan(REFUSED_BYTES);
    }

    /**
     * Requires that a call with a limit of 1,000 units stops before the result is built.
     *
     * @param name name of the function
     * @param values arguments of the call
     */
    private static void assertUnpaid(@NotNull final String name, @NotNull final Object... values) {
        final BuiltinCode linked = link(name, call(values));
        // the first call also loads classes, which is no part of the result; it uses up the limit of its own context
        assertThatExceptionOfType(AllocationLimitExceeded.class).as(name)
                .isThrownBy(() -> TestCall.run(linked, thousandUnits()));
        final ExecutionContext context = thousandUnits();
        final long before = allocatedBytes();
        assertThatExceptionOfType(AllocationLimitExceeded.class).as(name)
                .isThrownBy(() -> TestCall.run(linked, context));
        assertThat(allocatedBytes() - before).as(name).isLessThan(REFUSED_BYTES);
    }

    /**
     * Creates the context of a script that may allocate 1,000 units.
     *
     * @return the context
     */
    @NotNull
    private static ExecutionContext thousandUnits() {
        return ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS
                .withMaxSteps(Long.MAX_VALUE).withMaxAllocationUnits(1_000L)).build();
    }

    /**
     * Runs a method.
     *
     * @param method name of the method
     * @param values receiver and arguments
     * @return the result
     */
    @NotNull
    private static Object run(@NotNull final String method, @NotNull final Object... values) {
        return TestCall.run("string." + method, call(values));
    }

    /**
     * Compiles a call.
     *
     * @param name name of the function
     * @param call call site
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode link(@NotNull final String name, @NotNull final TestCall call) {
        return Objects.requireNonNull(BuiltinTable.standard().find(name), name).link(call);
    }

    /**
     * Creates a call.
     *
     * @param values receiver and arguments: a string, a {@link Long} for an integer, an {@link Integer} for a character
     * @return the call
     */
    @NotNull
    private static TestCall call(@NotNull final Object... values) {
        final List<CheckType> types = new ArrayList<>();
        final List<Object> carriers = new ArrayList<>();
        for (final Object value : values) {
            types.add(switch (value) {
                case final String ignored -> CheckType.STRING;
                case final Integer ignored -> CheckType.of(XiniType.CHAR);
                case final BigInteger ignored -> CheckType.of(XiniType.BIGINT);
                case final BigDecimal ignored -> CheckType.of(XiniType.DECIMAL);
                default -> CheckType.INT;
            });
            carriers.add(value instanceof final Integer point ? (Object) (long) point : value);
        }
        return new TestCall(types, carriers, null, TestCall.MAX_LENGTH);
    }

    /**
     * Returns the elements of a list.
     *
     * @param value list to read
     * @return its elements
     */
    @NotNull
    private static List<Object> elements(@NotNull final Object value) {
        return ((XiniList) value).asList();
    }

    /**
     * Splits by looking at every place.
     *
     * @param text text to split
     * @param separator text between the parts
     * @return the parts
     */
    @NotNull
    private static List<String> naiveSplit(@NotNull final String text, @NotNull final String separator) {
        final List<String> parts = new ArrayList<>();
        int start = 0;
        int at = 0;
        while (at < text.length()) {
            if (text.startsWith(separator, at)) {
                parts.add(text.substring(start, at));
                at += separator.length();
                start = at;
            } else {
                at++;
            }
        }
        parts.add(text.substring(start));
        return parts;
    }

    /**
     * Cuts a text into lines after it has lost the carriage returns in front of line feeds.
     *
     * @param text text to cut
     * @return the lines
     */
    @NotNull
    private static List<String> naiveLines(@NotNull final String text) {
        final List<String> lines = naiveSplit(text.replace("\r\n", "\n"), "\n");
        if (lines.getLast().isEmpty()) {
            lines.removeLast();
        }
        return lines;
    }

    /**
     * Creates a random text.
     *
     * @param random source of randomness
     * @param length number of characters
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final Random random, final int length) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < length; index++) {
            text.appendCodePoint(CHARACTERS[random.nextInt(CHARACTERS.length)]);
        }
        return text.toString();
    }
}
