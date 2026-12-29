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
import de.splatgames.aether.xini.exception.XiniReadOnlyException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.live.XiniLiveSection;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.store.XiniWritability;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests direct live sets, scalar projection, snapshots, and write refusals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiveSetTest {

    @Test
    @DisplayName("unchanged set keeps revision and reports no change")
    void unchangedSetKeepsRevisionAndReportsNoChange() {
        final XiniConfig config = config();
        final long revision = config.snapshot().revision();

        final XiniEditResult result = config.trySet("server.port", 8080);

        assertAll(
                () -> assertThat(result.changed()).isFalse(),
                () -> assertThat(result.changedPaths()).isEmpty(),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("reverting to the file value drops the pending change")
    void revertingToTheFileValueDropsThePendingChange() {
        final XiniConfig config = config();
        config.set("server.port", 9090);
        final long changedRevision = config.snapshot().revision();

        config.set("server.port", 8080);

        assertAll(
                () -> assertThat(config.getInt("server.port")).isEqualTo(8080),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.unsavedChanges()).isEmpty(),
                () -> assertThat(config.isModified("server.port")).isFalse(),
                () -> assertThat(config.snapshot().revision()).isEqualTo(changedRevision + 1L));
    }

    @Test
    @DisplayName("typed set widens and reports numeric out of range separately")
    void typedSetWidensAndReportsNumericOutOfRangeSeparately() {
        final XiniConfig config = config();

        config.set("server.port", 9090L);
        final XiniTypeException range = org.junit.jupiter.api.Assertions.assertThrows(
                XiniTypeException.class, () -> config.set("server.port", 5_000_000_000L));
        final XiniTypeException mismatch = org.junit.jupiter.api.Assertions.assertThrows(
                XiniTypeException.class, () -> config.set("server.port", "wrong"));
        final XiniTypeException narrowing = org.junit.jupiter.api.Assertions.assertThrows(
                XiniTypeException.class, () -> config.set("server.ratio", 0.5d));

        assertAll(
                () -> assertThat(config.getInt("server.port")).isEqualTo(9090),
                () -> assertThat(range.code()).isEqualTo("XINI5002"),
                () -> assertThat(mismatch.code()).isEqualTo("XINI4001"),
                () -> assertThat(narrowing.code()).isEqualTo("XINI4001"));
    }

    @Test
    @DisplayName("volatile set remove and reset never enter the pending log")
    void volatileSetRemoveAndResetNeverEnterThePendingLog() {
        final XiniConfig config = config();

        config.set("server.motd", "Maintenance");
        final XiniSnapshot changed = config.snapshot();
        config.set("server.motd", "Welcome");
        final XiniSnapshot reverted = config.snapshot();
        config.set("server.motd", "Maintenance");
        config.remove("server.motd");
        final XiniSnapshot hidden = config.snapshot();
        config.reset("server.motd");

        assertAll(
                () -> assertThat(changed.getString("server.motd")).isEqualTo("Maintenance"),
                () -> assertThat(changed.isModified("server.motd")).isTrue(),
                () -> assertThat(reverted.getString("server.motd")).isEqualTo("Welcome"),
                () -> assertThat(reverted.isModified("server.motd")).isFalse(),
                () -> assertThat(hidden.has("server.motd")).isFalse(),
                () -> assertThat(config.getString("server.motd")).isEqualTo("Welcome"),
                () -> assertThat(config.isModified("server.motd")).isFalse(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.unsavedChanges()).isEmpty());
    }

    @Test
    @DisplayName("volatile section keeps updates and insertions out of the pending log")
    void volatileSectionKeepsUpdatesAndInsertionsOutOfThePendingLog() {
        final XiniConfig config = Xini.parse("#xini 1\nvolatile [runtime]\nvalue = 1\n");

        config.set("runtime.value", 2);
        config.set("runtime.inserted", 3);

        assertAll(
                () -> assertThat(config.getInt("runtime.value")).isEqualTo(2),
                () -> assertThat(config.getInt("runtime.inserted")).isEqualTo(3),
                () -> assertThat(config.isModified("runtime.value")).isTrue(),
                () -> assertThat(config.isModified("runtime.inserted")).isTrue(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.unsavedChanges()).isEmpty());
    }

    @Test
    @DisplayName("volatile set still checks the declared type")
    void volatileSetStillChecksTheDeclaredType() {
        final XiniConfig config = config();

        final XiniTypeException failure = org.junit.jupiter.api.Assertions.assertThrows(
                XiniTypeException.class, () -> config.set("server.motd", 5));

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4001"),
                () -> assertThat(config.getString("server.motd")).isEqualTo("Welcome"),
                () -> assertThat(config.snapshot().revision()).isEqualTo(1L));
    }

    @Test
    @DisplayName("read only key refuses every write without publishing")
    void readOnlyKeyRefusesEveryWriteWithoutPublishing() {
        final XiniConfig config = config();
        final long revision = config.snapshot().revision();

        final XiniReadOnlyException set = org.junit.jupiter.api.Assertions.assertThrows(
                XiniReadOnlyException.class, () -> config.set("server.max", 101));
        final XiniReadOnlyException remove = org.junit.jupiter.api.Assertions.assertThrows(
                XiniReadOnlyException.class, () -> config.remove("server.max"));
        final XiniReadOnlyException reset = org.junit.jupiter.api.Assertions.assertThrows(
                XiniReadOnlyException.class, () -> config.reset("server.max"));
        final XiniReadOnlyException replace = org.junit.jupiter.api.Assertions.assertThrows(
                XiniReadOnlyException.class, () -> config.replaceScript("server.max", 101));

        assertAll(
                () -> assertThat(set.code()).isEqualTo("XINI4000"),
                () -> assertThat(remove.code()).isEqualTo("XINI4000"),
                () -> assertThat(reset.code()).isEqualTo("XINI4000"),
                () -> assertThat(replace.code()).isEqualTo("XINI4000"),
                () -> assertThat(set.reason()).isEqualTo(XiniWritability.READ_ONLY),
                () -> assertThat(set.summary()).contains("server.max").contains("app.xini:6:1")
                        .doesNotContain("100"),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision),
                () -> assertThat(config.getInt("server.max")).isEqualTo(100));
    }

    @Test
    @DisplayName("insertion appears in listings and carries no file value")
    void insertionAppearsInListingsAndCarriesNoFileValue() {
        final XiniConfig config = config();

        config.set("server.n", 7);
        config.set("added.deep.value", "v");

        final XiniEntry inserted = config.entry("server.n");
        assertAll(
                () -> assertThat(config.has("server.n")).isTrue(),
                () -> assertThat(config.section("server").ownKeys()).endsWith("n"),
                () -> assertThat(config.isModified("server.n")).isTrue(),
                () -> assertThat(inserted.fileValue()).isNull(),
                () -> assertThat(inserted.origin().line()).isEqualTo(1),
                () -> assertThat(inserted.origin().column()).isEqualTo(1),
                () -> assertThat(config.hasSection("added")).isTrue(),
                () -> assertThat(config.hasSection("added.deep")).isTrue(),
                () -> assertThat(config.sections()).extracting(XiniSection::path)
                        .contains(XiniPath.parse("added")));
    }

    @Test
    @DisplayName("old snapshot stays frozen and live subsection tracks publications")
    void oldSnapshotStaysFrozenAndLiveSubsectionTracksPublications() {
        final XiniConfig config = config();
        final XiniSnapshot before = config.snapshot();
        final XiniLiveSection server = config.section("server");

        config.set("server.port", 9090);
        final XiniSnapshot after = config.snapshot();

        assertAll(
                () -> assertThat(before.getInt("server.port")).isEqualTo(8080),
                () -> assertThat(before.isModified("server.port")).isFalse(),
                () -> assertThat(after.getInt("server.port")).isEqualTo(9090),
                () -> assertThat(after.isModified("server.port")).isTrue(),
                () -> assertThat(server.getInt("port")).isEqualTo(9090));
    }

    @Test
    @DisplayName("ini updates project every scalar kind to its written text")
    void iniUpdatesProjectEveryScalarKindToItsWrittenText() {
        final XiniConfig config = Xini.load(XiniSource.text("app.ini", "[s]\nk = 1\n"));
        final List<ScalarCase> cases = List.of(
                new ScalarCase(2, "2"),
                new ScalarCase(3L, "3"),
                new ScalarCase(1.25d, "1.25"),
                new ScalarCase(2.5f, "2.5"),
                new ScalarCase(new BigDecimal("4.50"), "4.50"),
                new ScalarCase(true, "true"),
                new ScalarCase("hello", "hello"));

        for (final ScalarCase scalar : cases) {
            config.set("s.k", scalar.value());
            assertAll(
                    () -> assertThat(config.getString("s.k")).isEqualTo(scalar.expected()),
                    () -> assertThat(config.getValue("s.k")).isEqualTo(Xini.load(
                            XiniSource.text("again.ini", "[s]\nk = " + scalar.expected() + "\n")).getValue("s.k")));
            config.reset("s.k");
        }
    }

    @Test
    @DisplayName("ini set reads typed like a reload, for an existing and an inserted key")
    void iniSetReadsTypedLikeAReload() {
        final XiniConfig config = Xini.load(XiniSource.text("app.ini", "[s]\nk = 1\n"));

        config.set("s.k", 2);
        config.set("s.n", 5);

        assertAll(
                () -> assertThat(config.getInt("s.k")).isEqualTo(2),
                () -> assertThat(config.getInt("s.n")).isEqualTo(5));
    }

    @Test
    @DisplayName("ini rejects composite values and allows scalar insertion")
    void iniRejectsCompositeValuesAndAllowsScalarInsertion() {
        final XiniConfig config = Xini.load(XiniSource.text("app.ini", "[s]\nk = 1\n"));

        final XiniWriteException failure = org.junit.jupiter.api.Assertions.assertThrows(
                XiniWriteException.class, () -> config.set("s.k", List.of(1)));
        config.set("s.n", true);

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4005"),
                () -> assertThat(failure.reason()).isNull(),
                () -> assertThat(config.getString("s.n")).isEqualTo("true"));
    }

    @Test
    @DisplayName("loaded key limit blocks insertion but permits an existing key update")
    void loadedKeyLimitBlocksInsertionButPermitsAnExistingKeyUpdate() {
        final XiniLimits limits = XiniLimits.defaults().withMaxKeys(2);
        final XiniConfig config = Xini.loader().limits(limits).load(XiniSource.text(
                "limited.xini", "#xini 1\na = 1\nb = 2\n"));
        final long revision = config.snapshot().revision();

        final IllegalStateException failure = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class, () -> config.set("c", 3));
        config.set("a", 4);

        assertAll(
                () -> assertThat(failure).hasMessageContaining("2 keys"),
                () -> assertThat(config.has("c")).isFalse(),
                () -> assertThat(config.getInt("a")).isEqualTo(4),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision + 1L));
    }

    @Test
    @DisplayName("parsed root path is not a key and unsupported values fail before publication")
    void parsedRootPathIsNotAKeyAndUnsupportedValuesFailBeforePublication() {
        final XiniConfig config = config();
        final long revision = config.snapshot().revision();

        assertAll(
                () -> assertThatThrownBy(() -> config.set(XiniPath.root(), 1))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("a key path must name a key below the view"),
                () -> assertThatThrownBy(() -> config.set("server.port", new int[]{1}))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("[I"),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision));
    }

    @Test
    @DisplayName("a char is written as a one-character string, never as its code")
    void charIsWrittenAsAOneCharacterString() {
        final XiniConfig config = config();

        config.set("server.motd", 'x');
        config.set("server.added", 'y');
        config.edit(tx -> tx.set("server.inside", 'z'));

        assertAll(
                () -> assertThat(config.getString("server.motd")).isEqualTo("x"),
                () -> assertThat(config.getString("server.added")).isEqualTo("y"),
                () -> assertThat(config.getString("server.inside")).isEqualTo("z"),
                () -> assertThatThrownBy(() -> config.set("server.port", 'p'))
                        .isInstanceOf(XiniTypeException.class)
                        .extracting(failure -> ((XiniTypeException) failure).code()).isEqualTo("XINI4001"),
                () -> assertThat(config.getInt("server.port")).isEqualTo(8080));
    }

    @Test
    @DisplayName("a lone surrogate is refused and not stored")
    void loneSurrogateIsRefusedAndNotStored() {
        final XiniConfig config = config();

        assertAll(
                () -> assertThat(catchThrowable(() -> config.set("server.motd", '\uD800'))).isNotNull(),
                () -> assertThat(catchThrowable(() -> config.set("server.added", '\uDC00'))).isNotNull(),
                () -> assertThat(catchThrowable(() -> config.edit(tx -> tx.set("server.inside", '\uD800'))))
                        .isNotNull(),
                () -> assertThat(config.getString("server.motd")).isEqualTo("Welcome"),
                () -> assertThat(config.has("server.added")).isFalse(),
                () -> assertThat(config.has("server.inside")).isFalse(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a secret key takes a char and stays masked, and a cast to int writes the number")
    void secretKeyTakesACharAndACastWritesTheNumber() {
        final XiniConfig config = config();

        config.set("server.password", 'z');
        config.set("server.port", (int) 'a');

        assertAll(
                () -> assertThat(config.getString("server.password")).isEqualTo("z"),
                () -> assertThat(config.entry("server.password").toString()).contains("***").doesNotContain("= z"),
                () -> assertThat(config.getInt("server.port")).isEqualTo(97));
    }

    /**
     * Creates the standard live-write fixture.
     *
     * @return loaded configuration
     */
    @NotNull
    private static XiniConfig config() {
        return Xini.load(XiniSource.text("app.xini", """
                #xini 1
                [server]
                port: int = 8080
                ratio: float = 1.5F
                volatile motd = "Welcome"
                read-only max: int = 100
                secret password = "initial-value"
                """));
    }

    /**
     * Couples one Java carrier with its literal INI string projection.
     *
     * @param value Java scalar
     * @param expected projected text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ScalarCase(@NotNull Object value, @NotNull String expected) {
    }
}
