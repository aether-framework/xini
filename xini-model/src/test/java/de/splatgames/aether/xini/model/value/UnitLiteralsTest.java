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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.xini.model.support.ProcessorTime;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact built-in and quantity unit evaluation and printing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnitLiteralsTest {

    @Test
    @DisplayName("built-in units are exposed in descending factor order")
    void builtInTables() {
        assertAll(
                () -> assertThat(UnitLiterals.DURATION.units())
                        .containsExactly("h", "min", "s", "ms", "us", "ns"),
                () -> assertThat(UnitLiterals.SIZE.units())
                        .containsExactly("PiB", "PB", "TiB", "TB", "GiB", "GB", "MiB", "MB", "KiB", "kB", "KB", "B"),
                () -> assertThat(UnitLiterals.DURATION.units())
                        .containsExactlyInAnyOrderElementsOf(UnitLiteralShape.DURATION_UNITS),
                () -> assertThat(UnitLiterals.SIZE.units())
                        .containsExactlyInAnyOrderElementsOf(UnitLiteralShape.SIZE_UNITS),
                () -> assertThat(UnitLiterals.DURATION.factor("h"))
                        .isEqualTo(new BigInteger("3600000000000")),
                () -> assertThat(UnitLiterals.DURATION.factor("min")).isEqualTo(BigInteger.valueOf(60_000_000_000L)),
                () -> assertThat(UnitLiterals.DURATION.factor("s")).isEqualTo(BigInteger.valueOf(1_000_000_000L)),
                () -> assertThat(UnitLiterals.DURATION.factor("ms")).isEqualTo(BigInteger.valueOf(1_000_000L)),
                () -> assertThat(UnitLiterals.DURATION.factor("us")).isEqualTo(BigInteger.valueOf(1_000L)),
                () -> assertThat(UnitLiterals.DURATION.factor("ns")).isEqualTo(BigInteger.ONE),
                () -> assertThat(UnitLiterals.SIZE.factor("PiB"))
                        .isEqualTo(BigInteger.valueOf(1_125_899_906_842_624L)),
                () -> assertThat(UnitLiterals.SIZE.factor("PB"))
                        .isEqualTo(BigInteger.valueOf(1_000_000_000_000_000L)),
                () -> assertThat(UnitLiterals.SIZE.factor("TiB"))
                        .isEqualTo(BigInteger.valueOf(1_099_511_627_776L)),
                () -> assertThat(UnitLiterals.SIZE.factor("TB"))
                        .isEqualTo(BigInteger.valueOf(1_000_000_000_000L)),
                () -> assertThat(UnitLiterals.SIZE.factor("GiB")).isEqualTo(BigInteger.valueOf(1_073_741_824L)),
                () -> assertThat(UnitLiterals.SIZE.factor("GB")).isEqualTo(BigInteger.valueOf(1_000_000_000L)),
                () -> assertThat(UnitLiterals.SIZE.factor("MiB")).isEqualTo(BigInteger.valueOf(1_048_576L)),
                () -> assertThat(UnitLiterals.SIZE.factor("MB")).isEqualTo(BigInteger.valueOf(1_000_000L)),
                () -> assertThat(UnitLiterals.SIZE.factor("KiB")).isEqualTo(BigInteger.valueOf(1_024L)),
                () -> assertThat(UnitLiterals.SIZE.factor("KB")).isEqualTo(BigInteger.valueOf(1_000L)),
                () -> assertThat(UnitLiterals.SIZE.factor("kB")).isEqualTo(BigInteger.valueOf(1_000L)),
                () -> assertThat(UnitLiterals.SIZE.factor("B")).isEqualTo(BigInteger.ONE),
                () -> assertThat(UnitLiterals.SIZE.factor("KIB")).isNull(),
                () -> assertThat(UnitLiterals.SIZE.factor("")).isNull());
    }

    @Test
    @DisplayName("factory preserves built-ins and accepts optional quantity types")
    void factory() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200)));

        assertAll(
                () -> assertThat(UnitLiterals.of(XiniType.DURATION)).isSameAs(UnitLiterals.DURATION),
                () -> assertThat(UnitLiterals.of(XiniType.SIZE)).isSameAs(UnitLiterals.SIZE),
                () -> assertThat(UnitLiterals.of(ticks.optional()).type()).isEqualTo(ticks),
                () -> assertThatThrownBy(() -> UnitLiterals.of(XiniType.INT))
                        .isInstanceOf(IllegalArgumentException.class).hasMessage("int has no units"),
                () -> assertThatThrownBy(() -> UnitLiterals.of(XiniType.STRING))
                        .isInstanceOf(IllegalArgumentException.class).hasMessage("string has no units"),
                () -> assertThatThrownBy(() -> UnitLiterals.of(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("type"));
    }

    @Test
    @DisplayName("factor evaluators accept incomplete tables and use the integer base range")
    void factorEvaluator() {
        final UnitLiterals withoutBase = UnitLiterals.forFactors(XiniType.sized(8, false),
                List.of(XiniUnit.of("sec", 20), XiniUnit.of("p", 2)));
        final UnitLiterals bounded = UnitLiterals.forFactors(XiniType.sized(8, false),
                List.of(XiniUnit.of("p", 1)));
        final UnitLiterals empty = UnitLiterals.forFactors(XiniType.sized(8, false), List.of());

        assertAll(
                () -> assertThat(withoutBase.type()).isEqualTo(XiniType.sized(8, false)),
                () -> assertThat(withoutBase.units()).containsExactly("sec", "p"),
                () -> assertValue(withoutBase.evaluate("0.5sec"), 10L),
                () -> assertValue(withoutBase.evaluate("1sec2p"), 24L),
                () -> assertValue(bounded.evaluate("255p"), 255L),
                () -> assertEvaluation(withoutBase.evaluate("-1sec"),
                        UnitLiterals.Outcome.SIGN_NOT_ALLOWED, -1),
                () -> assertEvaluation(bounded.evaluate("256p"),
                        UnitLiterals.Outcome.OUT_OF_RANGE, -1),
                () -> assertEvaluation(empty.evaluate("1t"), UnitLiterals.Outcome.UNKNOWN_UNIT, 0));
    }

    @Test
    @DisplayName("factor evaluators expose and print their supplied base units")
    void factorEvaluatorExposesAndPrintsSuppliedBaseUnits() {
        final UnitLiterals evaluator = UnitLiterals.forFactors(XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));

        assertAll(
                () -> assertThat(evaluator.factor("sec")).isEqualTo(BigInteger.valueOf(20)),
                () -> assertThat(evaluator.print(BigInteger.valueOf(40))).isEqualTo("2sec"),
                () -> assertThat(evaluator.print(BigInteger.valueOf(40), "t")).isEqualTo("40t"));
    }

    @Test
    @DisplayName("factor evaluators without a base unit reject canonical printing")
    void factorEvaluatorWithoutBaseRejectsPrinting() {
        final UnitLiterals nonBase = UnitLiterals.forFactors(XiniType.LONG, List.of(XiniUnit.of("sec", 20)));
        final UnitLiterals empty = UnitLiterals.forFactors(XiniType.LONG, List.of());

        assertAll(
                () -> assertThatThrownBy(() -> nonBase.print(BigInteger.ONE))
                        .isInstanceOf(IllegalStateException.class).hasMessage("unit table has no base unit"),
                () -> assertThatThrownBy(() -> empty.print(BigInteger.ZERO))
                        .isInstanceOf(IllegalStateException.class).hasMessage("unit table has no base unit"));
    }

    @Test
    @DisplayName("factor evaluator factories reject invalid bases and tables")
    void factorEvaluatorValidation() {
        final XiniUnit unit = XiniUnit.of("t", 1);

        assertAll(
                () -> assertThatThrownBy(() -> UnitLiterals.forFactors(null, List.of()))
                        .isInstanceOf(NullPointerException.class).hasMessage("baseType"),
                () -> assertThatThrownBy(() -> UnitLiterals.forFactors(XiniType.INT, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("units"),
                () -> assertThatThrownBy(() -> UnitLiterals.forFactors(
                        XiniType.INT, java.util.Collections.singletonList(null)))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> UnitLiterals.forFactors(XiniType.INT.optional(), List.of(unit)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> UnitLiterals.forFactors(XiniType.BIGINT, List.of(unit)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> UnitLiterals.forFactors(XiniType.STRING, List.of(unit)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> UnitLiterals.forFactors(XiniType.INT,
                        List.of(unit, XiniUnit.of("t", 2))))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("the first failed evaluation rule determines outcome and part")
    void failurePrecedence() {
        assertAll(
                () -> assertEvaluation(UnitLiterals.SIZE.evaluate("-1KB"),
                        UnitLiterals.Outcome.SIGN_NOT_ALLOWED, -1),
                () -> assertEvaluation(UnitLiterals.SIZE.evaluate("1KB1B"),
                        UnitLiterals.Outcome.TOO_MANY_PARTS, 1),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate("1h30sec"),
                        UnitLiterals.Outcome.UNKNOWN_UNIT, 1),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate("1min1h1x"),
                        UnitLiterals.Outcome.UNKNOWN_UNIT, 2),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate("1min1h"),
                        UnitLiterals.Outcome.NOT_DESCENDING, 1),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate("1s1s"),
                        UnitLiterals.Outcome.NOT_DESCENDING, 1),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate("1.5h30min"),
                        UnitLiterals.Outcome.FRACTION_NOT_LAST, 0),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate("1min1.5h1s"),
                        UnitLiterals.Outcome.NOT_DESCENDING, 1),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate("0.5ns"),
                        UnitLiterals.Outcome.NOT_WHOLE, 0),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate("1h0.5ns"),
                        UnitLiterals.Outcome.NOT_WHOLE, 1),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate("999999999999999999999h"),
                        UnitLiterals.Outcome.OUT_OF_RANGE, 0),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate("2562048h"),
                        UnitLiterals.Outcome.OUT_OF_RANGE, -1),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate("30 s"),
                        UnitLiterals.Outcome.NOT_UNIT_SHAPED, -1),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate(""),
                        UnitLiterals.Outcome.NOT_UNIT_SHAPED, -1),
                () -> assertEvaluation(UnitLiterals.DURATION.evaluate("P1Y"),
                        UnitLiterals.Outcome.NOT_UNIT_SHAPED, -1));
    }

    @Test
    @DisplayName("duration and size values include signed extremes and exact fractions")
    void builtInValues() {
        assertAll(
                () -> assertValue(UnitLiterals.DURATION.evaluate("1h30min"), 5_400_000_000_000L),
                () -> assertValue(UnitLiterals.DURATION.evaluate("0.001us"), 1L),
                () -> assertValue(UnitLiterals.DURATION.evaluate("-9223372036854775808ns"), Long.MIN_VALUE),
                () -> assertValue(UnitLiterals.SIZE.evaluate("1.5KiB"), 1536L),
                () -> assertValue(UnitLiterals.SIZE.evaluate("8191PiB"), 9_222_246_136_947_933_184L));
    }

    @Test
    @DisplayName("declared quantities share the exact evaluator")
    void quantities() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200)));
        final XiniType health = XiniType.quantity("Health", XiniType.INT,
                List.of(XiniUnit.of("hp", 1), XiniUnit.of("heart", 2)));
        final XiniType unsigned = XiniType.quantity("Packets", XiniType.sized(8, false),
                List.of(XiniUnit.of("p", 1)));
        final UnitLiterals tickLiterals = UnitLiterals.of(ticks);
        final UnitLiterals healthLiterals = UnitLiterals.of(health);
        final UnitLiterals unsignedLiterals = UnitLiterals.of(unsigned);

        assertAll(
                () -> assertValue(tickLiterals.evaluate("60t"), 60L),
                () -> assertValue(tickLiterals.evaluate("10minute"), 12_000L),
                () -> assertValue(tickLiterals.evaluate("1minute30sec"), 1_800L),
                () -> assertValue(tickLiterals.evaluate("-1_000t"), -1_000L),
                () -> assertValue(tickLiterals.evaluate("0t"), 0L),
                () -> assertValue(healthLiterals.evaluate("2.5heart"), 5L),
                () -> assertEvaluation(tickLiterals.evaluate("0.5t"), UnitLiterals.Outcome.NOT_WHOLE, 0),
                () -> assertEvaluation(healthLiterals.evaluate("0.25heart"), UnitLiterals.Outcome.NOT_WHOLE, 0),
                () -> assertEvaluation(healthLiterals.evaluate("2000000000heart"),
                        UnitLiterals.Outcome.OUT_OF_RANGE, -1),
                () -> assertEvaluation(tickLiterals.evaluate("30sec1minute"),
                        UnitLiterals.Outcome.NOT_DESCENDING, 1),
                () -> assertEvaluation(tickLiterals.evaluate("1.5minute10sec"),
                        UnitLiterals.Outcome.FRACTION_NOT_LAST, 0),
                () -> assertEvaluation(tickLiterals.evaluate("60T"), UnitLiterals.Outcome.UNKNOWN_UNIT, 0),
                () -> assertEvaluation(tickLiterals.evaluate("5hp"), UnitLiterals.Outcome.UNKNOWN_UNIT, 0),
                () -> assertEvaluation(tickLiterals.evaluate("30s"), UnitLiterals.Outcome.UNKNOWN_UNIT, 0),
                () -> assertEvaluation(unsignedLiterals.evaluate("-1p"), UnitLiterals.Outcome.OUT_OF_RANGE, -1),
                () -> assertValue(unsignedLiterals.evaluate("255p"), 255L),
                () -> assertEvaluation(unsignedLiterals.evaluate("256p"), UnitLiterals.Outcome.OUT_OF_RANGE, -1));
    }

    @Test
    @DisplayName("long amounts are rejected by counting before conversion")
    void longAmountsAreBounded() {
        ProcessorTime.within(Duration.ofSeconds(10), () -> {
            final String integer = "1" + "0".repeat(1_000_000) + "ns";
            final String inexact = "1." + "3".repeat(1_000_000) + "h";
            final String trailingZeros = "1.5" + "0".repeat(1_000_000) + "h";

            assertAll(
                    () -> assertEvaluation(UnitLiterals.DURATION.evaluate(integer),
                            UnitLiterals.Outcome.OUT_OF_RANGE, 0),
                    () -> assertEvaluation(UnitLiterals.DURATION.evaluate(inexact),
                            UnitLiterals.Outcome.NOT_WHOLE, 0),
                    () -> assertValue(UnitLiterals.DURATION.evaluate(trailingZeros), 5_400_000_000_000L));
        });
    }

    @Test
    @DisplayName("large compounds stop at the first semantic failure")
    void largeCompoundsStopEarly() {
        ProcessorTime.within(Duration.ofSeconds(10), () -> {
            final String repeatedDuration = "1h".repeat(100_000);
            final String repeatedUnknown = "1x".repeat(100_000);

            assertAll(
                    () -> assertEvaluation(UnitLiterals.DURATION.evaluate(repeatedDuration),
                            UnitLiterals.Outcome.NOT_DESCENDING, 1),
                    () -> assertEvaluation(UnitLiterals.DURATION.evaluate(repeatedUnknown),
                            UnitLiterals.Outcome.UNKNOWN_UNIT, 0));
        });
    }

    @Test
    @DisplayName("a count is printed like its literal: whole amounts, else one readable amount, else canonical")
    void printingLikeALiteral() {
        final UnitLiterals ticks = UnitLiterals.of(XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200))));
        final UnitLiterals size = UnitLiterals.SIZE;
        assertAll(
                () -> assertThat(size.printLike(BigInteger.valueOf(2_500_000), "10MB")).isEqualTo("2.5MB"),
                () -> assertThat(size.printLike(BigInteger.valueOf(2_000_000), "10MB")).isEqualTo("2MB"),
                () -> assertThat(size.printLike(BigInteger.ZERO, "10MB")).isEqualTo("0MB"),
                () -> assertThat(size.printLike(BigInteger.valueOf(1_536), "1KiB")).isEqualTo("1.5KiB"),
                () -> assertThat(size.printLike(BigInteger.valueOf(1_000), "1KiB")).isEqualTo("1kB"),
                () -> assertThat(size.printLike(BigInteger.valueOf(3), "1GiB")).isEqualTo("3B"),
                () -> assertThat(size.printLike(BigInteger.valueOf(Long.MAX_VALUE), "1KiB"))
                        .isEqualTo("9223372036854775807B"),
                () -> assertThat(size.printLike(BigInteger.valueOf(1_234_567), "1MB")).isEqualTo("1234567B"),
                () -> assertThat(size.printLike(BigInteger.valueOf(1_234_500), "1MB")).isEqualTo("1234500B"),
                () -> assertThat(size.printLike(BigInteger.valueOf(2_345_678), "1.234567MB")).isEqualTo("2.345678MB"),
                () -> assertThat(size.printLike(BigInteger.valueOf(1_500_000), "1MB512KiB")).isEqualTo("1.5MB"),
                () -> assertThat(size.printLike(BigInteger.valueOf(1_536), null)).isEqualTo("1536B"),
                () -> assertThat(size.printLike(BigInteger.valueOf(1_536), "soon")).isEqualTo("1536B"),
                () -> assertThat(ticks.printLike(BigInteger.valueOf(2_400), "1minute1sec")).isEqualTo("2minute"),
                () -> assertThat(ticks.printLike(BigInteger.valueOf(1_820), "1minute30sec")).isEqualTo("1minute31sec"),
                () -> assertThat(ticks.printLike(BigInteger.valueOf(1_210), "1minute")).isEqualTo("1210t"),
                () -> assertThat(ticks.printLike(BigInteger.valueOf(1_201), "1sec")).isEqualTo("60.05sec"),
                () -> assertThat(ticks.printLike(BigInteger.ONE, "2sec")).isEqualTo("1t"),
                () -> assertThat(ticks.printLike(BigInteger.valueOf(-30), "1sec")).isEqualTo("-1.5sec"),
                () -> assertThat(ticks.printLike(BigInteger.valueOf(1_800), "1sec1t")).isEqualTo("90sec"),
                () -> assertThatThrownBy(() -> size.printLike(null, "1MB"))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("printing selects the largest exact unit and requested exact units")
    void printing() {
        assertAll(
                () -> assertThat(UnitLiterals.DURATION.print(BigInteger.valueOf(5_400_000_000_000L)))
                        .isEqualTo("90min"),
                () -> assertThat(UnitLiterals.DURATION.print(BigInteger.ZERO)).isEqualTo("0ns"),
                () -> assertThat(UnitLiterals.DURATION.print(BigInteger.valueOf(Long.MIN_VALUE)))
                        .isEqualTo("-9223372036854775808ns"),
                () -> assertThat(UnitLiterals.SIZE.print(BigInteger.valueOf(1536))).isEqualTo("1536B"),
                () -> assertThat(UnitLiterals.SIZE.print(BigInteger.valueOf(1_048_576))).isEqualTo("1MiB"),
                () -> assertThat(UnitLiterals.SIZE.print(BigInteger.valueOf(1_000_000))).isEqualTo("1MB"),
                () -> assertThat(UnitLiterals.SIZE.print(BigInteger.valueOf(1536), "KiB")).isNull(),
                () -> assertThat(UnitLiterals.SIZE.print(BigInteger.valueOf(2048), "KiB")).isEqualTo("2KiB"),
                () -> assertThat(UnitLiterals.SIZE.print(BigInteger.ZERO, "KiB")).isEqualTo("0KiB"),
                () -> assertThatThrownBy(() -> UnitLiterals.SIZE.print(BigInteger.ONE, "wat"))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("evaluators compare and describe themselves by represented type")
    void valueSemantics() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        final UnitLiterals first = UnitLiterals.of(ticks);
        final UnitLiterals second = UnitLiterals.of(ticks);

        assertAll(
                () -> assertThat(first.type()).isEqualTo(ticks),
                () -> assertThat(first).isEqualTo(second).hasSameHashCodeAs(second),
                () -> assertThat(first).isNotEqualTo(UnitLiterals.DURATION),
                () -> assertThat(first.toString()).isEqualTo("UnitLiterals[Ticks]"));
    }

    @Test
    @DisplayName("public reference arguments reject null with their parameter names")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatThrownBy(() -> UnitLiterals.DURATION.factor(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("unit"),
                () -> assertThatThrownBy(() -> UnitLiterals.DURATION.evaluate((CharSequence) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> UnitLiterals.DURATION.evaluate((UnitLiteralShape) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("shape"),
                () -> assertThatThrownBy(() -> UnitLiterals.DURATION.print(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("count"),
                () -> assertThatThrownBy(() -> UnitLiterals.DURATION.print(BigInteger.ONE, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("unit"));
    }

    @Test
    @DisplayName("evaluation validates its count relation and hides the count in descriptions")
    void evaluationContract() {
        final UnitLiterals.Evaluation value = new UnitLiterals.Evaluation(
                UnitLiterals.Outcome.VALUE, BigInteger.valueOf(12345), -1);

        assertAll(
                () -> assertThat(value.toString()).isEqualTo("Evaluation[outcome=VALUE, part=-1]")
                        .doesNotContain("12345"),
                () -> assertThatThrownBy(() -> new UnitLiterals.Evaluation(null, null, -1))
                        .isInstanceOf(NullPointerException.class).hasMessage("outcome"),
                () -> assertThatThrownBy(() -> new UnitLiterals.Evaluation(UnitLiterals.Outcome.VALUE, null, -1))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new UnitLiterals.Evaluation(
                        UnitLiterals.Outcome.NOT_WHOLE, BigInteger.ONE, 0))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new UnitLiterals.Evaluation(
                        UnitLiterals.Outcome.NOT_WHOLE, null, -2))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> UnitLiterals.DURATION.evaluate((UnitLiteralShape) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("shape"));
    }

    /**
     * Asserts an evaluation failure without inspecting a count.
     *
     * @param evaluation actual evaluation
     * @param outcome expected outcome
     * @param part expected offending part
     */
    private static void assertEvaluation(@NotNull final UnitLiterals.Evaluation evaluation,
                                         @NotNull final UnitLiterals.Outcome outcome, final int part) {
        assertThat(evaluation.outcome()).isEqualTo(outcome);
        assertThat(evaluation.count()).isNull();
        assertThat(evaluation.part()).isEqualTo(part);
    }

    /**
     * Asserts a successful primitive-sized count.
     *
     * @param evaluation actual evaluation
     * @param count expected count
     */
    private static void assertValue(@NotNull final UnitLiterals.Evaluation evaluation, final long count) {
        assertThat(evaluation.outcome()).isEqualTo(UnitLiterals.Outcome.VALUE);
        assertThat(evaluation.count()).isEqualTo(BigInteger.valueOf(count));
        assertThat(evaluation.part()).isEqualTo(-1);
    }
}
