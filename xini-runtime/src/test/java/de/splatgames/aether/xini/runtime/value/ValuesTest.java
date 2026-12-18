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

import de.splatgames.aether.nodes.runtime.EvaluationCancelled;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies model-boundary conversion, charged script equality and common scalar operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValuesTest {

    @ParameterizedTest(name = "{0} {1}")
    @DisplayName("the text of a value held as a long follows its type")
    @CsvSource(delimiter = '~', textBlock = """
            i8       ~ -128                 ~ -128
            u8       ~ 255                  ~ 255
            i16      ~ -32768               ~ -32768
            u16      ~ 65535                ~ 65535
            int      ~ -2147483648          ~ -2147483648
            u32      ~ 4294967295           ~ 4294967295
            long     ~ -9223372036854775808 ~ -9223372036854775808
            long     ~ 9223372036854775807  ~ 9223372036854775807
            u64      ~ -1                   ~ 18446744073709551615
            char     ~ 34                   ~ "
            char     ~ 128512               ~ 😀
            duration ~ 0                    ~ 0ns
            duration ~ 90000000000          ~ 90s
            duration ~ -86400000000000      ~ -24h
            duration ~ -9223372036854775808 ~ -9223372036854775808ns
            size     ~ 0                    ~ 0B
            size     ~ 1536                 ~ 1536B
            size     ~ 1048576              ~ 1MiB
            """)
    void writesLongs(@NotNull final String type, final long carrier, @NotNull final String expected) {
        assertThat(Values.text(Objects.requireNonNull(XiniType.builtIn(type), type), carrier)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} {1}")
    @DisplayName("the text of a floating-point value is the shortest that reads back")
    @CsvSource(delimiter = '~', textBlock = """
            double ~ 0.1       ~ 0.1
            double ~ -0.0      ~ -0.0
            double ~ 1.0E100   ~ 1.0E100
            double ~ 4.9E-324  ~ 4.9E-324
            double ~ NaN       ~ NaN
            double ~ Infinity  ~ Infinity
            float  ~ -Infinity ~ -Infinity
            float  ~ -0.0      ~ -0.0
            float  ~ 0.5       ~ 0.5
            """)
    void writesDoubles(@NotNull final String type, final double carrier, @NotNull final String expected) {
        assertThat(Values.text(Objects.requireNonNull(XiniType.builtIn(type), type), carrier)).isEqualTo(expected);
    }

    @Test
    @DisplayName("the text of a value held as an object is canonical, whatever its source spelling was")
    void writesObjects() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.sized(32, true),
                List.of(XiniUnit.of("t", 1L), XiniUnit.of("sec", 20L), XiniUnit.of("minute", 1_200L)));
        final XiniType wide = XiniType.quantity("Wide", XiniType.sized(64, false), List.of(XiniUnit.of("w", 1L)));

        assertThat(Values.text(ticks, 1_800L)).isEqualTo("90sec");
        assertThat(Values.text(ticks, -2_400L)).isEqualTo("-2minute");
        assertThat(Values.text(ticks, 0L)).isEqualTo("0t");
        assertThat(Values.text(wide, -1L)).isEqualTo("18446744073709551615w");
        assertThat(Values.text(XiniType.FLOAT, (double) 0.1f)).isEqualTo("0.1");
        assertThat(Values.text(XiniType.BOOLEAN, true)).isEqualTo("true");
        assertThat(Values.text(XiniType.STRING, "a\"\n")).isEqualTo("a\"\n");
        assertThat(Values.text(XiniType.BIGINT,
                new XiniValue.Int(new BigInteger("-18446744073709551616"), XiniType.BIGINT, false, "source")))
                .isEqualTo("-18446744073709551616");
        assertThat(Values.text(XiniType.DECIMAL, new XiniValue.Decimal(new BigDecimal("1.50"), "01.50")))
                .isEqualTo("1.50");
        assertThat(Values.text(XiniType.DECIMAL, XiniValue.of(new BigDecimal("1E+2000000000"))))
                .isEqualTo("1E+2000000000");
        assertThat(Values.text(XiniType.PERIOD, new XiniValue.PeriodValue(Period.of(1, 0, 3), "P1Y0M3D")))
                .isEqualTo("P1Y3D");
        assertThat(Values.text(XiniType.DATE,
                new XiniValue.Temporal(LocalDate.of(2026, 3, 1), XiniType.DATE, "source"))).isEqualTo("2026-03-01");
        assertThat(Values.text(XiniType.TIME, XiniValue.of(LocalTime.of(7, 5, 9)))).isEqualTo("07:05:09");
        assertThat(Values.text(XiniType.DATETIME, XiniValue.of(LocalDateTime.of(2026, 3, 1, 7, 5, 9))))
                .isEqualTo("2026-03-01T07:05:09");
        assertThat(Values.text(XiniType.OFFSET_DATETIME,
                XiniValue.of(OffsetDateTime.of(2026, 3, 1, 7, 5, 9, 0, ZoneOffset.ofHours(2)))))
                .isEqualTo("2026-03-01T07:05:09+02:00");
        assertThat(Values.text(XiniType.PATH, new XiniValue.Typed(XiniType.PATH, "logs/a", "source")))
                .isEqualTo("logs/a");
        assertThat(Values.text(XiniType.URI, new XiniValue.Typed(XiniType.URI, "https://a.b/", "source")))
                .isEqualTo("https://a.b/");
    }

    @Test
    @DisplayName("the text of a duration, a size or a quantity equals the text of its model value")
    void writesUnitsAsTheModelDoes() {
        final long[] factors = {1L, 1_000L, 1_000_000L, 1_000_000_000L, 60_000_000_000L, 3_600_000_000_000L,
            1_000_000_000_000L, 1_000_000_000_000_000L, 1L << 10, 1L << 20, 1L << 30, 1L << 40, 1L << 50, 20L, 1_200L};
        final List<Long> counts = new ArrayList<>(List.of(Long.MIN_VALUE, Long.MIN_VALUE + 1L, Long.MAX_VALUE,
                Long.MAX_VALUE - 1L, 1L << 62, 1_000_000_000_000_000_000L));
        final Random random = new Random(0x0D15_EA5EL);
        for (final long factor : factors) {
            for (int offset = -1; offset <= 1; offset++) {
                counts.add(factor + offset);
                counts.add(-factor + offset);
                counts.add(3L * factor + offset);
                counts.add(Long.MAX_VALUE / factor * factor + offset);
            }
            for (int sample = 0; sample < 500; sample++) {
                counts.add(random.nextLong(Long.MAX_VALUE / factor) * factor);
            }
        }
        for (int sample = 0; sample < 5_000; sample++) {
            counts.add(random.nextLong() >> random.nextInt(64));
        }
        final BigInteger half = BigInteger.ONE.shiftLeft(63);
        final XiniUnit one = XiniUnit.of("one", 1L);
        final XiniUnit sec = XiniUnit.of("sec", 20L);
        final XiniUnit minute = XiniUnit.of("minute", 1_200L);
        final XiniUnit kilo = XiniUnit.of("kilo", 1_000L);
        final List<XiniType> quantities = List.of(
                XiniType.quantity("Signed", XiniType.sized(64, true),
                        List.of(one, minute, sec, XiniUnit.of("most", Long.MAX_VALUE), kilo)),
                XiniType.quantity("Unsigned", XiniType.sized(64, false),
                        List.of(minute, XiniUnit.of("half", half), sec, one,
                                XiniUnit.of("all", half.shiftLeft(1).subtract(BigInteger.ONE)))),
                XiniType.quantity("Narrow", XiniType.sized(16, true), List.of(minute, kilo, one, sec)));

        for (final long count : counts) {
            assertThat(Values.text(XiniType.DURATION, count)).isEqualTo(XiniValue.of(Duration.ofNanos(count)).text());
            if (count >= 0L) {
                assertThat(Values.text(XiniType.SIZE, count)).isEqualTo(XiniValue.ofSize(count).text());
            }
            for (final XiniType type : quantities) {
                final IntegerKind base = Objects.requireNonNull(IntegerKind.of(type.baseType()));
                final long carrier = base.canonical(count);
                assertThat(Values.text(type, carrier)).isEqualTo(
                        XiniQuantity.of(type, base.toBigInteger(carrier)).text());
            }
        }
        assertThatIllegalArgumentException().isThrownBy(() -> Values.text(quantities.getLast(), 32_768L));
    }

    @Test
    @DisplayName("a value without a text or of another type is an argument error that does not show it")
    void refusesValuesWithoutText() {
        final XiniType named = XiniType.named("Widget");

        assertThatIllegalArgumentException().isThrownBy(() -> Values.text(XiniType.INT, "secret"))
                .withMessageNotContaining("secret");
        assertThatIllegalArgumentException().isThrownBy(() -> Values.text(XiniType.INT, 2_147_483_648L));
        assertThatIllegalArgumentException().isThrownBy(() -> Values.text(XiniType.CHAR, 0xD800L));
        assertThatIllegalArgumentException().isThrownBy(() -> Values.text(XiniType.SIZE, -1L));
        assertThatIllegalArgumentException().isThrownBy(() -> Values.text(XiniType.INT.optional(), 1L));
        assertThatIllegalArgumentException().isThrownBy(() -> Values.text(named, XiniVariant.unit()));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Values.text(named, new XiniValue.Typed(named, "secret", null)))
                .withMessageNotContaining("secret");
        assertThatIllegalArgumentException().isThrownBy(
                () -> Values.text(XiniType.listOf(XiniType.INT), XiniVariant.unit()));
    }

    @Test
    @DisplayName("scalar and optional carriers convert to source-free model values")
    void convertsRuntimeScalarsToModel() {
        final ExecutionContext context = context(1_000L, 1_000L);
        final XiniValue unsigned = Values.toModel(context, -1L, IntegerKind.U64.type(), VariantTypes.NONE);
        final XiniValue real = Values.toModel(context, Double.NaN, XiniType.FLOAT, VariantTypes.NONE);
        final XiniValue character = Values.toModel(context, 0x1F600L, XiniType.CHAR, VariantTypes.NONE);
        final XiniValue duration = Values.toModel(
                context, Long.MIN_VALUE, XiniType.DURATION, VariantTypes.NONE);

        assertAll(
                () -> assertThat(unsigned).isEqualTo(new XiniValue.Int(
                        new BigInteger("18446744073709551615"), IntegerKind.U64.type(), false, null)),
                () -> assertThat(real).isEqualTo(new XiniValue.Real(Double.NaN, XiniType.FLOAT, false, null)),
                () -> assertThat(character).isEqualTo(XiniValue.ofChar(0x1F600)),
                () -> assertThat(duration).isEqualTo(XiniValue.of(Duration.ofNanos(Long.MIN_VALUE))),
                () -> assertThat(Values.toModel(context, XiniVariant.none(),
                        XiniType.INT.optional(), VariantTypes.NONE)).isNull(),
                () -> assertThat(Values.toModel(context,
                        XiniVariant.adopt(XiniVariant.Family.OPTION, null, XiniVariant.SOME_TAG, "Some",
                                new Object[]{5L}), XiniType.INT.optional(), VariantTypes.NONE))
                        .isEqualTo(XiniValue.of(5)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Values.toModel(
                        context, -1L, XiniType.SIZE, VariantTypes.NONE)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Values.toModel(
                        context, XiniVariant.none(), XiniType.INT, VariantTypes.NONE)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Values.toModel(
                        context, XiniVariant.unit(), XiniType.INT, VariantTypes.NONE)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Values.toModel(
                        context, new Object(), XiniType.INT, VariantTypes.NONE)));
    }

    @Test
    @DisplayName("the optional boundary wrapper does not consume the returned model value budget")
    void excludesOptionalWrapperFromResultBounds() {
        final ExecutionContext context = context(100L, 1L);
        final XiniVariant some = XiniVariant.adopt(
                XiniVariant.Family.OPTION, null, XiniVariant.SOME_TAG, "Some", new Object[]{5L});

        assertThat(Values.toModel(context, some, XiniType.INT.optional(), VariantTypes.NONE))
                .isEqualTo(XiniValue.of(5));
    }

    @Test
    @DisplayName("composite conversion preserves sharing and map order")
    void convertsRuntimeCompositesToModel() {
        final ExecutionContext context = context(10_000L, 10_000L);
        final XiniList shared = XiniList.adopt(new Object[]{1L});
        final XiniList root = XiniList.adopt(new Object[]{shared, shared});
        final XiniType innerType = XiniType.listOf(XiniType.INT);
        final XiniType rootType = XiniType.listOf(innerType);
        final XiniValue.ListValue model = (XiniValue.ListValue) Values.toModel(
                context, root, rootType, VariantTypes.NONE);
        final XiniMap map = XiniMap.adopt(new Object[]{"b", "a"}, new Object[]{2L, 1L});
        final XiniValue.MapValue modelMap = (XiniValue.MapValue) Values.toModel(
                context, map, XiniType.mapOf(XiniType.INT), VariantTypes.NONE);

        assertAll(
                () -> assertThat(model.elements().get(0)).isSameAs(model.elements().get(1)),
                () -> assertThat(modelMap.entries().keySet()).containsExactly("b", "a"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Values.toModel(context,
                        XiniMap.adopt(new Object[]{1L}, new Object[]{1L}),
                        XiniType.mapOf(XiniType.INT), VariantTypes.NONE)));
    }

    @Test
    @DisplayName("model conversion strips source text and rejects mismatches secrets and scripts")
    void convertsModelScalarsToRuntime() {
        final XiniValue.Int parsed = new XiniValue.Int(BigInteger.valueOf(5L), XiniType.INT, true, "5");
        final XiniValue.Decimal first = new XiniValue.Decimal(new BigDecimal("1.50"), "1.50");
        final XiniValue.Decimal second = new XiniValue.Decimal(new BigDecimal("1.5"), "1.5");
        final XiniValue.Temporal parsedDate = new XiniValue.Temporal(
                LocalDate.of(2026, 10, 14), XiniType.DATE, "2026-10-14");
        final XiniValue.Temporal runtimeDate = (XiniValue.Temporal) Values.fromModel(
                parsedDate, XiniType.DATE, VariantTypes.NONE);
        final ExecutionContext equality = context(100L, 100L);

        assertAll(
                () -> assertThat(Values.fromModel(parsed, XiniType.INT, VariantTypes.NONE)).isEqualTo(5L),
                () -> assertThat(Values.fromModel(null, XiniType.INT.optional(), VariantTypes.NONE))
                        .isSameAs(XiniVariant.none()),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        Values.fromModel(parsed, XiniType.LONG, VariantTypes.NONE)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        Values.fromModel(null, XiniType.INT, VariantTypes.NONE)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Values.fromModel(
                        XiniValue.secret(parsed), XiniType.INT, VariantTypes.NONE)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Values.fromModel(
                        new XiniValue.Script(ScriptText.of("1", "test.xini", 0, 1)),
                        XiniType.INT, VariantTypes.NONE)),
                () -> assertThat(runtimeDate.sourceText()).isNull(),
                () -> assertThat(runtimeDate.value()).isEqualTo(LocalDate.of(2026, 10, 14)),
                () -> assertThat(Values.equal(equality,
                        Values.fromModel(first, XiniType.DECIMAL, VariantTypes.NONE),
                        Values.fromModel(second, XiniType.DECIMAL, VariantTypes.NONE))).isTrue());
    }

    @Test
    @DisplayName("shared empty composites convert independently under each declared type")
    void convertsSharedEmptyCompositesUnderEachDeclaredType() {
        final ExecutionContext context = context(10_000L, 10_000L);
        final XiniType declared = XiniType.named("S");
        final XiniType integers = XiniType.listOf(XiniType.INT);
        final XiniType strings = XiniType.listOf(XiniType.STRING);
        final VariantTypes layouts = (@NotNull final XiniType type, @NotNull final String variant) ->
                type.equals(declared) && variant.equals("S")
                        ? new VariantTypes.Layout(true, 0, List.of(integers, strings)) : null;
        final XiniList empty = XiniList.empty();
        final XiniVariant carrier = XiniVariant.adopt(
                XiniVariant.Family.STRUCT, declared, 0, "S", new Object[]{empty, empty});
        final XiniValue.Struct expected = new XiniValue.Struct(declared, "S", List.of(
                new XiniValue.ListValue(List.of(), integers, null),
                new XiniValue.ListValue(List.of(), strings, null)));

        assertAll(
                () -> assertThat(Values.toModel(context, carrier, declared, layouts)).isEqualTo(expected),
                () -> assertThat(Values.toModel(context,
                        Values.fromModel(expected, declared, layouts), declared, layouts)).isEqualTo(expected));
    }

    @Test
    @DisplayName("model maps preserve insertion order and unknown declared layouts fail")
    void convertsModelCompositesToRuntime() {
        final Map<String, XiniValue> entries = new LinkedHashMap<>();
        entries.put("b", XiniValue.of(2));
        entries.put("a", XiniValue.of(1));
        final XiniType mapType = XiniType.mapOf(XiniType.INT);
        final XiniMap map = (XiniMap) Values.fromModel(
                new XiniValue.MapValue(entries, mapType, null), mapType, VariantTypes.NONE);
        final XiniType declared = XiniType.named("Node");
        final XiniValue.Struct struct = new XiniValue.Struct(declared, "Node", List.of());

        assertAll(
                () -> assertThat(map.keys()).containsExactly("b", "a"),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        Values.fromModel(struct, declared, VariantTypes.NONE)));
    }

    @Test
    @DisplayName("enum carriers cross the model boundary through their declared tag and layout")
    void convertsEnumCarriersAtTheBoundary() {
        final XiniType sink = XiniType.named("Sink");
        final VariantTypes layouts = (@NotNull final XiniType type, @NotNull final String variant) ->
                type.equals(sink) && variant.equals("Syslog")
                        ? new VariantTypes.Layout(false, 3, List.of(XiniType.STRING))
                        : type.equals(sink) && variant.equals("Off")
                        ? new VariantTypes.Layout(false, 4, List.of()) : null;
        final XiniVariant syslog = XiniVariant.adopt(
                XiniVariant.Family.ENUM, sink, 3, "Syslog", new Object[]{"host"});
        final XiniVariant off = XiniVariant.adopt(
                XiniVariant.Family.ENUM, sink, 4, "Off", new Object[]{});
        final ExecutionContext context = context(100L, 100L);
        final XiniValue.Struct syslogModel = new XiniValue.Struct(sink, "Syslog", List.of(XiniValue.of("host")));
        final XiniValue.Struct offModel = new XiniValue.Struct(sink, "Off", List.of());
        final XiniVariant wrongTag = XiniVariant.adopt(
                XiniVariant.Family.ENUM, sink, 4, "Syslog", new Object[]{"host"});

        assertAll(
                () -> assertThat(Values.toModel(context, syslog, sink, layouts)).isEqualTo(syslogModel),
                () -> assertThat(Values.toModel(context, off, sink, layouts)).isEqualTo(offModel),
                () -> assertThat(Values.fromModel(syslogModel, sink, layouts)).isEqualTo(syslog),
                () -> assertThat(Values.fromModel(offModel, sink, layouts)).isEqualTo(off),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        Values.toModel(context, wrongTag, sink, layouts)));
    }

    @Test
    @DisplayName("script equality applies IEEE numeric rules order and exact work charges")
    void comparesScriptValues() {
        final ExecutionContext nanContext = context(100L, 100L);
        final ExecutionContext zeroContext = context(100L, 100L);
        final ExecutionContext stringContext = context(100L, 100L);
        final ExecutionContext unequalStringContext = context(100L, 100L);
        final ExecutionContext listContext = context(100L, 100L);
        final ExecutionContext nestedContext = context(100L, 100L);
        final ExecutionContext mapContext = context(100L, 100L);
        final ExecutionContext orderedMapContext = context(100L, 100L);
        final XiniList nanLeft = XiniList.adopt(new Object[]{Double.NaN});
        final XiniList nanRight = XiniList.adopt(new Object[]{Double.NaN});
        final XiniList zeroLeft = XiniList.adopt(new Object[]{0.0d});
        final XiniList zeroRight = XiniList.adopt(new Object[]{-0.0d});
        final XiniList listLeft = XiniList.adopt(new Object[]{1L, 2L, 3L});
        final XiniList listRight = XiniList.adopt(new Object[]{1L, 2L, 4L});
        final XiniList nestedLeft = XiniList.adopt(new Object[]{
                XiniList.adopt(new Object[]{1L}), XiniList.adopt(new Object[]{2L})});
        final XiniList nestedRight = XiniList.adopt(new Object[]{
                XiniList.adopt(new Object[]{1L}), XiniList.adopt(new Object[]{2L})});
        final XiniMap mapLeft = XiniMap.adopt(new Object[]{"a"}, new Object[]{1L});
        final XiniMap mapRight = XiniMap.adopt(new Object[]{"a"}, new Object[]{1L});
        final XiniMap orderedLeft = XiniMap.adopt(new Object[]{"a", "b"}, new Object[]{1L, 2L});
        final XiniMap orderedRight = XiniMap.adopt(new Object[]{"b", "a"}, new Object[]{2L, 1L});

        assertAll(
                () -> assertThat(Values.equal(nanContext, nanLeft, nanRight)).isFalse(),
                () -> assertThat(Values.equal(zeroContext, zeroLeft, zeroRight)).isTrue(),
                () -> assertThat(Values.equal(stringContext, "admin", "admin")).isTrue(),
                () -> assertThat(stringContext.stepsUsed()).isEqualTo(5L),
                () -> assertThat(Values.equal(unequalStringContext, "admin", "root")).isFalse(),
                () -> assertThat(unequalStringContext.stepsUsed()).isZero(),
                () -> assertThat(Values.equal(listContext, listLeft, listRight)).isFalse(),
                () -> assertThat(listContext.stepsUsed()).isEqualTo(3L),
                () -> assertThat(Values.equal(nestedContext, nestedLeft, nestedRight)).isTrue(),
                () -> assertThat(nestedContext.stepsUsed()).isEqualTo(4L),
                () -> assertThat(Values.equal(mapContext, mapLeft, mapRight)).isTrue(),
                () -> assertThat(mapContext.stepsUsed()).isEqualTo(3L),
                () -> assertThat(Values.equal(orderedMapContext, orderedLeft, orderedRight)).isFalse());
    }

    @Test
    @DisplayName("script equality has no identity shortcut and is bounded by the step limit")
    void boundsSharedEquality() {
        XiniList shared = XiniList.adopt(new Object[]{1L});
        for (int depth = 0; depth < 40; depth++) {
            shared = XiniList.adopt(new Object[]{shared, shared});
        }
        final XiniList root = shared;
        final ExecutionContext context = context(3L, 1_000L);

        assertThatExceptionOfType(StepLimitExceeded.class)
                .isThrownBy(() -> Values.equal(context, root, root));
    }

    @Test
    @DisplayName("Java equality visits each independently shared pair once")
    void boundsJavaEqualityForIndependentlySharedValues() {
        final CountingScalar leftScalar = new CountingScalar();
        final CountingScalar rightScalar = new CountingScalar();
        XiniList left = XiniList.adopt(new Object[]{leftScalar});
        XiniList right = XiniList.adopt(new Object[]{rightScalar});
        for (int depth = 0; depth < 20; depth++) {
            left = XiniList.adopt(new Object[]{left, left});
            right = XiniList.adopt(new Object[]{right, right});
        }
        final XiniList leftRoot = left;
        final XiniList rightRoot = right;

        assertAll(
                () -> assertThat(leftRoot.equals(rightRoot)).isTrue(),
                () -> assertThat(leftScalar.comparisons()).isEqualTo(1));
    }

    @Test
    @DisplayName("Java equality compares one million distinct scalar pairs without retaining them")
    void comparesLongDistinctScalarLists() {
        final Object[] leftElements = new Object[1_000_000];
        final Object[] rightElements = new Object[1_000_000];
        for (int index = 0; index < leftElements.length; index++) {
            leftElements[index] = 1_000L + index;
            rightElements[index] = 1_000L + index;
        }
        final XiniList left = XiniList.adopt(leftElements);
        final XiniList right = XiniList.adopt(rightElements);

        assertThat(left).isEqualTo(right);
    }

    @Test
    @DisplayName("model boundary checks expanded weight before walking shared carriers")
    void rejectsExpandedWeightBeforeConversion() {
        XiniList shared = XiniList.adopt(new Object[]{1L});
        XiniType type = XiniType.listOf(XiniType.INT);
        for (int depth = 0; depth < 40; depth++) {
            shared = XiniList.adopt(new Object[]{shared, shared});
            type = XiniType.listOf(type);
        }
        final XiniList root = shared;
        final XiniType rootType = type;
        final ExecutionContext context = context(100L, 1_000L);
        final XiniTrap trap = catchThrowableOfType(XiniTrap.class,
                () -> Values.toModel(context, root, rootType, VariantTypes.NONE));

        assertAll(
                () -> assertThat(trap.code()).isSameAs(XiniRuntimeCodes.ALLOCATION_LIMIT),
                () -> assertThat(trap.trapMessage().toPlainString())
                        .contains("value nodes exceeds the allocation limit"),
                () -> assertThat(context.stepsUsed()).isZero());
    }

    @Test
    @DisplayName("model boundary counts shared strings at every occurrence")
    void rejectsSharedStringExpansionBeforeConversion() {
        final String text = "x".repeat(1_000_000);
        final Object[] elements = new Object[1_000_000];
        for (int index = 0; index < elements.length; index++) {
            elements[index] = text;
        }
        final XiniList root = XiniList.adopt(elements);
        final ExecutionContext context = context(1_000L, 2_000_000L);

        final XiniTrap trap = catchThrowableOfType(XiniTrap.class,
                () -> Values.toModel(context, root, XiniType.listOf(XiniType.STRING), VariantTypes.NONE));

        assertAll(
                () -> assertThat(trap.code()).isSameAs(XiniRuntimeCodes.ALLOCATION_LIMIT),
                () -> assertThat(trap.trapMessage().toPlainString())
                        .contains("value nodes exceeds the allocation limit"),
                () -> assertThat(context.stepsUsed()).isZero());
    }

    @Test
    @DisplayName("value walks observe an already cancelled context")
    void observesCancellationDuringValueWalks() {
        final Object[] elements = new Object[10_000];
        for (int index = 0; index < elements.length; index++) {
            elements[index] = (long) index;
        }
        final XiniList list = XiniList.adopt(elements);
        final List<Long> incoming = new ArrayList<>(elements.length);
        for (int index = 0; index < elements.length; index++) {
            incoming.add((long) index);
        }
        final ExecutionContext toModelContext = context(100_000L, 100_000L);
        final ExecutionContext equalityContext = context(100_000L, 100_000L);
        final ExecutionContext listContext = context(100_000L, 100_000L);
        toModelContext.cancel();
        equalityContext.cancel();
        listContext.cancel();

        assertAll(
                () -> assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() ->
                        Values.toModel(toModelContext, list, XiniType.listOf(XiniType.INT), VariantTypes.NONE)),
                () -> assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() ->
                        Values.equal(equalityContext, list, list)),
                () -> assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() ->
                        XiniList.of(listContext, 10_000, incoming)));
    }

    @Test
    @DisplayName("depth 512 converts and depth 513 traps before model construction")
    void enforcesModelDepth() {
        final XiniType node = XiniType.named("Node");
        final XiniType children = XiniType.listOf(node);
        final VariantTypes layouts = (@NotNull final XiniType declared, @NotNull final String variant) ->
                declared.equals(node) && variant.equals("Node")
                        ? new VariantTypes.Layout(true, 0, List.of(children)) : null;
        Object current = XiniList.empty();
        for (int level = 0; level < 255; level++) {
            final XiniVariant item = XiniVariant.adopt(
                    XiniVariant.Family.STRUCT, node, 0, "Node", new Object[]{current});
            current = XiniList.adopt(new Object[]{item});
        }
        final XiniVariant depth512 = XiniVariant.adopt(
                XiniVariant.Family.STRUCT, node, 0, "Node", new Object[]{current});
        final XiniList depth513 = XiniList.adopt(new Object[]{depth512});
        final XiniVariant optionalDepth512 = XiniVariant.adopt(
                XiniVariant.Family.OPTION, null, XiniVariant.SOME_TAG, "Some", new Object[]{depth512});
        final ExecutionContext context = context(10_000L, 10_000L);

        assertAll(
                () -> assertThat(Values.toModel(context, depth512, node, layouts)).isInstanceOf(XiniValue.Struct.class),
                () -> assertThat(Values.toModel(context, optionalDepth512, node.optional(), layouts))
                        .isInstanceOf(XiniValue.Struct.class),
                () -> assertThat(catchThrowableOfType(XiniTrap.class,
                        () -> Values.toModel(context, depth513, children, layouts)).code())
                        .isSameAs(XiniRuntimeCodes.CONVERSION_FAILED));
    }

    @Test
    @DisplayName("concatenation charges UTF-16 units and text comparison is charged cancellable scalar order")
    void handlesText() {
        final ExecutionContext success = context(100L, 100L);
        final ExecutionContext empty = context(100L, 100L);
        final ExecutionContext failure = context(100L, 100L);
        final ExecutionContext cancelled = context(100L, 100L);
        cancelled.cancel();

        assertAll(
                () -> assertThat(Values.concat(success, 4, "😀", "😀")).isEqualTo("😀😀"),
                () -> assertThat(success.allocationUnitsUsed()).isEqualTo(4L),
                () -> assertThat(Values.concat(empty, 1, "", "")).isEmpty(),
                () -> assertThat(empty.allocationUnitsUsed()).isZero(),
                () -> assertThat(catchThrowableOfType(XiniTrap.class,
                        () -> Values.concat(failure, 3, "😀", "😀")).code())
                        .isSameAs(XiniRuntimeCodes.ALLOCATION_LIMIT),
                () -> assertThat(Values.compareText(success, "", "😀")).isEqualTo(-1),
                () -> assertThat(Values.compareText(success, "￿", "𐀀")).isEqualTo(-1),
                () -> assertThat(Values.compareText(success, "a", "ab")).isEqualTo(-1),
                () -> assertThat(success.stepsUsed()).isEqualTo(4L),
                () -> assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() ->
                        Values.compareText(cancelled, "x".repeat(10_000), "x".repeat(10_000))));
    }

    @Test
    @DisplayName("two thousand seeded key-storable values round-trip through both boundary directions")
    void roundTripsKeyStorableValues() {
        final Random random = new Random(0x7A11_4E5DL);
        final XiniType quantity = XiniType.quantity("Packets", XiniType.sized(16, false),
                List.of(XiniUnit.of("packet", 1L)));
        final ExecutionContext context = context(1_000_000L, 1_000_000L);
        for (int sample = 0; sample < 2_000; sample++) {
            final XiniType type = randomType(random, 4, quantity);
            final XiniValue model = randomValue(random, type);
            final Object carrier = Values.fromModel(model, type, VariantTypes.NONE);
            final XiniValue converted = Values.toModel(context, carrier, type, VariantTypes.NONE);
            assertThat(converted)
                    .as("model round trip sample " + sample + " of " + type.name())
                    .isEqualTo(model);
            assertThat(Values.fromModel(converted, type, VariantTypes.NONE))
                    .as("carrier round trip sample " + sample + " of " + type.name())
                    .isEqualTo(carrier);
        }
    }

    @Test
    @DisplayName("strings are ordered by code point, and every compared unit is a step")
    void comparesStrings() {
        final ExecutionContext context = context(100L, 0L);

        assertThat(Values.compare(context, XiniType.STRING, "abc", "abd")).isEqualTo(-1);
        assertThat(context.stepsUsed()).isEqualTo(3L);
        assertThat(Values.compare(context, XiniType.STRING, "ab", "a")).isEqualTo(1);
        assertThat(Values.compare(context, XiniType.STRING, "ab", "ab")).isZero();
        // U+FFFD is less than U+10000, although its UTF-16 unit is greater
        assertThat(Values.compare(context, XiniType.STRING, "\uFFFD", "\uD800\uDC00")).isEqualTo(-1);
        assertThatExceptionOfType(StepLimitExceeded.class).isThrownBy(() ->
                Values.compare(context(2L, 0L), XiniType.STRING, "abc", "abd"));
    }

    @Test
    @DisplayName("numbers, dates and times are ordered by value without a step")
    void comparesOtherObjects() {
        final ExecutionContext context = context(0L, 0L);
        final List<List<Object>> ordered = List.of(
                List.of(XiniType.BIGINT, new XiniValue.Int(new BigInteger("-1"), XiniType.BIGINT, false, null),
                        new XiniValue.Int(new BigInteger("99999999999999999999"), XiniType.BIGINT, false, null)),
                List.of(XiniType.DECIMAL, new XiniValue.Decimal(new BigDecimal("0.10"), null),
                        new XiniValue.Decimal(new BigDecimal("0.2"), null)),
                List.of(XiniType.DATE, new XiniValue.Temporal(LocalDate.parse("2025-12-31"), XiniType.DATE, null),
                        new XiniValue.Temporal(LocalDate.parse("2026-03-01"), XiniType.DATE, null)),
                List.of(XiniType.TIME, new XiniValue.Temporal(LocalTime.parse("09:59"), XiniType.TIME, null),
                        new XiniValue.Temporal(LocalTime.parse("10:00"), XiniType.TIME, null)),
                List.of(XiniType.DATETIME,
                        new XiniValue.Temporal(LocalDateTime.parse("2025-12-31T23:59"), XiniType.DATETIME, null),
                        new XiniValue.Temporal(LocalDateTime.parse("2026-01-01T00:00"), XiniType.DATETIME, null)),
                // the first is the earlier instant, although its local time is later
                List.of(XiniType.OFFSET_DATETIME, new XiniValue.Temporal(
                                OffsetDateTime.parse("2026-01-01T01:00+02:00"), XiniType.OFFSET_DATETIME, null),
                        new XiniValue.Temporal(
                                OffsetDateTime.parse("2026-01-01T00:00Z"), XiniType.OFFSET_DATETIME, null)),
                // one instant, ordered by the local time
                List.of(XiniType.OFFSET_DATETIME, new XiniValue.Temporal(
                                OffsetDateTime.parse("2026-01-01T00:00Z"), XiniType.OFFSET_DATETIME, null),
                        new XiniValue.Temporal(
                                OffsetDateTime.parse("2026-01-01T02:00+02:00"), XiniType.OFFSET_DATETIME, null)));

        for (final List<Object> row : ordered) {
            final XiniType type = (XiniType) row.get(0);
            assertThat(Values.compare(context, type, row.get(1), row.get(2))).as(type.name()).isEqualTo(-1);
            assertThat(Values.compare(context, type, row.get(2), row.get(1))).as(type.name()).isEqualTo(1);
            assertThat(Values.compare(context, type, row.get(1), row.get(1))).as(type.name()).isZero();
        }
        assertThat(Values.compare(context, XiniType.DECIMAL, new XiniValue.Decimal(new BigDecimal("1.0"), null),
                new XiniValue.Decimal(new BigDecimal("1.00"), null))).isZero();
    }

    @Test
    @DisplayName("a value of another type and a type without an order are refused")
    void refusesUnorderedValues() {
        final ExecutionContext context = context(10L, 0L);
        final XiniValue date = new XiniValue.Temporal(LocalDate.parse("2026-03-01"), XiniType.DATE, null);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        Values.compare(context, XiniType.STRING, "a", 1L)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        Values.compare(context, XiniType.BIGINT, 1L, 2L)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        Values.compare(context, XiniType.PERIOD, date, date)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        Values.compare(context, XiniType.TIME, date, date)));
    }

    /**
     * Generates one key-storable type with bounded composite depth.
     *
     * @param random seeded random source
     * @param depth remaining composite levels
     * @param quantity shared nominal quantity type
     * @return generated type
     */
    @NotNull
    private static XiniType randomType(@NotNull final Random random, final int depth,
                                       @NotNull final XiniType quantity) {
        final int alternatives = depth == 0 ? 10 : 12;
        return switch (random.nextInt(alternatives)) {
            case 0 -> XiniType.INT;
            case 1 -> IntegerKind.U64.type();
            case 2 -> XiniType.DOUBLE;
            case 3 -> XiniType.FLOAT;
            case 4 -> XiniType.BOOLEAN;
            case 5 -> XiniType.CHAR;
            case 6 -> XiniType.STRING;
            case 7 -> XiniType.DURATION;
            case 8 -> XiniType.SIZE;
            case 9 -> quantity;
            case 10 -> XiniType.listOf(randomType(random, depth - 1, quantity));
            default -> XiniType.mapOf(randomType(random, depth - 1, quantity));
        };
    }

    /**
     * Generates a source-free model value of one generated type.
     *
     * @param random seeded random source
     * @param type exact model type
     * @return generated source-free value
     */
    @NotNull
    private static XiniValue randomValue(@NotNull final Random random, @NotNull final XiniType type) {
        final IntegerKind integerKind = IntegerKind.of(type);
        if (integerKind != null) {
            final long carrier = integerKind.canonical(random.nextLong());
            return new XiniValue.Int(integerKind.toBigInteger(carrier), type, false, null);
        }
        final FloatKind floatKind = FloatKind.of(type);
        if (floatKind == FloatKind.F32) {
            final double value = (double) Float.intBitsToFloat(random.nextInt());
            return new XiniValue.Real(value, type, false, null);
        }
        if (floatKind == FloatKind.F64) {
            final double value = Double.longBitsToDouble(random.nextLong());
            return new XiniValue.Real(value, type, false, null);
        }
        if (XiniType.BOOLEAN.equals(type)) {
            return XiniValue.of(random.nextBoolean());
        }
        if (XiniType.CHAR.equals(type)) {
            return XiniValue.ofChar(randomCodePoint(random));
        }
        if (XiniType.STRING.equals(type)) {
            return XiniValue.of(randomText(random));
        }
        if (XiniType.DURATION.equals(type)) {
            return XiniValue.of(Duration.ofNanos(random.nextLong()));
        }
        if (XiniType.SIZE.equals(type)) {
            return XiniValue.ofSize(random.nextLong() & Long.MAX_VALUE);
        }
        if (type.kind() == XiniValueKind.QUANTITY) {
            final long count = random.nextInt(65_536);
            return XiniValue.of(XiniQuantity.of(type, BigInteger.valueOf(count)));
        }
        if (type.kind() == XiniValueKind.LIST) {
            final XiniType elementType = type.elementType();
            final List<XiniValue> elements = new ArrayList<>();
            final int size = random.nextInt(4);
            for (int index = 0; index < size; index++) {
                elements.add(randomValue(random, elementType));
            }
            return new XiniValue.ListValue(elements, type, null);
        }
        if (type.kind() == XiniValueKind.MAP) {
            final XiniType valueType = type.valueType();
            final Map<String, XiniValue> entries = new LinkedHashMap<>();
            final int size = random.nextInt(4);
            for (int index = 0; index < size; index++) {
                entries.put("k" + index + '_' + randomText(random), randomValue(random, valueType));
            }
            return new XiniValue.MapValue(entries, type, null);
        }
        throw new AssertionError("unsupported generated type " + type.name());
    }

    /**
     * Generates valid text containing basic and supplementary scalar values.
     *
     * @param random seeded random source
     * @return generated text without unpaired surrogates
     */
    @NotNull
    private static String randomText(@NotNull final Random random) {
        final StringBuilder result = new StringBuilder();
        final int length = random.nextInt(9);
        for (int index = 0; index < length; index++) {
            result.appendCodePoint(randomCodePoint(random));
        }
        return result.toString();
    }

    /**
     * Generates one Unicode scalar value, including supplementary values.
     *
     * @param random seeded random source
     * @return valid code point outside the surrogate range
     */
    private static int randomCodePoint(@NotNull final Random random) {
        return switch (random.nextInt(5)) {
            case 0 -> random.nextInt(0x80);
            case 1 -> 0x80 + random.nextInt(0xD800 - 0x80);
            case 2 -> 0xE000 + random.nextInt(0x10000 - 0xE000);
            default -> 0x10000 + random.nextInt(Character.MAX_CODE_POINT - 0x10000 + 1);
        };
    }

    /**
     * Counts Java equality calls without changing its stable value semantics.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingScalar {

        /**
         * Number of invocations received by this left-side scalar.
         */
        private int comparisons;

        /**
         * Compares this scalar with another counting scalar.
         *
         * @param other object to compare
         * @return whether the object is a counting scalar
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            this.comparisons++;
            return other instanceof CountingScalar;
        }

        /**
         * Returns a stable shared hash code for equal counting scalars.
         *
         * @return zero
         */
        @Override
        public int hashCode() {
            return 0;
        }

        /**
         * Returns the number of received equality invocations.
         *
         * @return equality invocation count
         */
        private int comparisons() {
            return this.comparisons;
        }
    }

    /**
     * Creates a context with explicit step and allocation limits.
     *
     * @param steps work-step limit
     * @param allocation allocation-unit limit
     * @return fresh context
     */
    @NotNull
    private static ExecutionContext context(final long steps, final long allocation) {
        return ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(steps).withMaxAllocationUnits(allocation))
                .build();
    }
}
