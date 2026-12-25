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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.exception.XiniSaveConflictException;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.internal.live.SaveOutcomeTest;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies what saving a whole document writes, keeps and refuses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SaveDocumentTest {

    /**
     * Content of the root file.
     */
    private static final String TEXT = "#xini 1\na = 1\nb = 2\nvolatile [v]\nx = 1\n";

    /**
     * Directory of disk files.
     */
    @TempDir
    Path directory;

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("the document is written as it is, becomes current, and is reported once")
    void writesADocument(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory).put("app.xini", TEXT);
        final XiniConfig config = files.load("app.xini");
        final List<XiniChange> events = new ArrayList<>();
        config.onChange(events::add);
        final long revision = config.snapshot().revision();

        config.saveDocument(edit(config.document(), "a = 1", "; moved\na = 5\nnew = 6"));

        assertAll(
                () -> assertThat(files.text("app.xini")).isEqualTo(
                        "#xini 1\n; moved\na = 5\nnew = 6\nb = 2\nvolatile [v]\nx = 1\n"),
                () -> assertThat(config.getInt("a")).isEqualTo(5),
                () -> assertThat(config.getInt("new")).isEqualTo(6),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.isStale()).isFalse(),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision + 1),
                () -> assertThat(events).hasSize(1),
                () -> assertThat(events.getFirst().cause()).isEqualTo(XiniChange.Cause.RELOAD),
                () -> assertThat(events.getFirst().changedPaths()).extracting(Object::toString)
                        .containsExactlyInAnyOrder("a", "new"));
        config.set("a", 6);
        config.save();
        assertThat(files.text("app.xini")).contains("; moved\na = 6\n");
    }

    @Test
    @DisplayName("a 1.1 file with own names and paths into the library keeps its script when a value is saved")
    void savesAFileWithOwnNames() throws IOException {
        final String script = "script {\n  use xini.prelude::max as larger;\n  fn clamp(n: int) -> int = n;\n}\n"
                + "k: int = ${ larger(clamp(self.a), xini.prelude::clamp(9, 1, 3)) }\n";
        final PlacedFiles files = this.memory().put("app.xini", "#xini 1.1\n#scripts allow\na: int = 1\n" + script);
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(files.source("app.xini"));
        assertThat(config.getInt("k")).isEqualTo(3);

        config.set("a", 5);
        config.save();

        assertAll(
                () -> assertThat(files.text("app.xini"))
                        .isEqualTo("#xini 1.1\n#scripts allow\na: int = 5\n" + script),
                () -> assertThat(config.getInt("k")).isEqualTo(5));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "1E+999999999,  1E+999999999,  1E+999999999",
            "1E-999999999,  1E-999999999,  1E-999999999",
            "1.250E+31,     1.250E+31,     1.250E+31",
            "1E+3,          1E+3,          1000",
            "2.50,          2.50,          2.50"
    })
    @DisplayName("a decimal is saved in a short text with its scale, in a file without types as a plain number")
    void savesDecimals(@NotNull final BigDecimal value, @NotNull final String typed, @NotNull final String plain)
            throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", "#xini 1\na: decimal = 7.5\n")
                .put("app.ini", "[s]\na = 7.5\n");
        final XiniConfig xini = Xini.load(files.source("app.xini"));
        final XiniConfig ini = Xini.load(files.source("app.ini"));

        xini.set("a", value);
        xini.save();
        ini.set("s.a", value);
        ini.save();

        assertAll(
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\na: decimal = " + typed + "\n"),
                () -> assertThat(Xini.load(files.source("app.xini")).getDecimal("a")).isEqualTo(value),
                () -> assertThat(files.text("app.ini")).isEqualTo("[s]\na = " + plain + "\n"));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "1.5,     1.5,     1.5",
            "1.50,    1.5,     1.5",
            "0.1,     0.1,     0.1",
            "-0.1,    -0.1,    -0.1",
            "5,       5.0,     5.0",
            "1E+3,    1000.0,  1000.0",
            "0.00,    0.0,     0.0",
            "1E+25,   1.0E25,  10000000000000000000000000.0"
    })
    @DisplayName("a decimal that a double holds is saved at a key without a declared type, new or present")
    void savesDecimalsWithoutType(@NotNull final BigDecimal value, @NotNull final String text,
                                  @NotNull final String inOldNotation) throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", "#xini 1\nold = 7.5\nlist = [7.5]\n");
        final XiniConfig config = Xini.load(files.source("app.xini"));

        config.set("old", value);
        config.set("list", List.of(value));
        config.set("new", value);
        config.set("map", Map.of("x", List.of(value)));
        config.set("new", value);
        final BigDecimal live = config.getDecimal("new");
        final BigDecimal changed = config.getDecimal("old");
        config.save();

        final XiniConfig again = Xini.load(files.source("app.xini"));
        assertAll(
                () -> assertThat(live).isEqualByComparingTo(value),
                () -> assertThat(changed).isEqualByComparingTo(value),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\nold = " + inOldNotation
                        + "\nlist = [" + text + "]\nnew = " + text + "\nmap = {x = [" + text + "]}\n"),
                () -> assertThat(again.getDecimal("new")).isEqualByComparingTo(value),
                () -> assertThat(again.getDecimal("old")).isEqualByComparingTo(value));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"0.12345678901234567890123", "123456789012345678901234", "9007199254740993", "1E+400",
            "1E-400", "1E+999999999", "0.1000000000000000055511151231257827021181583404541015625"})
    @DisplayName("a decimal that a double does not hold is refused at a key without a declared type, with the way out")
    void refusesDecimalsWithoutType(@NotNull final BigDecimal value) throws IOException {
        final String source = "#xini 1\nold = 7.5\nlist = [7.5]\nwhole = 1\ndeclared: decimal = 7.5\n";
        final PlacedFiles files = this.memory().put("app.xini", source);
        final XiniConfig config = Xini.load(files.source("app.xini"));

        assertAll(
                () -> assertRefused(config, "old", value, "old: decimal = ..."),
                () -> assertRefused(config, "whole", value, "whole: decimal = ..."),
                () -> assertRefused(config, "new", value, "new: decimal = ..."),
                () -> assertRefused(config, "list", List.of(value), "list: List<decimal> = ..."),
                () -> assertRefused(config, "map", Map.of("x", value), "map: Map<string, decimal> = ..."),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.getDecimal("old")).isEqualByComparingTo("7.5"));

        config.set("declared", value);
        config.save();
        assertThat(Xini.load(files.source("app.xini")).getDecimal("declared")).isEqualTo(value);
    }

    /**
     * Expects that a value is refused as {@code XINI4001} with the declaration to write.
     *
     * @param config loaded configuration
     * @param key changed key
     * @param value refused value
     * @param declaration declaration in the help
     */
    private static void assertRefused(@NotNull final XiniConfig config, @NotNull final String key,
                                      @NotNull final Object value, @NotNull final String declaration) {
        final XiniTypeException failure = assertThrows(XiniTypeException.class, () -> config.set(key, value));
        assertThat(failure.code()).isEqualTo("XINI4001");
        assertThat(failure.toString() + failure.render())
                .contains("declare the type of the key in the file first: `" + declaration + "`");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "1E+17,   100000000000000000,    true,   true",
            "1E+18,   1000000000000000000,   true,   true",
            "5E+18,   5000000000000000000,   true,   true",
            "-1E+18,  -1000000000000000000,  true,   true",
            "123E+16, 1230000000000000000,   true,   true",
            "1E+19,   10000000000000000000,  false,  true",
            "1.8E+19, 18000000000000000000,  false,  true",
            "1E+20,   1E+20,                 false,  false",
            "0E+18,   0,                     true,   true"
    })
    @DisplayName("a whole decimal saved in a file without types still reads as an integer, as far as one holds it")
    void savesWholeDecimalsAsIntegers(@NotNull final BigDecimal value, @NotNull final String text,
                                      final boolean fitsLong, final boolean fitsInteger) throws IOException {
        final PlacedFiles files = this.memory().put("app.ini", "[s]\na = 7\n");
        final XiniConfig config = Xini.load(files.source("app.ini"));

        config.set("s.a", value);
        config.set("s.b", value);
        config.save();

        assertThat(files.text("app.ini")).isEqualTo("[s]\na = " + text + "\nb = " + text + "\n");
        final XiniConfig again = Xini.load(files.source("app.ini"));
        for (final String key : List.of("s.a", "s.b")) {
            assertThat(again.getDecimal(key)).isEqualByComparingTo(value);
            if (fitsLong) {
                assertThat(again.getLong(key)).isEqualTo(value.longValueExact());
            } else {
                assertThrows(XiniTypeException.class, () -> again.getLong(key));
            }
            if (fitsInteger) {
                assertThat(again.get(key, BigInteger.class)).isEqualTo(value.toBigIntegerExact());
            } else {
                assertThrows(XiniTypeException.class, () -> again.get(key, BigInteger.class));
            }
        }
    }

    @Test
    @DisplayName("bytes outside the edit stay, in the charset of the file and with its line ends and byte order mark")
    void keepsBytes() throws IOException {
        final PlacedFiles files = this.memory();
        files.putBytes("app.xini", "\uFEFF#xini 1\r\na = 1  ; \u00fc\r\n\r\nb=2"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        final XiniConfig config = files.load("app.xini");

        config.saveDocument(edit(config.document(), "a = 1", "a = 10"));

        assertThat(files.text("app.xini")).isEqualTo("\uFEFF#xini 1\r\na = 10  ; \u00fc\r\n\r\nb=2");
    }

    @Test
    @DisplayName("a document holds the unsaved changes, and saving it saves them")
    void savesUnsavedChangesWithTheDocument() throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", TEXT);
        final XiniConfig config = files.load("app.xini");
        config.set("b", 20);
        config.set("v.x", 9);
        final XiniDocument document = config.document();

        config.saveDocument(edit(document, "a = 1", "a = 5"));

        assertAll(
                () -> assertThat(document.text()).isEqualTo("#xini 1\na = 1\nb = 20\nvolatile [v]\nx = 1\n"),
                () -> assertThat(files.text("app.xini")).isEqualTo(
                        "#xini 1\na = 5\nb = 20\nvolatile [v]\nx = 1\n"),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.getInt("v.x")).isEqualTo(9));
    }

    @Test
    @DisplayName("a change made after the document was taken stays unsaved, and is a conflict if both changed the key")
    void keepsLaterChanges() throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", TEXT);
        final XiniConfig config = files.load("app.xini");
        final XiniDocument document = config.document();
        config.set("a", 100);
        config.set("b", 200);
        config.set("later", 300);

        final XiniSaveException refused = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(edit(document, "a = 1", "a = 5")));

        assertAll(
                () -> assertThat(refused.code()).isEqualTo("XINI4062"),
                () -> assertThat(refused.render()).contains("the document has another value for this key"),
                () -> assertThat(files.text("app.xini")).isEqualTo(TEXT),
                () -> assertThat(config.getInt("a")).isEqualTo(100),
                () -> assertThat(config.unsavedChanges()).extracting(Object::toString)
                        .containsExactly("a", "b", "later"));
        config.reset("a");
        config.saveDocument(edit(document, "a = 1", "a = 5"));

        assertAll(
                () -> assertThat(files.text("app.xini")).isEqualTo(
                        "#xini 1\na = 5\nb = 2\nvolatile [v]\nx = 1\n"),
                () -> assertThat(config.getInt("a")).isEqualTo(5),
                () -> assertThat(config.getInt("b")).isEqualTo(200),
                () -> assertThat(config.getInt("later")).isEqualTo(300),
                () -> assertThat(config.unsavedChanges()).extracting(Object::toString)
                        .containsExactly("b", "later"));
        config.save();
        assertThat(files.text("app.xini")).contains("a = 5\nb = 200\n").contains("later = 300\n");
    }

    @Test
    @DisplayName("only the file of the document is written, and changes of other files stay unsaved")
    void writesOneFileOnly() throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", "#xini 1\n#include 'low.xini'\na = 1\n")
                .put("low.xini", "#xini 1\nlow = 1\n");
        final XiniConfig config = files.load("app.xini");
        config.set("a", 2);

        config.saveDocument(edit(config.document(config.snapshot().files().get(1)), "low = 1", "low = 5"));

        assertAll(
                () -> assertThat(files.text("low.xini")).isEqualTo("#xini 1\nlow = 5\n"),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\n#include 'low.xini'\na = 1\n"),
                () -> assertThat(config.getInt("low")).isEqualTo(5),
                () -> assertThat(config.getInt("a")).isEqualTo(2),
                () -> assertThat(config.unsavedChanges()).extracting(Object::toString).containsExactly("a"));
    }

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("a document may include a file that was not loaded before, and that file can be saved then")
    void includesANewFile(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory).put("app.xini", "#xini 1\na = 1\n");
        final XiniConfig config = files.load("app.xini");
        files.put("low.xini", "#xini 1\nlow = 1\n");

        config.saveDocument(edit(config.document(), "a = 1", "#include 'low.xini'\na = 1"));
        config.set("low", 2);
        config.save();

        assertAll(
                () -> assertThat(config.getInt("low")).isEqualTo(2),
                () -> assertThat(files.text("low.xini")).isEqualTo("#xini 1\nlow = 2\n"),
                () -> assertThat(config.isStale()).isFalse());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"a = 1 | a = [1", "a = 1 | #include 'missing.xini'", "a = 1 | a = 5000",
            "a = 1 | c = 1"})
    @DisplayName("a document that would not load writes nothing and changes nothing")
    void refusesADocumentThatDoesNotLoad(@NotNull final String old, @NotNull final String text) throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", TEXT);
        final XiniConfig config = Xini.loader().schema(XiniSchema.of(
                XiniKey.ofInt("a").check(value -> value < 1000, "be small"))).build().load(files.source("app.xini"));
        config.set("b", 3);
        final long revision = config.snapshot().revision();

        final XiniSaveException failure = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(edit(config.document(), old, text)));

        assertAll(
                () -> assertThat(failure.result().changed()).isFalse(),
                () -> assertThat(files.text("app.xini")).isEqualTo(TEXT),
                () -> assertThat(config.getInt("a")).isEqualTo(1),
                () -> assertThat(config.getInt("b")).isEqualTo(3),
                () -> assertThat(config.hasUnsavedChanges()).isTrue(),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision));
    }

    @Test
    @DisplayName("a change that stays but no longer applies refuses the document until it is discarded")
    void refusesALostChange() throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", TEXT);
        final XiniConfig config = files.load("app.xini");
        config.set("v.x", 9);
        final XiniDocument document = edit(config.document(), "x = 1\n", "");

        final XiniSaveException failure = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(document));

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4062"),
                () -> assertThat(files.text("app.xini")).isEqualTo(TEXT),
                () -> assertThat(config.getInt("v.x")).isEqualTo(9));
        config.reset("v.x");
        config.saveDocument(document);
        assertThat(files.text("app.xini")).isEqualTo("#xini 1\na = 1\nb = 2\nvolatile [v]\n");
    }

    @ParameterizedTest
    @EnumSource(value = XiniSaveOptions.Conflict.class, names = {"FAIL", "MERGE"})
    @DisplayName("a file changed by another program and an outdated document are conflicts, also when merging")
    void refusesAChangedFile(@NotNull final XiniSaveOptions.Conflict conflict) throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", TEXT);
        final XiniConfig config = Xini.loader().saveOptions(XiniSaveOptions.defaults().withConflict(conflict)).build()
                .load(files.source("app.xini"));
        final XiniDocument document = edit(config.document(), "a = 1", "a = 5");
        files.put("app.xini", TEXT + "y = 1\n");

        final XiniSaveException external = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(document));
        config.reload();
        final XiniSaveException outdated = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(document));

        assertAll(
                () -> assertThat(external).isInstanceOf(XiniSaveConflictException.class),
                () -> assertThat(outdated).isInstanceOf(XiniSaveConflictException.class),
                () -> assertThat(files.text("app.xini")).isEqualTo(TEXT + "y = 1\n"),
                () -> assertThat(config.getInt("a")).isEqualTo(1));
    }

    @Test
    @DisplayName("overwriting replaces foreign changes but never what was saved after the document was taken")
    void overwritesForeignChangesOnly() throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", TEXT);
        final XiniConfig config = Xini.loader().saveOptions(XiniSaveOptions.defaults()
                .withConflict(XiniSaveOptions.Conflict.OVERWRITE)).build().load(files.source("app.xini"));
        final XiniDocument document = edit(config.document(), "a = 1", "a = 5");
        config.set("b", 3);
        config.save();

        final XiniSaveException outdated = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(document));
        final String kept = files.text("app.xini");
        final XiniDocument fresh = edit(config.document(), "a = 1", "a = 6");
        files.put("app.xini", "#xini 1\nforeign = 1\n");
        config.saveDocument(fresh);

        assertAll(
                () -> assertThat(outdated).isInstanceOf(XiniSaveConflictException.class),
                () -> assertThat(kept).isEqualTo("#xini 1\na = 1\nb = 3\nvolatile [v]\nx = 1\n"),
                () -> assertThat(files.text("app.xini")).isEqualTo(
                        "#xini 1\na = 6\nb = 3\nvolatile [v]\nx = 1\n"));
    }

    @Test
    @DisplayName("a document without changes writes nothing")
    void ignoresAnUnchangedDocument() throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", TEXT);
        final XiniConfig config = files.load("app.xini");
        final long revision = config.snapshot().revision();
        final XiniDocument document = config.document();
        config.set("a", 2);

        config.saveDocument(document);

        assertAll(
                () -> assertThat(files.text("app.xini")).isEqualTo(TEXT),
                () -> assertThat(config.getInt("a")).isEqualTo(2),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision + 1));
    }

    @Test
    @DisplayName("text that the charset of the file cannot hold is refused")
    void refusesUnencodableText() throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", "#xini 1\na = 1\n");
        final XiniConfig config = Xini.loader().charset(java.nio.charset.StandardCharsets.US_ASCII).build()
                .load(files.source("app.xini"));

        final XiniSaveException failure = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(edit(config.document(), "a = 1", "a = \"\u20ac\"")));

        assertAll(
                () -> assertThat(failure.render()).contains("US-ASCII"),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\na = 1\n"));
    }

    @Test
    @DisplayName("a document without a file and a document or file of another configuration are refused")
    void refusesForeignDocuments() throws IOException {
        final XiniConfig config = this.memory().put("app.xini", TEXT).load("app.xini");
        final XiniConfig other = this.memory().put("other.xini", TEXT).load("other.xini");

        assertAll(
                () -> assertThatThrownBy(() -> config.saveDocument(XiniDocument.parse("app.xini", TEXT)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> config.saveDocument(edit(other.document(), "a = 1", "a = 2")))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> config.document(other.snapshot().files().getFirst()))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("a file of an earlier state still names its document")
    void acceptsAnEarlierFile() throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", TEXT);
        final XiniConfig config = files.load("app.xini");
        final XiniSnapshot before = config.snapshot();
        files.put("app.xini", "#xini 1\na = 3\n");
        config.reload();

        assertThat(config.document(before.files().getFirst()).text()).isEqualTo("#xini 1\na = 3\n");
    }

    @Test
    @DisplayName("a file of another configuration is refused, also when both are in memory and have the same name")
    void refusesAFileOfAnotherConfiguration() throws IOException {
        final XiniConfig config = this.memory().put("app.xini", TEXT).load("app.xini");
        final XiniConfig other = this.memory().put("app.xini", "#xini 1\nother = 1\n").load("app.xini");
        final XiniFile foreign = other.snapshot().files().getFirst();
        final String before = config.document().text();

        assertAll(
                () -> assertThatThrownBy(() -> config.document(foreign))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("the file does not belong to this configuration"),
                () -> assertThatThrownBy(() -> config.edit(tx -> tx.into(foreign).set("fresh", 9)))
                        .isInstanceOf(XiniWriteException.class),
                () -> assertThat(config.document().text()).isEqualTo(before));
    }

    @Test
    @DisplayName("a file in memory is known after every save, reload and document")
    void knowsItsEarlierFiles() throws IOException {
        final PlacedFiles files = this.memory().put("app.xini", "#xini 1\na = 1\n");
        final XiniConfig config = files.load("app.xini");
        final List<XiniFile> known = new ArrayList<>(config.snapshot().files());
        config.set("a", 2);
        config.save();
        known.addAll(config.snapshot().files());
        files.put("app.xini", "#xini 1\na = 3\n");
        config.reload();
        known.addAll(config.snapshot().files());
        config.saveDocument(config.document().withText("#xini 1\na = 4\n", Cancellation.NONE));

        assertThat(known).hasSize(3).allSatisfy(file -> {
            assertThat(config.document(file).text()).isEqualTo("#xini 1\na = 4\n");
            config.edit(tx -> tx.into(file).set("fresh", 4));
            config.reset("fresh");
        });
    }

    /**
     * Creates files in memory.
     *
     * @return empty files
     */
    @NotNull
    private PlacedFiles memory() {
        return new PlacedFiles(SaveOutcomeTest.Place.MEMORY, this.directory);
    }

    /**
     * Replaces one part of a document.
     *
     * @param document original document
     * @param old text that occurs in it
     * @param text replacement
     * @return changed document
     */
    @NotNull
    private static XiniDocument edit(@NotNull final XiniDocument document, @NotNull final String old,
                                     @NotNull final String text) {
        assertThat(document.text()).contains(old);
        return document.withText(document.text().replace(old, text), Cancellation.NONE);
    }
}
