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

package de.splatgames.aether.xini.schema;

import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable typed-key declarations and factory metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniKeyTest {

    @Test
    @DisplayName("Every scalar factory retains the exact shared codec identity and type name.")
    void scalarFactoriesRetainBuiltInCodecIdentities() {
        assertFactory(XiniKey.ofString("x"), XiniCodecs.STRING, "string");
        assertFactory(XiniKey.ofBoolean("x"), XiniCodecs.BOOLEAN, "boolean");
        assertFactory(XiniKey.ofInt("x"), XiniCodecs.INT, "int");
        assertFactory(XiniKey.ofLong("x"), XiniCodecs.LONG, "long");
        assertFactory(XiniKey.ofFloat("x"), XiniCodecs.FLOAT, "float");
        assertFactory(XiniKey.ofDouble("x"), XiniCodecs.DOUBLE, "double");
        assertFactory(XiniKey.ofBigInt("x"), XiniCodecs.BIGINT, "bigint");
        assertFactory(XiniKey.ofDecimal("x"), XiniCodecs.DECIMAL, "decimal");
        assertFactory(XiniKey.ofDuration("x"), XiniCodecs.DURATION, "duration");
        assertFactory(XiniKey.ofSize("x"), XiniCodecs.SIZE, "size");
        assertFactory(XiniKey.ofDate("x"), XiniCodecs.DATE, "date");
        assertFactory(XiniKey.ofTime("x"), XiniCodecs.TIME, "time");
        assertFactory(XiniKey.ofDateTime("x"), XiniCodecs.DATETIME, "datetime");
        assertFactory(XiniKey.ofOffsetDateTime("x"), XiniCodecs.OFFSET_DATETIME, "offsetdatetime");
    }

    @Test
    @DisplayName("Generic, enum and list factories expose only metadata that can be proven from codec identity.")
    void compositeFactoriesCarryBoundedMetadata() {
        final XiniCodec<String> custom = XiniCodec.readOnly(section -> section.getString("value"));
        assertThat(XiniKey.of("x", XiniCodecs.INT).typeName()).isEqualTo("int");
        assertThat(XiniKey.of("x", custom).typeName()).isNull();
        assertThat(XiniKey.ofList("x", XiniCodecs.INT).typeName()).isEqualTo("List<int>");
        assertThat(XiniKey.ofList("x", custom).typeName()).isNull();
        assertThat(XiniKey.ofEnum("x", Level.class).hint()).isEqualTo("one of DEBUG, INFO, WARN");
    }

    @Test
    @DisplayName("Defaults, optionality, descriptions and constraints return independent key values.")
    void withMethodsAreImmutableAndConstraintsRunInOrder() {
        final XiniKey<Integer> original = XiniKey.ofInt("server.port");
        final XiniKey<Integer> configured = original.optional().withDefault(80)
                .describedAs("listener port")
                .check(value -> value > 0, "be positive")
                .check(value -> value < 100, "be below 100");

        final XiniKey<Integer> optionalOnly = original.optional();
        final XiniKey<Integer> defaultOnly = original.withDefault(80);
        assertThat(original.isRequired()).isTrue();
        assertThat(original.defaultValue()).isNull();
        assertThat(optionalOnly.isRequired()).isFalse();
        assertThat(optionalOnly.isOptional()).isTrue();
        assertThat(defaultOnly.isRequired()).isFalse();
        assertThat(defaultOnly.isOptional()).isFalse();
        assertThat(configured.isRequired()).isFalse();
        assertThat(configured.isOptional()).isTrue();
        assertThat(configured).isNotSameAs(original);
        assertThat(configured.description()).isEqualTo("listener port");
        assertThat(configured.violation(0)).isEqualTo("be positive");
        assertThat(configured.violation(100)).isEqualTo("be below 100");
        assertThat(configured.violation(50)).isNull();
        assertThat(configured.ruleDescriptions()).containsExactly("be positive", "be below 100");
    }

    @Test
    @DisplayName("Invalid paths, descriptions and defaults fail without exposing the rejected default value.")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void invalidDeclarationsFailSafely() {
        assertThatThrownBy(() -> XiniKey.ofInt("")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a key needs a non-empty path");
        assertThatThrownBy(() -> XiniKey.ofInt(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("path");
        assertThatThrownBy(() -> XiniKey.ofInt("x").describedAs("line\nfeed"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XiniKey.ofInt("x").describedAs("tab\there"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XiniKey.ofInt("x").describedAs(Character.toString(0x2028)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XiniKey.ofInt("x").describedAs("x".repeat(1_001)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(XiniKey.ofInt("x").describedAs("listener 😀").description())
                .isEqualTo("listener 😀");
        assertThatThrownBy(() -> XiniKey.ofInt("x").check(value -> value < 10, "be small")
                .withDefault(70_000)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the default of `x` must be small")
                .hasMessageNotContaining("70000");
        assertThatThrownBy(() -> XiniKey.ofInt("x").withDefault(70_000)
                .check(value -> value < 10, "be small")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining("70000");
        assertThatThrownBy(() -> XiniKey.of("x", null)).hasMessage("codec");
        assertThatThrownBy(() -> XiniKey.ofList("x", null)).hasMessage("element");
        assertThatThrownBy(() -> XiniKey.ofEnum("x", null)).hasMessage("type");
        assertThatThrownBy(() -> XiniKey.ofInt("x").withDefault(null)).hasMessage("value");
        assertThatThrownBy(() -> XiniKey.ofInt("x").check(null, "be valid")).hasMessage("rule");
        assertThatThrownBy(() -> XiniKey.ofInt("x").check(value -> true, null)).hasMessage("description");
        assertThatThrownBy(() -> XiniKey.ofInt("x").describedAs(null)).hasMessage("description");
        assertThatThrownBy(() -> XiniKey.ofInt("x").violation(null)).hasMessage("value");
    }

    @Test
    @DisplayName("Debug strings identify shape and absence policy but never expose a default.")
    void debugStringIsValueFree() {
        assertThat(XiniKey.ofInt("server.port").withDefault(8080).toString())
                .isEqualTo("XiniKey[server.port: int, default]");
        assertThat(XiniKey.of("x", XiniCodec.readOnly(section -> section.getString("value"))).toString())
                .isEqualTo("XiniKey[x: codec, required]");
        assertThat(XiniKey.ofString("password").withDefault("hunter2").toString())
                .doesNotContain("hunter2");
    }

    @Test
    @DisplayName("Retains representative generic factory types at compile time.")
    void factoriesHaveTheirDeclaredGenericTypes() {
        final List<Object> values = List.of(
                XiniKey.ofString("x").codec(), XiniKey.ofBoolean("x").codec(), XiniKey.ofInt("x").codec(),
                XiniKey.ofLong("x").codec(), XiniKey.ofFloat("x").codec(), XiniKey.ofDouble("x").codec(),
                XiniKey.ofBigInt("x").withDefault(BigInteger.ONE),
                XiniKey.ofDecimal("x").withDefault(BigDecimal.ONE),
                XiniKey.ofDuration("x").withDefault(Duration.ZERO),
                XiniKey.ofDate("x").withDefault(LocalDate.of(2026, 1, 1)),
                XiniKey.ofTime("x").withDefault(LocalTime.NOON),
                XiniKey.ofDateTime("x").withDefault(LocalDateTime.of(2026, 1, 1, 12, 0)),
                XiniKey.ofOffsetDateTime("x").withDefault(OffsetDateTime.parse("2026-01-01T12:00:00Z")));
        assertThat(values).hasSize(13);
    }

    /**
     * Asserts one scalar factory's exact codec and template name.
     *
     * @param key produced key
     * @param codec expected codec identity
     * @param typeName expected template name
     */
    private static void assertFactory(@NotNull final XiniKey<?> key, @NotNull final XiniCodec<?> codec,
                                      @NotNull final String typeName) {
        assertThat(key.codec()).isSameAs(codec);
        assertThat(key.typeName()).isEqualTo(typeName);
    }

    /**
     * Enum fixture for exact-name metadata.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Level {
        /**
         * Debug level.
         */
        DEBUG,
        /**
         * Information level.
         */
        INFO,
        /**
         * Warning level.
         */
        WARN
    }
}
