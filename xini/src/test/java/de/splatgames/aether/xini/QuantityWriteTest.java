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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniRender;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins how quantities and registered quantity records are written through the live configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class QuantityWriteTest {

    /**
     * Header and unit declarations shared by the configurations under test.
     */
    private static final String UNITS = """
            #xini 1
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Frames: int { fr = 1 }
            unit Small: i8 { pip = 1 }
            """;

    /**
     * Text that must not appear in any view of a secret.
     */
    private static final String MARKER = "987654321";

    /**
     * Record holding a count of ticks.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ticks(long count) {
    }

    /**
     * Record holding a count of frames.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Frames(long count) {
    }

    /**
     * Record of a narrow quantity type, wide enough for its base type.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Small(long count) {
    }

    /**
     * Record that no loader registers.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Loose(long count) {
    }

    @ParameterizedTest
    @ValueSource(strings = {"60t", "+60t", "1minute30sec", "2.5sec", "1_000t", "0sec", "-40t",
            "-9223372036854775808t", "9223372036854775807t"})
    @DisplayName("a quantity read and set again leaves the file byte for byte unchanged")
    void aValueReadAndSetAgainKeepsTheBytes(@NotNull final String literal) {
        final String text = UNITS + "delay: Ticks = " + literal + " ; kept\nmaybe: Ticks? = " + literal
                + "\r\ndelays: List<Ticks> = [" + literal + ", 60t]\n"
                + "table: Map<string, Ticks> = { \"a\" = " + literal + " }\n";
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", text));
        final XiniConfig config = load(files);
        config.set("delay", config.getQuantity("delay"));
        config.set("maybe", config.getQuantity("maybe"));
        config.set("delays", config.getList("delays", XiniQuantity.class));
        config.set("table", config.getMap("table", XiniQuantity.class));
        config.set("delay", config.get("delay", Ticks.class));
        config.set("maybe", config.get("maybe", Ticks.class));
        config.set("delays", config.getList("delays", Ticks.class));
        config.set("table", config.getMap("table", Ticks.class));
        config.save();
        assertAll(
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(files.text("app.xini")).isEqualTo(text));
    }

    @ParameterizedTest
    @CsvSource({
            "60t, 80, 80t", "10minute, 13200, 11minute", "10minute, 1210, 1210t", "1minute30sec, 2000, 100sec",
            "5sec, 0, 0sec", "60t, -40, -40t", "2.5sec, 1200, 60sec", "1_000t, 2000, 2_000t",
            "2.5sec, 1201, 60.05sec", "10minute, 1800, 1.5minute"})
    @DisplayName("a changed quantity keeps its unit when a finite decimal in it, else takes the largest exact unit")
    void aChangedQuantityPicksItsUnit(@NotNull final String literal, final long count,
                                      @NotNull final String written) {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", UNITS + "delay: Ticks = " + literal
                + "\nrecord: Ticks = " + literal + "\n"));
        final XiniConfig config = load(files);
        config.set("delay", config.getQuantity("delay").withCount(count));
        config.set("record", new Ticks(count));
        config.save();
        final XiniConfig reloaded = load(files);
        assertAll(
                () -> assertThat(files.text("app.xini")).isEqualTo(UNITS + "delay: Ticks = " + written
                        + "\nrecord: Ticks = " + written + "\n"),
                () -> assertThat(reloaded.getQuantity("delay").count()).isEqualTo(count),
                () -> assertThat(reloaded.get("record", Ticks.class)).isEqualTo(new Ticks(count)));
    }

    @Test
    @DisplayName("a new key of a type that a part of a module exports is written so that the file loads again")
    void aTypeOfAPartIsWrittenWithItsModule() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "app.xini", "#xini 1\n#include 'shop/module.xini'\n",
                "shop/module.xini", "#xini 1\n#module shop\n#include 'money.xini'\n",
                "shop/money.xini", "#xini 1\n#module shop\npub unit Money { cent = 1, eur = 100cent }\n"));
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        config.set("price", XiniQuantity.of(config.snapshot().findQuantityType("shop", "Money"), 300L));
        config.save();
        final XiniConfig reloaded = Xini.load(XiniSource.memory(files, "app.xini"));
        assertAll(
                () -> assertThat(files.text("app.xini"))
                        .isEqualTo("#xini 1\n#include 'shop/module.xini'\nprice: shop::Money = 3eur\n"),
                () -> assertThat(reloaded.getQuantity("price").count()).isEqualTo(300L));
    }

    @Test
    @DisplayName("a narrow base type takes both bounds and zero, and refuses a count outside it")
    void aNarrowBaseTypeTakesItsBoundsAndRefusesMore() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", UNITS + "small: Small = 1pip\n"));
        final XiniConfig config = load(files);
        final XiniType small = config.snapshot().findQuantityType("Small");
        config.set("small", new Small(-128L));
        assertThat(config.getQuantity("small").count()).isEqualTo(-128L);
        config.set("small", XiniQuantity.of(small, 127L));
        assertThat(config.get("small", Small.class)).isEqualTo(new Small(127L));
        config.set("small", new Small(0L));
        assertThat(config.getQuantity("small").count()).isZero();
        final XiniTypeException failure = assertThrows(XiniTypeException.class,
                () -> config.set("small", new Small(128L)));
        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI5002"),
                () -> assertThat(failure.expected()).isEqualTo("Small"),
                () -> assertThat(config.getQuantity("small").count()).isZero(),
                () -> assertThat(config.trySet("small", new Small(-129L)).codes()).containsExactly("XINI5002"),
                () -> assertThat(config.trySet("small", List.of(new Small(1L))).codes())
                        .containsExactly("XINI4001"));
    }

    @Test
    @DisplayName("a value of another type is refused with XINI4001 and nothing changes")
    void aValueOfAnotherTypeIsRefused() {
        final String text = UNITS + "delay: Ticks = 60t\nframe: Frames = 2fr\n";
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", text));
        final XiniConfig config = load(files);
        final XiniQuantity frames = config.getQuantity("frame");
        final List<Object> values = List.of(frames, new Frames(3L), 60, 60L, BigInteger.TEN, "60t",
                java.time.Duration.ofSeconds(3L), List.of(new Ticks(1L)));
        for (final Object value : values) {
            final XiniTypeException failure = assertThrows(XiniTypeException.class,
                    () -> config.set("delay", value), value.getClass().getName());
            assertThat(failure.code()).isEqualTo("XINI4001");
            assertThat(failure.expected()).isEqualTo("Ticks");
            assertThat(config.trySet("delay", value).codes()).containsExactly("XINI4001");
        }
        assertAll(
                () -> assertThat(config.getQuantity("delay").count()).isEqualTo(60L),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(files.text("app.xini")).isEqualTo(text));
    }

    @Test
    @DisplayName("a record names a type through the key, its live value or the first declaration")
    void aRecordFindsItsTypeInOrder() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", UNITS
                + "delay: Ticks = 60t\nwaves: List<Ticks> = [1t]\nplain = 1\n"));
        final XiniConfig config = load(files);
        config.set("delay", new Ticks(40L));
        config.set("waves", List.of(new Ticks(20L), new Ticks(3L)));
        config.set("fresh", new Ticks(1_200L));
        config.set("mixed", Map.of("a", new Ticks(2L)));
        config.save();
        assertAll(
                () -> assertThat(config.getQuantity("delay").count()).isEqualTo(40L),
                () -> assertThat(config.getQuantity("fresh").type().name()).isEqualTo("Ticks"),
                () -> assertThat(files.text("app.xini")).contains("delay: Ticks = 40t\n")
                        .contains("waves: List<Ticks> = [20t, 3t]\n").contains("fresh: Ticks = 1minute\n"),
                () -> assertThat(load(files).get("fresh", Ticks.class)).isEqualTo(new Ticks(1_200L)),
                () -> assertThat(load(files).getMap("mixed", Ticks.class)).containsEntry("a", new Ticks(2L)),
                () -> assertThat(assertThrows(XiniTypeException.class,
                        () -> config.set("plain", new Ticks(2L))).code()).isEqualTo("XINI4001"));
    }

    @Test
    @DisplayName("a list element keeps its own unit when the count is a finite decimal in it, like a single literal")
    void aListElementKeepsItsUnit() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", UNITS
                + "lm: List<Ticks> = [5t]\nmixed: List<Ticks> = [3sec, 2sec, 1t]\n"));
        final XiniConfig config = load(files);
        config.set("lm", List.of(new Ticks(20L)));
        config.set("mixed", List.of(new Ticks(40L), new Ticks(5L), new Ticks(60L), new Ticks(7L)));
        config.save();
        assertThat(files.text("app.xini")).contains("lm: List<Ticks> = [20t]\n")
                .contains("mixed: List<Ticks> = [2sec, 0.25sec, 60t, 7t]\n");
    }

    @Test
    @DisplayName("a record of a type no file declares is refused for a new key with XINI4012")
    void aRecordWithoutADeclaredTypeIsRefusedForANewKey() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", "#xini 1\nplain = 1\n",
                "app.ini", "plain = 1\n"));
        final XiniConfig config = Xini.loader().quantity("Ticks", Ticks.class).load(XiniSource.memory(files,
                "app.xini"));
        final XiniConfig ini = Xini.loader().quantity("Ticks", Ticks.class).load(XiniSource.memory(files,
                "app.ini"));
        final XiniWriteException unnamed = assertThrows(XiniWriteException.class,
                () -> config.set("fresh", new Ticks(2L)));
        assertAll(
                () -> assertThat(unnamed.code()).isEqualTo("XINI4012"),
                () -> assertThat(unnamed.getMessage()).doesNotContain("2t"),
                () -> assertThat(config.find("fresh", Ticks.class)).isNull(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(assertThrows(XiniTypeException.class,
                        () -> config.set("plain", new Ticks(2L))).code()).isEqualTo("XINI4001"),
                () -> assertThat(ini.trySet("fresh", new Ticks(2L)).codes()).containsExactly("XINI4012"));
    }

    @Test
    @DisplayName("a quantity on a new key of an INI-level file is refused with XINI4005")
    void aQuantityAtIniLevelIsRefused() {
        final XiniConfig typed = Xini.parse(UNITS);
        final XiniQuantity ticks = XiniQuantity.of(typed.snapshot().findQuantityType("Ticks"), 2L);
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.ini", "plain = 1\n"));
        final XiniConfig ini = Xini.load(XiniSource.memory(files, "app.ini"));
        assertThat(ini.trySet("fresh", ticks).codes()).containsExactly("XINI4005");
    }

    @Test
    @DisplayName("an unregistered record is an illegal argument")
    void anUnregisteredRecordIsAnIllegalArgument() {
        final XiniConfig config = load(XiniMemoryFiles.of(Map.of("app.xini", UNITS + "delay: Ticks = 60t\n")));
        assertThatThrownBy(() -> config.set("delay", new Loose(1L))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> config.trySet("delay", new Loose(1L)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("in a transaction the second set of a new key keeps the type of the first")
    void aTransactionKeepsTheTypeOfTheFirstSet() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "app.xini", "#xini 1\n#include 'lib.xini'\nunit Ticks: long { t = 1, sec = 20t }\nplain = 1\n",
                "lib.xini", "#xini 1\n#module app.lib\npub unit Ticks: int { tk = 1, beat = 5tk }\n"));
        final XiniConfig config = load(files);
        final XiniType library = config.snapshot().findQuantityType("app.lib", "Ticks");
        final List<XiniType> seen = new ArrayList<>();
        config.edit(tx -> {
            tx.set("fresh", XiniQuantity.of(library, 5L));
            tx.set("fresh", new Ticks(10L));
            seen.add(tx.getQuantity("fresh").type());
            tx.set("other", new Ticks(10L));
            seen.add(tx.getQuantity("other").type());
        });
        config.save();
        assertAll(
                () -> assertThat(seen).containsExactly(library, config.snapshot().findQuantityType("Ticks")),
                () -> assertThat(files.text("app.xini")).contains("fresh: app.lib::Ticks = 2beat\n")
                        .contains("other: Ticks = 10t\n"),
                () -> assertThat(load(files).get("fresh", Ticks.class)).isEqualTo(new Ticks(10L)));
    }

    @Test
    @DisplayName("a secret quantity stays secret, and no refusal, result or event shows an amount")
    void aSecretQuantityStaysSecret() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", UNITS
                + "secret code: Ticks = 1t\nsmall: Small = 1pip\n"));
        final XiniConfig config = load(files);
        final List<XiniChange> events = new ArrayList<>();
        config.onChange(events::add);
        config.set("code", new Ticks(987_654_321L));
        final XiniEditResult refused = config.trySet("code", new Frames(987_654_321L));
        final XiniEditResult wide = config.trySet("small", new Small(987_654_321L));
        final Map<String, Object> views = new LinkedHashMap<>();
        views.put("value", config.getValue("code"));
        views.put("refused", refused);
        views.put("refusedRender", refused.render(XiniRender.plain()));
        views.put("wide", wide.render(XiniRender.plain()));
        views.put("events", events);
        views.put("map", config.toMap());
        assertAll(
                () -> assertThat(config.get("code", Ticks.class)).isEqualTo(new Ticks(987_654_321L)),
                () -> assertThat(config.getValue("code")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(refused.codes()).containsExactly("XINI4001"),
                () -> assertThat(views.toString()).doesNotContain(MARKER),
                () -> assertThat(events).hasSize(1));
    }

    /**
     * Loads the root file of a set of memory files with the test records registered.
     *
     * @param files memory files holding {@code app.xini}
     * @return live configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final XiniMemoryFiles files) {
        return Xini.loader().quantity("Ticks", Ticks.class).quantity("Frames", Frames.class)
                .quantity("Small", Small.class).load(XiniSource.memory(files, "app.xini"));
    }
}
