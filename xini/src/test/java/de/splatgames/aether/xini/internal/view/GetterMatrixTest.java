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

package de.splatgames.aether.xini.internal.view;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins strict typed access across representative scalar, composite and failure rows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GetterMatrixTest {

    /**
     * Directory used for public disk-loading checks.
     */
    @TempDir
    private Path tempDir;

    @Test
    void classifiesIniValuesWithoutChangingTheirStringView() {
        final XiniConfig config = Xini.load(XiniSource.text("matrix.ini", """
                port = 8080
                quoted = "8080"
                zip = 01234
                debug = yes
                flag
                empty =
                """));
        assertAll(
                () -> assertThat(config.getInt("port")).isEqualTo(8080),
                () -> assertThat(config.getLong("port")).isEqualTo(8080L),
                () -> assertThat(config.getDouble("port")).isEqualTo(8080.0),
                () -> assertThat(config.getBigInt("port")).isEqualTo(new BigInteger("8080")),
                () -> assertThat(config.getString("port")).isEqualTo("8080"),
                () -> assertThat(config.getValue("port").type().name()).isEqualTo("int"),
                () -> assertCode("XINI5001", () -> config.getInt("quoted")),
                () -> assertCode("XINI5001", () -> config.getInt("zip")),
                () -> assertCode("XINI5001", () -> config.getBoolean("debug")),
                () -> assertThat(config.getString("flag")).isEmpty(),
                () -> assertThat(config.findString("flag")).isEmpty(),
                () -> assertThat(config.getString("flag", "fallback")).isEmpty(),
                () -> assertThat(config.getValue("flag")).isEqualTo(XiniValue.of("")),
                () -> assertCode("XINI5001", () -> config.getInt("flag", 5)),
                () -> assertThat(config.getString("empty")).isEmpty());
    }

    @Test
    void preservesDeclaredKindsAndDecodesDeclaredPathAsString() {
        final XiniConfig config = Xini.load(XiniSource.text("matrix.xini", """
                #xini 1
                text: string = 8080
                p: path = 'C:\\x'
                optional: path?
                """));
        assertAll(
                () -> assertThat(config.getString("text")).isEqualTo("8080"),
                () -> assertCode("XINI5001", () -> config.getInt("text")),
                () -> assertThat(config.getString("p")).isEqualTo("C:\\x"),
                () -> assertThat(config.get("p", Path.class)).isEqualTo(Path.of("C:\\x")),
                () -> assertThat(config.has("optional")).isTrue(),
                () -> assertThat(config.hasKey("optional")).isFalse(),
                () -> assertThat(config.findString("optional")).isNull(),
                () -> assertThat(config.getString("optional", "fallback")).isEqualTo("fallback"),
                () -> assertThat(config.findEntry("optional")).isNull());
    }

    @Test
    void convertsStrictNumericTemporalAndCompositeValues() {
        final XiniConfig config = Xini.load(XiniSource.text("matrix.xini", """
                #xini 1
                whole = 5
                decimal = 0.10
                timeout = 30s
                values = [1, 2]
                weights = {b = 1, "a key" = 300}
                """));
        assertAll(
                () -> assertThat(config.get("whole", Byte.class)).isEqualTo((byte) 5),
                () -> assertThat(config.get("whole", Short.class)).isEqualTo((short) 5),
                () -> assertThat(config.getBigInt("whole")).isEqualTo(new BigInteger("5")),
                () -> assertThat(config.getDecimal("decimal")).isEqualTo(new BigDecimal("0.10")),
                () -> assertThat(config.getDuration("timeout")).isEqualTo(Duration.ofSeconds(30)),
                () -> assertThat(config.getList("values", Long.class)).containsExactly(1L, 2L),
                () -> assertThat(config.getList("values", String.class)).containsExactly("1", "2"),
                () -> assertThat(config.getMap("weights", Integer.class).keySet())
                        .containsExactly("b", "a key"),
                () -> assertThat(config.getMap("weights", Integer.class).values())
                        .containsExactly(1, 300),
                () -> assertCode("XINI5002", () -> config.getMap("weights", Byte.class)),
                () -> assertThatThrownBy(() -> config.get("missing", Object.class))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("unsupported type: java.lang.Object"));
    }

    @Test
    void readsTemporalAndTextRuleTargetsThroughTheFacade() {
        final XiniConfig config = Xini.load(XiniSource.text("matrix.xini", """
                #xini 1
                date = 2026-10-06
                time = 12:30:15
                datetime = 2026-10-06T12:30:15
                offset = 2026-10-06T12:30:15Z
                character: char = x
                uuid: string = "123e4567-e89b-12d3-a456-426614174000"
                uri: string = "https://example.test/settings"
                """));
        assertAll(
                () -> assertThat(config.getDate("date")).isEqualTo(LocalDate.of(2026, 10, 6)),
                () -> assertThat(config.getTime("time")).isEqualTo(LocalTime.of(12, 30, 15)),
                () -> assertThat(config.getDateTime("datetime")).isEqualTo(LocalDateTime.of(2026, 10, 6, 12, 30, 15)),
                () -> assertThat(config.getOffsetDateTime("offset"))
                        .isEqualTo(OffsetDateTime.parse("2026-10-06T12:30:15Z")),
                () -> assertThat(config.get("offset", Instant.class))
                        .isEqualTo(Instant.parse("2026-10-06T12:30:15Z")),
                () -> assertThat(config.get("character", Character.class)).isEqualTo('x'),
                () -> assertThat(config.get("uuid", UUID.class))
                        .isEqualTo(UUID.fromString("123e4567-e89b-12d3-a456-426614174000")),
                () -> assertThat(config.get("uri", URI.class)).isEqualTo(URI.create("https://example.test/settings")));
    }

    @Test
    void reportsCompositeRequestedTypesAndOnlyOffersAvailableLenientReads() {
        final XiniConfig config = Xini.parse("""
                five = 5
                m = {a = "1", b = "2"}
                modes = ["fast", "read-only"]
                """);
        final XiniTypeException list = assertThrows(
                XiniTypeException.class, () -> config.getList("five", Integer.class));
        final XiniTypeException map = assertThrows(
                XiniTypeException.class, () -> config.getMap("five", Integer.class));
        final XiniTypeException mapElements = assertThrows(
                XiniTypeException.class, () -> config.getMap("m", Integer.class));
        final XiniTypeException enumElements = assertThrows(
                XiniTypeException.class, () -> config.getList("modes", Mode.class));
        assertAll(
                () -> assertThat(list.expected()).isEqualTo("List<int>"),
                () -> assertThat(list.found()).isEqualTo("int"),
                () -> assertThat(map.expected()).isEqualTo("Map<string, int>"),
                () -> assertThat(map.found()).isEqualTo("int"),
                () -> assertThat(mapElements.getMessage()).doesNotContain("lenient accessor"),
                () -> assertThat(enumElements.getMessage()).contains("lenient accessor"),
                () -> assertThat(config.lenient().getList("modes", Mode.class))
                        .containsExactly(Mode.FAST, Mode.READ_ONLY));
    }

    @Test
    void reportsRangeAndExactnessFailuresWithoutDefaulting() {
        final XiniConfig config = Xini.load(XiniSource.text("matrix.xini", """
                #xini 1
                wide = 3000000000L
                inexact = 9007199254740993
                tiny = 1e-50
                fixed = 0.1D
                decimal = 1.0
                nan = NaN
                empty = []
                """));
        assertAll(
                () -> assertCode("XINI5002", () -> config.getInt("wide", 1)),
                () -> assertCode("XINI5002", () -> config.getDouble("inexact")),
                () -> assertCode("XINI5002", () -> config.getFloat("tiny")),
                () -> assertCode("XINI5001", () -> config.getFloat("fixed")),
                () -> assertCode("XINI5001", () -> config.getInt("decimal")),
                () -> assertCode("XINI5001", () -> config.getDecimal("nan")),
                () -> assertThat(config.getList("empty", Integer.class)).isEmpty(),
                () -> assertThat(config.getList("empty", URI.class)).isEmpty());
    }

    @Test
    void fallbacksApplyOnlyToAbsenceAndCollectionsAreCopied() {
        final XiniConfig config = Xini.parse("host = localhost\n");
        final List<String> listFallback = new java.util.ArrayList<>(List.of("a"));
        final Map<String, Integer> mapFallback = new java.util.LinkedHashMap<>(Map.of("a", 1));
        final List<String> list = config.getList("missing", String.class, listFallback);
        final Map<String, Integer> map = config.getMap("missing", Integer.class, mapFallback);
        listFallback.add("b");
        mapFallback.put("b", 2);
        assertAll(
                () -> assertCode("XINI5001", () -> config.getInt("host", 1)),
                () -> assertThat(list).containsExactly("a"),
                () -> assertThat(map).containsExactlyEntriesOf(Map.of("a", 1)),
                () -> assertThatThrownBy(() -> list.add("x"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> config.getList("host", String.class, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("fallback"));
    }

    @Test
    void coversRemainingStrictFacadeRowsAndAllTriadForms() {
        final XiniConfig config = Xini.load(XiniSource.text("remaining.xini", """
                #xini 1
                fraction = 1.5F
                period = P2D
                small: i8 = 5
                unsigned: u16 = 42
                huge: bigint = 123456789012345678901234567890
                raw = 'single quoted'
                path: path = 'C:\\x'
                uri: uri = "https://example.test/settings"
                character: char = x
                astral: string = "😀"
                multiple: string = "ab"
                malformed: string = "1-1-1-1-1"
                uppercase: string = "123E4567-E89B-12D3-A456-426614174000"
                choices = [1, 2]
                [server]
                port = 8080
                """));
        final XiniTypeException booleanList = assertThrows(
                XiniTypeException.class, () -> config.getList("choices", Boolean.class));
        final XiniTypeException astral = assertThrows(
                XiniTypeException.class, () -> config.get("astral", Character.class));
        final XiniTypeException multiple = assertThrows(
                XiniTypeException.class, () -> config.get("multiple", Character.class));
        assertAll(
                () -> assertThat(config.getFloat("fraction")).isEqualTo(1.5F),
                () -> assertThat(config.get("period", Period.class)).isEqualTo(Period.ofDays(2)),
                () -> assertThat(config.get("small", Byte.class)).isEqualTo((byte) 5),
                () -> assertThat(config.getInt("unsigned")).isEqualTo(42),
                () -> assertThat(config.getBigInt("huge")).isEqualTo(new BigInteger("123456789012345678901234567890")),
                () -> assertThat(config.getString("raw")).isEqualTo("single quoted"),
                () -> assertCode("XINI5001", () -> config.getEnum("path", Mode.class)),
                () -> assertCode("XINI5001", () -> config.getEnum("uri", Mode.class)),
                () -> assertThat(astral.code()).isEqualTo("XINI5002"),
                () -> assertThat(multiple.code()).isEqualTo("XINI5001"),
                () -> assertCode("XINI5001", () -> config.get("malformed", UUID.class)),
                () -> assertThat(config.get("uppercase", UUID.class))
                        .isEqualTo(UUID.fromString("123e4567-e89b-12d3-a456-426614174000")),
                () -> assertThat(booleanList.expected()).isEqualTo("boolean"),
                () -> assertThat(booleanList.getMessage()).contains("at `[0]`"),
                () -> assertCode("XINI5003", () -> config.lenient().getList("choices", Boolean.class)),
                () -> assertMissingCode(() -> config.getInt("server")),
                () -> assertMissingCode(() -> config.getMap("server", Integer.class)),
                () -> assertMissingCode(() -> config.getInt("")),
                () -> assertThat(config.getSize("missing", 3L)).isEqualTo(3L),
                () -> assertThat(config.findSize("missing")).isNull(),
                () -> assertThat(config.get("missing", Integer.class, 4)).isEqualTo(4),
                () -> assertThat(config.find("missing", Integer.class)).isNull());
    }

    @Test
    void pinsIniClassificationAndEnumAndHelpEdges() {
        final XiniConfig config = Xini.load(XiniSource.text("edges.ini", """
                c = 8080 ; default
                n = 1
                exact = FAST
                folded = fast
                classified = NaN
                """));
        final XiniTypeException comment = assertThrows(XiniTypeException.class, () -> config.getInt("c"));
        final XiniTypeException strictBoolean = assertThrows(XiniTypeException.class, () -> config.getBoolean("n"));
        final XiniTypeException strictEnum = assertThrows(
                XiniTypeException.class, () -> config.getEnum("folded", Mode.class));
        assertAll(
                () -> assertThat(config.getString("c")).isEqualTo("8080 ; default"),
                () -> assertThat(comment.getMessage()).doesNotContain("lenient accessor"),
                () -> assertThat(strictBoolean.getMessage()).contains("lenient accessor"),
                () -> assertThat(config.lenient().getBoolean("n")).isTrue(),
                () -> assertThat(config.getEnum("exact", Mode.class)).isEqualTo(Mode.FAST),
                () -> assertThat(strictEnum.code()).isEqualTo("XINI5007"),
                () -> assertThat(strictEnum.getMessage()).contains("constants: `FAST`, `READ_ONLY`"),
                () -> assertThat(strictEnum.getMessage()).contains("lenient accessor"),
                () -> assertCode("XINI5001", () -> config.getEnum("classified", Mode.class)));
    }

    @Test
    void diskLoadedScriptCannotBypassFacadeDenialThroughTypedGetter() throws IOException {
        final Path file = Files.writeString(this.tempDir.resolve("script.xini"),
                "#xini 1\nworkers = ${ cpus * 2 }\n", StandardCharsets.UTF_8);
        final XiniConfig config = Xini.load(file);
        final XiniScriptDeniedException exception = assertThrows(
                XiniScriptDeniedException.class, () -> config.getInt("workers"));
        assertAll(
                () -> assertThat(exception.code()).isEqualTo("XINI5004"),
                () -> assertThat(exception.path().toString()).isEqualTo("workers"),
                () -> assertThat(exception.getMessage()).doesNotContain("cpus * 2"),
                () -> assertScriptDenied(() -> config.getInt("workers", 1)),
                () -> assertScriptDenied(() -> config.findInt("workers")),
                () -> assertScriptDenied(() -> config.get("workers", Integer.class)),
                () -> assertScriptDenied(() -> config.getList("workers", Integer.class)),
                () -> assertScriptDenied(() -> config.getMap("workers", Integer.class)),
                () -> assertScriptDenied(() -> config.getValue("workers")));
    }

    @Test
    void markerlessXiniRetainsTheLevelDiagnosticAtTheFirstCharacter() {
        final XiniConfig config = Xini.load(XiniSource.text("markerless.xini", "key = value\n"));
        final List<Diagnostic> diagnostics = ((ReadView) config).state().diagnostics().all();
        assertThat(diagnostics).singleElement().satisfies(diagnostic -> assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("XINI0005"),
                () -> assertThat(diagnostic.anchorSpan()).isNotNull(),
                () -> assertThat(diagnostic.anchorSpan().start()).isZero()));
    }

    /**
     * Supplies constants used by strict and lenient list conversion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Mode {
        /**
         * Supplies the fast mode.
         */
        FAST,
        /**
         * Supplies the read-only mode.
         */
        READ_ONLY
    }

    /**
     * Requires a facade operation to preserve script denial.
     *
     * @param action facade operation
     */
    private static void assertScriptDenied(@NotNull final Runnable action) {
        final XiniScriptDeniedException exception = assertThrows(XiniScriptDeniedException.class, action::run);
        assertThat(exception.code()).isEqualTo("XINI5004");
    }

    /**
     * Asserts one typed access code without accepting unrelated runtime failures.
     * @param code expected code
     * @param action getter invocation
     */
    private static void assertCode(@NotNull final String code, @NotNull final Runnable action) {
        final XiniTypeException exception = assertThrows(XiniTypeException.class, action::run);
        assertThat(exception.code()).isEqualTo(code);
    }

    /**
     * Asserts required lookup of an absent key or a section-only path.
     * @param action getter invocation
     */
    private static void assertMissingCode(@NotNull final Runnable action) {
        final XiniMissingKeyException exception = assertThrows(XiniMissingKeyException.class, action::run);
        assertThat(exception.code()).isEqualTo("XINI5000");
    }
}
