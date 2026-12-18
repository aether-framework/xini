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

import de.splatgames.aether.nodes.json.Json;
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
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises deterministic text round trips over fixed-seed generated value trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WireValuePropertyTest {

    /**
     * Generates values through every transferable carrier, including shared children and eight nested wrappers.
     */
    @Test
    void roundTripsFixedSeedValueTrees() {
        final Random random = new Random(0x1505150L);
        final QuantityCatalog catalog = catalog();
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        for (int iteration = 0; iteration < 2_000; iteration++) {
            final XiniValue value = value(random, catalog, ticks, 8, iteration);
            final WireValue encoded = WireValue.encode(value, catalog);
            final String text = Json.write(XiniWire.VALUE.encode(encoded));
            final XiniValue resolved = XiniWire.VALUE.decode(Json.parse(text)).resolve(catalog);
            assertThat(resolved).as("iteration %s", iteration).isEqualTo(value);
        }
    }

    /**
     * Produces one transferable carrier, optionally wrapped in a bounded composite tree.
     *
     * @param random deterministic source
     * @param catalog quantity declarations used by quantity leaves
     * @param ticks declared quantity type
     * @param remaining greatest further composite-wrapper count
     * @param iteration iteration number that forces coverage of every leaf kind
     * @return generated transferable model value
     */
    @NotNull
    private static XiniValue value(@NotNull final Random random, @NotNull final QuantityCatalog catalog,
                                   @NotNull final XiniType ticks, final int remaining, final int iteration) {
        final int kinds = remaining == 0 ? 17 : 21;
        final int kind = iteration % kinds;
        if (kind == 17) {
            final XiniValue child = value(random, catalog, ticks, remaining - 1, random.nextInt(21));
            return new XiniValue.ListValue(List.of(child), XiniType.listOf(child.type()), null);
        }
        if (kind == 18) {
            final XiniValue child = value(random, catalog, ticks, remaining - 1, random.nextInt(21));
            final Map<String, XiniValue> entries = new LinkedHashMap<>();
            entries.put("left", child);
            return new XiniValue.MapValue(entries, XiniType.mapOf(child.type()), null);
        }
        if (kind == 19) {
            final XiniValue child = value(random, catalog, ticks, remaining - 1, random.nextInt(21));
            return new XiniValue.ListValue(List.of(child, child), XiniType.listOf(child.type()), null);
        }
        if (kind == 20) {
            final XiniValue child = value(random, catalog, ticks, remaining - 1, random.nextInt(21));
            final Map<String, XiniValue> entries = new LinkedHashMap<>();
            entries.put("left", child);
            entries.put("right", child);
            return new XiniValue.MapValue(entries, XiniType.mapOf(child.type()), null);
        }
        return leaf(random, ticks, kind);
    }

    /**
     * Produces a scalar, temporal, structural, typed or quantity leaf.
     *
     * @param random deterministic source
     * @param ticks declared quantity type
     * @param kind leaf selection in the fixed coverage cycle
     * @return generated transferable leaf
     */
    @NotNull
    private static XiniValue leaf(@NotNull final Random random, @NotNull final XiniType ticks, final int kind) {
        final int number = random.nextInt(10_000);
        return switch (kind) {
            case 0 -> XiniValue.of(random.nextBoolean());
            case 1 -> XiniValue.of(BigInteger.valueOf(random.nextLong()));
            case 2 -> new XiniValue.Real(Float.intBitsToFloat(random.nextInt()), XiniType.FLOAT, false, null);
            case 3 -> new XiniValue.Real(random.nextDouble(), XiniType.DOUBLE, false, null);
            case 4 -> XiniValue.of(BigDecimal.valueOf(random.nextLong(), random.nextInt(20) - 10));
            case 5 -> new XiniValue.Text("text-" + number, XiniType.STRING, null);
            case 6 -> new XiniValue.Text("x", XiniType.CHAR, null);
            case 7 -> XiniValue.of(Duration.ofSeconds(random.nextLong(-1_000, 1_001), random.nextInt(1_000_000_000)));
            case 8 -> XiniValue.of(Period.of(random.nextInt(100), random.nextInt(12), random.nextInt(31)));
            case 9 -> new XiniValue.Size(BigInteger.valueOf(number), null);
            case 10 -> XiniValue.of(LocalDate.of(2000 + random.nextInt(100), 1 + random.nextInt(12), 1));
            case 11 -> XiniValue.of(LocalTime.of(random.nextInt(24), random.nextInt(60), random.nextInt(60),
                    random.nextInt(1_000_000_000)));
            case 12 -> XiniValue.of(LocalDateTime.of(2000 + random.nextInt(100), 1 + random.nextInt(12), 1,
                    random.nextInt(24), random.nextInt(60)));
            case 13 -> XiniValue.of(OffsetDateTime.of(2000 + random.nextInt(100), 1 + random.nextInt(12), 1,
                    random.nextInt(24), random.nextInt(60), 0, 0, ZoneOffset.ofHours(random.nextInt(-18, 19))));
            case 14 -> new XiniValue.Struct(XiniType.named("Generated"), "Case", List.of(XiniValue.of(number)));
            case 15 -> new XiniValue.Typed(XiniType.PATH, "a/b/" + number, null);
            default -> XiniValue.of(XiniQuantity.of(ticks, BigInteger.valueOf(random.nextLong(-10_000, 10_001))));
        };
    }

    /**
     * Creates a two-file quantity catalog for generated quantity tags.
     *
     * @return immutable catalog containing {@code Ticks} in each file
     */
    @NotNull
    private static QuantityCatalog catalog() {
        final ResourceId first = ResourceId.parse("mem:/a.xini");
        final ResourceId second = ResourceId.parse("mem:/b.xini");
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        return QuantityCatalog.of(List.of(
                QuantityTypes.of(first, List.of(declaration(first, ticks))),
                QuantityTypes.of(second, List.of(declaration(second, ticks)))));
    }

    /**
     * Creates source metadata for one complete quantity declaration.
     *
     * @param resource declaring resource
     * @param type complete quantity type
     * @return complete declaration
     */
    @NotNull
    private static QuantityDeclaration declaration(@NotNull final ResourceId resource, @NotNull final XiniType type) {
        return new QuantityDeclaration(resource, "Ticks", false, Span.of(0, 0, 1), Span.of(0, 0, 1), XiniType.LONG,
                List.of(new QuantityDeclaration.UnitSite("t", Span.of(0, 0, 1), Span.of(0, 0, 1), BigInteger.ONE),
                        new QuantityDeclaration.UnitSite("sec", Span.of(0, 0, 1), Span.of(0, 0, 1),
                                BigInteger.valueOf(20))), type);
    }
}
