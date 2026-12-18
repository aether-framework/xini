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

import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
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
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies deterministic template text and default round trips.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniSchemaTemplateTest {

    @Test
    @DisplayName("A representative schema produces exact documented comments, groups and entry spelling.")
    void representativeTemplateIsExact() {
        final XiniSchema schema = XiniSchema.of(
                XiniKey.ofString("name").optional().describedAs("display name"),
                XiniKey.ofInt("server.port").withDefault(8080)
                        .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535"),
                XiniKey.ofString("server.host"))
                .allowAnyBelow("plugins")
                .allowAnyBelow("vendor");

        assertThat(schema.toTemplate()).isEqualTo("""
                #xini 1
                ; display name
                ; optional
                ; name: string =

                [server]
                ; must be between 1 and 65535
                port: int = 8080

                ; required
                ; host: string =

                ; any key below plugins is accepted
                ; any key below vendor is accepted
                """);
    }

    @Test
    @DisplayName("Empty schemas and unspellable defaults retain exact safe template forms.")
    void emptyAndUnspellableTemplatesAreSafe() {
        assertThat(XiniSchema.of().toTemplate()).isEqualTo("#xini 1\n");
        assertThat(XiniSchema.of(XiniKey.ofDouble("number").withDefault(Double.NaN)).toTemplate())
                .isEqualTo("#xini 1\n; number: double =\n; default: set by the application\n");
        assertThat(XiniSchema.of(XiniKey.ofString("text").withDefault("\uD800")).toTemplate())
                .isEqualTo("#xini 1\n; text: string =\n; default: set by the application\n");
    }

    @Test
    @DisplayName("Required template entries each produce one missing-key diagnostic.")
    void requiredTemplateEntriesRemainMissing() {
        final XiniSchema schema = XiniSchema.of(
                XiniKey.ofString("host"), XiniKey.ofInt("server.port"), XiniKey.ofBoolean("enabled").optional());
        final XiniLoadResult result = de.splatgames.aether.xini.Xini.loader()
                .schema(schema).unknownKeys(UnknownKeys.ERROR)
                .tryLoad(XiniSource.text("template.xini", schema.toTemplate()));

        assertThat(result.codes()).containsExactly("XINI5060", "XINI5060");
    }

    @Test
    @DisplayName("String literals safely escape controls and preserve supplementary text.")
    void stringSpellingEscapesRequiredCharacters() {
        final String directionality = Character.toString(0x202E);
        final String value = "a\"b\\c\n\t" + directionality + "😀";
        final String template = XiniSchema.of(XiniKey.ofString("text").withDefault(value)).toTemplate();

        assertThat(template).contains("text: string = \"a\\\"b\\\\c\\n\\t\\u{202E}😀\"");
        assertThat(load(XiniKey.ofString("text").withDefault(value)).getString("text")).isEqualTo(value);
    }

    @Test
    @DisplayName("Every supported scalar, enum and list representative survives load and typed-key decode.")
    void spellableDefaultsRoundTrip() {
        roundTrip(XiniKey.ofBoolean("value").withDefault(true));
        roundTrip(XiniKey.ofInt("value").withDefault(Integer.MIN_VALUE));
        roundTrip(XiniKey.ofLong("value").withDefault(Long.MAX_VALUE));
        roundTrip(XiniKey.ofFloat("value").withDefault(-0.5F));
        roundTrip(XiniKey.ofDouble("value").withDefault(1e300));
        roundTrip(XiniKey.ofBigInt("value").withDefault(new BigInteger("123456789012345678901234567890")));
        roundTrip(XiniKey.ofDuration("value").withDefault(Duration.ofMillis(1_500)));
        roundTrip(XiniKey.ofDuration("value").withDefault(Duration.ofDays(400)));
        roundTrip(XiniKey.ofSize("value").withDefault(1_536L));
        roundTrip(XiniKey.ofDate("value").withDefault(LocalDate.of(2026, 2, 28)));
        roundTrip(XiniKey.ofTime("value").withDefault(LocalTime.of(23, 59, 59, 1)));
        roundTrip(XiniKey.ofDateTime("value").withDefault(LocalDateTime.of(2026, 2, 28, 23, 59, 59)));
        roundTrip(XiniKey.ofOffsetDateTime("value").withDefault(OffsetDateTime.of(
                2026, 2, 28, 23, 59, 59, 0, ZoneOffset.ofHoursMinutes(5, 30))));
        roundTrip(XiniKey.ofString("value").withDefault(""));
        roundTrip(XiniKey.ofEnum("value", Level.class).withDefault(Level.INFO));
        roundTrip(XiniKey.ofList("value", XiniCodecs.INT).withDefault(List.of(1, 2)));
        roundTrip(XiniKey.ofList("value", XiniCodecs.INT).withDefault(List.of()));

        final XiniKey<BigDecimal> decimal = XiniKey.ofDecimal("value").withDefault(new BigDecimal("1.50"));
        assertThat(load(decimal).get(decimal).compareTo(decimal.defaultValue())).isZero();
    }

    @Test
    @DisplayName("List defaults are emitted as live typed entries.")
    void listDefaultsAreLiveEntries() {
        final XiniSchema schema = XiniSchema.of(XiniKey.ofList("value", XiniCodecs.INT).withDefault(List.of(1, 2)));

        assertThat(schema.toTemplate()).isEqualTo("#xini 1\nvalue: List<int> = [1, 2]\n");
    }

    @Test
    @DisplayName("Canonical path spelling is preserved for quoted section names.")
    void quotedSectionPathUsesCanonicalHeader() {
        assertThat(XiniSchema.of(XiniKey.ofInt("\"my sec\".port").withDefault(7)).toTemplate())
                .contains("[\"my sec\"]\nport: int = 7\n");
    }

    /**
     * Loads a generated template with strict unknown-key handling.
     *
     * @param key defaulted key
     * @return loaded configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final XiniKey<?> key) {
        final XiniSchema schema = XiniSchema.of(key);
        final XiniLoadResult result = de.splatgames.aether.xini.Xini.loader()
                .schema(schema).unknownKeys(UnknownKeys.ERROR)
                .tryLoad(XiniSource.text("template.xini", schema.toTemplate()));
        assertThat(result.codes()).isEmpty();
        return result.config();
    }

    /**
     * Asserts one default's generated text reloads to an equal typed value.
     *
     * @param <T> value type
     * @param key defaulted typed key
     */
    private static <T> void roundTrip(@NotNull final XiniKey<T> key) {
        assertThat(load(key).get(key)).isEqualTo(key.defaultValue());
    }

    /**
     * Enum fixture for template spelling.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Level {
        /**
         * Information level.
         */
        INFO
    }
}
