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

import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Tests the conversion of configuration values to the script enum {@code Value}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DynamicValuesTest {

    @Test
    @DisplayName("integers up to 64 bits signed arrive as Int and u64 as UInt")
    void mapsIntegers() {
        final ExecutionContext context = context(1_000L);

        assertVariant(DynamicValues.of(context, 100, XiniValue.of(8080)), 1, "Int", 8080L);
        assertVariant(DynamicValues.of(context, 100, XiniValue.of(Long.MIN_VALUE)), 1, "Int", Long.MIN_VALUE);
        assertVariant(DynamicValues.of(context, 100, new XiniValue.Int(new BigInteger("18446744073709551615"),
                XiniType.builtIn("u64"), false, null)), 2, "UInt", -1L);
        assertVariant(DynamicValues.of(context, 100, new XiniValue.Int(BigInteger.valueOf(7L),
                XiniType.builtIn("u8"), false, null)), 1, "Int", 7L);
    }

    @Test
    @DisplayName("floats, booleans, chars, strings, durations and sizes arrive as their own variants")
    void mapsScalars() {
        final ExecutionContext context = context(1_000L);

        assertVariant(DynamicValues.of(context, 100, XiniValue.of(true)), 0, "Bool", true);
        assertVariant(DynamicValues.of(context, 100, XiniValue.of(1.5f)), 3, "Float", 1.5d);
        assertVariant(DynamicValues.of(context, 100, XiniValue.of(2.25d)), 3, "Float", 2.25d);
        assertVariant(DynamicValues.of(context, 100, XiniValue.ofChar('x')), 4, "Char", 120L);
        assertVariant(DynamicValues.of(context, 100, XiniValue.of("hi")), 5, "Text", "hi");
        assertVariant(DynamicValues.of(context, 100, XiniValue.of(Duration.ofSeconds(2L))), 6, "Duration",
                2_000_000_000L);
        assertVariant(DynamicValues.of(context, 100, new XiniValue.Size(BigInteger.valueOf(1024L), null)), 7,
                "Size", 1024L);
    }

    @Test
    @DisplayName("every other value arrives as Other with its canonical text")
    void mapsTheRestToOther() {
        final ExecutionContext context = context(1_000L);

        assertVariant(DynamicValues.of(context, 100, XiniValue.of(new BigInteger("1000000000000000000000"))), 10,
                "Other", "1000000000000000000000");
        assertVariant(DynamicValues.of(context, 100, new XiniValue.Decimal(new BigDecimal("1.50"), null)), 10,
                "Other", "1.50");
    }

    @Test
    @DisplayName("a list arrives as List of Values and is charged before it is built")
    void mapsLists() {
        final ExecutionContext context = context(1_000L);

        final XiniVariant value = DynamicValues.of(context, 100,
                XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2))));

        assertThat(value.name()).isEqualTo("List");
        final XiniList list = (XiniList) value.field(0);
        assertVariant((XiniVariant) list.get(0), 1, "Int", 1L);
        assertVariant((XiniVariant) list.get(1), 1, "Int", 2L);
        // two per variant, three variants, and one plus the elements for the list
        assertThat(context.allocationUnitsUsed()).isEqualTo(9L);
        assertThat(context.stepsUsed()).isEqualTo(2L);
    }

    @Test
    @DisplayName("a map arrives as Map of Values with its string keys in order")
    void mapsMaps() {
        final ExecutionContext context = context(1_000L);
        final Map<String, XiniValue> entries = new LinkedHashMap<>();
        entries.put("b", XiniValue.of(2));
        entries.put("a", XiniValue.of(3));

        final XiniVariant value = DynamicValues.of(context, 100, XiniValue.of(entries));

        assertThat(value.name()).isEqualTo("Map");
        final XiniMap map = (XiniMap) value.field(0);
        assertThat(map.keys()).containsExactly("b", "a");
        assertVariant((XiniVariant) map.get("b"), 1, "Int", 2L);
        assertVariant((XiniVariant) map.get("a"), 1, "Int", 3L);
        // root 2, map 1 + 2 * 2 and two Int variants of 2
        assertThat(context.allocationUnitsUsed()).isEqualTo(11L);
    }

    @Test
    @DisplayName("a secret value arrives as its real value")
    void revealsSecrets() {
        final ExecutionContext context = context(1_000L);

        assertVariant(DynamicValues.of(context, 100, XiniValue.secret(XiniValue.of("pw"))), 5, "Text", "pw");
    }

    @Test
    @DisplayName("a list longer than the length limit and a value beyond the unit limit stop the run")
    void chargesBeforeBuilding() {
        final XiniValue three = XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2), XiniValue.of(3)));

        assertThatExceptionOfType(RuntimeException.class)
                .isThrownBy(() -> DynamicValues.of(context(1_000L), 2, three))
                .withMessageContaining("length limit");
        // 2 + (1 + 3) + 3 * 2 = 12 units are needed
        assertThatExceptionOfType(AllocationLimitExceeded.class)
                .isThrownBy(() -> DynamicValues.of(context(11L), 100, three));
        assertThat(DynamicValues.of(context(12L), 100, three).name()).isEqualTo("List");
    }

    private static void assertVariant(@NotNull final XiniVariant value, final int tag, @NotNull final String name,
                                      @NotNull final Object payload) {
        assertThat(value.family()).isEqualTo(XiniVariant.Family.DYNAMIC);
        assertThat(value.type()).isNull();
        assertThat(value.tag()).isEqualTo(tag);
        assertThat(value.name()).isEqualTo(name);
        assertThat(value.fields()).containsExactly(payload);
    }

    @NotNull
    private static ExecutionContext context(final long units) {
        return ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxAllocationUnits(units))
                .build();
    }
}
