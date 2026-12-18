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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests bounded iterative conversion from Java carriers to model values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaValueConversionTest {

    @Test
    @DisplayName("converts every supported scalar carrier exactly")
    void convertsEverySupportedScalarCarrierExactly() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("tick", 1L), XiniUnit.of("turn", 20L)));
        final XiniQuantity quantity = XiniQuantity.of(ticks, 40L);
        final LocalDate date = LocalDate.of(2026, 10, 15);
        final LocalTime time = LocalTime.of(12, 34, 56);
        final LocalDateTime dateTime = LocalDateTime.of(date, time);
        final OffsetDateTime offset = OffsetDateTime.of(dateTime, ZoneOffset.ofHours(2));

        assertAll(
                () -> assertThat(convert("text")).isEqualTo(XiniValue.of("text")),
                () -> assertThat(convert(true)).isEqualTo(XiniValue.of(true)),
                () -> assertThat(convert('x')).isEqualTo(XiniValue.ofChar('x')),
                () -> assertThat(convert((byte) 1)).isEqualTo(XiniValue.of(1)),
                () -> assertThat(convert((short) 2)).isEqualTo(XiniValue.of(2)),
                () -> assertThat(convert(3)).isEqualTo(XiniValue.of(3)),
                () -> assertThat(convert(4L)).isEqualTo(XiniValue.of(4L)),
                () -> assertThat(convert(1.25f)).isEqualTo(XiniValue.of(1.25f)),
                () -> assertThat(convert(2.5d)).isEqualTo(XiniValue.of(2.5d)),
                () -> assertThat(convert(BigInteger.TEN)).isEqualTo(XiniValue.of(BigInteger.TEN)),
                () -> assertThat(convert(new BigDecimal("10.50")))
                        .isEqualTo(XiniValue.of(new BigDecimal("10.50"))),
                () -> assertThat(convert(Duration.ofSeconds(3))).isEqualTo(XiniValue.of(Duration.ofSeconds(3))),
                () -> assertThat(convert(Period.ofDays(2))).isEqualTo(XiniValue.of(Period.ofDays(2))),
                () -> assertThat(convert(quantity)).isEqualTo(XiniValue.of(quantity)),
                () -> assertThat(convert(date)).isEqualTo(XiniValue.of(date)),
                () -> assertThat(convert(time)).isEqualTo(XiniValue.of(time)),
                () -> assertThat(convert(dateTime)).isEqualTo(XiniValue.of(dateTime)),
                () -> assertThat(convert(offset)).isEqualTo(XiniValue.of(offset)),
                () -> assertThat(convert(Sample.SECOND)).isEqualTo(XiniValue.of("SECOND")));
    }

    @Test
    @DisplayName("preserves sequenced map order and sorts unordered map keys")
    void preservesSequencedMapOrderAndSortsUnorderedMapKeys() {
        final Map<String, Object> unordered = new HashMap<>();
        unordered.put("b", 1);
        unordered.put("a", 2);
        final Map<String, Object> sequenced = new LinkedHashMap<>();
        sequenced.put("b", 1);
        sequenced.put("a", 2);

        final XiniValue.MapValue sorted = (XiniValue.MapValue) JavaValueConversion.convert(unordered, 10);
        final XiniValue.MapValue retained = (XiniValue.MapValue) JavaValueConversion.convert(sequenced, 10);

        assertAll(
                () -> assertThat(sorted.entries().keySet()).containsExactly("a", "b"),
                () -> assertThat(retained.entries().keySet()).containsExactly("b", "a"));
    }

    @Test
    @DisplayName("rejects unsupported carriers scripts and invalid map keys without rendering values")
    void rejectsUnsupportedCarriersScriptsAndInvalidMapKeysWithoutRenderingValues() {
        final Map<Object, Object> invalidKey = new HashMap<>();
        invalidKey.put(1, "value");
        final XiniValue.Script script = new XiniValue.Script(ScriptText.of("${ 1 }", "memory.xini", 1, 1));

        assertAll(
                () -> assertThatThrownBy(() -> JavaValueConversion.convert(new int[]{1}, 10))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("[I"),
                () -> assertThatThrownBy(() -> JavaValueConversion.convert(Optional.of(1), 10))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("java.util.Optional"),
                () -> assertThatThrownBy(() -> JavaValueConversion.convert(script, 10))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("replaceScript"),
                () -> assertThatThrownBy(() -> JavaValueConversion.convert(invalidKey, 10))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("java.lang.Integer"));
    }

    @Test
    @DisplayName("rejects cycles and null container members")
    void rejectsCyclesAndNullContainerMembers() {
        final List<Object> cycle = new ArrayList<>();
        cycle.add(cycle);
        final List<Object> nullElement = new ArrayList<>();
        nullElement.add(null);
        final Map<String, Object> nullValue = new LinkedHashMap<>();
        nullValue.put("k", null);

        assertAll(
                () -> assertThatThrownBy(() -> JavaValueConversion.convert(cycle, 10))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cycle"),
                () -> assertThatThrownBy(() -> JavaValueConversion.convert(nullElement, 10))
                        .isInstanceOf(NullPointerException.class).hasMessage("list element"),
                () -> assertThatThrownBy(() -> JavaValueConversion.convert(nullValue, 10))
                        .isInstanceOf(NullPointerException.class).hasMessage("map value"));
    }

    @Test
    @DisplayName("accepts depth and node bounds exactly and rejects one over")
    void acceptsDepthAndNodeBoundsExactlyAndRejectsOneOver() {
        final Object depth512 = nested(512);
        final Object depth513 = nested(513);

        assertAll(
                () -> assertThat(JavaValueConversion.convert(depth512, 513)).isInstanceOf(XiniValue.ListValue.class),
                () -> assertThatThrownBy(() -> JavaValueConversion.convert(depth513, 514))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("512 levels"),
                () -> assertThat(JavaValueConversion.convert(List.of(1, 2), 3))
                        .isInstanceOf(XiniValue.ListValue.class),
                () -> assertThatThrownBy(() -> JavaValueConversion.convert(List.of(1, 2), 2))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("2 nodes"));
    }

    /**
     * Converts a scalar with a generous node bound.
     *
     * @param value scalar carrier
     * @return converted model value
     */
    @NotNull
    private static XiniValue convert(@NotNull final Object value) {
        return JavaValueConversion.convert(value, 100);
    }

    /**
     * Builds a list nesting of the requested depth without recursive construction.
     *
     * @param depth number of containing list nodes
     * @return nested Java carrier
     */
    @NotNull
    private static Object nested(final int depth) {
        Object value = Integer.valueOf(1);
        for (int level = 0; level < depth; level++) {
            value = List.of(value);
        }
        return value;
    }

    /**
     * Enum carrier fixture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Sample {
        /**
         * First fixture value.
         */
        FIRST,
        /**
         * Second fixture value.
         */
        SECOND
    }
}
