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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Period;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies style-preserving and canonical literal spelling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralRespellerTest {

    /**
     * Exercises more than forty exact one-line style outcomes.
     */
    @Test
    void exactStyleTable() {
        final List<StyleCase> cases = List.of(
                kept("0x00ff", XiniValue.of(4_096), "0x1000"),
                kept("0xFF", XiniValue.of(256), "0x100"),
                kept("0b0011", XiniValue.of(5), "0b0101"),
                kept("0o007", XiniValue.of(8), "0o10"),
                kept("1_000_000", XiniValue.of(1_234), "1_234"),
                kept("1_00_00", XiniValue.of(5), "5"),
                kept("5l", XiniValue.of(6L), "6l"),
                kept("3", XiniValue.of(3_000_000_000L), "3000000000"),
                kept("3", XiniValue.of(5L), "5L"),
                new StyleCase("3", XiniValue.of(5L), XiniType.LONG, "5", SpellingStyle.KEPT),
                kept("1.5", XiniValue.of(0.1F), "0.1F"),
                kept("1e3", XiniValue.of(1_500.0), "1.5e3"),
                kept("1500.0", XiniValue.of(1.0e21), "1000000000000000000000.0"),
                kept("1.0f", XiniValue.of(2.5F), "2.5f"),
                kept("1.00d", XiniValue.of(2.5), "2.5d"),
                kept("1.20m", new XiniValue.Decimal(new BigDecimal("2.50"), null), "2.50"),
                kept("TRUE", XiniValue.of(false), "false"),
                kept("10min", XiniValue.of(Duration.ofSeconds(660)), "11min"),
                canonical("10min", XiniValue.of(Duration.ofSeconds(90)), "90s"),
                canonical("1h30min", XiniValue.of(Duration.ofSeconds(100)), "100s"),
                kept("2KiB", XiniValue.ofSize(4_096), "4KiB"),
                kept("P1D", XiniValue.of(Period.ofDays(2)), "P2D"),
                kept("2024-01-02", XiniValue.of(LocalDate.of(2025, 2, 3)), "2025-02-03"),
                kept("10:00", XiniValue.of(LocalTime.of(11, 2)), "11:02"),
                kept("abc", XiniValue.of("def"), "def"),
                canonical("abc", XiniValue.of("42"), "\"42\""),
                canonical("abc", XiniValue.of("true"), "\"true\""),
                canonical("abc", XiniValue.of("10min"), "\"10min\""),
                canonical("abc", XiniValue.of("a ; b"), "\"a ; b\""),
                canonical("abc", XiniValue.of("a # b"), "\"a # b\""),
                canonical("abc", XiniValue.of("[section]"), "\"[section]\""),
                canonical("abc", XiniValue.of(" leading"), "\" leading\""),
                canonical("abc", XiniValue.of(""), "\"\""),
                kept("\"old\"", XiniValue.of("a\nb"), "\"a\\nb\""),
                kept("'old'", XiniValue.of("plain"), "'plain'"),
                canonical("'old'", XiniValue.of("can't"), "\"can't\""),
                kept("[1,2]", ints(3, 4), "[3, 4]"),
                kept("{a=1,b=2}", intMap(3, 4), "{ a = 3, b = 4 }"),
                new StyleCase(null, XiniValue.of(7), null, "7", SpellingStyle.CANONICAL),
                canonical("${x + 1}", XiniValue.of(8), "8"),
                new StyleCase("plain", XiniValue.of("other"), null, "other", SpellingStyle.KEPT,
                        XiniLanguage.ini()),
                new StyleCase("\"old\"", XiniValue.of("new"), null, "\"new\"", SpellingStyle.KEPT,
                        XiniLanguage.ini()),
                new StyleCase("plain", XiniValue.of(" a "), null, "\" a \"", SpellingStyle.KEPT,
                        XiniLanguage.ini()),
                new StyleCase("plain", XiniValue.of(""), null, "", SpellingStyle.KEPT, XiniLanguage.ini()),
                new StyleCase("\"old\"", XiniValue.of("\"q\""), null, "\"\"q\"\"", SpellingStyle.KEPT,
                        XiniLanguage.ini()),
                new StyleCase("plain", XiniValue.of("a ; b"), null, "a ; b", SpellingStyle.KEPT,
                        XiniLanguage.ini()),
                new StyleCase("1", XiniValue.of(2), null, "2", SpellingStyle.KEPT, XiniLanguage.ini()));
        for (final StyleCase item : cases) {
            final Spelling spelling = LiteralRespeller.respell(
                    item.oldLiteral(), item.value(), item.language(), item.declaredType(), TypeResolver.NONE,
                    Cancellation.NONE);
            assertAll(item.expected(),
                    () -> assertThat(spelling.text()).isEqualTo(item.expected()),
                    () -> assertThat(spelling.style()).isEqualTo(item.style()),
                    () -> assertThat(spelling.isRepresentable()).isTrue());
        }
        assertThat(cases).hasSizeGreaterThanOrEqualTo(40);
    }

    /**
     * Writes INI text that resembles another literal kind as exact text.
     */
    @Test
    void iniTextRemainsTextRegardlessOfItsShape() {
        assertAll(
                () -> assertThat(LiteralRespeller.respell(null, XiniValue.of("5"), XiniLanguage.ini()))
                        .isEqualTo(new Spelling(SpellingStyle.CANONICAL, "5")),
                () -> assertThat(LiteralRespeller.respell("abc", XiniValue.of("true"), XiniLanguage.ini()))
                        .isEqualTo(new Spelling(SpellingStyle.KEPT, "true")),
                () -> assertThat(LiteralRespeller.respell("abc", XiniValue.of("10min"), XiniLanguage.ini()))
                        .isEqualTo(new Spelling(SpellingStyle.KEPT, "10min")));
    }

    /**
     * Never keeps a bare old style for the string that spells the placeholder of a redacted export.
     */
    @Test
    void redactedSpellingIsNeverBare() {
        assertAll(
                () -> assertThat(LiteralRespeller.respell("foo", XiniValue.of("<redacted>"), XiniLanguage.xini())
                        .text()).isEqualTo("\"<redacted>\""),
                () -> assertThat(LiteralRespeller.respell("foo", XiniValue.of("<redacted>"), XiniLanguage.ini()))
                        .isEqualTo(new Spelling(SpellingStyle.KEPT, "<redacted>")));
    }

    /**
     * Respells decimal elements inside XINI composites through their exact decimal magnitude.
     */
    @Test
    void decimalElementsInCompositesAreRepresentable() {
        final XiniValue decimal = new XiniValue.Decimal(new BigDecimal("1.5"), null);
        final Map<String, XiniValue> map = new LinkedHashMap<>();
        map.put("rate", decimal);
        assertAll(
                () -> assertThat(LiteralRespeller.respell(null, XiniValue.of(List.of(decimal)), XiniLanguage.xini()))
                        .isEqualTo(new Spelling(SpellingStyle.CANONICAL, "[1.5]")),
                () -> assertThat(LiteralRespeller.respell(null, XiniValue.of(map), XiniLanguage.xini()))
                        .isEqualTo(new Spelling(SpellingStyle.CANONICAL, "{ rate = 1.5 }")));
    }

    /**
     * Preserves multiline collection layout while replacing comments inside the literal.
     */
    @Test
    void multilineCompositeLayout() {
        final String oldList = "[\n  1, # old\n  2,\n]";
        final String oldMap = "{\n  a = 1,\n  b = 2,\n}";
        assertAll(
                () -> assertThat(LiteralRespeller.respell(oldList, ints(3, 4), XiniLanguage.xini()).text())
                        .isEqualTo("[\n  3,\n  4,\n]"),
                () -> assertThat(LiteralRespeller.respell(oldMap, intMap(3, 4), XiniLanguage.xini()).text())
                        .isEqualTo("{\n  a = 3,\n  b = 4,\n}"));
    }

    /**
     * Uses a declared quantity type to validate old-unit and canonical-unit candidates.
     */
    @Test
    void quantityUnits() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200)));
        final XiniValue eighty = XiniValue.of(XiniQuantity.of(ticks, 80));
        final XiniValue twoThousand = XiniValue.of(XiniQuantity.of(ticks, 2_000));
        assertAll(
                () -> assertThat(LiteralRespeller.respell("60t", eighty, XiniLanguage.xini(), ticks,
                        TypeResolver.NONE, Cancellation.NONE)).isEqualTo(new Spelling(SpellingStyle.KEPT, "80t")),
                () -> assertThat(LiteralRespeller.respell("1minute30sec", twoThousand, XiniLanguage.xini(), ticks,
                        TypeResolver.NONE, Cancellation.NONE))
                        .isEqualTo(new Spelling(SpellingStyle.KEPT, "1minute40sec")));
        final XiniType wide = XiniType.quantity("Wide", XiniType.sized(64, false), List.of(XiniUnit.of("t", 1)));
        assertAll(
                () -> assertThat(inTicks("10minute", 13_200)).isEqualTo("11minute"),
                () -> assertThat(inTicks("10minute", 1_210)).isEqualTo("1210t"),
                () -> assertThat(inTicks("5sec", 0)).isEqualTo("0sec"),
                () -> assertThat(inTicks("60t", -40)).isEqualTo("-40t"),
                () -> assertThat(inTicks("60t", Long.MIN_VALUE)).isEqualTo("-9223372036854775808t"),
                () -> assertThat(inTicks("2.5sec", 1_200)).isEqualTo("60sec"),
                () -> assertThat(inTicks("2.5sec", 1_201)).isEqualTo("60.05sec"),
                () -> assertThat(inTicks("1_000t", 2_000)).isEqualTo("2_000t"),
                () -> assertThat(inTicks("10_00t", 2_000)).isEqualTo("2000t"),
                () -> assertThat(inTicks("1000_000t", 2_000)).isEqualTo("2000t"),
                () -> assertThat(inTicks("1_000t", 999)).isEqualTo("999t"),
                () -> assertThat(inTicks("1_000t", -1_234_567)).isEqualTo("-1_234_567t"),
                () -> assertThat(inTicks("1_000.5sec", 40_000)).isEqualTo("2_000sec"),
                () -> assertThat(inTicks("1_000minute", 1_234_560)).isEqualTo("1_028.8minute"),
                () -> assertThat(inTicks("1_000sec30t", 40_000)).isEqualTo("2_000sec"),
                () -> assertThat(inTicks("5hp", 80)).isEqualTo("4sec"),
                () -> assertThat(inTicks("60", 80)).isEqualTo("4sec"),
                () -> assertThat(inTicks("\"60t\"", 80)).isEqualTo("4sec"),
                () -> assertThat(inTicks("soon", 80)).isEqualTo("4sec"),
                () -> assertThat(LiteralRespeller.respell("5t", XiniValue.of(XiniQuantity.of(wide,
                        new BigInteger("18446744073709551615"))), XiniLanguage.xini(), wide,
                        TypeResolver.NONE, Cancellation.NONE).text()).isEqualTo("18446744073709551615t"));
    }

    /**
     * Applies the same unit and grouping rules to the built-in unit types.
     */
    @Test
    void groupedDurationsAndSizes() {
        assertAll(
                () -> assertThat(LiteralRespeller.respell("1_000ms", XiniValue.of(Duration.ofMillis(2_001)),
                        XiniLanguage.xini())).isEqualTo(new Spelling(SpellingStyle.KEPT, "2_001ms")),
                () -> assertThat(LiteralRespeller.respell("1.5h", XiniValue.of(Duration.ofHours(48)),
                        XiniLanguage.xini()).text()).isEqualTo("48h"),
                () -> assertThat(LiteralRespeller.respell("1_024KiB", XiniValue.ofSize(4_096_000),
                        XiniLanguage.xini()).text()).isEqualTo("4_000KiB"));
    }

    /**
     * Writes a value in the unit it carries when the unit of the old literal does not fit, also in a list.
     */
    @Test
    void theUnitOfTheValueIsWritten() {
        final XiniType mass = XiniType.quantity("Mass", XiniType.LONG, List.of(XiniUnit.of("ug", 1),
                XiniUnit.of("g", 1_000_000), XiniUnit.of("kg", 1_000_000_000),
                XiniUnit.of("lb", 453_592_370)));
        final XiniValue grams = XiniValue.of(XiniQuantity.of(mass, 3_000, "g"));
        final XiniType list = XiniType.listOf(mass);
        final XiniValue two = new XiniValue.ListValue(List.of(XiniValue.of(XiniQuantity.of(mass, 2, "kg")), grams),
                list, null);

        assertAll(
                () -> assertThat(LiteralRespeller.respell("2lb", grams, XiniLanguage.xini(), mass, TypeResolver.NONE,
                        Cancellation.NONE).text()).isEqualTo("3000g"),
                () -> assertThat(LiteralRespeller.respell(null, grams, XiniLanguage.xini(), mass, TypeResolver.NONE,
                        Cancellation.NONE).text()).isEqualTo("3000g"),
                () -> assertThat(LiteralRespeller.respell("[1kg]", two, XiniLanguage.xini(), list, TypeResolver.NONE,
                        Cancellation.NONE).text()).isEqualTo("[2kg, 3000g]"),
                () -> assertThat(LiteralRespeller.respell(null, two, XiniLanguage.xini(), list, TypeResolver.NONE,
                        Cancellation.NONE).text()).isEqualTo("[2kg, 3000g]"));
    }

    /**
     * Keeps the unit of the old literal for a changed quantity or size whose amount is a finite decimal in it, and
     * leaves durations to whole amounts.
     */
    @Test
    void aChangedAmountKeepsTheUnitAsADecimal() {
        final XiniType mass = XiniType.quantity("Mass", XiniType.LONG, List.of(XiniUnit.of("g", 1),
                XiniUnit.of("kg", 1_000), XiniUnit.of("lb", 453_592)));
        assertAll(
                () -> assertThat(inMass(mass, "1.5kg", 2_500)).isEqualTo("2.5kg"),
                () -> assertThat(inMass(mass, "1kg", 2_000)).isEqualTo("2kg"),
                () -> assertThat(inMass(mass, "1kg", 1)).isEqualTo("1g"),
                () -> assertThat(inMass(mass, "-1kg", -1_500)).isEqualTo("-1.5kg"),
                () -> assertThat(inMass(mass, "1.5kg", 0)).isEqualTo("0kg"),
                () -> assertThat(inMass(mass, "1_000kg", 1_234_500)).isEqualTo("1_234.5kg"),
                () -> assertThat(inMass(mass, "1lb", 1_000)).isEqualTo("1kg"),
                () -> assertThat(inMass(mass, "1kg500g", 2_750)).isEqualTo("2kg750g"),
                () -> assertThat(inMass(mass, "1kg500g", 2_000)).isEqualTo("2kg"),
                () -> assertThat(inMass(mass, "1_000kg500g", 2_000_750)).isEqualTo("2_000kg750g"),
                () -> assertThat(inMass(mass, "1_000kg", 1_234_567)).isEqualTo("1_234.567kg"),
                () -> assertThat(inMass(mass, "1lb500g", 2_750)).isEqualTo("2750g"),
                () -> assertThat(LiteralRespeller.respell("10MB", XiniValue.ofSize(2_500_000),
                        XiniLanguage.xini())).isEqualTo(new Spelling(SpellingStyle.KEPT, "2.5MB")),
                () -> assertThat(LiteralRespeller.respell("1KiB", XiniValue.ofSize(1_536),
                        XiniLanguage.xini()).text()).isEqualTo("1.5KiB"),
                () -> assertThat(LiteralRespeller.respell("1KiB", XiniValue.ofSize(1_000),
                        XiniLanguage.xini()).text()).isEqualTo("1kB"),
                () -> assertThat(LiteralRespeller.respell("1GiB", XiniValue.ofSize(3),
                        XiniLanguage.xini()).text()).isEqualTo("3B"),
                () -> assertThat(LiteralRespeller.respell("1MB", XiniValue.ofSize(1_234_567),
                        XiniLanguage.xini()).text()).isEqualTo("1234567B"),
                () -> assertThat(LiteralRespeller.respell("1.234567MB", XiniValue.ofSize(2_345_678),
                        XiniLanguage.xini()).text()).isEqualTo("2.345678MB"),
                () -> assertThat(LiteralRespeller.respell("1MB512KiB", XiniValue.ofSize(1_500_000),
                        XiniLanguage.xini()).text()).isEqualTo("1.5MB"),
                () -> assertThat(LiteralRespeller.respell("1GB", new XiniValue.Size(BigInteger.valueOf(3_000_000),
                        "3MB"), XiniLanguage.xini()).text()).isEqualTo("3MB"),
                () -> assertThat(LiteralRespeller.respell("1KiB", XiniValue.ofSize(0),
                        XiniLanguage.xini()).text()).isEqualTo("0KiB"),
                () -> assertThat(LiteralRespeller.respell("90s", XiniValue.of(Duration.ofSeconds(150)),
                        XiniLanguage.xini()).text()).isEqualTo("150s"),
                () -> assertThat(LiteralRespeller.respell("1min", XiniValue.of(Duration.ofSeconds(90)),
                        XiniLanguage.xini()).text()).isEqualTo("90s"),
                () -> assertThat(LiteralRespeller.respell("-1min", XiniValue.of(Duration.ofSeconds(-90)),
                        XiniLanguage.xini()).text()).isEqualTo("-90s"),
                () -> assertThat(LiteralRespeller.respell("1h30min", XiniValue.of(Duration.ofMinutes(150)),
                        XiniLanguage.xini()).text()).isEqualTo("150min"));
    }

    /**
     * Writes a quantity that names a unit of its own in that unit, and a quantity that names the old unit like a count.
     */
    @Test
    void aQuantityWithItsOwnUnitKeepsIt() {
        final XiniType mass = XiniType.quantity("Mass", XiniType.LONG, List.of(XiniUnit.of("g", 1),
                XiniUnit.of("kg", 1_000), XiniUnit.of("lb", 453_592)));
        final XiniValue pounds = XiniValue.of(XiniQuantity.of(mass, 3, "lb"));
        assertAll(
                () -> assertThat(respellIn(mass, "1kg", pounds, XiniLanguage.xini())).isEqualTo("3lb"),
                () -> assertThat(respellIn(mass, "1kg", XiniValue.of(XiniQuantity.of(mass, 1, "g")),
                        XiniLanguage.xini())).isEqualTo("1g"),
                () -> assertThat(respellIn(mass, "1_000kg", XiniValue.of(XiniQuantity.of(mass, 2_000, "kg")),
                        XiniLanguage.xini())).isEqualTo("2_000kg"),
                () -> assertThat(respellIn(mass, "1kg", XiniValue.of(XiniQuantity.parse(mass, "1500g")),
                        XiniLanguage.xini())).isEqualTo("1500g"),
                () -> assertThat(respellIn(mass, "1kg", pounds, XiniLanguage.ini())).isEqualTo("3lb"),
                () -> assertThat(respellIn(XiniType.listOf(mass), "[1kg]", new XiniValue.ListValue(List.of(pounds),
                        XiniType.listOf(mass), null), XiniLanguage.xini())).isEqualTo("[3lb]"));
    }

    /**
     * Keeps the old unit with a fraction at INI level too, also out of old quotes, and falls back to the value's text.
     */
    @Test
    void anIniQuantityKeepsTheUnitAsADecimal() {
        final XiniType mass = XiniType.quantity("Mass", XiniType.LONG, List.of(XiniUnit.of("g", 1),
                XiniUnit.of("kg", 1_000)));
        assertAll(
                () -> assertThat(respellIn(mass, "1.5kg", XiniValue.of(XiniQuantity.of(mass, 2_500)),
                        XiniLanguage.ini())).isEqualTo("2.5kg"),
                () -> assertThat(respellIn(mass, "1_000kg", XiniValue.of(XiniQuantity.of(mass, 1_500_500)),
                        XiniLanguage.ini())).isEqualTo("1_500.5kg"),
                () -> assertThat(respellIn(mass, "1kg", XiniValue.of(XiniQuantity.of(mass, 1)),
                        XiniLanguage.ini())).isEqualTo("1g"),
                () -> assertThat(respellIn(mass, "\"1kg\"", XiniValue.of(XiniQuantity.of(mass, 1_500)),
                        XiniLanguage.ini())).isEqualTo("1.5kg"),
                () -> assertThat(respellIn(mass, "soon", XiniValue.of(XiniQuantity.of(mass, 2_500)),
                        XiniLanguage.ini())).isEqualTo("2500g"));
    }

    /**
     * Lets a quantity or size that names a unit of its own keep it, whatever digit groups the old literal has, and
     * applies the old groups only to a literal in the old units.
     */
    @Test
    void digitGroupsOfTheOldLiteralNeverOverrideTheUnitOfTheValue() {
        final XiniType mass = XiniType.quantity("Mass", XiniType.LONG, List.of(XiniUnit.of("mg", 1),
                XiniUnit.of("g", 1_000), XiniUnit.of("kg", 1_000_000)));
        assertAll(
                () -> assertThat(respellIn(mass, "1_000kg", XiniValue.of(XiniQuantity.parse(mass, "1.2345kg")),
                        XiniLanguage.xini())).isEqualTo("1.2345kg"),
                () -> assertThat(respellIn(mass, "1000kg", XiniValue.of(XiniQuantity.parse(mass, "1.2345kg")),
                        XiniLanguage.xini())).isEqualTo("1.2345kg"),
                () -> assertThat(respellIn(mass, "1_000kg", XiniValue.of(XiniQuantity.parse(mass, "0.0005kg")),
                        XiniLanguage.xini())).isEqualTo("0.0005kg"),
                () -> assertThat(respellIn(mass, "1_000kg", XiniValue.of(XiniQuantity.parse(mass, "1.2345kg")),
                        XiniLanguage.ini())).isEqualTo("1.2345kg"),
                () -> assertThat(respellIn(mass, "1_000kg", XiniValue.of(XiniQuantity.parse(mass, "2000kg")),
                        XiniLanguage.xini())).isEqualTo("2_000kg"),
                () -> assertThat(respellIn(mass, "1_000kg", XiniValue.of(XiniQuantity.of(mass, 1_234_500)),
                        XiniLanguage.xini())).isEqualTo("1234500mg"),
                () -> assertThat(respellIn(mass, "1_000kg", XiniValue.of(XiniQuantity.of(mass, 1_234_500_000)),
                        XiniLanguage.xini())).isEqualTo("1_234.5kg"),
                () -> assertThat(LiteralRespeller.respell("1_000MB", new XiniValue.Size(
                        BigInteger.valueOf(1_234_500), "1.2345MB"), XiniLanguage.xini()).text())
                        .isEqualTo("1.2345MB"),
                () -> assertThat(LiteralRespeller.respell("1_000MB", XiniValue.ofSize(1_234_567),
                        XiniLanguage.xini()).text()).isEqualTo("1234567B"),
                () -> assertThat(LiteralRespeller.respell("1_000MB", XiniValue.ofSize(2_500_000_000L),
                        XiniLanguage.xini()).text()).isEqualTo("2_500MB"));
    }

    /**
     * Applies the unit rule of a single literal to every direct element of a list and every direct value of a map,
     * whatever the layout of the old literal, and to sizes as to quantities.
     */
    @Test
    void elementsOfAListOrMapFollowTheUnitRuleInEveryLayout() {
        final XiniType mass = XiniType.quantity("Mass", XiniType.LONG, List.of(XiniUnit.of("g", 1),
                XiniUnit.of("kg", 1_000), XiniUnit.of("lb", 453_592)));
        final XiniType masses = XiniType.listOf(mass);
        final XiniValue two = new XiniValue.ListValue(List.of(XiniValue.of(XiniQuantity.of(mass, 2_500)),
                XiniValue.of(XiniQuantity.of(mass, 3_000))), masses, null);
        final XiniValue three = new XiniValue.ListValue(List.of(XiniValue.of(XiniQuantity.of(mass, 2_500)),
                XiniValue.of(XiniQuantity.of(mass, 3_000)), XiniValue.of(XiniQuantity.of(mass, 4_000))), masses,
                null);
        final XiniValue own = new XiniValue.ListValue(List.of(XiniValue.of(XiniQuantity.of(mass, 3, "lb")),
                XiniValue.of(XiniQuantity.of(mass, 3_000))), masses, null);
        final XiniType byName = XiniType.mapOf(mass);
        final Map<String, XiniValue> entries = new LinkedHashMap<>();
        entries.put("a", XiniValue.of(XiniQuantity.of(mass, 2_500)));
        entries.put("b c", XiniValue.of(XiniQuantity.of(mass, 3_000)));
        final XiniValue map = new XiniValue.MapValue(entries, byName, null);
        final XiniType sizes = XiniType.listOf(XiniType.SIZE);
        final XiniValue sizeList = new XiniValue.ListValue(List.of(XiniValue.ofSize(2_500_000),
                XiniValue.ofSize(1_536)), sizes, null);
        final XiniValue nested = new XiniValue.ListValue(List.of(two), XiniType.listOf(masses), null);
        assertAll(
                () -> assertThat(respellIn(masses, "[1.5kg, 1kg]", two, XiniLanguage.xini()))
                        .isEqualTo("[2.5kg, 3kg]"),
                () -> assertThat(respellIn(masses, "[\n    1.5kg,\n    1kg\n]", two, XiniLanguage.xini()))
                        .isEqualTo("[\n    2.5kg,\n    3kg\n]"),
                () -> assertThat(respellIn(masses, "[\r\n\t1.5kg,\r\n\t1kg,\r\n]", two, XiniLanguage.xini()))
                        .isEqualTo("[\r\n\t2.5kg,\r\n\t3kg,\r\n]"),
                () -> assertThat(respellIn(masses, "[1.5kg, 1kg,]", two, XiniLanguage.xini()))
                        .isEqualTo("[2.5kg, 3kg]"),
                () -> assertThat(respellIn(masses, "[ 1.5kg ,1kg ]", two, XiniLanguage.xini()))
                        .isEqualTo("[2.5kg, 3kg]"),
                () -> assertThat(respellIn(masses, "[1.5kg, 1kg]", three, XiniLanguage.xini()))
                        .isEqualTo("[2.5kg, 3kg, 4kg]"),
                () -> assertThat(respellIn(masses, "[1.5kg, 1lb, 7g]", two, XiniLanguage.xini()))
                        .isEqualTo("[2.5kg, 3kg]"),
                () -> assertThat(respellIn(masses, "[1.5kg, 1.5kg]", own, XiniLanguage.xini()))
                        .isEqualTo("[3lb, 3kg]"),
                () -> assertThat(respellIn(masses, "[\n  1.5kg,\n  1.5kg\n]", own, XiniLanguage.xini()))
                        .isEqualTo("[\n  3lb,\n  3kg\n]"),
                () -> assertThat(respellIn(byName, "{ \"a\" = 1.5kg, \"b c\" = 1_000kg }", map, XiniLanguage.xini()))
                        .isEqualTo("{ a = 2.5kg, \"b c\" = 3kg }"),
                () -> assertThat(respellIn(byName, "{\n    \"b c\" = 1.5kg,\n    a = 1.5kg,\n}", map,
                        XiniLanguage.xini())).isEqualTo("{\n    a = 2.5kg,\n    \"b c\" = 3kg,\n}"),
                () -> assertThat(respellIn(byName, "{ other = 1.5kg }", map, XiniLanguage.xini()))
                        .isEqualTo("{ a = 2500g, \"b c\" = 3kg }"),
                () -> assertThat(respellIn(sizes, "[10MB, 1KiB]", sizeList, XiniLanguage.xini()))
                        .isEqualTo("[2.5MB, 1.5KiB]"),
                () -> assertThat(respellIn(sizes, "[\n    10MB,\n    1KiB\n]", sizeList, XiniLanguage.xini()))
                        .isEqualTo("[\n    2.5MB,\n    1.5KiB\n]"),
                () -> assertThat(respellIn(XiniType.mapOf(XiniType.SIZE), "{a = 10MB}", new XiniValue.MapValue(
                        Map.of("a", XiniValue.ofSize(2_500_000)), XiniType.mapOf(XiniType.SIZE), null),
                        XiniLanguage.xini())).isEqualTo("{ a = 2.5MB }"),
                () -> assertThat(respellIn(XiniType.listOf(masses), "[[1.5kg, 1kg]]", nested, XiniLanguage.xini()))
                        .isEqualTo("[[2500g, 3kg]]"));
    }

    /**
     * Keeps the unit of an old size at INI level as at XINI level, in and out of quotes.
     */
    @Test
    void anIniSizeKeepsTheUnitAsADecimal() {
        assertAll(
                () -> assertThat(LiteralRespeller.respell("10MB", XiniValue.ofSize(2_500_000), XiniLanguage.ini(),
                        XiniType.SIZE, TypeResolver.NONE, Cancellation.NONE).text()).isEqualTo("2.5MB"),
                () -> assertThat(LiteralRespeller.respell("1KiB", XiniValue.ofSize(1_536), XiniLanguage.ini(),
                        XiniType.SIZE, TypeResolver.NONE, Cancellation.NONE).text()).isEqualTo("1.5KiB"),
                () -> assertThat(LiteralRespeller.respell("\"10MB\"", XiniValue.ofSize(2_500_000),
                        XiniLanguage.ini(), XiniType.SIZE, TypeResolver.NONE, Cancellation.NONE).text())
                        .isEqualTo("2.5MB"),
                () -> assertThat(LiteralRespeller.respell("10MB", new XiniValue.Size(BigInteger.valueOf(3_000),
                        "3kB"), XiniLanguage.ini(), XiniType.SIZE, TypeResolver.NONE, Cancellation.NONE).text())
                        .isEqualTo("3kB"),
                () -> assertThat(LiteralRespeller.respell("10MB", XiniValue.ofSize(1), XiniLanguage.ini(),
                        XiniType.SIZE, TypeResolver.NONE, Cancellation.NONE).text()).isEqualTo("1B"));
    }

    /**
     * Respells an old literal to a value under a declared type.
     *
     * @param type the declared type
     * @param old prior literal
     * @param value requested value
     * @param language the language of the file
     * @return written literal
     */
    @NotNull
    private static String respellIn(@NotNull final XiniType type, @NotNull final String old,
                                    @NotNull final XiniValue value, @NotNull final XiniLanguage language) {
        return LiteralRespeller.respell(old, value, language, type, TypeResolver.NONE, Cancellation.NONE).text();
    }

    /**
     * Respells an old literal to a count of a mass type.
     *
     * @param mass the mass type
     * @param old prior literal
     * @param grams requested count in grams
     * @return written literal
     */
    @NotNull
    private static String inMass(@NotNull final XiniType mass, @NotNull final String old, final long grams) {
        return LiteralRespeller.respell(old, XiniValue.of(XiniQuantity.of(mass, grams)), XiniLanguage.xini(), mass,
                TypeResolver.NONE, Cancellation.NONE).text();
    }

    /**
     * Respells an old literal to a count of a type with 20 ticks a second and 1,200 a minute.
     *
     * @param old prior literal
     * @param count requested count
     * @return written literal
     */
    @NotNull
    private static String inTicks(@NotNull final String old, final long count) {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200)));
        return LiteralRespeller.respell(old, XiniValue.of(XiniQuantity.of(ticks, count)), XiniLanguage.xini(), ticks,
                TypeResolver.NONE, Cancellation.NONE).text();
    }

    /**
     * Spells lists and maps of quantities, which only the declared type makes readable.
     */
    @Test
    void respellsListOfQuantitiesUnderDeclaredType() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200)));
        final XiniValue list = XiniValue.of(List.of(XiniValue.of(XiniQuantity.of(ticks, 20)),
                XiniValue.of(XiniQuantity.of(ticks, 45))));
        final XiniValue map = XiniValue.of(Map.of("a", XiniValue.of(XiniQuantity.of(ticks, 1_200))));
        final TypeResolver resolver = name -> "Ticks".equals(name) ? ticks : null;
        assertAll(
                () -> assertThat(LiteralRespeller.respell(null, list, XiniLanguage.xini(), XiniType.listOf(ticks),
                        resolver, Cancellation.NONE).text()).isEqualTo("[1sec, 45t]"),
                () -> assertThat(LiteralRespeller.respell(null, list, XiniLanguage.xini(),
                        XiniType.listOf(ticks).optional(), TypeResolver.NONE, Cancellation.NONE).text())
                        .isEqualTo("[1sec, 45t]"),
                () -> assertThat(LiteralRespeller.respell(null, map, XiniLanguage.xini(), XiniType.mapOf(ticks),
                        TypeResolver.NONE, Cancellation.NONE).text()).isEqualTo("{ a = 1minute }"),
                () -> assertThat(LiteralRespeller.respell(null, list, XiniLanguage.xini()).isRepresentable())
                        .isFalse(),
                () -> assertThat(LiteralRespeller.respell(null, list, XiniLanguage.xini(), null, resolver,
                        Cancellation.NONE).isRepresentable()).isFalse());
    }

    /**
     * Prints canonical values across every supported value family.
     */
    @Test
    void canonicalForms() {
        final Map<String, XiniValue> cases = new LinkedHashMap<>();
        cases.put("true", XiniValue.of(true));
        cases.put("255", XiniValue.of(255));
        cases.put("5L", XiniValue.of(5L));
        cases.put("1.5F", XiniValue.of(1.5F));
        cases.put("1.5", XiniValue.of(1.5));
        cases.put("2.50", new XiniValue.Decimal(new BigDecimal("2.50"), null));
        cases.put("\"text\"", XiniValue.of("text"));
        cases.put("90s", XiniValue.of(Duration.ofSeconds(90)));
        cases.put("2KiB", XiniValue.ofSize(2_048));
        cases.put("P2D", XiniValue.of(Period.ofDays(2)));
        cases.put("2024-01-02", XiniValue.of(LocalDate.of(2024, 1, 2)));
        cases.put("[1, 2]", ints(1, 2));
        cases.put("{ a = 1, b = 2 }", intMap(1, 2));
        for (final Map.Entry<String, XiniValue> item : cases.entrySet()) {
            assertThat(LiteralRespeller.respell(null, item.getValue(), XiniLanguage.xini()))
                    .as(item.getKey()).isEqualTo(new Spelling(SpellingStyle.CANONICAL, item.getKey()));
        }
    }

    /**
     * Refuses unsupported INI composites and multiline text.
     */
    @Test
    void unrepresentableIniValues() {
        assertAll(
                () -> assertThat(LiteralRespeller.respell("x", XiniValue.of("a\nb"), XiniLanguage.ini()))
                        .isEqualTo(new Spelling(SpellingStyle.UNREPRESENTABLE, null)),
                () -> assertThat(LiteralRespeller.respell("1", ints(1, 2), XiniLanguage.ini()))
                        .isEqualTo(new Spelling(SpellingStyle.UNREPRESENTABLE, null)));
    }

    /**
     * Never exposes a secret marker through spelling or edit summaries and conflict messages.
     */
    @Test
    void secretMarkerDoesNotLeak() {
        final String marker = "K7mQ2pV9xR4s";
        final XiniValue secret = XiniValue.secret(XiniValue.of(marker));
        final Spelling spelling = LiteralRespeller.respell("\"old\"", secret, XiniLanguage.xini());
        final SyntaxTreeFixture fixture = new SyntaxTreeFixture("#xini 1\nk = \"old\"\n");
        final TreeEdits edits = TreeEdits.on(fixture.tree());
        assertThat(edits.replaceValue(fixture.entry(), spelling.text())).isTrue();
        final IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> edits.replaceValue(fixture.entry(), marker));
        final String conflict = exception.getMessage();
        final EditedText edited = edits.finish();
        final List<String> descriptions = List.of(spelling.toString(), edited.changes().getFirst().toString(),
                edited.toString(), edits.toString(), conflict);
        for (final String description : descriptions) {
            for (int index = 0; index <= marker.length() - 4; index++) {
                assertThat(description).doesNotContain(marker.substring(index, index + 4));
            }
        }
    }

    /**
     * Makes a homogeneous integer list.
     *
     * @param first first integer
     * @param second second integer
     * @return list value
     */
    @NotNull
    private static XiniValue ints(final int first, final int second) {
        return XiniValue.of(List.of(XiniValue.of(first), XiniValue.of(second)));
    }

    /**
     * Makes an insertion-ordered integer map.
     *
     * @param first value of key {@code a}
     * @param second value of key {@code b}
     * @return map value
     */
    @NotNull
    private static XiniValue intMap(final int first, final int second) {
        final Map<String, XiniValue> values = new LinkedHashMap<>();
        values.put("a", XiniValue.of(first));
        values.put("b", XiniValue.of(second));
        return XiniValue.of(values);
    }

    /**
     * Makes a XINI style-table row expected to preserve style.
     *
     * @param oldLiteral old literal
     * @param value replacement value
     * @param expected expected source
     * @return test row
     */
    @NotNull
    private static StyleCase kept(@NotNull final String oldLiteral, @NotNull final XiniValue value,
                                  @NotNull final String expected) {
        return new StyleCase(oldLiteral, value, null, expected, SpellingStyle.KEPT);
    }

    /**
     * Makes a XINI style-table row expected to use canonical style.
     *
     * @param oldLiteral old literal
     * @param value replacement value
     * @param expected expected source
     * @return test row
     */
    @NotNull
    private static StyleCase canonical(@NotNull final String oldLiteral, @NotNull final XiniValue value,
                                       @NotNull final String expected) {
        return new StyleCase(oldLiteral, value, null, expected, SpellingStyle.CANONICAL);
    }

    /**
     * Holds one literal test row.
     *
     * @param oldLiteral old source, or {@code null}
     * @param value desired value
     * @param declaredType declared type, or {@code null}
     * @param expected exact new source
     * @param style expected style classification
     * @param language parsing language
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record StyleCase(@Nullable String oldLiteral, @NotNull XiniValue value,
                             @Nullable XiniType declaredType, @NotNull String expected,
                             @NotNull SpellingStyle style, @NotNull XiniLanguage language) {

        /**
         * Creates a XINI test row.
         *
         * @param oldLiteral old source, or {@code null}
         * @param value desired value
         * @param declaredType declared type, or {@code null}
         * @param expected exact new source
         * @param style expected style classification
         */
        private StyleCase(@Nullable final String oldLiteral, @NotNull final XiniValue value,
                          @Nullable final XiniType declaredType, @NotNull final String expected,
                          @NotNull final SpellingStyle style) {
            this(oldLiteral, value, declaredType, expected, style, XiniLanguage.xini());
        }
    }

    /**
     * Keeps the tree and target entry for the redaction scenario.
     *
     * @param tree parsed tree
     * @param entry target entry
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SyntaxTreeFixture(@NotNull de.splatgames.aether.nodes.syntax.SyntaxTree tree,
                                     @NotNull de.splatgames.aether.nodes.syntax.SyntaxNode entry) {

        /**
         * Parses source and selects its first entry.
         *
         * @param text source text
         */
        private SyntaxTreeFixture(@NotNull final String text) {
            this(EditSupport.parse("secret.xini", text));
        }

        /**
         * Selects the first entry from a parsed tree.
         *
         * @param tree parsed tree
         */
        private SyntaxTreeFixture(@NotNull final de.splatgames.aether.nodes.syntax.SyntaxTree tree) {
            this(tree, EditSupport.entry(tree, 0));
        }

        /**
         * Returns source coordinates without rendering retained tree text.
         *
         * @return bounded fixture description
         */
        @NotNull
        @Override
        public String toString() {
            return "SyntaxTreeFixture[length=" + this.tree.textLength() + ", entry="
                    + this.entry.range().start() + ".." + this.entry.range().end() + ']';
        }
    }
}
