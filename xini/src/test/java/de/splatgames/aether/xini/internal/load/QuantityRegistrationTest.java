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


package de.splatgames.aether.xini.internal.load;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.invoke.MethodHandles;
import java.math.BigInteger;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins how a loader registers records for quantity types and refuses records too narrow for a declared type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuantityRegistrationTest {

    /**
     * Valid record of a long count.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ticks(long count) {
    }

    /**
     * Second valid record, of an int count.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Frames(int count) {
    }

    /**
     * Record without components.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NoComponent() {
    }

    /**
     * Record with two components.
     *
     * @param count first count
     * @param other second count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TwoComponents(long count, long other) {
    }

    /**
     * Record with a char component.
     *
     * @param count character
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CharComponent(char count) {
    }

    /**
     * Record with a boxed component.
     *
     * @param count boxed count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BoxedComponent(Long count) {
    }

    /**
     * Record with a float component.
     *
     * @param count floating count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record FloatComponent(float count) {
    }

    /**
     * Package-private record, reachable only with a lookup of its own package.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Hidden(long count) {
    }

    /**
     * Record of a byte count.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ByteCount(byte count) {
    }

    /**
     * Record of a short count.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ShortCount(short count) {
    }

    /**
     * Record of an unbounded count.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BigCount(@NotNull BigInteger count) {
    }

    @ParameterizedTest
    @ValueSource(classes = {NoComponent.class, TwoComponents.class, CharComponent.class, BoxedComponent.class,
            FloatComponent.class})
    @SuppressWarnings({"unchecked", "rawtypes"})
    void everyWrongShapeIsRefusedByEveryEntryPoint(@NotNull final Class<?> type) {
        final Class<? extends Record> record = (Class) type;
        final String message = "must have exactly one component of type byte, short, int, long or java.math.BigInteger";
        assertAll(
                () -> assertRefused(() -> Xini.loader().quantity("Ticks", record), message),
                () -> assertRefused(() -> XiniCodecs.quantityOf("Ticks", record), message),
                () -> assertRefused(() -> BindOptions.defaults().withQuantity("Ticks", record), message));
    }

    @ParameterizedTest
    @ValueSource(strings = {"a::Ticks", "int", "", "1Ticks", "Ti cks"})
    void aTextThatCannotNameAQuantityTypeIsRefused(@NotNull final String name) {
        assertAll(
                () -> assertRefused(() -> Xini.loader().quantity(name, Ticks.class), "not a quantity type name"),
                () -> assertRefused(() -> XiniCodecs.quantity(name), "not a quantity type name"),
                () -> assertRefused(() -> XiniCodecs.quantityOf(name, Ticks.class), "not a quantity type name"),
                () -> assertRefused(() -> BindOptions.defaults().withQuantity(name, Ticks.class),
                        "not a quantity type name"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"List", "Map"})
    void aNameThatAFileMayTakeIsAccepted(@NotNull final String name) {
        assertAll(
                () -> assertThat(Xini.loader().quantity(name, Ticks.class)).isNotNull(),
                () -> assertThat(XiniCodecs.quantity(name)).isNotNull(),
                () -> assertThat(XiniCodecs.quantityOf(name, Ticks.class)).isNotNull(),
                () -> assertThat(BindOptions.defaults().withQuantity(name, Ticks.class)).isNotNull());
    }

    @Test
    @SuppressWarnings("DataFlowIssue")
    void nullArgumentsAreNamedBeforeAnyLookup() {
        assertAll(
                () -> assertThatThrownBy(() -> Xini.loader().quantity(null, Ticks.class))
                        .isInstanceOf(NullPointerException.class).hasMessage("typeName"),
                () -> assertThatThrownBy(() -> Xini.loader().quantity("Ticks", null))
                        .isInstanceOf(NullPointerException.class).hasMessage("recordType"),
                () -> assertThatThrownBy(() -> Xini.loader().quantity("int", Ticks.class, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("lookup"),
                () -> assertThatThrownBy(() -> XiniCodecs.quantity(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("typeName"),
                () -> assertThatThrownBy(() -> XiniCodecs.quantityOf("int", null))
                        .isInstanceOf(NullPointerException.class).hasMessage("recordType"),
                () -> assertThatThrownBy(() -> BindOptions.defaults().withQuantity(null, NoComponent.class))
                        .isInstanceOf(NullPointerException.class).hasMessage("typeName"));
    }

    @Test
    void aNameOrARecordIsRegisteredOnceEvenWithTheSamePartner() {
        assertAll(
                () -> assertRefused(() -> Xini.loader().quantity("Ticks", Ticks.class).quantity("Ticks", Frames.class),
                        "quantity type Ticks is registered already"),
                () -> assertRefused(() -> Xini.loader().quantity("Ticks", Ticks.class).quantity("Frames", Ticks.class),
                        "record de.splatgames.aether.xini.internal.load.QuantityRegistration... is registered already"),
                () -> assertRefused(() -> Xini.loader().quantity("Ticks", Ticks.class).quantity("Ticks", Ticks.class),
                        "quantity type Ticks is registered already"));
    }

    @Test
    void aPackagePrivateRecordNeedsALookupOfItsPackage() {
        assertRefused(() -> Xini.loader().quantity("Ticks", Hidden.class), "is not reachable with the lookup");
        assertRefused(() -> XiniCodecs.quantityOf("Ticks", Hidden.class), "is not reachable with the lookup");

        final XiniConfig config = Xini.loader().quantity("Ticks", Hidden.class, MethodHandles.lookup())
                .load(XiniSource.text("#xini 1\nunit Ticks: long { t = 1 }\nrespawn: Ticks = 60t\n"));
        final Hidden direct = config.get("respawn",
                XiniCodecs.quantityOf("Ticks", Hidden.class, MethodHandles.lookup()));

        assertAll(
                () -> assertThat(config.get("respawn", Hidden.class)).isEqualTo(new Hidden(60L)),
                () -> assertThat(direct).isEqualTo(new Hidden(60L)));
    }

    @Test
    void aBuilderThatThrewAndALoaderBuiltEarlierAreUnchanged() {
        final XiniLoader.Builder builder = Xini.loader().quantity("Ticks", Ticks.class);
        final XiniLoader earlier = builder.build();
        final String before = earlier.toString();

        assertRefused(() -> builder.quantity("Ticks", Frames.class), "registered already");
        assertRefused(() -> builder.quantity("Frames", CharComponent.class), "exactly one component");
        final XiniLoader same = builder.build();
        final XiniLoader more = builder.quantity("Frames", Frames.class).build();

        assertAll(
                () -> assertThat(before).contains("quantityRecords=1"),
                () -> assertThat(same.toString()).isEqualTo(before),
                () -> assertThat(earlier.toString()).isEqualTo(before),
                () -> assertThat(more.toString()).contains("quantityRecords=2"),
                () -> assertThat(earlier.toBuilder().build().toString()).isEqualTo(before),
                () -> assertThat(Xini.loader().build().toString()).contains("quantityRecords=0"),
                () -> assertThat(((ConfiguredLoader) earlier).settings())
                        .isEqualTo(((ConfiguredLoader) Xini.loader().quantity("Ticks", Ticks.class).build()).settings())
                        .hasSameHashCodeAs(
                                ((ConfiguredLoader) Xini.loader().quantity("Ticks", Ticks.class).build()).settings())
                        .isNotEqualTo(((ConfiguredLoader) more).settings()));
    }

    @Test
    void aTypeNeedsNoRegistrationAndARegistrationNeedsNoType() {
        final XiniConfig config = Xini.loader().quantity("Frames", Frames.class)
                .load(XiniSource.text("#xini 1\nunit Ticks: long { t = 1 }\nrespawn: Ticks = 60t\n"));

        assertAll(
                () -> assertThat(config.getQuantity("respawn").count()).isEqualTo(60L),
                () -> assertThat(config.find("missing", Frames.class)).isNull());
    }

    @Test
    void otherUnitsThanTheHostExpectsGiveTheCountInBaseUnitsOfTheFile() {
        final XiniConfig config = Xini.loader().quantity("Ticks", Ticks.class)
                .load(XiniSource.text(
                        "#xini 1\nunit Ticks: long { beat = 1, bar = 1000beat }\nrespawn: Ticks = 3bar\n"));

        assertThat(config.get("respawn", Ticks.class)).isEqualTo(new Ticks(3_000L));
    }

    @ParameterizedTest(name = "{0} over {1}: fits {2}")
    @CsvSource({
            "byte, i8, true", "byte, i16, false", "byte, u8, false", "byte, i64, false",
            "short, i8, true", "short, i16, true", "short, u8, true", "short, i32, false", "short, u16, false",
            "int, i16, true", "int, u8, true", "int, i32, true", "int, u16, true", "int, i64, false",
            "int, u32, false",
            "long, i32, true", "long, u16, true", "long, i64, true", "long, u32, true", "long, long, true",
            "long, u64, false",
            "BigInteger, i8, true", "BigInteger, i64, true", "BigInteger, u32, true", "BigInteger, u64, true"})
    void aRecordFitsExactlyTheBaseTypesItsComponentHolds(@NotNull final String component,
                                                         @NotNull final String base, final boolean fits) {
        final Map<String, Class<? extends Record>> records = Map.of("byte", ByteCount.class,
                "short", ShortCount.class, "int", Frames.class, "long", Ticks.class, "BigInteger", BigCount.class);
        final XiniLoadResult result = Xini.loader().quantity("Ticks", records.get(component))
                .tryLoad(XiniSource.text("app.xini", "#xini 1\nunit Ticks: " + base + " { t = 1 }\n"));

        if (fits) {
            assertThat(result.codes()).isEmpty();
        } else {
            assertThat(result.codes()).containsExactly("XINI5056");
            assertThat(result.render())
                    .contains("cannot hold every value of quantity type `Ticks`: component `count` is `" + component
                            + "`, the base type is `")
                    .contains("app.xini:2:6")
                    .contains("declare the component as `");
        }
    }

    @Test
    void theHelpNamesTheSmallestJavaTypeThatHoldsTheBase() {
        assertAll(
                () -> assertThat(narrowRender(ByteCount.class, "i16")).contains("declare the component as `short`"),
                () -> assertThat(narrowRender(ShortCount.class, "u16")).contains("declare the component as `int`"),
                () -> assertThat(narrowRender(Frames.class, "u32")).contains("declare the component as `long`"),
                () -> assertThat(narrowRender(Ticks.class, "u64"))
                        .contains("declare the component as `BigInteger`"));
    }

    @Test
    void twoDeclarationsOfOneNameGiveTwoErrorsRootFirst() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "low.xini", "#xini 1\nunit Ticks: u16 { t = 1 }\n"));
        final XiniLoadResult result = Xini.loader().files(files).quantity("Ticks", ShortCount.class)
                .tryLoad(XiniSource.text("root.xini", "#xini 1\n#include 'low.xini'\nunit Ticks: u32 { t = 1 }\n"));

        assertThat(result.codes()).containsExactly("XINI5056", "XINI5056");
        final String render = result.render();
        assertThat(render.indexOf("base type is `u32`")).isNotNegative()
                .isLessThan(render.indexOf("base type is `u16`"));
    }

    @Test
    void aFailedReloadKeepsTheOldStateAndAWideningReloadIsRefused() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "app.xini", "#xini 1\nunit Ticks: i32 { t = 1 }\nrespawn: Ticks = 60t\n"));
        final XiniConfig config = Xini.loader().files(files).quantity("Ticks", Frames.class)
                .load(XiniSource.memory(files, "app.xini"));
        files.put("app.xini", "#xini 1\nunit Ticks: i64 { t = 1 }\nrespawn: Ticks = 80t\n");

        final XiniReloadResult result = config.tryReload();

        assertAll(
                () -> assertThat(result.codes()).contains("XINI5056"),
                () -> assertThat(config.get("respawn", Frames.class)).isEqualTo(new Frames(60)),
                () -> assertThat(config.snapshot().revision()).isEqualTo(1L));
    }

    @Test
    void theCheckRunsWithoutAndWithASchemaAndASchemaIsNotCheckedWhenItFails() {
        final XiniSchema schema = XiniSchema.of(XiniKey.ofString("required"));
        final String text = "#xini 1\nunit Ticks: i64 { t = 1 }\n";
        final XiniLoadResult without = Xini.loader().quantity("Ticks", Frames.class).tryLoad(XiniSource.text(text));
        final XiniLoadResult with = Xini.loader().quantity("Ticks", Frames.class).schema(schema)
                .tryLoad(XiniSource.text(text));
        final XiniLoadResult schemaOnly = Xini.loader().quantity("Ticks", Ticks.class).schema(schema)
                .tryLoad(XiniSource.text(text));

        assertAll(
                () -> assertThat(without.codes()).containsExactly("XINI5056"),
                () -> assertThat(with.codes()).containsExactly("XINI5056"),
                () -> assertThat(schemaOnly.codes()).containsExactly("XINI5060"));
    }

    /**
     * Renders the load failure of one record over one base type.
     *
     * @param record registered record
     * @param base base type name
     * @return rendered failure
     */
    @NotNull
    private static String narrowRender(@NotNull final Class<? extends Record> record, @NotNull final String base) {
        return Xini.loader().quantity("Ticks", record)
                .tryLoad(XiniSource.text("#xini 1\nunit Ticks: " + base + " { t = 1 }\n")).render();
    }

    /**
     * Asserts that a call is refused with an argument exception whose message contains a text.
     *
     * @param call refused call
     * @param message expected part of the message
     */
    private static void assertRefused(@NotNull final Executable call, @NotNull final String message) {
        assertThatThrownBy(call::execute).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(message);
    }
}
