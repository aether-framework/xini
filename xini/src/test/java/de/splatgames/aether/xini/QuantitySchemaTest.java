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

import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins schema keys of quantity types, their template, and setting a value through a typed key.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class QuantitySchemaTest {

    /**
     * Header and unit declarations shared by the configurations under test.
     */
    private static final String UNITS = """
            #xini 1
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Frames: int { fr = 1 }
            """;

    /**
     * Text that must not appear in any view of a secret.
     */
    private static final String MARKER = "987654321";

    /**
     * Quantity key of the type {@code Ticks}.
     */
    private static final XiniKey<XiniQuantity> DELAY = XiniKey.ofQuantity("delay", "Ticks");

    /**
     * Port key with a range check.
     */
    private static final XiniKey<Integer> PORT = XiniKey.ofInt("server.port")
            .check(port -> port >= 1 && port <= 65_535, "be between 1 and 65535");

    /**
     * Record holding a count of ticks.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ticks(long count) {
    }

    @ParameterizedTest
    @ValueSource(strings = {"a::Ticks", "int", "1x", "", "bad name"})
    @DisplayName("a quantity key needs a name a quantity type can have")
    void aQuantityKeyNeedsAValidName(@NotNull final String name) {
        assertThatThrownBy(() -> XiniKey.ofQuantity("delay", name)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a quantity key reads a unit that the file names like a type of the prelude")
    void aQuantityKeyTakesANameOfThePrelude() {
        final XiniConfig config = Xini.parse("#xini 1.1\nunit List: long { n = 1 }\ndelay: List = 3n\n");

        assertThat(config.get(XiniKey.ofQuantity("delay", "List")).count()).isEqualTo(3L);
    }

    @Test
    @SuppressWarnings("NullArgumentForNonNullParameter")
    @DisplayName("a quantity key names its nulls and shows names only")
    void aQuantityKeyNamesItsNulls() {
        assertAll(
                () -> assertThatThrownBy(() -> XiniKey.ofQuantity(null, "Ticks")).hasMessage("path"),
                () -> assertThatThrownBy(() -> XiniKey.ofQuantity("delay", null)).hasMessage("typeName"),
                () -> assertThatThrownBy(() -> XiniKey.ofQuantity("", "Ticks"))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThat(DELAY).hasToString("XiniKey[delay: Ticks, required]"),
                () -> assertThat(DELAY.withDefault(ticks(MARKER)).toString()).doesNotContain(MARKER));
    }

    @Test
    @DisplayName("the schema accepts a key of that type name and nothing else")
    void theSchemaAcceptsOnlyTheTypeName() {
        final XiniSchema schema = XiniSchema.of(DELAY);
        final XiniSchema records = XiniSchema.of(XiniKey.of("delay", XiniCodecs.quantityOf("Ticks", Ticks.class)));
        assertAll(
                () -> assertThat(check(schema, "delay: Ticks = 40t\n").hasErrors()).isFalse(),
                () -> assertThat(check(schema, "delay: Ticks? = 40t\n").hasErrors()).isFalse(),
                () -> assertThat(check(records, "delay: Ticks = 2sec\n").config().get("delay", Ticks.class))
                        .isEqualTo(new Ticks(40L)),
                () -> assertWrongType(check(schema, "delay: Frames = 2fr\n")),
                () -> assertWrongType(check(schema, "delay = 40t\n")),
                () -> assertWrongType(check(schema, "delay = 5\n")),
                () -> assertWrongType(check(schema, "delay: List<Ticks> = [40t]\n")),
                () -> assertWrongType(check(records, "delay: Frames = 2fr\n")),
                () -> assertWrongType(check(records, "delay = 40t\n")));
    }

    @Test
    @DisplayName("a default of another type name is refused and its message names types, not amounts")
    void aDefaultOfAnotherTypeIsRefused() {
        final XiniType frames = Xini.parse(UNITS).snapshot().findQuantityType("Frames");
        final XiniQuantity wrong = XiniQuantity.of(frames, Long.parseLong(MARKER));
        assertThatThrownBy(() -> DELAY.withDefault(wrong))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Ticks").hasMessageContaining("Frames").hasMessageNotContaining(MARKER);
    }

    @Test
    @DisplayName("a default of another type name is refused for a key made from a quantity codec as well")
    void aDefaultOfAnotherTypeIsRefusedForACodecKey() {
        final XiniType frames = Xini.parse(UNITS).snapshot().findQuantityType("Frames");
        final XiniQuantity wrong = XiniQuantity.of(frames, Long.parseLong(MARKER));
        final XiniKey<XiniQuantity> key = XiniKey.of("delay", XiniCodecs.quantity("Ticks"));
        assertThatThrownBy(() -> key.withDefault(wrong))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Ticks").hasMessageContaining("Frames").hasMessageNotContaining(MARKER);
    }

    @Test
    @DisplayName("the template declares the type of a default and loads again with the default")
    void theTemplateDeclaresTheTypeOfADefault() {
        final XiniType other = XiniType.quantity("Ticks", XiniType.builtIn("int"),
                List.of(XiniUnit.of("tick", 1L)));
        final XiniSchema schema = XiniSchema.of(
                DELAY.withDefault(ticks("1200")),
                XiniKey.ofQuantity("server.grace", "Ticks").withDefault(ticks("50")),
                XiniKey.ofQuantity("server.other", "Ticks").withDefault(XiniQuantity.of(other, 3L)),
                XiniKey.ofQuantity("server.none", "Ticks").optional(),
                XiniKey.of("server.record", XiniCodecs.quantityOf("Ticks", Ticks.class)).withDefault(new Ticks(1L)));
        final String template = schema.toTemplate();
        final XiniConfig loaded = Xini.loader().schema(schema).load(XiniSource.text("app.xini", template));
        assertAll(
                () -> assertThat(template).isEqualTo("""
                        #xini 1
                        unit Ticks: long { t = 1, sec = 20t, minute = 1200t }
                        delay: Ticks = 1minute

                        [server]
                        grace: Ticks = 50t

                        ; other: Ticks =
                        ; default: set by the application

                        ; optional
                        ; none: Ticks =

                        ; record =
                        ; default: set by the application
                        """),
                () -> assertThat(loaded.get(DELAY).count()).isEqualTo(1_200L),
                () -> assertThat(loaded.getQuantity("server.grace").count()).isEqualTo(50L));
    }

    @Test
    @DisplayName("set with a key checks its rules before anything changes")
    void setWithAKeyChecksItsRules() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", "#xini 1\n[server]\nport = 80\n"));
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        config.set(PORT, 9090);
        final XiniTypeException violated = assertThrows(XiniTypeException.class, () -> config.set(PORT, 70_000));
        final XiniKey<Integer> throwing = XiniKey.ofInt("server.port").check(port -> {
            throw new IllegalStateException("boom " + port);
        }, "be accepted");
        final XiniTypeException thrown = assertThrows(XiniTypeException.class, () -> config.set(throwing, 1));
        assertAll(
                () -> assertThat(config.getInt("server.port")).isEqualTo(9_090),
                () -> assertThat(violated.code()).isEqualTo("XINI5062"),
                () -> assertThat(violated.getMessage()).contains("be between 1 and 65535").doesNotContain("70000"),
                () -> assertThat(violated.render()).doesNotContain("70000"),
                () -> assertThat(thrown.code()).isEqualTo("XINI5062"),
                () -> assertThat(thrown.render()).contains("IllegalStateException").doesNotContain("boom"),
                () -> assertThat(config.unsavedChanges()).extracting(Object::toString).containsExactly("server.port"));
        config.section("server").set(XiniKey.ofInt("port"), 8080);
        config.save();
        assertThat(files.text("app.xini")).isEqualTo("#xini 1\n[server]\nport = 8080\n");
    }

    @Test
    @DisplayName("set with a key writes the type the key names, and refuses what the key would not read")
    void setWithAQuantityKeyChecksTheType() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", UNITS + "delay: Ticks = 60t\n"));
        final XiniConfig config = Xini.loader().quantity("Ticks", Ticks.class)
                .load(XiniSource.memory(files, "app.xini"));
        final XiniQuantity frames = XiniQuantity.of(config.snapshot().findQuantityType("Frames"), 2L);
        final XiniKey<Ticks> record = XiniKey.of("fresh", XiniCodecs.quantityOf("Ticks", Ticks.class));
        config.set(DELAY, config.getQuantity("delay").withCount(1_200L));
        config.set(record, new Ticks(40L));
        final XiniKey<Integer> disagreeing = XiniKey.of("odd",
                XiniCodec.of(section -> 1, (value, out) -> out.value("x")));
        final XiniTypeException unreadable = assertThrows(XiniTypeException.class, () -> config.set(disagreeing, 1));
        final XiniTypeException present = assertThrows(XiniTypeException.class,
                () -> config.set("delay", frames));
        final XiniTypeException wrongType = assertThrows(XiniTypeException.class, () -> config.set(DELAY, frames));
        config.save();
        assertAll(
                () -> assertThat(wrongType.code()).isEqualTo("XINI5061"),
                () -> assertThat(wrongType.render()).contains("Frames").contains("Ticks"),
                () -> assertThat(wrongType.getCause()).isInstanceOf(IllegalArgumentException.class),
                () -> assertThat(assertThrows(XiniTypeException.class,
                        () -> config.set(XiniKey.ofQuantity("other", "Ticks"), frames)).code())
                        .isEqualTo("XINI5061"),
                () -> assertThat(present.code()).isEqualTo("XINI4001"),
                () -> assertThat(unreadable.code()).isEqualTo("XINI5061"),
                () -> assertThat(config.find("odd", XiniQuantity.class)).isNull(),
                () -> assertThat(config.find("other", XiniQuantity.class)).isNull(),
                () -> assertThat(files.text("app.xini"))
                        .isEqualTo(UNITS + "delay: Ticks = 1200t\nfresh: Ticks = 2sec\n"));
    }

    @Test
    @DisplayName("set with a key inside edit joins the transaction, and a refusal leaves the configuration unchanged")
    void setWithAKeyInsideEdit() {
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 80\n");
        config.edit(tx -> tx.set(PORT, 81));
        final XiniTypeException failure = assertThrows(XiniTypeException.class, () -> config.edit(tx -> {
            tx.set(PORT, 82);
            tx.section("server").set(XiniKey.ofInt("port").check(port -> port < 10, "be small"), 83);
        }));
        config.edit(tx -> config.set(PORT, 84));
        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI5062"),
                () -> assertThat(config.getInt("server.port")).isEqualTo(84),
                () -> assertThatThrownBy(() -> config.edit(tx -> tx.set(PORT, 0)))
                        .isInstanceOf(XiniTypeException.class),
                () -> assertThat(config.getInt("server.port")).isEqualTo(84));
    }

    @Test
    @DisplayName("a secret value set through a key stays secret and no refusal shows it")
    void aSecretSetThroughAKeyStaysSecret() {
        final XiniConfig config = Xini.parse(UNITS + "secret code: Ticks = 1t\n");
        final XiniKey<XiniQuantity> code = XiniKey.ofQuantity("code", "Ticks").check(
                quantity -> quantity.count() < 10L, "be small");
        final XiniKey<XiniQuantity> open = XiniKey.ofQuantity("code", "Ticks");
        final XiniQuantity large = config.getQuantity("code").withCount(Long.parseLong(MARKER));
        final XiniTypeException failure = assertThrows(XiniTypeException.class, () -> config.set(code, large));
        config.set(open, large);
        assertAll(
                () -> assertThat(failure.toString()).doesNotContain(MARKER),
                () -> assertThat(failure.render()).doesNotContain(MARKER),
                () -> assertThat(config.getValue("code")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(config.get(open).count()).isEqualTo(987_654_321L));
    }

    @Test
    @SuppressWarnings("NullArgumentForNonNullParameter")
    @DisplayName("set with a key names its nulls")
    void setWithAKeyNamesItsNulls() {
        final XiniConfig config = Xini.parse("#xini 1\n");
        assertAll(
                () -> assertThatThrownBy(() -> config.set((XiniKey<Integer>) null, 1)).hasMessage("key"),
                () -> assertThatThrownBy(() -> config.set(PORT, null)).hasMessage("value"),
                () -> assertThatThrownBy(() -> config.section("a").set(PORT, null)).hasMessage("value"));
    }

    /**
     * Creates a quantity of the shared {@code Ticks} type.
     *
     * @param count decimal count in ticks
     * @return quantity
     */
    @NotNull
    private static XiniQuantity ticks(@NotNull final String count) {
        return XiniQuantity.of(Xini.parse(UNITS).snapshot().findQuantityType("Ticks"), Long.parseLong(count));
    }

    /**
     * Loads one body under the shared units with a schema.
     *
     * @param schema schema to apply
     * @param body keys below the unit declarations
     * @return load result
     */
    @NotNull
    private static XiniLoadResult check(@NotNull final XiniSchema schema, @NotNull final String body) {
        return Xini.loader().schema(schema).unknownKeys(UnknownKeys.ALLOW).quantity("Ticks", Ticks.class)
                .tryLoad(XiniSource.text("app.xini", UNITS + body));
    }

    /**
     * Requires a load that fails with one wrong-type diagnostic naming the quantity type.
     *
     * @param result load result
     */
    private static void assertWrongType(@NotNull final XiniLoadResult result) {
        assertThat(result.codes()).filteredOn(code -> code.startsWith("XINI50")).containsExactly("XINI5061");
        assertThat(result.diagnostics()).filteredOn(diagnostic -> "XINI5061".equals(diagnostic.code()))
                .singleElement().satisfies(diagnostic -> assertThat(diagnostic.message()).contains("Ticks"));
    }
}
