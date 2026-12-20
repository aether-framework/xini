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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.DynamicValues;
import de.splatgames.aether.xini.runtime.value.StructuralText;
import de.splatgames.aether.xini.runtime.value.StructuralTexts;
import de.splatgames.aether.xini.runtime.value.ValueShapes;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies the structural text of values, its charges and its bounds, and the names of types.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class StructuralTextTest {

    /**
     * Items the expressions use.
     */
    @NotNull
    private static final String ITEMS = """
            struct Point { x: int, y: int }
            struct Empty { }
            struct Node { name: string, next: List<Node> }
            enum Mode { Fast, Slow }
            enum Danger { None, Deadly(string), Pair(int, char) }
            enum Shape { Rect { w: int }, Dot { } }
            struct Own { a: int }
            fn check(n: int) -> boolean { true }
            """;

    /**
     * Unit declarations before the script block.
     */
    @NotNull
    private static final String UNITS = "unit Cents: long { cent = 1 }\n";

    @ParameterizedTest(name = "{0}")
    @DisplayName("a value is written with its structure")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            [80, 443]                          ~ [80, 443]
            [1].filter(|x| x > 1)              ~ []
            ["a": 1]                           ~ ["a": 1]
            ["b": [1], "a": [2, 3]]            ~ ["b": [1], "a": [2, 3]]
            ["a": 1].filter(|k, v| v > 1)      ~ [:]
            (1, "a")                           ~ (1, "a")
            ()                                 ~ ()
            Point { y: 2, x: 1 }               ~ Point { x: 1, y: 2 }
            Empty { }                          ~ Empty {}
            Mode::Slow                         ~ Mode::Slow
            Danger::None                       ~ Danger::None
            Danger::Deadly("lava")             ~ Danger::Deadly("lava")
            Danger::Pair(1, "q")               ~ Danger::Pair(1, "q")
            Shape::Rect { w: 1 }               ~ Shape::Rect { w: 1 }
            Shape::Dot { }                     ~ Shape::Dot {}
            Some(1)                            ~ Some(1)
            [1].get(5)                         ~ None
            Some(Some(1))                      ~ Some(Some(1))
            Some([1].get(5))                   ~ Some(None)
            "1".parse<int>()                   ~ Ok(1)
            "x".parse<boolean>().map_err(|e| "no") ~ Err("no")
            check                              ~ fn(int) -> boolean
            [check]                            ~ [fn(int) -> boolean]
            [|n: int| ()]                      ~ [fn(int)]
            [2499cent]                         ~ [2499cent]
            [1s, 90s]                          ~ [1s, 90s]
            [1.5]                              ~ [1.5]
            [true]                             ~ [true]
            [4KiB]                             ~ [4KiB]
            [Own { a: 1 }]                     ~ [Own { a: 1 }]
            ["a\\"b\\n\\r\\t\\\\c"]            ~ ["a\\"b\\n\\r\\t\\\\c"]
            ["\\u{1F}\\u{0}\\u{85}é😀"]        ~ ["\\u{1F}\\u{0}\\u{85}é😀"]
            Node { name: "a", next: [Node { name: "b", next: [] }] } \
                ~ Node { name: "a", next: [Node { name: "b", next: [] }] }
            """)
    void writesTheStructure(@NotNull final String value, @NotNull final String text) {
        final Program program = Program.newer(UNITS, ITEMS + "fn t() -> string { (" + value + ").to_string() }",
                Map.of());

        assertThat(program.run(ExecutionContext.create())).isEqualTo(text);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the name of a type is the static one, with the module of a declared type")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            1                          ~ int
            1.to<i32>()                ~ int
            1.to<long>()               ~ long
            "a"                        ~ string
            ["a"]                      ~ List<string>
            Some(1)                    ~ int?
            Some(Some(1))              ~ (int?)?
            Some(|n: int| ())          ~ (fn(int))?
            "1".parse<int>()           ~ Result<int, string>
            ()                         ~ ()
            (1, "a")                   ~ (int, string)
            check                      ~ fn(int) -> boolean
            2499cent                   ~ shop::Cents
            [2499cent]                 ~ List<shop::Cents>
            Point { x: 1, y: 2 }       ~ shop::Point
            [Mode::Fast: Own { a: 1 }] ~ Map<shop::Mode, shop::Own>
            """)
    void namesTheType(@NotNull final String value, @NotNull final String name) {
        final Program program = Program.newer("#module shop\n" + UNITS, ITEMS + "fn t() -> string { (" + value
                + ").type_name() }", Map.of());

        assertThat(program.run(ExecutionContext.create())).isEqualTo(name);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a call charges one step, one per value walked and the length of its text")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            ().to_string()             ~ ()                  ~ 2 ~ 2
            check.to_string()          ~ fn(int) -> boolean  ~ 2 ~ 18
            Point { x: 1, y: 2 }.to_string() ~ Point { x: 1, y: 2 } ~ 4 ~ 23
            (1, 2).to_string()         ~ (1, 2)              ~ 4 ~ 9
            (1, (2, 3)).to_string()    ~ (1, (2, 3))         ~ 6 ~ 17
            ().type_name()             ~ ()                  ~ 1 ~ 2
            check.type_name()          ~ fn(int) -> boolean  ~ 1 ~ 18
            """)
    void chargesWhatItWalks(@NotNull final String call, @NotNull final String text, final long steps,
                            final long units) {
        Program.newer(ITEMS + "fn t() -> string { " + call + " }").requireCharges(text, steps, units);
    }

    @Test
    @DisplayName("the receiver of type_name is evaluated with its charges, and its trap wins")
    void evaluatesTheReceiver() {
        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> Program.newer(
                        "fn t() -> string { [1 / (1 - 1)].type_name() }").run(ExecutionContext.create()))
                .satisfies(trap -> {
                    assertThat(trap.code().id()).isEqualTo("XINI3002");
                    assertThat(trap.location().length()).isEqualTo(11);
                });
    }

    @Test
    @DisplayName("the fields of a type are read once, however many calls write its values")
    void readsATypeOnce() {
        final Program program = Program.newer(ITEMS + "fn t() -> string { let n = Node { name: \"a\", next: [] };"
                + " n.to_string() + [n].to_string() + u() } fn u() -> string { Node { name: \"b\", next: [] }"
                + ".to_string() }");

        assertThat(program.run(ExecutionContext.create())).isEqualTo(
                "Node { name: \"a\", next: [] }[Node { name: \"a\", next: [] }]Node { name: \"b\", next: [] }");
        assertThat(program.shapeRequests()).containsExactly("Node");
    }

    @Test
    @DisplayName("a source that describes no types refuses the two methods")
    void needsDeclarations() {
        assertThatIllegalArgumentException().isThrownBy(() -> CompileSupport.source(Map.of()).shapes());
    }

    @Test
    @Timeout(20)
    @DisplayName("a value that shares its parts exponentially ends at the limit of steps or length at once")
    void stopsAtTheBudget() {
        Object value = 1L;
        CheckType type = CheckType.INT;
        for (int level = 0; level < 40; level++) {
            value = XiniList.ofCharged(ExecutionContext.create(), List.of(value, value));
            type = CheckType.listOf(type);
        }
        final StructuralText writer = writer(type);
        final Object shared = value;

        final ExecutionContext few = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(10_000L)).build();
        assertThatExceptionOfType(StepLimitExceeded.class).isThrownBy(() -> writer.write(few, shared, 1_000_000));
        final ExecutionContext many = ExecutionContext.create();
        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> writer.write(many, shared, 1_000))
                .satisfies(trap -> assertThat(trap.code().id()).isEqualTo("XINI3013"));
        assertThat(many.stepsUsed()).isLessThan(2_000L);
        assertThat(many.allocationUnitsUsed()).isZero();
    }

    @Test
    @DisplayName("a text of the greatest length passes and one unit more is a trap with the length known so far")
    void holdsTheLengthLimit() {
        final ExecutionContext context = ExecutionContext.create();
        final StructuralText writer = writer(CheckType.listOf(CheckType.STRING));
        final XiniList value = XiniList.ofCharged(context, List.of("a\n", "b"));

        assertThat(writer.write(context, value, 12)).isEqualTo("[\"a\\n\", \"b\"]");
        assertThat(context.allocationUnitsUsed()).isEqualTo(12L);
        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> writer.write(context, value, 11))
                .satisfies(trap -> assertThat(trap.trapMessage().toPlainString()).isEqualTo(
                        "allocation limit exceeded (a string of 12 UTF-16 units is longer than "
                                + "the length limit of 11)"));
        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> writer.write(context, value, 5))
                .satisfies(trap -> assertThat(
                        trap.trapMessage().toPlainString()).contains("string of 6 UTF-16 units"));
        assertThat(context.allocationUnitsUsed()).isEqualTo(12L);
    }

    @Test
    @Timeout(20)
    @DisplayName("a number far longer than the limit is refused before it is converted")
    void guardsBigNumbers() {
        final ExecutionContext context = ExecutionContext.create();
        final StructuralText writer = writer(CheckType.listOf(CheckType.of(XiniType.BIGINT)));
        final XiniList value = XiniList.ofCharged(context, List.of(BigInteger.ONE.shiftLeft(400_000_000)));

        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> writer.write(context, value, 1_000))
                .satisfies(trap -> assertThat(trap.code().id()).isEqualTo("XINI3013"));
    }

    @Test
    @Timeout(20)
    @DisplayName("a cancelled evaluation ends within a long list and within a long string")
    void observesCancellation() {
        final ExecutionContext plain = ExecutionContext.create();
        final XiniList numbers = XiniList.ofCharged(plain, Collections.nCopies(1_000_000, 1L));
        final XiniList text = XiniList.ofCharged(plain, List.of("a".repeat(1_000_000)));

        assertCancelled(writer(CheckType.listOf(CheckType.INT)), numbers);
        assertCancelled(writer(CheckType.listOf(CheckType.STRING)), text);
    }

    @Test
    @DisplayName("the variants of Value are written with their names and their values")
    void writesDynamicValues() {
        final ExecutionContext context = ExecutionContext.create();
        final StructuralText writer = writer(CheckType.VALUE);

        assertThat(writer.write(context, DynamicValues.of(context, 100, XiniValue.of(1)), 100))
                .isEqualTo("Value::Int(1)");
        assertThat(writer.write(context, DynamicValues.of(context, 100, XiniValue.ofChar('c')), 100))
                .isEqualTo("Value::Char(\"c\")");
        assertThat(writer.write(context, DynamicValues.of(context, 100, XiniValue.of(List.of(XiniValue.of(1),
                XiniValue.of(2)))), 100)).isEqualTo("Value::List([Value::Int(1), Value::Int(2)])");
        assertThat(writer.write(context, DynamicValues.of(context, 100, XiniValue.of(Map.of("k",
                XiniValue.of("b")))), 100)).isEqualTo("Value::Map([\"k\": Value::Text(\"b\")])");
        assertThat(writer.write(context, DynamicValues.of(context, 100, XiniValue.of(List.of())), 100))
                .isEqualTo("Value::List([])");
    }

    @Test
    @Timeout(60)
    @DisplayName("a Value nested 100,000 levels deep is written on a small stack")
    void writesDeepValues() throws InterruptedException {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(Long.MAX_VALUE)
                        .withMaxAllocationUnits(Long.MAX_VALUE)).build();
        Object value = DynamicValues.of(context, 10, XiniValue.of(7));
        final XiniVariant pattern = DynamicValues.of(context, 10, XiniValue.of(List.of()));
        for (int level = 0; level < 100_000; level++) {
            value = pattern.with(0, XiniList.ofCharged(context, List.of(value)));
        }
        final Object deep = value;
        final AtomicInteger length = new AtomicInteger();
        final Thread thread = new Thread(null, () -> length.set(writer(CheckType.VALUE)
                .write(context, deep, 10_000_000).length()), "small", 256L * 1_024L);
        thread.start();
        thread.join(30_000L);

        // thirteen units open a list and two close it, around "Value::Int(7)"
        assertThat(length.get()).isEqualTo(1_500_013);
    }

    /**
     * Requires that a write stops when its context is cancelled after the first poll.
     *
     * @param writer the writer
     * @param value value to write
     */
    private static void assertCancelled(@NotNull final StructuralText writer, @NotNull final Object value) {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() > 2;
        final ExecutionContext context = ExecutionContext.builder().cancellation(cancellation).build();

        assertThatExceptionOfType(EvaluationAbort.class)
                .isThrownBy(() -> writer.write(context, value, 10_000_000));
        assertThat(polls.get()).isLessThan(10);
        assertThat(context.allocationUnitsUsed()).isZero();
    }

    /**
     * Creates the writer of a type that uses no declared type.
     *
     * @param type type of the values
     * @return the writer
     */
    @NotNull
    private static StructuralText writer(@NotNull final CheckType type) {
        final ValueShapes none = Program.of("").shapes();
        return new StructuralTexts().of(type, none);
    }
}
