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

package de.splatgames.aether.xini.model.type;

import de.splatgames.aether.xini.model.support.ProcessorTime;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies built-in, composite, named and quantity types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniTypeTest {

    @Test
    @DisplayName("every built-in spelling resolves with Java aliases as diagnostic names")
    void resolvesEveryBuiltInName() {
        assertAll(
                () -> assertThat(XiniType.builtInNames()).containsExactly("string", "char", "bool", "boolean", "i8",
                        "i16", "i32", "int", "i64", "long", "u8", "u16", "u32", "u64", "f32", "float",
                        "f64", "double", "bigint", "decimal", "duration", "period", "size", "date", "time",
                        "datetime", "offsetdatetime", "path", "uri"),
                () -> assertThat(XiniType.builtIn("i32")).isSameAs(XiniType.INT),
                () -> assertThat(XiniType.builtIn("int")).isSameAs(XiniType.INT),
                () -> assertThat(XiniType.builtIn("bool")).isSameAs(XiniType.BOOLEAN),
                () -> assertThat(XiniType.builtIn("f64")).isSameAs(XiniType.DOUBLE),
                () -> assertThat(XiniType.INT.name()).isEqualTo("int"));
    }

    @Test
    @DisplayName("unknown and wrong-case built-in names do not resolve")
    void rejectsUnknownBuiltInNames() {
        assertAll(
                () -> assertThat(XiniType.builtIn("byte")).isNull(),
                () -> assertThat(XiniType.builtIn("short")).isNull(),
                () -> assertThat(XiniType.builtIn("Int")).isNull(),
                () -> assertThat(XiniType.builtIn("List")).isNull(),
                () -> assertThat(XiniType.builtIn("")).isNull(),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniType.builtIn(null)));
    }

    @Test
    @DisplayName("sized integer types expose exact inclusive bounds")
    void sizedReturnsBounds() {
        assertAll(
                () -> assertThat(XiniType.sized(8, true).minValue()).isEqualTo(BigInteger.valueOf(-128)),
                () -> assertThat(XiniType.sized(8, true).maxValue()).isEqualTo(BigInteger.valueOf(127)),
                () -> assertThat(XiniType.sized(32, false).maxValue()).isEqualTo(new BigInteger("4294967295")),
                () -> assertThat(XiniType.sized(64, false).maxValue())
                        .isEqualTo(new BigInteger("18446744073709551615")),
                () -> assertThat(XiniType.sized(32, true)).isSameAs(XiniType.INT),
                () -> assertThat(XiniType.sized(64, true)).isSameAs(XiniType.LONG),
                () -> assertThatThrownBy(() -> XiniType.sized(7, true))
                        .hasMessage("bits must be 8, 16, 32 or 64, got 7"));
    }

    @Test
    @DisplayName("named types enforce script identifiers and stay distinct from quantity types")
    void namedTypes() {
        final XiniType ticks = ticks();
        assertAll(
                () -> assertThat(XiniType.named("int")).isSameAs(XiniType.INT),
                () -> assertThat(XiniType.named("Ticks")).isNotEqualTo(ticks),
                () -> assertThat(XiniType.named("Ticks").hashCode()).isNotEqualTo(ticks.hashCode()),
                () -> assertThatThrownBy(() -> XiniType.named("my-type")).hasMessage("my-type is not a type name"),
                () -> assertThatThrownBy(() -> XiniType.named("2x")).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniType.named("_")).isInstanceOf(IllegalArgumentException.class),
                () -> assertThat(XiniType.named("List").name()).isEqualTo("List"),
                () -> assertThat(XiniType.named("List")).isNotEqualTo(XiniType.listOf(XiniType.INT)),
                () -> assertThat(XiniType.named("Map")).isNotEqualTo(XiniType.mapOf(XiniType.INT)),
                () -> assertThatThrownBy(() -> XiniType.named("é")).isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("optional types are idempotent and preserve composite accessors")
    void optionalIsIdempotent() {
        final XiniType optional = XiniType.INT.optional();
        assertAll(
                () -> assertThat(optional.optional()).isSameAs(optional),
                () -> assertThat(optional.nonOptional()).isEqualTo(XiniType.INT),
                () -> assertThat(XiniType.listOf(optional).name()).isEqualTo("List<int?>"),
                () -> assertThat(XiniType.listOf(XiniType.INT).optional().elementType()).isSameAs(XiniType.INT),
                () -> assertThat(XiniType.mapOf(XiniType.listOf(XiniType.LONG)).name())
                        .isEqualTo("Map<string, List<long>>"));
    }

    @Test
    @DisplayName("form-specific accessors are null outside their applicable type forms")
    void accessorsAreNullForOtherForms() {
        final XiniType scalar = XiniType.INT;
        final XiniType list = XiniType.listOf(XiniType.INT);
        final XiniType map = XiniType.mapOf(XiniType.INT);
        final XiniType named = XiniType.named("Token");
        assertAll(
                () -> assertThat(scalar.elementType()).isNull(),
                () -> assertThat(scalar.valueType()).isNull(),
                () -> assertThat(list.valueType()).isNull(),
                () -> assertThat(map.elementType()).isNull(),
                () -> assertThat(named.minValue()).isNull(),
                () -> assertThat(named.maxValue()).isNull(),
                () -> assertThat(named.units()).isEmpty());
    }

    @Test
    @DisplayName("type factories reject null parameters")
    void rejectsNullParameters() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> XiniType.listOf(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniType.mapOf(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniType.named(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniType.quantity(null, XiniType.INT,
                        List.of())),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniType.quantity("Ticks", null, List.of())),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniType.quantity("Ticks", XiniType.INT, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> ticks().findUnit(null)));
    }

    @Test
    @DisplayName("type nesting stops at 512 and equality does not use the Java stack")
    void nestsToCeiling() {
        ProcessorTime.within(Duration.ofSeconds(10), 256 * 1_024L, () -> {
            XiniType left = XiniType.INT;
            XiniType right = XiniType.INT;
            for (int depth = 0; depth < 512; depth++) {
                left = XiniType.listOf(left);
                right = XiniType.listOf(right);
            }
            assertThat(left).isEqualTo(right).hasSameHashCodeAs(right);
            final XiniType ceiling = left;
            assertThatThrownBy(() -> XiniType.listOf(ceiling))
                    .hasMessage("a type nests at most 512 levels");
        });
    }

    @Test
    @DisplayName("quantity validation follows name base unit factor and range order")
    void quantityRules() {
        assertAll(
                () -> assertThatThrownBy(() -> XiniType.quantity("int", XiniType.LONG, List.of(XiniUnit.of("t", 1))))
                        .hasMessage("int cannot name a quantity type"),
                () -> assertThatThrownBy(() -> XiniType.quantity("Ticks", XiniType.BIGINT,
                        List.of(XiniUnit.of("t", 1)))).hasMessageContaining("sized integer"),
                () -> assertThatThrownBy(() -> XiniType.quantity("Ticks", XiniType.DOUBLE,
                        List.of(XiniUnit.of("t", 1)))).hasMessageContaining("sized integer"),
                () -> assertThatThrownBy(() -> XiniType.quantity("Ticks", XiniType.INT.optional(),
                        List.of(XiniUnit.of("t", 1)))).hasMessageContaining("sized integer"),
                () -> assertThatThrownBy(() -> XiniType.quantity("Ticks", XiniType.LONG, List.of()))
                        .hasMessage("a quantity type needs exactly one unit with the factor 1"),
                () -> assertThatThrownBy(() -> XiniType.quantity("Ticks", XiniType.LONG,
                        List.of(XiniUnit.of("t", 1), XiniUnit.of("T", 20))))
                        .hasMessageContaining("differ only by case"),
                () -> assertThatThrownBy(() -> XiniType.quantity("Ticks", XiniType.LONG,
                        List.of(XiniUnit.of("t", 1), XiniUnit.of("t", 20)))).hasMessage("unit t is listed twice"),
                () -> assertThatThrownBy(() -> XiniType.quantity("Ticks", XiniType.LONG,
                        List.of(XiniUnit.of("t", 1), XiniUnit.of("tick", 1)))).hasMessageContaining("same factor"),
                () -> assertThatThrownBy(() -> XiniType.quantity("Ticks", XiniType.sized(8, true),
                        List.of(XiniUnit.of("u", 1), XiniUnit.of("big", 200))))
                        .hasMessage("factor 200 of unit big is out of range for i8"));
    }

    @Test
    @DisplayName("quantity equality ignores unit order but retains supplied order")
    void quantityEqualityIgnoresUnitOrder() {
        final XiniType first = ticks();
        final XiniType second = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("sec", 20), XiniUnit.of("t", 1), XiniUnit.of("minute", 1200)));
        assertAll(
                () -> assertThat(second).isEqualTo(first).hasSameHashCodeAs(first),
                () -> assertThat(second.units()).extracting(XiniUnit::name).containsExactly("sec", "t", "minute"),
                () -> assertThat(first.findUnit("sec").factor()).isEqualTo(BigInteger.valueOf(20)),
                () -> assertThat(first.findUnit("SEC")).isNull());
    }

    @Test
    @DisplayName("representative type hashes are stable literals")
    void hashesAreStableLiterals() {
        assertAll(
                () -> assertThat(XiniType.INT.hashCode()).isEqualTo(-679373266),
                () -> assertThat(XiniType.LONG.hashCode()).isEqualTo(1622544432),
                () -> assertThat(XiniType.STRING.hashCode()).isEqualTo(566650268),
                () -> assertThat(XiniType.INT.optional().hashCode()).isEqualTo(1974950320),
                () -> assertThat(XiniType.listOf(XiniType.INT).hashCode()).isEqualTo(-1125370869),
                () -> assertThat(XiniType.mapOf(XiniType.INT).hashCode()).isEqualTo(-2100615171),
                () -> assertThat(XiniType.named("Ticks").hashCode()).isEqualTo(-1208989968),
                () -> assertThat(ticks().hashCode()).isEqualTo(909176158));
    }

    @Test
    @DisplayName("type hashes separate names across optional and collection shapes")
    void hashesSeparateSameKindShapes() {
        final List<XiniType> types = new ArrayList<>();
        for (int index = 0; index < 24; index++) {
            final XiniType named = XiniType.named("Name" + index);
            types.add(named);
            types.add(named.optional());
            types.add(XiniType.listOf(named));
            types.add(XiniType.mapOf(named));
        }
        final Set<Integer> hashes = new HashSet<>();
        for (final XiniType type : types) {
            assertThat(hashes.add(type.hashCode())).as(type.name()).isTrue();
        }
    }

    /**
     * Creates the shared quantity fixture used by type tests.
     *
     * @return the Ticks quantity type
     */
    @NotNull
    private static XiniType ticks() {
        return XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1200)));
    }
}
