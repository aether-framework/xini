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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies flat encoding and model reconstruction across every value kind.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WireValueTest {

    /**
     * Pins the exact canonical JSON for an ordinary integer.
     */
    @Test
    void encodesIntegerWithLiteralJson() {
        final WireValue wire = WireValue.encode(XiniValue.of(8_080), QuantityCatalog.empty());

        assertThat(Json.write(XiniWire.VALUE.encode(wire))).isEqualTo("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"int\"}],\"nodes\":[{\"k\":\"int\",\"t\":0,"
                + "\"v\":\"8080\",\"adaptable\":false}]}");
        assertThat(wire.resolve(QuantityCatalog.empty())).isEqualTo(XiniValue.of(8_080));
    }

    /**
     * Preserves an adaptable integer and its original source spelling.
     */
    @Test
    void preservesIntegerSourceText() {
        final XiniValue value = new XiniValue.Int(BigInteger.valueOf(255),
                java.util.Objects.requireNonNull(XiniType.builtIn("u8"), "u8"), true, "0xFF");
        final String text = Json.write(XiniWire.VALUE.encode(WireValue.encode(value, QuantityCatalog.empty())));

        assertThat(text).contains("\"v\":\"255\",\"adaptable\":true,\"src\":\"0xFF\"");
    }

    /**
     * Round-trips scalar, collection, temporal, typed and structural carriers.
     */
    @Test
    void roundTripsEveryNonQuantityKind() {
        final Map<String, XiniValue> map = new LinkedHashMap<>();
        map.put("b", XiniValue.of(2));
        map.put("a", XiniValue.of(3));
        final XiniType named = XiniType.named("Colour");
        final List<XiniValue> values = List.of(
                XiniValue.of(true),
                XiniValue.of(BigInteger.ONE.shiftLeft(200)),
                new XiniValue.Real(Double.NaN, XiniType.DOUBLE, false, null),
                new XiniValue.Real(Double.POSITIVE_INFINITY, XiniType.DOUBLE, false, null),
                new XiniValue.Real(-0.0D, XiniType.DOUBLE, false, null),
                new XiniValue.Decimal(new BigDecimal(BigInteger.ONE, Integer.MIN_VALUE), null),
                XiniValue.of("\u0000"),
                XiniValue.of(Duration.ofSeconds(-5, 3)),
                XiniValue.of(Period.ofDays(Integer.MAX_VALUE)),
                new XiniValue.Size(BigInteger.valueOf(4_096), "4 KiB"),
                XiniValue.of(LocalDate.of(2024, 2, 29)),
                XiniValue.of(OffsetDateTime.parse("2024-01-01T00:00+01:00")),
                new XiniValue.ListValue(List.of(), XiniType.listOf(XiniType.INT.optional()), null),
                XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2))),
                XiniValue.of(map),
                new XiniValue.Struct(named, "Red", List.of(XiniValue.of(1))),
                new XiniValue.Typed(XiniType.PATH, "C:\\x", "\"C:\\\\x\""));

        for (final XiniValue value : values) {
            final WireValue wire = WireValue.encode(value, QuantityCatalog.empty());
            final WireValue decoded = XiniWire.VALUE.decode(Json.parse(Json.write(XiniWire.VALUE.encode(wire))));
            assertThat(decoded.resolve(QuantityCatalog.empty())).as(value.getClass().getSimpleName()).isEqualTo(value);
        }
    }

    /**
     * Round-trips a one-mebibyte text payload through the bounded flat representation.
     */
    @Test
    void roundTripsOneMiBText() {
        final XiniValue expected = XiniValue.of("x".repeat(1_048_576));
        final WireValue encoded = WireValue.encode(expected, QuantityCatalog.empty());
        final String text = Json.write(XiniWire.VALUE.encode(encoded));

        assertThat(XiniWire.VALUE.decode(Json.parse(text)).resolve(QuantityCatalog.empty())).isEqualTo(expected);
    }

    /**
     * Tags and resolves a quantity through its exact declaring file.
     */
    @Test
    void roundTripsQuantityIdentity() {
        final ResourceId resource = ResourceId.parse("mem:/units.xini");
        final XiniType type = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        final QuantityCatalog catalog = QuantityCatalog.of(List.of(QuantityTypes.of(resource,
                List.of(declaration(resource, type)))));
        final XiniValue value = XiniValue.of(XiniQuantity.of(type, 1_800));
        final String text = Json.write(XiniWire.VALUE.encode(WireValue.encode(value, catalog)));

        assertThat(text).contains("\"k\":\"quantity\",\"name\":\"Ticks\",\"file\":\"mem:/units.xini\"");
        assertThat(XiniWire.VALUE.decode(Json.parse(text)).resolve(catalog)).isEqualTo(value);
        assertThatIllegalArgumentException().isThrownBy(() -> WireValue.encode(value, QuantityCatalog.empty()))
                .withMessage("a quantity type is not declared by any file of the load");
        final String tooWide = BigInteger.ONE.shiftLeft(70).toString();
        final WireValue invalid = XiniWire.VALUE.decode(Json.parse("{\"secret\":false,\"types\":[{"
                + "\"k\":\"quantity\",\"name\":\"Ticks\",\"file\":\"mem:/units.xini\"}],\"nodes\":[{"
                + "\"k\":\"quantity\",\"t\":0,\"count\":\"" + tooWide + "\"}]}"));

        assertThatExceptionOfType(de.splatgames.aether.nodes.json.codec.JsonDecodeException.class)
                .isThrownBy(() -> invalid.resolve(catalog))
                .satisfies(failure -> assertThat(failure.reason())
                        .isEqualTo("the node does not form a valid quantity value").doesNotContain(tooWide));
    }

    /**
     * Keeps legal model depth below the host transport JSON-depth limit.
     */
    @Test
    void flatEncodingCrossesHostDepthLimit() {
        XiniValue value = XiniValue.of(1);
        for (int depth = 1; depth < XiniValue.MAX_DEPTH; depth++) {
            value = XiniValue.of(List.of(value));
        }
        final XiniValue expected = value;
        final WireValue wire = WireValue.encode(expected, QuantityCatalog.empty());
        final String text = Json.write(XiniWire.VALUE.encode(wire));

        assertThat(Json.read(text, IsolationProtocol.HOST_JSON_LIMITS).isSuccess()).isTrue();
        assertThat(XiniWire.VALUE.decode(Json.parse(text)).resolve(QuantityCatalog.empty())).isEqualTo(expected);
    }

    /**
     * Preserves optional wrappers without charging them as collection nesting levels.
     */
    @Test
    void resolvesDeepListsWithOptionalElements() {
        XiniType type = XiniType.INT;
        for (int depth = 0; depth < 400; depth++) {
            type = XiniType.listOf(type.optional());
        }
        final XiniValue expected = new XiniValue.ListValue(List.of(), type, null);
        final WireValue encoded = WireValue.encode(expected, QuantityCatalog.empty());

        assertThat(XiniWire.VALUE.decode(XiniWire.VALUE.encode(encoded)).resolve(QuantityCatalog.empty()))
                .isEqualTo(expected);
    }

    /**
     * Charges shared Java children by expanded occurrence count and checks the limit before append.
     */
    @Test
    void chargesExpandedTreeRatherThanObjectIdentity() {
        XiniValue value = XiniValue.of(List.of(XiniValue.of(1)));
        for (int level = 0; level < 2; level++) {
            value = XiniValue.of(List.of(value, value));
        }
        final XiniValue elevenNodes = value;
        final XiniValue twentyThreeNodes = XiniValue.of(List.of(value, value));

        assertThat(new ValueEncoder(QuantityCatalog.empty(), 11).encode(elevenNodes).nodeCount()).isEqualTo(11);
        assertThatIllegalArgumentException().isThrownBy(
                        () -> new ValueEncoder(QuantityCatalog.empty(), 11).encode(twentyThreeNodes))
                .withMessage("the value has more than 11 nodes");
    }

    /**
     * Carries a root secret unmasked only inside the payload and keeps all ordinary views payload-free.
     */
    @Test
    void transportsSecretPayloadWithSafeViewsAndHash() {
        final WireValue first = WireValue.encode(XiniValue.secret(XiniValue.of("S3CR3T")), QuantityCatalog.empty());
        final WireValue second = WireValue.encode(XiniValue.secret(XiniValue.of("D1FF3R3")), QuantityCatalog.empty());
        final String text = Json.write(XiniWire.VALUE.encode(first));

        assertThat(text).contains("\"secret\":true").contains("S3CR3T");
        assertThat(first.toString()).isEqualTo("WireValue[nodes=1, secret=true]").doesNotContain("S3CR3T");
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
        assertThat(first.resolve(QuantityCatalog.empty())).isInstanceOf(XiniValue.Secret.class);
    }

    /**
     * Hashes revealed payloads structurally and distinguishes equal-shape values.
     */
    @Test
    void hashesRevealedPayloadsDeterministicallyAndApart() {
        final WireValue first = WireValue.encode(XiniValue.of(1), QuantityCatalog.empty());
        final WireValue second = WireValue.encode(XiniValue.of(2), QuantityCatalog.empty());

        assertThat(first.hashCode()).isEqualTo(first.json().hashCode()).isNotEqualTo(second.hashCode());
    }

    /**
     * Rejects script values and overlong numeric and source spellings without echoing them.
     */
    @Test
    void rejectsNonTransferableValues() {
        final XiniValue.Script script = new XiniValue.Script(
                de.splatgames.aether.xini.model.value.ScriptText.of("1 + 2", "test.xini", 1, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> WireValue.encode(script, QuantityCatalog.empty()))
                .withMessage("a script value cannot cross the isolation boundary");
        final XiniValue.Int huge = new XiniValue.Int(BigInteger.TEN.pow(4_098), XiniType.BIGINT, false, null);
        assertThatIllegalArgumentException().isThrownBy(() -> WireValue.encode(huge, QuantityCatalog.empty()))
                .withMessage("the integer has more than 4096 digits");
        final XiniValue.Int sourced = new XiniValue.Int(BigInteger.ONE, XiniType.INT, false, "x".repeat(65_537));
        assertThatIllegalArgumentException().isThrownBy(() -> WireValue.encode(sourced, QuantityCatalog.empty()))
                .withMessage("the source text has more than 65536 characters");
    }

    /**
     * Limits integer magnitudes to 4,096 digits while allowing an additional negative sign.
     */
    @Test
    void boundsIntegerDigitsIndependentlyOfSign() {
        final BigInteger largestMagnitude = BigInteger.TEN.pow(4_096).subtract(BigInteger.ONE);
        final XiniValue.Int positive = new XiniValue.Int(largestMagnitude, XiniType.BIGINT, false, null);
        final XiniValue.Int negative = new XiniValue.Int(largestMagnitude.negate(), XiniType.BIGINT, false, null);
        final XiniValue.Int overLimit = new XiniValue.Int(BigInteger.TEN.pow(4_096), XiniType.BIGINT, false, null);
        final String positiveOverLimit = "1" + "0".repeat(4_096);
        final String malformed = "{\"secret\":false,\"types\":[{\"k\":\"builtin\",\"name\":\"bigint\"}],"
                + "\"nodes\":[{\"k\":\"int\",\"t\":0,\"v\":\"" + positiveOverLimit
                + "\",\"adaptable\":false}]}";

        assertThat(WireValue.encode(positive, QuantityCatalog.empty()).resolve(QuantityCatalog.empty()))
                .isEqualTo(positive);
        assertThat(WireValue.encode(negative, QuantityCatalog.empty()).resolve(QuantityCatalog.empty()))
                .isEqualTo(negative);
        assertThatIllegalArgumentException().isThrownBy(() -> WireValue.encode(overLimit, QuantityCatalog.empty()))
                .withMessage("the integer has more than 4096 digits");
        assertThatExceptionOfType(de.splatgames.aether.nodes.json.codec.JsonDecodeException.class)
                .isThrownBy(() -> XiniWire.VALUE.decode(Json.parse(malformed)))
                .satisfies(failure -> assertThat(failure.reason()).isEqualTo("the integer is too long"));
    }

    /**
     * Polls cancellation at the first and every 4,096th reconstructed node.
     */
    @Test
    void observesCancellationDuringResolution() {
        final List<XiniValue> elements = new ArrayList<>();
        for (int index = 0; index < 4_999; index++) {
            elements.add(XiniValue.of(index));
        }
        final WireValue wire = WireValue.encode(XiniValue.of(elements), QuantityCatalog.empty());
        final AtomicInteger polls = new AtomicInteger();

        assertThatExceptionOfType(CancelledException.class).isThrownBy(
                () -> wire.resolve(QuantityCatalog.empty(), () -> polls.incrementAndGet() == 2));
        assertThat(polls).hasValue(2);
    }

    /**
     * Creates source metadata for one complete quantity declaration.
     *
     * @param resource declaring resource
     * @param type complete quantity type
     * @return complete declaration
     */
    @NotNull
    private static QuantityDeclaration declaration(@NotNull final ResourceId resource,
                                                   @NotNull final XiniType type) {
        final List<QuantityDeclaration.UnitSite> units = List.of(
                new QuantityDeclaration.UnitSite("t", Span.of(0, 0, 1), Span.of(0, 0, 1), BigInteger.ONE),
                new QuantityDeclaration.UnitSite("sec", Span.of(0, 0, 1), Span.of(0, 0, 1),
                        BigInteger.valueOf(20)));
        return new QuantityDeclaration(resource, "Ticks", false, Span.of(0, 0, 1), Span.of(0, 0, 1),
                XiniType.LONG, units, type);
    }
}
