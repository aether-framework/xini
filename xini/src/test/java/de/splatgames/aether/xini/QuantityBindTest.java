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

import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins how registered quantity records and quantity codecs are read and bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuantityBindTest {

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
     * Record holding a count of ticks.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ticks(long count) {
    }

    /**
     * Record whose constructor refuses negative counts and names the count in its message.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Positive(long count) {

        /**
         * Refuses a negative count.
         *
         * @throws IllegalArgumentException if the count is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Positive {
            if (count < 0) {
                throw new IllegalArgumentException("negative count " + count);
            }
        }
    }

    /**
     * Record binding registered records in every component shape.
     *
     * @param respawn plain component
     * @param grace optional component
     * @param delays list component
     * @param timers map component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Wave(@NotNull Ticks respawn, @NotNull Optional<Ticks> grace, @NotNull List<Ticks> delays,
                       @NotNull Map<String, Ticks> timers) {
    }

    /**
     * Record with one component of a quantity record.
     *
     * @param respawn plain component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Single(@NotNull Ticks respawn) {
    }

    /**
     * Record with one component of a record whose constructor can throw.
     *
     * @param respawn plain component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Guarded(@NotNull Positive respawn) {
    }

    @Test
    void everyClassFormReadsARegisteredRecord() {
        final XiniConfig config = load(UNITS + """
                respawn: Ticks = 1minute30sec
                delays: List<Ticks> = [1sec, 40t]
                timers: Map<string, Ticks> = {a = 2t, b = 1sec}
                """);
        final Ticks fallback = new Ticks(-1L);

        assertAll(
                () -> assertThat(config.get("respawn", Ticks.class)).isEqualTo(new Ticks(1_800L)),
                () -> assertThat(config.get("respawn", Ticks.class, fallback)).isEqualTo(new Ticks(1_800L)),
                () -> assertThat(config.get("missing", Ticks.class, fallback)).isSameAs(fallback),
                () -> assertThat(config.find("respawn", Ticks.class)).isEqualTo(new Ticks(1_800L)),
                () -> assertThat(config.find("missing", Ticks.class)).isNull(),
                () -> assertThat(config.tryGet("respawn", Ticks.class).valueOrThrow()).isEqualTo(new Ticks(1_800L)),
                () -> assertThat(config.tryGet("missing", Ticks.class).codes()).containsExactly("XINI5000"),
                () -> assertThat(config.get(XiniPath.parse("respawn"), Ticks.class)).isEqualTo(new Ticks(1_800L)),
                () -> assertThat(config.get(XiniPath.parse("missing"), Ticks.class, fallback)).isSameAs(fallback),
                () -> assertThat(config.find(XiniPath.parse("missing"), Ticks.class)).isNull(),
                () -> assertThat(config.getList("delays", Ticks.class))
                        .containsExactly(new Ticks(20L), new Ticks(40L)),
                () -> assertThat(config.getList("missing", Ticks.class, List.of())).isEmpty(),
                () -> assertThat(config.findList("missing", Ticks.class)).isNull(),
                () -> assertThat(config.getMap("timers", Ticks.class))
                        .containsExactly(Map.entry("a", new Ticks(2L)), Map.entry("b", new Ticks(20L))),
                () -> assertThat(config.findMap("missing", Ticks.class)).isNull(),
                () -> assertThatThrownBy(() -> config.get("missing", Ticks.class))
                        .isInstanceOf(XiniMissingKeyException.class));
    }

    @Test
    void snapshotsLiveSectionsAndTransactionsReadRegisteredRecords() {
        final XiniConfig config = load(UNITS + "[world]\nrespawn: Ticks = 60t\nother: Ticks = 2t\n");
        final XiniSnapshot snapshot = config.snapshot();
        config.remove("world.other");

        assertAll(
                () -> assertThat(snapshot.get("world.respawn", Ticks.class)).isEqualTo(new Ticks(60L)),
                () -> assertThat(snapshot.find("world.other", Ticks.class)).isEqualTo(new Ticks(2L)),
                () -> assertThat(config.section("world").get("respawn", Ticks.class)).isEqualTo(new Ticks(60L)),
                () -> assertThat(config.find("world.other", Ticks.class)).isNull(),
                () -> assertThat(config.section("world").find("other", Ticks.class)).isNull());
        config.edit(transaction -> {
            transaction.remove("world.respawn");
            assertAll(
                    () -> assertThat(transaction.find("world.respawn", Ticks.class)).isNull(),
                    () -> assertThat(transaction.section("world").find("respawn", Ticks.class)).isNull(),
                    () -> assertThat(config.get("world.respawn", Ticks.class)).isEqualTo(new Ticks(60L)));
        });
    }

    @Test
    void bindingReadsRegisteredRecordsInEveryComponentShape() {
        final XiniConfig config = load(UNITS + """
                respawn: Ticks = 3sec
                delays: List<Ticks> = [1t, 2t]
                [timers]
                a: Ticks = 5t
                """);

        final Wave wave = config.bind(Wave.class);

        assertAll(
                () -> assertThat(wave.respawn()).isEqualTo(new Ticks(60L)),
                () -> assertThat(wave.grace()).isEmpty(),
                () -> assertThat(wave.delays()).containsExactly(new Ticks(1L), new Ticks(2L)),
                () -> assertThat(wave.timers()).containsExactly(Map.entry("a", new Ticks(5L))));
    }

    @Test
    void bindOptionsBeatTheLoaderRegistration() {
        final XiniConfig config = load(UNITS + "respawn: Frames = 7fr\n");

        final Single single = config.bind(Single.class, BindOptions.defaults().withQuantity("Frames", Ticks.class));

        assertAll(
                () -> assertThat(single.respawn()).isEqualTo(new Ticks(7L)),
                () -> assertThatThrownBy(() -> config.bind(Single.class)).isInstanceOf(XiniBindException.class));
    }

    @Test
    void aQuantityOfAnotherTypeNamesBothTypes() {
        final XiniConfig config = load(UNITS + "respawn: Frames = 7fr\n");

        final XiniTypeException direct = (XiniTypeException) catchThrowable(() -> config.get("respawn", Ticks.class));
        final XiniTypeException codec = (XiniTypeException) catchThrowable(
                () -> config.get("respawn", XiniCodecs.quantity("Ticks")));

        assertAll(
                () -> assertThat(direct.code()).isEqualTo("XINI5001"),
                () -> assertThat(direct.expected()).isEqualTo("Ticks"),
                () -> assertThat(direct.found()).isEqualTo("Frames"),
                () -> assertThat(codec.code()).isEqualTo("XINI5001"),
                () -> assertThat(codec.expected()).isEqualTo("Ticks"),
                () -> assertThat(codec.found()).isEqualTo("Frames"));
    }

    @Test
    void aSectionOfTheRegisteredNameIsNeverBoundAsASection() {
        final XiniConfig config = load(UNITS + "[respawn]\ncount = 5\n");

        assertThatThrownBy(() -> config.get("respawn", Ticks.class)).isInstanceOf(XiniException.class);
        assertThatThrownBy(() -> config.bind(Single.class)).isInstanceOf(XiniException.class);
    }

    @Test
    void quantityCodecsReadAndRefuseByName() {
        final XiniConfig config = Xini.parse(UNITS + "respawn: Ticks = 3sec\nplain = 5\n");
        final XiniCodec<XiniQuantity> ticks = XiniCodecs.quantity("Ticks");

        assertAll(
                () -> assertThat(config.get("respawn", ticks).count()).isEqualTo(60L),
                () -> assertThat(config.get("respawn", XiniCodecs.quantityOf("Ticks", Ticks.class)))
                        .isEqualTo(new Ticks(60L)),
                () -> assertThat(catchThrowable(() -> config.get("plain", ticks)))
                        .isInstanceOf(XiniTypeException.class),
                () -> assertThat(ticks).hasToString("XiniCodecs.quantity(Ticks)"),
                () -> assertThat(XiniCodecs.quantityOf("Ticks", Ticks.class))
                        .hasToString("XiniCodecs.quantityOf(Ticks, " + Ticks.class.getName() + ')'),
                () -> assertThat(BindOptions.defaults().withQuantity("Ticks", Ticks.class).toString())
                        .contains(Ticks.class.getName()).doesNotContain("60"));
    }

    @Test
    void aCountThatDoesNotFitTheComponentIsRefusedWithoutTheCount() {
        final XiniConfig config = Xini.parse("#xini 1\nunit Big: u64 { b = 1 }\nhuge: Big = 9223372036854775808b\n");

        final Throwable failure = catchThrowable(() -> config.get("huge", XiniCodecs.quantityOf("Big", Ticks.class)));

        assertThat(failure).isInstanceOf(XiniBindException.class);
        assertThat(((XiniBindException) failure).code()).isEqualTo("XINI5055");
    }

    @Test
    void aThrowingConstructorIsRejectedWithItsMessageAsReason() {
        final XiniConfig config = Xini.loader().quantity("Ticks", Positive.class)
                .load(XiniSource.text(UNITS + "respawn: Ticks = -40t\n"));

        final XiniBindException direct = (XiniBindException) catchThrowable(
                () -> config.get("respawn", Positive.class));
        final XiniBindException bound = (XiniBindException) catchThrowable(() -> config.bind(Guarded.class));

        assertAll(
                () -> assertThat(direct.code()).isEqualTo("XINI5055"),
                () -> assertThat(direct.render()).contains("negative count -40"),
                () -> assertThat(bound.code()).isEqualTo("XINI5055"),
                () -> assertThat(bound.render()).contains("negative count -40"));
    }

    @Test
    void aSecretValueShowsNoTextInReasonCausePositionOrRendering() {
        final XiniConfig config = Xini.loader().quantity("Ticks", Positive.class)
                .load(XiniSource.text(UNITS + "secret respawn: Ticks = -" + MARKER + "t\n"
                        + "secret delays: List<Ticks> = [1t, -" + MARKER + "t]\n"));

        assertAll(
                () -> assertMasked(catchThrowable(() -> config.get("respawn", Positive.class))),
                () -> assertMasked(catchThrowable(() -> config.bind(Guarded.class))),
                () -> assertMasked(catchThrowable(() -> config.getList("delays", Positive.class))),
                () -> assertMasked(catchThrowable(() -> config.get("respawn",
                        XiniCodecs.quantityOf("Ticks", Positive.class)))));
        final XiniConfig plain = Xini.loader().quantity("Ticks", Ticks.class)
                .load(XiniSource.text(UNITS + "secret respawn: Ticks = " + MARKER + "t\n"));
        assertThat(plain.get("respawn", Ticks.class)).isEqualTo(new Ticks(987_654_321L));
    }

    @Test
    void anUnregisteredRecordAtAQuantityKeyGetsTheRegistrationAsHelp() {
        final XiniConfig config = Xini.parse(UNITS + "respawn: Ticks = 60t\n");

        final XiniBindException failure = (XiniBindException) catchThrowable(() -> config.bind(Single.class));

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI5054"),
                () -> assertThat(failure.render()).contains("register `Ticks` for the quantity type with "
                        + "`Xini.loader().quantity(\"Ticks\", Ticks.class)`"));
    }

    /**
     * Loads text with {@link Ticks} registered for the quantity type {@code Ticks}.
     *
     * @param text configuration text
     * @return loaded configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final String text) {
        return Xini.loader().quantity("Ticks", Ticks.class).load(XiniSource.text(text));
    }

    /**
     * Asserts that a failure shows no text of the secret value anywhere.
     *
     * @param failure captured failure
     */
    private static void assertMasked(@Nullable final Throwable failure) {
        assertThat(failure).isInstanceOf(XiniBindException.class);
        final XiniBindException bind = (XiniBindException) failure;
        assertAll(
                () -> assertThat(bind.code()).isEqualTo("XINI5055"),
                () -> assertThat(bind.getMessage()).doesNotContain(MARKER),
                () -> assertThat(bind.render()).doesNotContain(MARKER).doesNotContain("negative count"),
                () -> assertThat(bind.toString()).doesNotContain(MARKER),
                () -> assertThat(bind.getCause()).isNull());
    }
}
