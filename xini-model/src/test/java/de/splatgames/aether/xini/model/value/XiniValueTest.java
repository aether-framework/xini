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
import com.sun.management.ThreadMXBean;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.Year;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies scalar and composite value contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniValueTest {

    @Test
    @DisplayName("integer factories choose their exact default type and Java carrier")
    void integerFactoriesAndCarriers() {
        assertAll(
                () -> assertThat(XiniValue.of('x')).isEqualTo(XiniValue.of(120)),
                () -> assertThat(XiniValue.of(5).type()).isSameAs(XiniType.INT),
                () -> assertThat(XiniValue.of(5L).type()).isSameAs(XiniType.LONG),
                () -> assertThat(XiniValue.of(BigInteger.TEN).type()).isSameAs(XiniType.BIGINT),
                () -> assertThat(new XiniValue.Int(BigInteger.valueOf(65535), XiniType.sized(16, false), false, null)
                        .toJava()).isInstanceOf(Integer.class),
                () -> assertThat(new XiniValue.Int(new BigInteger("4294967295"), XiniType.sized(32, false), false,
                        null).toJava()).isInstanceOf(Long.class),
                () -> assertThat(new XiniValue.Int(BigInteger.ONE, XiniType.sized(64, false), false, null).toJava())
                        .isInstanceOf(BigInteger.class),
                () -> assertThatThrownBy(() -> new XiniValue.Int(BigInteger.valueOf(256),
                        XiniType.sized(8, false), false, null)).hasMessageContaining("out of range"),
                () -> assertThatThrownBy(() -> new XiniValue.Int(BigInteger.ONE, XiniType.STRING, false, null))
                        .hasMessageContaining("integer value needs"),
                () -> assertThatThrownBy(() -> new XiniValue.Int(BigInteger.ONE, XiniType.INT.optional(), false, null))
                        .hasMessageContaining("integer value needs"));
    }

    @Test
    @DisplayName("character factory accepts one Unicode scalar and string factory rejects malformed text")
    void characterAndTextRules() {
        final XiniValue.Text smile = XiniValue.ofChar(0x1F600);
        assertAll(
                () -> assertThat(XiniValue.ofChar('x').type()).isSameAs(XiniType.CHAR),
                () -> assertThat(smile.value()).hasSize(2),
                () -> assertThat(smile.value().codePointCount(0, smile.value().length())).isEqualTo(1),
                () -> assertThatThrownBy(() -> XiniValue.ofChar(0xD800)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniValue.ofChar(0x110000)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniValue.of("\uD800")).hasMessageContaining("unpaired surrogate"),
                () -> assertThatThrownBy(() -> new XiniValue.Text("ab", XiniType.CHAR, null))
                        .hasMessage("char needs exactly one character"),
                () -> assertThatThrownBy(() -> new XiniValue.Text("", XiniType.CHAR, null))
                        .hasMessage("char needs exactly one character"));
    }

    @Test
    @DisplayName("source spelling participates in equality while text values expose decoded content")
    void retainsSourceText() {
        final XiniValue.Int decimal = new XiniValue.Int(BigInteger.valueOf(8080), XiniType.INT, true, "8080");
        final XiniValue.Int hex = new XiniValue.Int(BigInteger.valueOf(8080), XiniType.INT, true, "0x1F90");
        final XiniValue.Text text = new XiniValue.Text("a\tb", XiniType.STRING, "\"a\\tb\"");
        assertAll(
                () -> assertThat(decimal).isNotEqualTo(hex),
                () -> assertThat(decimal.text()).isEqualTo("8080"),
                () -> assertThat(hex.text()).isEqualTo("0x1F90"),
                () -> assertThat(text.text()).isEqualTo("a\tb"),
                () -> assertThat(text.sourceText()).isEqualTo("\"a\\tb\""));
    }

    @Test
    @DisplayName("every scalar source spelling and Java carrier are retained by its value kind")
    void scalarSourcesAndCarriers() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.INT,
                List.of(de.splatgames.aether.xini.model.type.XiniUnit.of("t", 1)));
        assertAll(
                () -> assertThat(new XiniValue.Bool(true, "true").text()).isEqualTo("true"),
                () -> assertThat(new XiniValue.Int(BigInteger.ONE, XiniType.INT, true, "1").isAdaptable()).isTrue(),
                () -> assertThat(XiniValue.of(1).isAdaptable()).isFalse(),
                () -> assertThat(XiniValue.of(true).isAdaptable()).isFalse(),
                () -> assertThat(XiniValue.of("text").isAdaptable()).isFalse(),
                () -> assertThat(new XiniValue.Decimal(BigDecimal.TEN, null).toJava()).isInstanceOf(BigDecimal.class),
                () -> assertThat(XiniValue.of(Duration.ZERO).toJava()).isInstanceOf(Duration.class),
                () -> assertThat(XiniValue.of(Period.ZERO).toJava()).isInstanceOf(Period.class),
                () -> assertThat(XiniValue.ofSize(1).toJava()).isInstanceOf(Long.class),
                () -> assertThat(XiniValue.of(LocalDate.of(2026, 1, 1)).toJava()).isInstanceOf(LocalDate.class),
                () -> assertThat(new XiniValue.Quantity(XiniQuantity.of(ticks, 1), "1t").type()).isEqualTo(ticks),
                () -> assertThat(new XiniValue.Quantity(XiniQuantity.of(ticks, 1), "1t").text()).isEqualTo("1t"),
                () -> assertThat(new XiniValue.Quantity(XiniQuantity.of(ticks, 1), null).text()).isEqualTo("1t"),
                () -> assertThat(new XiniValue.Quantity(XiniQuantity.of(ticks, 1), null).toJava())
                        .isInstanceOf(XiniQuantity.class));
    }

    @Test
    @DisplayName("floating values enforce their width and retain Java equality semantics")
    void floatingValues() {
        assertAll(
                () -> assertThatThrownBy(() -> new XiniValue.Real(0.1, XiniType.FLOAT, false, null))
                        .hasMessageContaining("not exactly representable"),
                () -> assertThat(XiniValue.of(0.1F).text()).isEqualTo("0.1"),
                () -> assertThat(XiniValue.of(Double.NaN)).isEqualTo(XiniValue.of(Double.NaN)),
                () -> assertThat(XiniValue.of(0.0)).isNotEqualTo(XiniValue.of(-0.0)),
                () -> assertThat(XiniValue.of(Double.POSITIVE_INFINITY).text()).isEqualTo("Infinity"),
                () -> assertThat(XiniValue.of(1.0E10).text()).isEqualTo("1.0E10"));
    }

    @Test
    @DisplayName("decimal scale remains significant")
    void decimalScaleIsSignificant() {
        final XiniValue.Decimal scaled = XiniValue.of(new BigDecimal("19.90"));
        assertAll(
                () -> assertThat(scaled.text()).isEqualTo("19.90"),
                () -> assertThat(scaled).isNotEqualTo(XiniValue.of(new BigDecimal("19.9"))));
    }

    @Test
    @DisplayName("duration size and period values print canonical exact units")
    void unitScalars() {
        assertAll(
                () -> assertThat(XiniValue.of(Duration.ofMinutes(90)).text()).isEqualTo("90min"),
                () -> assertThat(XiniValue.of(Duration.ofSeconds(-300)).text()).isEqualTo("-5min"),
                () -> assertThat(XiniValue.of(Duration.ZERO).text()).isEqualTo("0ns"),
                () -> assertThat(XiniValue.of(Duration.ofMillis(1500)).text()).isEqualTo("1500ms"),
                () -> assertThat(XiniValue.of(Duration.ofNanos(Long.MIN_VALUE)).text())
                        .isEqualTo("-9223372036854775808ns"),
                () -> assertThatThrownBy(() -> XiniValue.of(Duration.ofSeconds(Long.MAX_VALUE)))
                        .hasMessageContaining("out of signed 64-bit"),
                () -> assertThat(XiniValue.ofSize(1024).text()).isEqualTo("1KiB"),
                () -> assertThat(XiniValue.ofSize(1000).text()).isEqualTo("1kB"),
                () -> assertThat(XiniValue.ofSize(1536).text()).isEqualTo("1536B"),
                () -> assertThatThrownBy(() -> new XiniValue.Size(BigInteger.TWO.pow(63), null))
                        .hasMessageContaining("out of range for size"),
                () -> assertThat(new XiniValue.Size(BigInteger.valueOf(1_000).shiftLeft(20), "1000MiB").text())
                        .isEqualTo("1000MiB"),
                () -> assertThat(XiniValue.ofSize(0).text()).isEqualTo("0B"),
                () -> assertThatThrownBy(() -> XiniValue.ofSize(-1)).hasMessageContaining("out of range"),
                () -> assertThat(XiniValue.of(Period.of(1, 2, 3)).text()).isEqualTo("P1Y2M3D"),
                () -> assertThat(XiniValue.of(Period.ofDays(-1)).text()).isEqualTo("-P1D"),
                () -> assertThat(XiniValue.of(Period.ofWeeks(2)).text()).isEqualTo("P14D"),
                () -> assertThat(XiniValue.of(Period.ZERO).text()).isEqualTo("P0D"),
                () -> assertThat(XiniValue.of(Period.ofDays(Integer.MIN_VALUE)).text()).isEqualTo("-P2147483648D"),
                () -> assertThatThrownBy(() -> XiniValue.of(Period.of(1, -2, 0)))
                        .hasMessage("period components must have one sign"));
    }

    @Test
    @DisplayName("temporal values accept only grammar-representable carriers and fields")
    void temporalRules() {
        assertAll(
                () -> assertThat(XiniValue.of(LocalTime.of(12, 30)).text()).isEqualTo("12:30"),
                () -> assertThatThrownBy(() -> XiniValue.of(LocalDate.of(12345, 1, 1)))
                        .hasMessageContaining("0000 through 9999"),
                () -> assertThatThrownBy(() -> XiniValue.of(LocalDate.of(-1, 1, 1)))
                        .hasMessageContaining("0000 through 9999"),
                () -> assertThatThrownBy(() -> XiniValue.of(ZonedDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC)))
                        .hasMessageContaining("unsupported temporal carrier"),
                () -> assertThatThrownBy(() -> XiniValue.of(Year.of(2026)))
                        .hasMessageContaining("unsupported temporal carrier"),
                () -> assertThatThrownBy(() -> XiniValue.of(OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0,
                        ZoneOffset.ofHoursMinutesSeconds(1, 2, 3)))).hasMessageContaining("whole minutes"),
                () -> assertThatThrownBy(() -> XiniValue.of(Instant.EPOCH))
                        .hasMessageContaining("unsupported temporal carrier"),
                () -> assertThatThrownBy(() -> new XiniValue.Temporal(LocalDate.of(2026, 1, 1),
                        XiniType.TIME, null)).hasMessageContaining("does not match"));
    }

    @Test
    @DisplayName("list factories infer homogeneous types copy input and quote canonical text")
    void listValues() {
        final ArrayList<XiniValue> input = new ArrayList<>(List.of(XiniValue.of(1), XiniValue.of(2)));
        final XiniValue.ListValue list = XiniValue.of(input);
        input.add(XiniValue.of(3));
        assertAll(
                () -> assertThat(list.elements()).hasSize(2).isUnmodifiable(),
                () -> assertThat(list.type().name()).isEqualTo("List<int>"),
                () -> assertThat(list.text()).isEqualTo("[1, 2]"),
                () -> assertThat(list.hashCode()).isNotEqualTo(XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(3)))
                        .hashCode()),
                () -> assertThat(XiniValue.of(List.of(XiniValue.of("a\"b"), XiniValue.of("c"))).text())
                        .isEqualTo("[\"a\\\"b\", \"c\"]"),
                () -> assertThat(XiniValue.of(List.of()).type().name()).isEqualTo("List<string>"),
                () -> assertThat(XiniValue.of(new LinkedList<>(List.of(XiniValue.of(1), XiniValue.of(2)))).text())
                        .isEqualTo("[1, 2]"),
                () -> assertThatThrownBy(() -> XiniValue.of(List.of(XiniValue.of(1), XiniValue.of("a"))))
                        .hasMessage("element 1 has the type string, expected int"),
                () -> assertThatThrownBy(() -> XiniValue.of(List.of(XiniValue.secret(XiniValue.of(1)))))
                        .hasMessageContaining("cannot be a script or secret"),
                () -> assertThatThrownBy(() -> XiniValue.of(List.of(new XiniValue.Script(
                        ScriptText.of("value", "file.xini", 1, 1)))))
                        .hasMessageContaining("cannot be a script or secret"),
                () -> assertThat(new XiniValue.ListValue(List.of(), XiniType.listOf(XiniType.INT), null).type())
                        .isEqualTo(XiniType.listOf(XiniType.INT)),
                () -> assertThat(new XiniValue.ListValue(List.of(new XiniValue.Int(BigInteger.valueOf(16), XiniType.INT,
                        true, "0x10"), new XiniValue.Int(BigInteger.valueOf(1_000), XiniType.INT, true, "1_000")),
                        XiniType.listOf(XiniType.INT), null).text()).isEqualTo("[0x10, 1_000]"),
                () -> assertThat(new XiniValue.ListValue(List.of(new XiniValue.Text("C:\\new", XiniType.STRING,
                        "'C:\\new'")), XiniType.listOf(XiniType.STRING), null).text())
                        .isEqualTo("[\"C:\\\\new\"]"),
                () -> assertThat(new XiniValue.ListValue(List.of(new XiniValue.Typed(XiniType.named("PathText"), "a/b",
                        "'a/b'")), XiniType.listOf(XiniType.named("PathText")), null).text()).isEqualTo("[\"a/b\"]"),
                () -> assertThat(new XiniValue.ListValue(List.of(new XiniValue.Text("alpha", XiniType.STRING, "alpha")),
                        XiniType.listOf(XiniType.STRING), null).text()).isEqualTo("[\"alpha\"]"));
    }

    @Test
    @DisplayName("map values preserve order in equality text and Java conversion")
    void mapValues() {
        final LinkedHashMap<String, XiniValue> firstEntries = new LinkedHashMap<>();
        firstEntries.put("a", XiniValue.of(1));
        firstEntries.put("app.name", XiniValue.of(2));
        final LinkedHashMap<String, XiniValue> reversedEntries = new LinkedHashMap<>();
        reversedEntries.put("app.name", XiniValue.of(2));
        reversedEntries.put("a", XiniValue.of(1));
        final XiniValue.MapValue first = XiniValue.of(firstEntries);
        final XiniValue.MapValue reversed = XiniValue.of(reversedEntries);
        assertAll(
                () -> assertThat(first.entries().keySet()).containsExactly("a", "app.name"),
                () -> assertThat(first.text()).isEqualTo("{ a = 1, \"app.name\" = 2 }"),
                () -> assertThat(first).isNotEqualTo(reversed),
                () -> assertThat(first.hashCode()).isNotEqualTo(reversed.hashCode()),
                () -> assertThat(((Map<?, ?>) first.toJava()).keySet().stream().map(Object::toString).toList())
                        .containsExactly("a", "app.name"),
                () -> assertThat(XiniValue.of(Map.of("", XiniValue.of(1))).text()).isEqualTo("{ \"\" = 1 }"),
                () -> assertThat(XiniValue.of(Map.of("é", XiniValue.of(1))).text()).isEqualTo("{ \"é\" = 1 }"),
                () -> assertThatThrownBy(() -> XiniValue.of(Map.of("\uD800", XiniValue.of(1))))
                        .hasMessageContaining("unpaired surrogate"),
                () -> assertThatThrownBy(() -> new XiniValue.MapValue(Map.of("x", XiniValue.of(1)),
                        XiniType.mapOf(XiniType.STRING), null))
                        .hasMessage("value of key 0 has the type int, expected string"));
    }

    @Test
    @DisplayName("composite walks remain iterative at the nesting ceiling")
    void compositeWalksAreIterative() {
        ProcessorTime.within(Duration.ofSeconds(10), 256 * 1_024L, () -> {
            final XiniValue[] left = {XiniValue.of(1)};
            final XiniValue[] right = {XiniValue.of(1)};
            for (int depth = 0; depth < 512; depth++) {
                left[0] = new XiniValue.ListValue(List.of(left[0]), XiniType.listOf(left[0].type()), null);
                right[0] = new XiniValue.ListValue(List.of(right[0]), XiniType.listOf(right[0].type()), null);
            }
            assertThat(left[0]).isEqualTo(right[0]).hasSameHashCodeAs(right[0]);
            assertThat(left[0].text()).startsWith("[[[").endsWith("]]]");
            assertThat(left[0].toJava()).isInstanceOf(List.class);
            assertThat(left[0].toString()).startsWith("[[[").endsWith("...").hasSizeLessThanOrEqualTo(259);
            final XiniValue ceiling = left[0];
            assertThatThrownBy(() -> new XiniValue.ListValue(List.of(ceiling),
                    XiniType.listOf(ceiling.type()), null)).isInstanceOf(IllegalArgumentException.class);
        });
    }

    @Test
    @DisplayName("composites accept repeated children beyond one million expanded nodes")
    void repeatedCompositeChildrenHaveNoArtificialNodeLimit() {
        final XiniValue[] current = {XiniValue.of(1)};
        for (int depth = 0; depth < 18; depth++) {
            current[0] = new XiniValue.ListValue(List.of(current[0], current[0]),
                    XiniType.listOf(current[0].type()), null);
        }
        final XiniValue largest = current[0];
        final XiniValue.ListValue list = new XiniValue.ListValue(List.of(largest, largest),
                XiniType.listOf(largest.type()), null);
        final XiniValue.MapValue map = new XiniValue.MapValue(Map.of("a", largest, "b", largest),
                XiniType.mapOf(largest.type()), null);
        final XiniValue.Struct struct = new XiniValue.Struct(XiniType.named("Pair"), "Pair",
                List.of(largest, largest));
        assertAll(
                () -> assertThat(list.elements()).containsExactly(largest, largest),
                () -> assertThat(map.entries()).containsEntry("a", largest).containsEntry("b", largest),
                () -> assertThat(struct.fields()).containsExactly(largest, largest));
    }

    @Test
    @DisplayName("struct chains and composites containing them enforce the value depth")
    void compositeDepthChecksReachEveryConstructor() {
        final XiniValue[] current = {XiniValue.of(1)};
        for (int depth = 0; depth < XiniValue.MAX_DEPTH; depth++) {
            current[0] = new XiniValue.Struct(XiniType.named("T"), "T", List.of(current[0]));
        }
        final XiniValue ceiling = current[0];
        assertAll(
                () -> assertThatThrownBy(() -> new XiniValue.Struct(XiniType.named("T"), "T", List.of(ceiling)))
                        .hasMessage("a value nests at most 512 levels"),
                () -> assertThatThrownBy(() -> new XiniValue.ListValue(List.of(ceiling),
                        XiniType.listOf(XiniType.named("T")), null)).hasMessage("a value nests at most 512 levels"),
                () -> assertThatThrownBy(() -> new XiniValue.MapValue(Map.of("x", ceiling),
                        XiniType.mapOf(XiniType.named("T")), null)).hasMessage("a value nests at most 512 levels"));
    }

    @Test
    @DisplayName("struct typed and script carriers keep their special views")
    void specialCarriers() {
        final XiniValue.Struct struct = new XiniValue.Struct(XiniType.named("Point"), "Point",
                List.of(XiniValue.of(1), XiniValue.of(2)));
        final XiniValue.Typed typed = new XiniValue.Typed(XiniType.named("Token"), "abc", null);
        final XiniValue.Script script = new XiniValue.Script(ScriptText.of("private expression", "app.xini", 1, 1));
        assertAll(
                () -> assertThat(struct.kind()).isEqualTo(XiniValueKind.STRUCT),
                () -> assertThat(struct.text()).isEqualTo("Point(1, 2)"),
                () -> assertThat(struct.toJava()).isSameAs(struct),
                () -> assertThat(typed.text()).isEqualTo("abc"),
                () -> assertThat(typed.toJava()).isSameAs(typed),
                () -> assertThat(script.type()).isSameAs(XiniType.STRING),
                () -> assertThat(script.text()).isEqualTo("private expression"),
                () -> assertThat(script.toString()).doesNotContain("private expression"),
                () -> assertThat(new XiniValue.Struct(XiniType.named("Empty"), "Empty", List.of()).text())
                        .isEqualTo("Empty"),
                () -> assertThatThrownBy(() -> new XiniValue.Struct(XiniType.PATH, "Path", List.of()))
                        .hasMessageContaining("named type"),
                () -> assertThatThrownBy(() -> new XiniValue.Struct(XiniType.URI, "Uri", List.of()))
                        .hasMessageContaining("named type"),
                () -> assertThatThrownBy(() -> new XiniValue.Struct(XiniType.named("Point").optional(), "Point",
                        List.of())).hasMessageContaining("named type"),
                () -> assertThatThrownBy(() -> new XiniValue.Struct(XiniType.quantity("Ticks", XiniType.INT,
                        List.of(de.splatgames.aether.xini.model.type.XiniUnit.of("t", 1))), "Ticks", List.of()))
                        .hasMessageContaining("named type"),
                () -> assertThatThrownBy(() -> new XiniValue.Struct(XiniType.named("Point"), "Point", List.of(script)))
                        .hasMessageContaining("cannot be a script or secret"),
                () -> assertThatThrownBy(() -> new XiniValue.Typed(XiniType.INT, "1", null))
                        .hasMessageContaining("typed value needs"),
                () -> assertThatThrownBy(() -> new XiniValue.Typed(XiniType.named("Token").optional(), "value", null))
                        .hasMessageContaining("typed value needs"));
    }

    @Test
    @DisplayName("public value factories and constructors reject null references")
    void rejectsNullReferences() {
        assertAll(
                () -> assertThatThrownBy(() -> XiniValue.of((BigInteger) null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniValue.of((BigDecimal) null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniValue.of((String) null)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniValue.of((Duration) null)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniValue.of((Period) null)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniValue.of((List<XiniValue>) null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniValue.of((Map<String, XiniValue>) null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniValue.secret(null)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> new XiniValue.Text(null, XiniType.STRING, null))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("all factories create values without source text and bounded descriptions")
    void factoryAndDescriptionDefaults() {
        final XiniValue.Text large = XiniValue.of("x".repeat(100_000));
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.INT,
                List.of(de.splatgames.aether.xini.model.type.XiniUnit.of("t", 1)));
        assertAll(
                () -> assertThat(List.of(XiniValue.of(true), XiniValue.of(1), XiniValue.of(1L),
                        XiniValue.of(BigInteger.ONE), XiniValue.of(1.0F), XiniValue.of(1.0),
                        XiniValue.of(BigDecimal.ONE), XiniValue.of("x"), XiniValue.ofChar('x'),
                        XiniValue.of(Duration.ZERO), XiniValue.of(Period.ZERO), XiniValue.ofSize(0),
                        XiniValue.of(LocalTime.NOON), XiniValue.of(XiniQuantity.of(ticks, 1)),
                        XiniValue.of(List.of(XiniValue.of(1))), XiniValue.of(Map.of("x", XiniValue.of(1)))))
                        .allSatisfy(value -> assertThat(value.sourceText()).isNull()),
                () -> assertThat(large.toString().length()).isEqualTo(259),
                () -> assertThat(large.toString()).startsWith("\"xxx").endsWith("x..."));
    }

    @Test
    @DisplayName("toString of a large value does work bounded by the shown length, not by the value")
    void toStringOfALargeValueDoesBoundedWork() {
        final String big = "x".repeat(10_000_000);
        final XiniValue element = XiniValue.of(1);
        final Map<String, XiniValue> entries = new LinkedHashMap<>();
        for (int index = 0; index < 500_000; index++) {
            entries.put("k" + index, element);
        }
        final List<XiniValue> values = List.of(
                XiniValue.of(big),
                new XiniValue.Typed(XiniType.named("T"), big, null),
                new XiniValue.Int(BigInteger.ONE, XiniType.INT, false, big),
                XiniValue.of(Collections.nCopies(1_000_000, element)),
                XiniValue.of(entries),
                XiniValue.of(Map.of(big, element)),
                new XiniValue.Struct(XiniType.named("T"), big, List.of()),
                new XiniValue.Struct(XiniType.named("T"), "V", Collections.nCopies(1_000_000, element)));
        final ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        // one first call, so that class loading is not counted
        assertThat(XiniValue.of(List.of(XiniValue.of(Map.of("a", element)))).toString()).isNotEmpty();
        for (final XiniValue value : values) {
            final long before = threads.getCurrentThreadAllocatedBytes();
            final String shown = value.toString();
            final long allocated = threads.getCurrentThreadAllocatedBytes() - before;
            assertThat(shown).hasSizeLessThanOrEqualTo(259).endsWith("...");
            assertThat(allocated).as("bytes allocated for %s", value.getClass().getSimpleName())
                    .isLessThan(100_000L);
        }
    }

    @Test
    @DisplayName("toString cuts a long literal between escapes, never inside one")
    void toStringNeverCutsInsideAnEscape() {
        for (int padding = 244; padding <= 258; padding++) {
            final String run = "x".repeat(padding);
            assertThat(XiniValue.of(run + "\u0001".repeat(10)).toString())
                    .as("padding %d", padding)
                    .matches("\"x+(\\\\u\\{1})*\\.\\.\\.");
            assertThat(XiniValue.of(run + "\n".repeat(10)).toString())
                    .as("padding %d", padding)
                    .matches("\"x+(\\\\n)*\\.\\.\\.");
        }
    }

    @Test
    @DisplayName("value exceptions and summaries abbreviate caller supplied text")
    void exceptionsAndSummariesAreBounded() {
        final String enormous = "x".repeat(5_000);
        assertAll(
                () -> assertThatThrownBy(() -> new XiniValue.Int(BigInteger.TEN.pow(5_000), XiniType.INT, false, null))
                        .hasMessageMatching(".{1,128}"),
                () -> assertThatThrownBy(() -> new XiniValue.Size(BigInteger.TEN.pow(5_000), null))
                        .hasMessageMatching(".{1,128}"),
                () -> assertThat(new XiniValue.Struct(XiniType.named("T"), enormous, List.of()).toString())
                        .hasSize(259),
                () -> assertThat(new XiniValue.Typed(XiniType.named(enormous), "x", null).toString())
                        .hasSizeLessThan(128));
    }

    @Test
    @DisplayName("toString shows the XINI literal of each value kind")
    void toStringShowsTheXiniLiteral() {
        final XiniValue.Script script = new XiniValue.Script(
                ScriptText.of(" self.twice(self.base) ", "a.xini", 6, 12));
        final XiniValue.Secret secret = XiniValue.secret(XiniValue.of("hunter2"));
        assertAll(
                () -> assertThat(XiniValue.of(50)).hasToString("50"),
                () -> assertThat(XiniValue.of(true)).hasToString("true"),
                () -> assertThat(XiniValue.of(1.5)).hasToString("1.5"),
                () -> assertThat(XiniValue.of("a")).hasToString("\"a\""),
                () -> assertThat(XiniValue.of("say \"hi\"\n")).hasToString("\"say \\\"hi\\\"\\n\""),
                () -> assertThat(XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2)))).hasToString("[1, 2]"),
                () -> assertThat(XiniValue.of(Map.of("a", XiniValue.of(1)))).hasToString("{ a = 1 }"),
                () -> assertThat(XiniValue.of(Duration.ofSeconds(5))).hasToString("5s"),
                () -> assertThat(XiniValue.ofSize(64L * 1024 * 1024)).hasToString("64MiB"),
                () -> assertThat(XiniValue.of(LocalDate.of(2026, 12, 17))).hasToString("2026-12-17"),
                () -> assertThat(new XiniValue.Int(BigInteger.valueOf(50), XiniType.INT, true, "0x32"))
                        .hasToString("0x32"),
                () -> assertThat(new XiniValue.Struct(XiniType.named("Point"), "Point",
                        List.of(XiniValue.of(1), XiniValue.of(2)))).hasToString("Point(1, 2)"),
                () -> assertThat(new XiniValue.Typed(XiniType.named("Token"), "abc", null)).hasToString("\"abc\""),
                () -> assertThat(secret).hasToString("***"),
                () -> assertThat(script).hasToString("${ <23 characters at a.xini:6:12> }"));
    }

    @Test
    @DisplayName("the sealed interface permits exactly the sixteen published carriers")
    void permitsExactlySixteenTypes() {
        assertThat(Arrays.stream(XiniValue.class.getPermittedSubclasses()).map(Class::getSimpleName).toList())
                .containsExactly("Bool", "Int", "Real", "Decimal", "Text", "DurationValue", "PeriodValue", "Size",
                        "Quantity", "Temporal", "ListValue", "MapValue", "Struct", "Typed", "Script", "Secret");
    }
}
