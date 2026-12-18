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

import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests which unsaved and volatile changes a reload applies again, which it drops, and what it reports.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ReloadReplayTest {

    /**
     * Options that keep everything.
     */
    private static final ReloadOptions ALL = ReloadOptions.defaults().keepPending().keepVolatile();

    @Test
    @DisplayName("a kept change wins over the file, stays unsaved, and changes of other keys arrive")
    void keepsAnUpdate() {
        final Case test = Case.of("a = 1\nb = 1\n", config -> config.set("a", 5), "a = 2\nb = 2\n");

        assertAll(
                () -> assertThat(test.config.getInt("a")).isEqualTo(5),
                () -> assertThat(test.config.getInt("b")).isEqualTo(2),
                () -> assertThat(test.unsaved()).containsExactly("a"),
                () -> assertThat(texts(test.result.changedPaths())).containsExactly("b"),
                () -> assertThat(test.result.codes()).isEmpty());
        test.config.save();
        assertThat(test.text()).isEqualTo("#xini 1\na = 5\nb = 2\n");
    }

    @Test
    @DisplayName("a change that the file holds now is no longer pending")
    void forgetsWhatTheFileHolds() {
        final Case test = Case.of("a = 1\nb = 1\n", config -> {
            config.set("a", 5);
            config.set("c", 7);
            config.remove("b");
        }, "a = 5\nc = 7\n");

        assertAll(
                () -> assertThat(test.unsaved()).isEmpty(),
                () -> assertThat(test.result.droppedChanges()).isEmpty(),
                () -> assertThat(test.result.codes()).isEmpty(),
                () -> assertThat(test.config.getInt("a")).isEqualTo(5));
    }

    @Test
    @DisplayName("an equal value of a key that became read-only leaves nothing to drop")
    void forgetsAnEqualReadOnlyValue() {
        final Case test = Case.of("a = 1\n", config -> config.set("a", 5), "read-only a = 5\n");

        assertAll(
                () -> assertThat(test.unsaved()).isEmpty(),
                () -> assertThat(test.result.codes()).isEmpty());
    }

    @Test
    @DisplayName("an update of a key that is gone is dropped and not inserted")
    void dropsAnUpdateWithoutItsKey() {
        final Case test = Case.of("a: int = 1\nb = 1\n", config -> config.set("a", 5), "b = 1\n");

        test.assertDropped("a", "the file no longer has this key");
        assertThat(test.config.has("a")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"a: bool = true\n", "read-only a = 1\n", "a: int = ${ 1 + 1 }\n"})
    @DisplayName("an update that the new declaration refuses is dropped with the reason")
    void dropsARefusedUpdate(@NotNull final String after) {
        final Case test = Case.of("a = 1\n", config -> config.set("a", 5), after);

        test.assertDropped("a", "XINI40");
    }

    @Test
    @DisplayName("an unsaved change never becomes a volatile one")
    void dropsAPendingChangeOfAVolatileKey() {
        final Case update = Case.of("a = 1\n", config -> config.set("a", 5), "volatile a = 1\n");
        final Case removal = Case.of("a = 1\n", config -> config.remove("a"), "volatile a = 1\n");
        final Case insertion = Case.of("[s]\nk = 1\n", config -> config.set("s.n", 5),
                "volatile [s]\nk = 1\n");

        assertAll(
                () -> update.assertDropped("a", "the key is volatile now"),
                () -> assertThat(update.config.getInt("a")).isEqualTo(1),
                () -> assertThat(update.config.isModified("a")).isFalse(),
                () -> removal.assertDropped("a", "the key is volatile now"),
                () -> assertThat(removal.config.getInt("a")).isEqualTo(1),
                () -> insertion.assertDropped("s.n", "the key is volatile now"),
                () -> assertThat(insertion.config.has("s.n")).isFalse());
    }

    @Test
    @DisplayName("an inserted key goes into the file it was inserted into")
    void keepsTheFileOfAnInsertion() {
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .put("app.xini", "#xini 1\n#include 'other.xini'\na = 1\n")
                .put("other.xini", "#xini 1\nb = 1\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        config.edit(tx -> tx.into(config.snapshot().files().get(1)).set("n", 5));
        config.set("m", 6);
        files.put("app.xini", "#xini 1\n#include 'other.xini'\na = 2\n");

        final XiniReloadResult result = config.tryReload(ALL);
        config.save();

        assertAll(
                () -> assertThat(result.codes()).isEmpty(),
                () -> assertThat(files.text("other.xini")).isEqualTo("#xini 1\nb = 1\nn = 5\n"),
                () -> assertThat(files.text("app.xini"))
                        .isEqualTo("#xini 1\n#include 'other.xini'\na = 2\nm = 6\n"));
    }

    @Test
    @DisplayName("an inserted key is dropped when its file is no longer included")
    void dropsAnInsertionWithoutItsFile() {
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .put("app.xini", "#xini 1\n#include 'other.xini'\na = 1\n")
                .put("other.xini", "#xini 1\nb = 1\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        config.edit(tx -> tx.into(config.snapshot().files().get(1)).set("n", 5));
        files.put("app.xini", "#xini 1\na = 1\n");

        final XiniReloadResult result = config.tryReload(ALL);

        assertAll(
                () -> assertThat(texts(result.droppedChanges())).containsExactly("n"),
                () -> assertThat(result.render()).contains("the file of this change is no longer loaded"),
                () -> assertThat(config.has("n")).isFalse(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("an inserted key that the file defines now becomes an update of it")
    void turnsAnInsertionIntoAnUpdate() {
        final Case test = Case.of("a = 1\n", config -> config.set("n", 5), "a = 1\nn = 9 ; c\n");

        assertAll(
                () -> assertThat(test.config.getInt("n")).isEqualTo(5),
                () -> assertThat(test.unsaved()).containsExactly("n"));
        test.config.save();
        assertThat(test.text()).isEqualTo("#xini 1\na = 1\nn = 5 ; c\n");
    }

    @Test
    @DisplayName("an inserted key above the key limit of the new files is dropped")
    void dropsAnInsertionAboveTheLimit() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\na = 1\n");
        final XiniConfig config = Xini.loader().limits(XiniLimits.defaults().withMaxKeys(2)).build()
                .load(XiniSource.memory(files, "app.xini"));
        config.set("n", 5);
        files.put("app.xini", "#xini 1\na = 1\nb = 1\n");

        final XiniReloadResult result = config.tryReload(ALL);

        assertAll(
                () -> assertThat(texts(result.droppedChanges())).containsExactly("n"),
                () -> assertThat(result.render()).contains("the configuration is limited to 2 keys"),
                () -> assertThat(config.getInt("b")).isEqualTo(1),
                () -> assertThat(config.has("n")).isFalse());
    }

    @Test
    @DisplayName("a removal is kept")
    void replaysARemoval() {
        final Case kept = Case.of("a = 1\nb = 1\n", config -> config.remove("a"), "a = 2\nb = 1\n");

        assertAll(
                () -> assertThat(kept.config.has("a")).isFalse(),
                () -> assertThat(kept.unsaved()).containsExactly("a"),
                () -> assertThat(kept.result.codes()).isEmpty());
        kept.config.save();
        assertThat(kept.text()).isEqualTo("#xini 1\nb = 1\n");
    }

    @Test
    @DisplayName("a removal of a key that is required now is dropped")
    void dropsARemovalOfARequiredKey() {
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .put("app.xini", "#xini 1\n#include 'base.xini'\na = 1\n")
                .put("base.xini", "#xini 1\nb = 1\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        config.remove("a");
        files.put("base.xini", "#xini 1\nrequired a: int\nb = 1\n");

        final XiniReloadResult result = config.tryReload(ALL);

        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI4062"),
                () -> assertThat(result.render()).contains("XINI40"),
                () -> assertThat(texts(result.droppedChanges())).containsExactly("a"),
                () -> assertThat(config.getInt("a")).isEqualTo(1),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a replaced script is replaced again while the key is computed, and dropped otherwise")
    void replaysAReplacedScript() {
        final Consumer<XiniConfig> replace = config -> config.replaceScript("a", 5);
        final Consumer<XiniConfig> replaceAndSet = config -> {
            config.replaceScript("a", 5);
            config.set("a", 6);
        };
        final Case kept = Case.of("a: int = ${ 1 + 1 }\n", replace, "a: int = ${ 1 + 2 }\n");
        final Case again = Case.of("a: int = ${ 1 + 1 }\n", replaceAndSet, "a: int = ${ 1 + 2 }\n");
        final Case plain = Case.of("a: int = ${ 1 + 1 }\n", replace, "a: int = 9\n");
        final Case gone = Case.of("a: int = ${ 1 + 1 }\nb = 1\n", replace, "b = 1\n");

        assertAll(
                () -> assertThat(kept.config.getInt("a")).isEqualTo(5),
                () -> assertThat(kept.unsaved()).containsExactly("a"),
                () -> assertThat(again.config.getInt("a")).isEqualTo(6),
                () -> assertThat(again.unsaved()).containsExactly("a"),
                () -> assertThat(again.notes()).isEmpty(),
                () -> plain.assertDropped("a", "XINI5008"),
                () -> assertThat(plain.config.getInt("a")).isEqualTo(9),
                () -> gone.assertDropped("a", "the file no longer has this key"));
    }

    @Test
    @DisplayName("a volatile change is kept and is not written by a save")
    void keepsAVolatileChange() {
        final Case test = Case.of("volatile a = 1\nb = 1\n", config -> config.set("a", 5),
                "volatile a = 2\nb = 2\n");

        assertAll(
                () -> assertThat(test.config.getInt("a")).isEqualTo(5),
                () -> assertThat(test.unsaved()).isEmpty(),
                () -> assertThat(texts(test.result.changedPaths())).containsExactly("b"));
        test.config.reset("a");
        assertThat(test.config.getInt("a")).isEqualTo(2);
    }

    @Test
    @DisplayName("a volatile change of a key that lost volatile is dropped and never becomes pending")
    void neverPersistsAVolatileChange() {
        final Case value = Case.of("volatile a = 1\n", config -> config.set("a", 5), "a = 1\n");
        final Case hidden = Case.of("volatile a = 1\n", config -> config.remove("a"), "a = 1\n");
        final Case inserted = Case.of("volatile [s]\nk = 1\n", config -> config.set("s.n", 5), "[s]\nk = 1\n");
        final Case computed = Case.of("volatile a: int = ${ 1 + 1 }\n", config -> config.replaceScript("a", 5),
                "a: int = ${ 1 + 1 }\n");

        assertAll(
                () -> value.assertDropped("a", "the key is no longer volatile"),
                () -> assertThat(value.config.getInt("a")).isEqualTo(1),
                () -> hidden.assertDropped("a", "the key is no longer volatile"),
                () -> assertThat(hidden.config.getInt("a")).isEqualTo(1),
                () -> inserted.assertDropped("s.n", "the key is no longer volatile"),
                () -> assertThat(inserted.config.has("s.n")).isFalse(),
                () -> computed.assertDropped("a", "the key is no longer volatile"));
    }

    @Test
    @DisplayName("a volatile change without its key is dropped, a hidden key that is gone is not reported")
    void dropsAVolatileChangeWithoutItsKey() {
        final Case value = Case.of("volatile a: int = 1\nb = 1\n", config -> config.set("a", 5), "b = 1\n");
        final Case hidden = Case.of("volatile a = 1\nb = 1\n", config -> config.remove("a"), "b = 1\n");
        final Case section = Case.of("b = 1\nvolatile [s]\nk = 1\n", config -> config.set("s.k", 5),
                "b = 1\nvolatile [s]\n");
        final Case inserted = Case.of("b = 1\nvolatile [s]\nk = 1\n", config -> config.set("s.n", 5), "b = 1\n");

        assertAll(
                () -> value.assertDropped("a", "the file no longer has this key"),
                () -> assertThat(hidden.result.codes()).isEmpty(),
                () -> assertThat(hidden.config.isModified("a")).isFalse(),
                () -> section.assertDropped("s.k", "the file no longer has this key"),
                () -> inserted.assertDropped("s.n", "the key is no longer volatile"));
    }

    @Test
    @DisplayName("hidden, inserted and replaced volatile values are kept as they are")
    void keepsTheOtherVolatileForms() {
        final Case test = Case.of("volatile a = 1\nvolatile c: int = ${ 1 + 1 }\nvolatile [s]\nk = 1\n", config -> {
            config.remove("a");
            config.set("s.n", 5);
            config.replaceScript("c", 6);
        }, "volatile a = 2\nvolatile c: int = ${ 1 + 2 }\nvolatile [s]\nk = 2\n");

        assertAll(
                () -> assertThat(test.notes()).isEmpty(),
                () -> assertThat(test.config.has("a")).isFalse(),
                () -> assertThat(test.config.getInt("s.n")).isEqualTo(5),
                () -> assertThat(test.config.getInt("c")).isEqualTo(6),
                () -> assertThat(test.config.getInt("s.k")).isEqualTo(2),
                () -> assertThat(test.unsaved()).isEmpty());
    }

    @Test
    @DisplayName("a volatile change refused by the new type is dropped with the reason")
    void dropsARefusedVolatileChange() {
        final Case test = Case.of("volatile a = 1\n", config -> config.set("a", 5), "volatile a: bool = true\n");

        test.assertDropped("a", "XINI4001");
    }

    @Test
    @DisplayName("changes keep their order, and dropped ones are reported in it")
    void keepsTheOrder() {
        final Case test = Case.of("a = 1\nb = 1\nc = 1\nd = 1\nvolatile e = 1\n", config -> {
            config.set("d", 2);
            config.set("e", 2);
            config.set("b", 2);
            config.set("z", 2);
            config.set("a", 2);
        }, "read-only a = 1\nb = 1\nc = 1\nd = 1\n");

        assertAll(
                () -> assertThat(test.unsaved()).containsExactly("d", "b", "z"),
                () -> assertThat(texts(test.result.droppedChanges())).containsExactly("e", "a"),
                () -> assertThat(test.result.codes()).containsExactly("XINI4062", "XINI4062"));
    }

    @Test
    @DisplayName("each option keeps its own kind of change")
    void keepsOneKind() {
        final String text = "a = 1\nvolatile b = 1\n";
        final Consumer<XiniConfig> changes = config -> {
            config.set("a", 5);
            config.set("b", 5);
        };
        final Case pending = Case.of(text, changes, text, ReloadOptions.defaults().keepPending());
        final Case overlays = Case.of(text, changes, text, ReloadOptions.defaults().keepVolatile());

        assertAll(
                () -> assertThat(pending.config.getInt("a")).isEqualTo(5),
                () -> assertThat(pending.config.getInt("b")).isEqualTo(1),
                () -> assertThat(pending.result.codes()).isEmpty(),
                () -> assertThat(pending.result.discardedChanges()).isEmpty(),
                () -> assertThat(overlays.config.getInt("a")).isEqualTo(1),
                () -> assertThat(overlays.config.getInt("b")).isEqualTo(5),
                () -> assertThat(overlays.result.codes()).containsExactly("XINI4061"),
                () -> assertThat(texts(overlays.result.discardedChanges())).containsExactly("a"));
    }

    @Test
    @DisplayName("options are values")
    void comparesOptions() {
        assertAll(
                () -> assertThat(ReloadOptions.defaults().keepPending().keepVolatile())
                        .isEqualTo(ReloadOptions.defaults().keepVolatile().keepPending())
                        .hasSameHashCodeAs(ReloadOptions.defaults().keepVolatile().keepPending()),
                () -> assertThat(ReloadOptions.defaults().keepPending()).isNotEqualTo(ReloadOptions.defaults()),
                () -> assertThat(ReloadOptions.defaults().keepVolatile())
                        .isNotEqualTo(ReloadOptions.defaults().keepPending())
                        .hasToString("ReloadOptions[keepPending=false, keepVolatile=true]"));
    }

    @Test
    @DisplayName("a dropped secret is reported without its value, and a kept one stays masked")
    void hidesSecrets() {
        final String marker = "Q7vK9mR2pL4x";
        final Case dropped = Case.of("secret a = \"x\"\n", config -> config.set("a", marker), "a: int = 1\n");
        final Case kept = Case.of("secret a = \"x\"\nb = 1\n", config -> config.set("a", marker),
                "secret a = \"y\"\nb = 2\n");

        assertAll(
                () -> dropped.assertDropped("a", "XINI4001"),
                () -> assertThat(dropped.result.render()).doesNotContain(marker),
                () -> assertThat(dropped.result.diagnostics().toString()).doesNotContain(marker),
                () -> assertThat(kept.config.getString("a")).isEqualTo(marker),
                () -> assertThat(kept.config.previewSave().files().toString()).doesNotContain(marker),
                () -> assertThat(kept.result.render()).doesNotContain(marker));
    }

    @Test
    @DisplayName("a change of a key that lost secret is dropped, and no view shows its value")
    void neverShowsASecretChange() {
        final String marker = "Q7vK9mR2pL4x";
        final Consumer<XiniConfig> changes = config -> config.set("a", marker);
        final Consumer<XiniConfig> insertion = config -> config.set("s.n", marker);
        final Case value = Case.of("secret a = \"x\"\n", changes, "a = \"y\"\n");
        final Case hidden = Case.of("secret volatile a = \"x\"\n", changes, "volatile a = \"y\"\n");
        final Case inserted = Case.of("secret [s]\nk = \"x\"\n", insertion, "[s]\nk = \"y\"\n");
        final Case overlay = Case.of("secret volatile [s]\nk = \"x\"\n", insertion, "volatile [s]\nk = \"y\"\n");

        assertAll(
                () -> value.assertDropped("a", "the key is no longer secret"),
                () -> assertThat(value.config.getString("a")).isEqualTo("y"),
                () -> hidden.assertDropped("a", "the key is no longer secret"),
                () -> assertThat(hidden.config.getString("a")).isEqualTo("y"),
                () -> inserted.assertDropped("s.n", "the key is no longer secret"),
                () -> assertThat(inserted.config.has("s.n")).isFalse(),
                () -> overlay.assertDropped("s.n", "the key is no longer secret"),
                () -> assertThat(overlay.config.has("s.n")).isFalse());
        for (final Case test : List.of(value, hidden, inserted, overlay)) {
            assertAll(
                    () -> assertThat(test.result.render()).doesNotContain(marker),
                    () -> assertThat(test.result.toString()).doesNotContain(marker),
                    () -> assertThat(test.config.snapshot().export(XiniExport.json())).doesNotContain(marker),
                    () -> assertThat(test.config.previewSave().toString()).doesNotContain(marker));
        }
    }

    @Test
    @DisplayName("a secret change that has no value, or the value of the new file, needs no report")
    void keepsWhatShowsNothing() {
        final Case removed = Case.of("secret a = \"x\"\nb = 1\n", config -> config.remove("a"),
                "a = \"y\"\nb = 1\n");
        final Case equal = Case.of("secret a = \"x\"\n", config -> config.set("a", "y"), "a = \"y\"\n");
        final Case gained = Case.of("a = \"x\"\n", config -> config.set("a", "z"), "secret a = \"y\"\n");

        assertAll(
                () -> assertThat(removed.notes()).isEmpty(),
                () -> assertThat(removed.unsaved()).containsExactly("a"),
                () -> assertThat(equal.notes()).isEmpty(),
                () -> assertThat(equal.unsaved()).isEmpty(),
                () -> assertThat(gained.notes()).isEmpty(),
                () -> assertThat(gained.config.snapshot().export(XiniExport.json())).doesNotContain("\"z\""));
    }

    @Test
    @DisplayName("a merging save refuses a change of a key that lost secret and writes nothing")
    void mergesNoSecretChange() {
        final String marker = "Q7vK9mR2pL4x";
        for (final String modifiers : List.of("", "volatile ")) {
            final XiniMemoryFiles files = XiniMemoryFiles.create()
                    .put("app.xini", "#xini 1\nsecret " + modifiers + "a = \"x\"\nb = 1\n");
            final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
            config.set("a", marker);
            config.set("b", 2);
            final String changed = "#xini 1\n" + modifiers + "a = \"y\"\nb = 1\n";
            files.put("app.xini", changed);

            final XiniSaveResult result = config.trySave(XiniSaveOptions.defaults()
                    .withConflict(XiniSaveOptions.Conflict.MERGE));

            assertAll(
                    () -> assertThat(result.codes()).contains("XINI4062"),
                    () -> assertThat(result.render()).contains("the key is no longer secret").doesNotContain(marker),
                    () -> assertThat(files.text("app.xini")).isEqualTo(changed),
                    () -> assertThat(config.getString("a")).isEqualTo(marker),
                    () -> assertThat(config.snapshot().export(XiniExport.json())).doesNotContain(marker));
        }
    }

    /**
     * Writes paths as text.
     *
     * @param paths paths
     * @return their text
     */
    @NotNull
    private static List<String> texts(@NotNull final List<?> paths) {
        return paths.stream().map(Object::toString).toList();
    }

    /**
     * Holds one configuration after its file was replaced and reloaded.
     *
     * @param files stored file
     * @param config configuration
     * @param result result of the reload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Case(@NotNull XiniMemoryFiles files, @NotNull XiniConfig config,
                        @NotNull XiniReloadResult result) {

        /**
         * Loads, changes, replaces the file, and reloads with everything kept.
         *
         * @param before loaded text without the marker line
         * @param changes changes of the application
         * @param after new text without the marker line
         * @return finished case
         */
        @NotNull
        static Case of(@NotNull final String before, @NotNull final Consumer<XiniConfig> changes,
                       @NotNull final String after) {
            return of(before, changes, after, ALL);
        }

        /**
         * Loads, changes, replaces the file, and reloads.
         *
         * @param before loaded text without the marker line
         * @param changes changes of the application
         * @param after new text without the marker line
         * @param options changes to keep
         * @return finished case
         */
        @NotNull
        static Case of(@NotNull final String before, @NotNull final Consumer<XiniConfig> changes,
                       @NotNull final String after, @NotNull final ReloadOptions options) {
            final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\n" + before);
            final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
            changes.accept(config);
            files.put("app.xini", "#xini 1\n" + after);
            final XiniReloadResult result = config.tryReload(options);
            assertThat(result.render()).doesNotContain("error[");
            return new Case(files, config, result);
        }

        /**
         * Returns what was reported besides the warning that scripts do not run.
         *
         * @return diagnostics in their order
         */
        @NotNull
        private List<XiniDiagnostic> notes() {
            return this.result.diagnostics().stream()
                    .filter(diagnostic -> !diagnostic.code().equals("XINI2015")).toList();
        }

        /**
         * Returns the stored file.
         *
         * @return text
         */
        @NotNull
        String text() {
            return String.valueOf(this.files.text("app.xini"));
        }

        /**
         * Returns the paths with unsaved changes.
         *
         * @return paths as text
         */
        @NotNull
        List<String> unsaved() {
            return texts(this.config.unsavedChanges());
        }

        /**
         * Requires that one change was dropped and reported, and that nothing is left of it.
         *
         * @param path path of the change
         * @param reason part of the note
         */
        void assertDropped(@NotNull final String path, @NotNull final String reason) {
            assertAll(
                    () -> assertThat(texts(this.result.droppedChanges())).containsExactly(path),
                    () -> assertThat(this.notes()).extracting(XiniDiagnostic::code).containsExactly("XINI4062"),
                    () -> assertThat(this.notes().getFirst().message())
                            .isEqualTo("the change to " + path + " no longer applies"),
                    () -> assertThat(this.notes().getFirst().render()).contains(reason),
                    () -> assertThat(this.config.hasUnsavedChanges()).isFalse(),
                    () -> assertThat(this.config.isModified(path)).isFalse());
        }
    }
}
