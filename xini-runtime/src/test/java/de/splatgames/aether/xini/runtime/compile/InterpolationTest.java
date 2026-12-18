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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.Period;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies strings with embedded expressions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InterpolationTest {

    /**
     * Functions the strings call.
     */
    @NotNull
    private static final String ITEMS = "fn d(n: int) -> int { 1 / n } fn s() -> string { \"xy\" } ";

    @ParameterizedTest(name = "{1}")
    @DisplayName("a string shows the text of its parts in their order")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            a1b               ~ "a\\{1}b"
            12                ~ "\\{1}\\{2}"
            1.5 true x        ~ "\\{1.5} \\{1 == 1} \\{"x"}"
            1 + 2 = 3         ~ "1 + 2 = \\{1 + 2}"
            <<yes>>           ~ "<\\{"<\\{if 1 == 1 { "yes" } else { "no" }}>"}>"
            1123              ~ let mut l = ""; let t = "\\{{l += "1"; l}}\\{{l += "2"; ""}}"; "\\{t}\\{l}3"
            xyxy              ~ "\\{s()}" + "\\{s()}"
            out               ~ "a\\{return "out"}b"
            -0.0              ~ let z = -0.0; "\\{z}"
            b                 ~ match "a\\{1}" { "a1" => "b", _ => "c" }
            """)
    void showsParts(@NotNull final String expected, @NotNull final String body) {
        assertThat(program(body).run(ExecutionContext.create())).isEqualTo(expected);
    }

    @Test
    @DisplayName("a value that was read from a file is shown canonically, not as it was written")
    void showsCanonicalText() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.sized(32, true),
                List.of(XiniUnit.of("t", 1L), XiniUnit.of("sec", 20L), XiniUnit.of("minute", 1_200L)));

        assertThat(show(
                literal(new XiniValue.Quantity(XiniQuantity.of(ticks, 1_800), "1minute30sec"), ticks),
                literal(new XiniValue.DurationValue(Duration.ofSeconds(90), "1m30s"), XiniType.DURATION),
                literal(new XiniValue.Size(BigInteger.valueOf(1_048_576), "1024KiB"), XiniType.SIZE),
                literal(XiniValue.ofChar(0x1F600), XiniType.CHAR),
                literal(new XiniValue.Decimal(new BigDecimal("1.50"), "01.50"), XiniType.DECIMAL),
                literal(new XiniValue.Int(new BigInteger("18446744073709551616"), XiniType.BIGINT, false, "source"),
                        XiniType.BIGINT),
                literal(new XiniValue.PeriodValue(Period.of(1, 0, 3), "P1Y0M3D"), XiniType.PERIOD),
                literal(new XiniValue.Temporal(LocalDate.of(2026, 3, 1), XiniType.DATE, "source"), XiniType.DATE),
                literal(new XiniValue.Typed(XiniType.PATH, "logs/a", "source"), XiniType.PATH),
                literal(new XiniValue.Int(new BigInteger("18446744073709551615"), XiniType.sized(64, false), false,
                        "0xFFFFFFFFFFFFFFFF"), XiniType.sized(64, false))))
                .isEqualTo("90sec|90s|1MiB|😀|1.50|18446744073709551616|P1Y3D|2026-03-01|logs/a|"
                        + "18446744073709551615");
    }

    @Test
    @DisplayName("a decimal with a huge exponent is shown without expanding it")
    void showsHugeDecimals() {
        assertThat(show(literal(XiniValue.of(new BigDecimal("1E+2000000000")), XiniType.DECIMAL)))
                .isEqualTo("1E+2000000000");
    }

    @Test
    @DisplayName("the charge of a string is the length of its text")
    void chargesTheLength() {
        program("\"\\{1}\"").requireCharges("1", 0, 1);
        program("\"a\\{12345}b\"").requireCharges("a12345b", 0, 7);
        program("\"\\{s()}\\{s()}\"").requireCharges("xyxy", 2, 4);
        program("\"\\{\"a\\{1}\"}b\"").requireCharges("a1b", 0, 5);
        program("\"\\{\"\"}\"").requireCharges("", 0, 0);
    }

    @Test
    @DisplayName("a string over the length limit traps at the string, and nothing is charged for it")
    void limitsTheLength() {
        final String half = "x".repeat(CompileSupport.MAX_LENGTH / 2);
        final String fits = "let a = \"" + half + "\"; let b = \"\\{a}\\{a}\"; ";
        assertThat(program(fits + "if b == a { \"same\" } else { \"longer\" }").run(ExecutionContext.create()))
                .isEqualTo("longer");

        final Program program = program(fits + "\"\\{b}\\{1}\"");
        final ExecutionContext context = ExecutionContext.create();
        final XiniTrap trap = assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> program.run(context))
                .actual();
        assertThat(trap.code().id()).isEqualTo("XINI3013");
        assertThat(program.at(trap.location())).isEqualTo("\"\\{b}\\{1}\"");
        assertThat(context.allocationUnitsUsed()).isEqualTo(131_072L);
    }

    @Test
    @DisplayName("a trap of a part keeps its location and ends the string before the next part")
    void locatesTrapsOfParts() {
        final Program program = program("\"a\\{1 / 0}\\{d(0)}\"");
        final XiniTrap trap = assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> program.run(ExecutionContext.create())).actual();

        assertThat(program.at(trap.location())).isEqualTo("1 / 0");
    }

    @Test
    @DisplayName("a string without parts is empty, and a part without a text is an argument error")
    void refusesPartsWithoutText() {
        final CheckType list = CheckType.listOf(CheckType.INT);

        assertThat(CompileSupport.run(new HirExpr.Interpolation(List.of(), CompileSupport.SPAN))).isEmpty();
        for (final HirExpr part : List.of(new HirExpr.Unit(CompileSupport.SPAN),
                new HirExpr.ListOf(List.of(), list, CompileSupport.SPAN),
                new HirExpr.OptionalOf(null, CheckType.optionalOf(CheckType.INT), CompileSupport.SPAN),
                new HirExpr.Error(CompileSupport.SPAN))) {
            assertThatIllegalArgumentException().isThrownBy(
                    () -> CompileSupport.run(new HirExpr.Interpolation(List.of(part), CompileSupport.SPAN)));
        }
    }

    /**
     * Runs a string of values separated by bars.
     *
     * @param parts values
     * @return the text
     */
    @NotNull
    private static String show(@NotNull final HirExpr... parts) {
        final HirExpr bar = literal(XiniValue.of("|"), XiniType.STRING);
        final List<HirExpr> separated = Arrays.stream(parts).flatMap(part -> List.of(bar, part).stream()).skip(1)
                .toList();
        return CompileSupport.run(new HirExpr.Interpolation(separated, CompileSupport.SPAN));
    }

    /**
     * Creates a literal.
     *
     * @param value value
     * @param type its type
     * @return the node
     */
    @NotNull
    private static HirExpr literal(@NotNull final XiniValue value, @NotNull final XiniType type) {
        return new HirExpr.Literal(value, CheckType.of(type), CompileSupport.SPAN);
    }

    /**
     * Creates a program whose function {@code t} yields a string.
     *
     * @param body statements and tail
     * @return the program
     */
    @NotNull
    private static Program program(@NotNull final String body) {
        return Program.of(ITEMS + "fn t() -> string { " + body + " }");
    }
}
