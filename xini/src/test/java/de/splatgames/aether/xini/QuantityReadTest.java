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

import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniLenient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins how quantities are read through sections, the lenient view and snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuantityReadTest {

    /**
     * Header and unit declarations shared by most configurations under test.
     */
    private static final String UNITS = """
            #xini 1
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Health: int { hp = 1, heart = 2hp }
            """;

    /**
     * Help that points a numeric read at the count.
     */
    private static final String COUNT_HELP = "read it with `getQuantity(path).count()`";

    /**
     * Help that points a numeric read at the lenient view.
     */
    private static final String LENIENT_HELP = "the lenient accessor reads this value";

    /**
     * Text that must not appear in any view of a secret.
     */
    private static final String MARKER = "987654321";

    @Test
    void everyFormReadsAPresentQuantityAndOnlyAbsenceFallsBack() {
        final XiniConfig config = Xini.parse(UNITS + """
                [world]
                respawn: Ticks = 1minute30sec
                grace: Ticks? = 40t
                none: Ticks?
                name = "steve"
                """);
        final XiniSection world = config.section("world");
        final XiniQuantity health = XiniQuantity.of(config.snapshot().findQuantityType("Health"), 3L);
        assertAll(
                () -> assertThat(config.getQuantity("world.respawn").count()).isEqualTo(1_800L),
                () -> assertThat(config.getQuantity("world.respawn").type().name()).isEqualTo("Ticks"),
                () -> assertThat(world.getQuantity("respawn").count()).isEqualTo(1_800L),
                () -> assertThat(world.getQuantity("respawn", health).count()).isEqualTo(1_800L),
                () -> assertThat(world.findQuantity("respawn").count()).isEqualTo(1_800L),
                () -> assertThat(config.snapshot().getQuantity("world.respawn").count()).isEqualTo(1_800L),
                () -> assertThat(config.snapshot().section("world").findQuantity("grace").count()).isEqualTo(40L),
                () -> assertThat(world.getQuantity("grace").type().isOptional()).isFalse(),
                () -> assertThat(world.getQuantity("absent", health)).isSameAs(health),
                () -> assertThat(world.findQuantity("absent")).isNull(),
                () -> assertThat(world.findQuantity("none")).isNull(),
                () -> assertThat(assertThrows(XiniMissingKeyException.class,
                        () -> world.getQuantity("absent")).code()).isEqualTo("XINI5000"),
                () -> assertCode("XINI5001", () -> world.getQuantity("name")),
                () -> assertCode("XINI5001", () -> world.getQuantity("name", health)),
                () -> assertCode("XINI5001", () -> world.findQuantity("name")),
                () -> assertThat(failure(() -> world.getQuantity("name")).expected()).isEqualTo("quantity"),
                () -> assertThat(failure(() -> world.getQuantity("name")).found()).isEqualTo("string"));
    }

    @Test
    void aTransactionReadsQuantities() {
        final XiniConfig config = Xini.parse(UNITS + "delay: Ticks = 60t\n");
        final List<Object> seen = new ArrayList<>();
        config.edit(tx -> {
            seen.add(tx.getQuantity("delay").count());
            seen.add(tx.findQuantity("absent") == null);
            seen.add(tx.lenient().getLong("delay"));
        });
        assertThat(seen).containsExactly(60L, true, 60L);
    }

    @ParameterizedTest
    @CsvSource({
            "i8, -128, 127", "i16, -32768, 32767", "int, -2147483648, 2147483647",
            "long, -9223372036854775808, 9223372036854775807", "u8, 0, 255", "u16, 0, 65535", "u32, 0, 4294967295",
            "u64, 0, 18446744073709551615"})
    void everyBaseTypeIsReadAtBothBoundsAndAtZero(@NotNull final String base, @NotNull final String low,
                                                  @NotNull final String high) {
        final XiniConfig config = Xini.parse("#xini 1\nunit Amount: " + base + " { one = 1 }\nlow: Amount = " + low
                + "one\nhigh: Amount = " + high + "one\nzero: Amount = 0one\n");
        assertAll(
                () -> assertThat(config.getQuantity("low").toBigInteger()).isEqualTo(new BigInteger(low)),
                () -> assertThat(config.getQuantity("high").toBigInteger()).isEqualTo(new BigInteger(high)),
                () -> assertThat(config.getQuantity("zero").count()).isZero(),
                () -> assertThat(config.lenient().getBigInt("high")).isEqualTo(new BigInteger(high)));
    }

    @Test
    void signedFractionalAndVeryLargeCountsAreExact() {
        final XiniConfig config = Xini.parse(UNITS + """
                unit Huge: u64 { one = 1 }
                back: Ticks = -40t
                part: Ticks = 2.5sec
                huge: Huge = 9223372036854775808one
                """);
        assertAll(
                () -> assertThat(config.getQuantity("back").count()).isEqualTo(-40L),
                () -> assertThat(config.getQuantity("part").count()).isEqualTo(50L),
                () -> assertThatThrownBy(() -> config.getQuantity("huge").count())
                        .isInstanceOf(ArithmeticException.class),
                () -> assertCode("XINI5002", () -> config.lenient().getLong("huge")),
                () -> assertThat(config.lenient().getBigInt("huge"))
                        .isEqualTo(new BigInteger("9223372036854775808")));
    }

    @Test
    void strictMeasuresNameTheCountAndNeverTheLenientView() {
        final XiniConfig config = Xini.parse(UNITS + "delay: Ticks = 60t\n");
        final List<Consumer<XiniConfig>> reads = List.of(
                view -> view.getInt("delay"), view -> view.getInt("delay", 1), view -> view.findInt("delay"),
                view -> view.getLong("delay"), view -> view.getFloat("delay"), view -> view.getDouble("delay"),
                view -> view.getDecimal("delay"), view -> view.getBigInt("delay"),
                view -> view.getDuration("delay"), view -> view.getSize("delay"),
                view -> view.get("delay", Byte.class), view -> view.get("delay", Short.class));
        for (final Consumer<XiniConfig> read : reads) {
            final XiniTypeException failure = failure(() -> read.accept(config));
            assertThat(failure.code()).isEqualTo("XINI5001");
            assertThat(failure.found()).isEqualTo("Ticks");
            assertThat(failure).hasMessageContaining(COUNT_HELP);
            assertThat(failure.getMessage()).doesNotContain(LENIENT_HELP);
        }
        assertAll(
                () -> assertThat(config.getString("delay")).isEqualTo("60t"),
                () -> assertThat(failure(() -> config.getBoolean("delay")).getMessage()).doesNotContain(COUNT_HELP));
    }

    @Test
    @DisplayName("strict element reads of quantities name the count, for narrow integers too")
    void strictElementReadsNameTheCount() {
        final XiniConfig config = Xini.parse(UNITS + "delays: List<Ticks> = [60t]\n"
                + "table: Map<string, Ticks> = { \"a\" = 60t }\n");
        final List<Consumer<XiniConfig>> reads = List.of(
                view -> view.getList("delays", Byte.class), view -> view.getList("delays", Short.class),
                view -> view.getList("delays", Integer.class), view -> view.getList("delays", Long.class),
                view -> view.getMap("table", Byte.class), view -> view.getMap("table", Short.class),
                view -> view.getMap("table", Integer.class), view -> view.getMap("table", Long.class));
        for (final Consumer<XiniConfig> read : reads) {
            final XiniTypeException failure = failure(() -> read.accept(config));
            assertThat(failure.code()).isEqualTo("XINI5001");
            assertThat(failure).hasMessageContaining("read the elements as `XiniQuantity` and take `count()` of each");
            assertThat(failure.getMessage()).doesNotContain(LENIENT_HELP).doesNotContain(COUNT_HELP);
        }
    }

    @Test
    void textThatIsALiteralOfADeclaredTypeShowsTheDeclaration() {
        final XiniConfig config = Xini.parse(UNITS + """
                delay = 40t
                health = 3heart
                plain = "soon"
                number = 40
                [world]
                grace = 2sec
                """);
        assertAll(
                () -> assertThat(failure(() -> config.getQuantity("delay"))).hasMessageContaining(
                        "declare the key as `delay: Ticks = 40t`, or read it with "
                                + "`lenient().getQuantity(path, type)`"),
                () -> assertThat(failure(() -> config.getQuantity("world.grace"))).hasMessageContaining(
                        "declare the key as `grace: Ticks = 2sec`"),
                () -> assertThat(failure(() -> config.findQuantity("health"))).hasMessageContaining(
                        "`health: Health = 3heart`"),
                () -> assertThat(failure(() -> config.get("delay", XiniQuantity.class))).hasMessageContaining(
                        "`delay: Ticks = 40t`"),
                () -> assertNoAdvice(failure(() -> config.getQuantity("plain"))),
                () -> assertNoAdvice(failure(() -> config.getQuantity("number"))),
                () -> assertNoAdvice(failure(() -> Xini.parse("#xini 1\ndelay = 40t\n").getQuantity("delay"))));
    }

    @Test
    void classBasedReadsFollowTheQuantityAccessorElementByElement() {
        final XiniConfig config = Xini.parse(UNITS + """
                delay: Ticks = 60t
                waves: List<Ticks> = [1t, 2sec]
                mixed = ["soon", "40t"]
                limits: Map<string, Ticks> = { "a" = 1sec }
                wrong = { "a" = "40t" }
                """);
        assertAll(
                () -> assertThat(config.get("delay", XiniQuantity.class).count()).isEqualTo(60L),
                () -> assertThat(config.tryGet("delay", XiniQuantity.class).valueOrThrow().count()).isEqualTo(60L),
                () -> assertThat(config.getList("waves", XiniQuantity.class)).extracting(XiniQuantity::count)
                        .containsExactly(1L, 40L),
                () -> assertThat(config.getMap("limits", XiniQuantity.class).get("a").count()).isEqualTo(20L),
                () -> assertThat(failure(() -> config.getList("mixed", XiniQuantity.class)))
                        .hasMessageContaining("[0]"),
                () -> assertThat(failure(() -> config.getMap("wrong", XiniQuantity.class)))
                        .hasMessageContaining("[\"a\"]"));
    }

    @Test
    void lenientReadsParseTextWithTheTypeOfTheCaller() {
        final XiniConfig config = Xini.parse(UNITS + """
                typed: Ticks = 1minute
                text = 40T
                number = 40
                unknown = 40xy
                tiny: Health = 1hp
                big = 2147483648hp
                list = ["40t"]
                """);
        final XiniLenient lenient = config.lenient();
        final XiniType ticks = config.snapshot().findQuantityType("Ticks");
        final XiniType health = config.snapshot().findQuantityType("Health");
        final XiniQuantity fallback = XiniQuantity.of(health, 7L);
        assertAll(
                () -> assertThat(lenient.getQuantity("typed", ticks).count()).isEqualTo(1_200L),
                () -> assertThat(lenient.getQuantity("text", ticks).count()).isEqualTo(40L),
                () -> assertThat(lenient.getQuantity("text", ticks.optional()).type()).isEqualTo(ticks),
                () -> assertThat(lenient.getQuantity("text", ticks, fallback).count()).isEqualTo(40L),
                () -> assertThat(lenient.findQuantity("text", ticks).count()).isEqualTo(40L),
                () -> assertThat(lenient.getQuantity("absent", ticks, fallback)).isSameAs(fallback),
                () -> assertThat(lenient.findQuantity("absent", ticks)).isNull(),
                () -> assertThrows(XiniMissingKeyException.class, () -> lenient.getQuantity("absent", ticks)),
                () -> assertCode("XINI5003", () -> lenient.getQuantity("number", ticks)),
                () -> assertCode("XINI5003", () -> lenient.getQuantity("unknown", ticks)),
                () -> assertCode("XINI5003", () -> lenient.getQuantity("unknown", ticks, fallback)),
                () -> assertCode("XINI5003", () -> lenient.findQuantity("unknown", ticks)),
                () -> assertCode("XINI5002", () -> lenient.getQuantity("big", health)),
                () -> assertCode("XINI5001", () -> lenient.getQuantity("list", ticks)),
                () -> assertThat(lenient.getInt("typed")).isEqualTo(1_200),
                () -> assertCode("XINI5003", () -> lenient.getLong("text")),
                () -> assertThat(catchThrowable(() -> lenient.getDuration("typed")))
                        .isInstanceOf(XiniTypeException.class),
                () -> assertThat(catchThrowable(() -> lenient.getDouble("typed")))
                        .isInstanceOf(XiniTypeException.class));
    }

    @Test
    void aTypeWithoutUnitsIsRefusedBeforeAnyLookup() {
        final XiniLenient lenient = Xini.parse(UNITS).lenient();
        final XiniQuantity fallback = XiniQuantity.of(XiniType.quantity("Ticks", XiniType.sized(64, true),
                List.of(XiniUnit.of("t", 1L))), 1L);
        assertAll(
                () -> assertThatThrownBy(() -> lenient.getQuantity("absent", XiniType.STRING))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("string"),
                () -> assertThatThrownBy(() -> lenient.getQuantity("absent", XiniType.DURATION, fallback))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> lenient.findQuantity("absent", XiniType.SIZE))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    void typesAreListedFromTheRootOnAndFoundByNameAndModule() {
        final XiniConfig config = Xini.load(XiniSource.memory(XiniMemoryFiles.of(Map.of(
                "root.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n"
                        + "unit Ticks: long { t = 1 }\nunit Health: int { hp = 1 }\n",
                "a.xini", "#xini 1\n#module app.a\nunit Mana: int { mp = 1 }\nunit Ticks: int { t = 1, sec = 20t }\n",
                "b.xini", "#xini 1\n#module app.b\npub unit Ticks: long { t = 1 }\n")), "root.xini"));
        final XiniSnapshot snapshot = config.snapshot();
        final List<String> listed = new ArrayList<>();
        for (final XiniType type : snapshot.quantityTypes()) {
            listed.add(type.name() + ":" + type.baseType().name() + ":" + type.units().size());
        }
        assertAll(
                () -> assertThat(listed).containsExactly(
                        "Ticks:long:1", "Health:int:1", "Mana:int:1", "Ticks:int:2", "Ticks:long:1"),
                () -> assertThat(snapshot.quantityTypes()).isEqualTo(snapshot.quantityTypes()),
                () -> assertThatThrownBy(() -> snapshot.quantityTypes().clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(snapshot.findQuantityType("Ticks").units()).hasSize(1),
                () -> assertThat(snapshot.findQuantityType("app.a", "Ticks").units()).hasSize(2),
                () -> assertThat(snapshot.findQuantityType("app.b", "Ticks").baseType().name()).isEqualTo("long"),
                () -> assertThat(snapshot.findQuantityType("ticks")).isNull(),
                () -> assertThat(snapshot.findQuantityType("app.a", "Health")).isNull(),
                () -> assertThat(snapshot.findQuantityType("app.c", "Ticks")).isNull(),
                () -> assertThat(snapshot.findQuantityType("not a module", "Ticks")).isNull(),
                () -> assertThat(snapshot.findQuantityType("", "Ticks")).isNull());
    }

    @Test
    void typesOfAnyFileOfAModuleAreReadAsTheTypesOfThatModule() {
        final XiniConfig config = Xini.load(XiniSource.memory(XiniMemoryFiles.of(Map.of(
                "root.xini", "#xini 1\n#include 'shop/module.xini'\nspeed: shop::Velocity = 2kmh\n",
                "shop/module.xini", "#xini 1\n#module shop\n#include 'units.xini'\n#include 'stock.xini'\n",
                "shop/units.xini", "#xini 1\n#module shop\npub unit Velocity { mph = 1, kmh = 3mph }\n",
                "shop/stock.xini", "#xini 1\n#module shop\n[stock]\nbelt: Velocity = 4mph\n")),
                "root.xini"));
        final XiniSnapshot snapshot = config.snapshot();
        assertAll(
                () -> assertThat(config.getQuantity("speed").count()).isEqualTo(6L),
                () -> assertThat(config.getQuantity("speed").type().name()).isEqualTo("Velocity"),
                () -> assertThat(config.section("stock").getQuantity("belt").count()).isEqualTo(4L),
                () -> assertThat(snapshot.findQuantityType("shop", "Velocity").units()).hasSize(2),
                () -> assertThat(snapshot.quantityTypes()).hasSize(1));
    }

    @Test
    void aFileWithoutAHeaderDeclaresNoTypes() {
        final XiniSnapshot snapshot = Xini.load(XiniSource.text("app.ini", "unit = 1\ndelay = 40t\n")).snapshot();
        assertThat(snapshot.quantityTypes()).isEmpty();
        assertThat(snapshot.findQuantityType("Ticks")).isNull();
    }

    @Test
    void anOldSnapshotKeepsItsTypesAfterAReload() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "root.xini", "#xini 1\nunit Ticks: long { t = 1 }\ndelay: Ticks = 4t\n"));
        final XiniConfig config = Xini.load(XiniSource.memory(files, "root.xini"));
        final XiniSnapshot old = config.snapshot();
        files.put("root.xini", "#xini 1\nunit Mana: int { mp = 1 }\ndelay: Mana = 5mp\n");
        config.reload();
        assertAll(
                () -> assertThat(old.quantityTypes()).extracting(XiniType::name).containsExactly("Ticks"),
                () -> assertThat(config.snapshot().quantityTypes()).extracting(XiniType::name)
                        .containsExactly("Mana"),
                () -> assertThat(old.getQuantity("delay").count()).isEqualTo(4L),
                () -> assertThat(config.getQuantity("delay").count()).isEqualTo(5L));
    }

    @Test
    void mapsHoldTheQuantityAndMaskASecretOne() {
        final XiniConfig config = Xini.parse(UNITS + "delay: Ticks = 60t\nsecret code: Ticks = " + MARKER + "t\n");
        assertAll(
                () -> assertThat(config.toMap().get(XiniPath.of("delay").toString()))
                        .isEqualTo(config.getQuantity("delay")),
                () -> assertThat(config.toTree().get("delay")).isEqualTo(config.getQuantity("delay")),
                () -> assertThat(config.toMap().get("code")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(config.toTree().get("code")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(config.toMap().toString()).doesNotContain(MARKER),
                () -> assertThat(config.toTree().toString()).doesNotContain(MARKER));
    }

    @Test
    @DisplayName("a secret quantity is readable, and no failure shows its text or advice that depends on it")
    void secretsAreReadableAndNeverQuoted() {
        final XiniConfig config = Xini.parse(UNITS + "secret code: Ticks = " + MARKER + "t\n"
                + "secret text = " + MARKER + "t\nsecret bad = \"" + MARKER + "xy\"\n"
                + "secret list = [\"" + MARKER + "t\"]\nsecret map = { \"k" + MARKER + "\" = \"" + MARKER + "t\" }\n");
        final XiniLenient lenient = config.lenient();
        final XiniType ticks = config.snapshot().findQuantityType("Ticks");
        final XiniType health = config.snapshot().findQuantityType("Health");
        final XiniQuantity fallback = XiniQuantity.of(ticks, 1L);
        assertThat(config.getQuantity("code").count()).isEqualTo(987_654_321L);
        assertThat(lenient.getQuantity("text", ticks).count()).isEqualTo(987_654_321L);
        final List<Runnable> failures = List.of(
                () -> config.getQuantity("text"), () -> config.getQuantity("text", fallback),
                () -> config.findQuantity("text"), () -> config.get("text", XiniQuantity.class),
                () -> config.getList("list", XiniQuantity.class), () -> config.getMap("map", XiniQuantity.class),
                () -> config.getInt("code"), () -> config.getDuration("code"),
                () -> lenient.getQuantity("bad", ticks), () -> lenient.getQuantity("bad", ticks, fallback),
                () -> lenient.findQuantity("bad", ticks), () -> lenient.getQuantity("code", health),
                () -> lenient.getDouble("code"));
        for (final Runnable read : failures) {
            final XiniTypeException failure = failure(read);
            assertThat(failure.toString()).doesNotContain(MARKER).doesNotContain("declare the key");
            assertThat(failure.render()).doesNotContain(MARKER);
            assertThat(failure.diagnostics().toString()).doesNotContain(MARKER);
            assertThat(failure.getCause()).isNull();
        }
        assertThat(failure(() -> config.getInt("code"))).hasMessageContaining(COUNT_HELP);
        assertThat(config.getValue("code").toString()).doesNotContain(MARKER);
    }

    @Test
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void theNewAccessorsNameTheirNulls() {
        final XiniConfig config = Xini.parse(UNITS + "delay: Ticks = 60t\n");
        final XiniLenient lenient = config.lenient();
        final XiniSnapshot snapshot = config.snapshot();
        final XiniType ticks = snapshot.findQuantityType("Ticks");
        assertAll(
                () -> assertThatThrownBy(() -> config.getQuantity(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.findQuantity(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.getQuantity("delay", null)).hasMessage("fallback"),
                () -> assertThatThrownBy(() -> lenient.getQuantity(null, ticks)).hasMessage("path"),
                () -> assertThatThrownBy(() -> lenient.getQuantity("a..b", null)).hasMessage("quantityType"),
                () -> assertThatThrownBy(() -> lenient.findQuantity("a..b", null)).hasMessage("quantityType"),
                () -> assertThatThrownBy(() -> lenient.getQuantity("a..b", ticks, null)).hasMessage("fallback"),
                () -> assertThatThrownBy(() -> snapshot.findQuantityType(null)).hasMessage("name"),
                () -> assertThatThrownBy(() -> snapshot.findQuantityType(null, "Ticks")).hasMessage("module"),
                () -> assertThatThrownBy(() -> snapshot.findQuantityType("app", null)).hasMessage("name"));
    }

    /**
     * Requires a failure that offers neither form of advice.
     *
     * @param failure observed failure
     */
    private static void assertNoAdvice(@NotNull final XiniTypeException failure) {
        assertThat(failure.code()).isEqualTo("XINI5001");
        assertThat(failure.getMessage()).doesNotContain("declare the key").doesNotContain("getQuantity(path");
    }

    /**
     * Requires a type failure with one code.
     *
     * @param code expected code
     * @param action read that fails
     */
    private static void assertCode(@NotNull final String code, @NotNull final Runnable action) {
        assertThat(failure(action).code()).isEqualTo(code);
    }

    /**
     * Runs a read that fails.
     *
     * @param action read that fails
     * @return observed type failure
     */
    @NotNull
    private static XiniTypeException failure(@NotNull final Runnable action) {
        return assertThrows(XiniTypeException.class, action::run);
    }
}
