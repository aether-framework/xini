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

import de.splatgames.aether.xini.DiskProbe;
import de.splatgames.aether.xini.PlacedFiles;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.internal.live.SaveOutcomeTest;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import de.splatgames.aether.xini.store.XiniSaveOptions.Conflict;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that a save never writes files the loader would refuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SaveSchemaTest {

    /**
     * File accepted by {@link #PORT}.
     */
    private static final String TEXT = "#xini 1\nport = 80 ; c\n";

    /**
     * Schema with one required and limited key.
     */
    private static final XiniSchema PORT = XiniSchema.of(
            XiniKey.ofInt("port").check(value -> value < 1000, "be below 1000"));

    /**
     * Directory of disk files.
     */
    @TempDir
    Path directory;

    @ParameterizedTest
    @CsvSource({"DISK, FAIL", "DISK, MERGE", "DISK, OVERWRITE", "MEMORY, FAIL", "MEMORY, MERGE", "MEMORY, OVERWRITE"})
    @DisplayName("a forbidden value is not written, stays unsaved, and can be corrected")
    void refusesAForbiddenValue(@NotNull final SaveOutcomeTest.Place place, @NotNull final Conflict conflict)
            throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory).put("app.xini", TEXT);
        final XiniConfig config = loader(PORT).load(files.source("app.xini"));
        final XiniSaveOptions options = XiniSaveOptions.defaults().withConflict(conflict);
        config.set("port", 5000);

        final XiniSaveResult preview = config.previewSave();
        final XiniSaveResult result = config.trySave(options);

        final XiniSaveResult.FileOutcome file = result.files().getFirst();
        assertAll(
                () -> assertThat(preview.codes()).containsExactly("XINI5062"),
                () -> assertThat(preview.files().getFirst().status()).isEqualTo(XiniSaveResult.Status.NOT_ATTEMPTED),
                () -> assertThat(preview.files().getFirst().edits().getFirst().replacement()).isEqualTo("5000"),
                () -> assertThat(result.codes()).containsExactly("XINI5062"),
                () -> assertThat(result.render()).contains("`port` must be below 1000").contains("port = 5000 ; c"),
                () -> assertThat(result.changed()).isFalse(),
                () -> assertThat(result.files()).hasSize(1),
                () -> assertThat(file.status()).isEqualTo(XiniSaveResult.Status.NOT_ATTEMPTED),
                () -> assertThat(file.paths()).extracting(Object::toString).containsExactly("port"),
                () -> assertThatThrownBy(() -> config.save(options)).isExactlyInstanceOf(XiniSaveException.class),
                () -> assertThat(files.text("app.xini")).isEqualTo(TEXT),
                () -> assertThat(config.getInt("port")).isEqualTo(5000),
                () -> assertThat(config.unsavedChanges()).extracting(Object::toString).containsExactly("port"));

        config.set("port", 81);
        config.save(options);
        assertThat(files.text("app.xini")).isEqualTo("#xini 1\nport = 81 ; c\n");
        assertThat(config.hasUnsavedChanges()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("a file without a required key is not written")
    void refusesAMissingKey(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory).put("app.xini", TEXT);
        final XiniConfig config = loader(PORT).load(files.source("app.xini"));
        config.remove("port");

        final XiniSaveResult result = config.trySave();

        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI5060"),
                () -> assertThat(config.previewSave().codes()).containsExactly("XINI5060"),
                () -> assertThat(files.text("app.xini")).isEqualTo(TEXT),
                () -> assertThat(config.has("port")).isFalse(),
                () -> assertThat(config.hasUnsavedChanges()).isTrue());
    }

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("two changes in two files that are valid only together are written together")
    void acceptsChangesThatAreValidTogether(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory)
                .put("app.xini", "#xini 1\n#include 'low.xini'\nhigh = 10\n").put("low.xini", "#xini 1\nlow = 1\n");
        final XiniConfig config = loader(range()).load(files.source("app.xini"));
        config.set("low", 20);
        final XiniSaveResult alone = config.trySave();
        config.set("high", 30);

        final XiniSaveResult together = config.trySave();

        assertAll(
                () -> assertThat(alone.codes()).containsExactly("XINI5062"),
                () -> assertThat(alone.changed()).isFalse(),
                () -> assertThat(together.hasErrors()).isFalse(),
                () -> assertThat(files.text("low.xini")).isEqualTo("#xini 1\nlow = 20\n"),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\n#include 'low.xini'\nhigh = 30\n"),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a save that fails half way keeps the rest unsaved, and the next one completes it")
    void continuesAfterAPartialSave() throws IOException {
        final PlacedFiles files = new PlacedFiles(SaveOutcomeTest.Place.DISK, this.directory)
                .put("app.xini", "#xini 1\n#include 'low.xini'\nhigh = 10\n").put("low.xini", "#xini 1\nlow = 1\n");
        final XiniConfig config = ((ConfiguredLoader) loader(range())).withFileStore(new DiskProbe() {
            @Override
            public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
                if (attempt == 2) {
                    throw new IOException("test");
                }
            }
        }).load(files.source("app.xini"));
        config.set("low", 20);
        config.set("high", 30);

        final XiniSaveResult partial = config.trySave();
        final int unsaved = config.unsavedChanges().size();
        final XiniSaveResult rest = config.trySave();

        assertAll(
                () -> assertThat(partial.hasErrors()).isTrue(),
                () -> assertThat(partial.writtenFiles()).hasSize(1),
                () -> assertThat(unsaved).isEqualTo(1),
                () -> assertThat(rest.hasErrors()).isFalse(),
                () -> assertThat(files.text("low.xini")).isEqualTo("#xini 1\nlow = 20\n"),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\n#include 'low.xini'\nhigh = 30\n"),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("another file is not written either, also when an unsaved change of an include would repair it")
    void refusesSaveTo() throws IOException {
        final PlacedFiles files = new PlacedFiles(SaveOutcomeTest.Place.DISK, this.directory)
                .put("app.xini", "#xini 1\n#include 'low.xini'\nhigh = 10\n").put("low.xini", "#xini 1\nlow = 5\n");
        final Path target = this.directory.resolve("copy.xini");
        final XiniConfig config = loader(range()).load(files.source("app.xini"));
        config.set("high", 2);
        config.set("low", 1);

        final XiniSaveException failure = catchThrowableOfType(XiniSaveException.class, () -> config.saveTo(target));
        final boolean written = Files.exists(target);
        config.set("high", 6);
        config.saveTo(target);

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI5062"),
                () -> assertThat(failure.result().changed()).isFalse(),
                () -> assertThat(written).isFalse(),
                () -> assertThat(files.text("copy.xini")).isEqualTo("#xini 1\n#include 'low.xini'\nhigh = 6\n"),
                () -> assertThat(config.unsavedChanges()).hasSize(2));
    }

    @Test
    @DisplayName("a warning of the schema does not stop a save")
    void acceptsWarnings() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", TEXT);
        final XiniConfig config = loader(PORT).load(XiniSource.memory(files, "app.xini"));
        config.set("unknown", 5);

        config.save();

        assertThat(files.text("app.xini")).isEqualTo("#xini 1\nport = 80 ; c\nunknown = 5\n");
    }

    @Test
    @DisplayName("a refused secret value is masked in every view")
    void masksSecrets() {
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .put("app.xini", "#xini 1\nsecret token = \"abcd\"\n");
        final XiniConfig config = loader(XiniSchema.of(XiniKey.ofString("token")
                .check(value -> value.length() < 10, "be short"))).load(XiniSource.memory(files, "app.xini"));
        config.set("token", "marker-marker-marker");

        final XiniSaveResult result = config.trySave();
        final XiniSaveResult preview = config.previewSave();

        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI5062"),
                () -> assertThat(result.render() + result.diagnostics() + result.files() + preview.render()
                        + preview.files() + catchThrowableOfType(XiniSaveException.class, result::orThrow))
                        .doesNotContain("marker"),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\nsecret token = \"abcd\"\n"));
    }

    /**
     * Creates a schema whose lower limit must not exceed the upper one.
     *
     * @return schema that remembers the upper limit of the running check
     */
    @NotNull
    private static XiniSchema range() {
        final int[] high = {0};
        return XiniSchema.of(XiniKey.ofInt("high").check(value -> {
            high[0] = value;
            return true;
        }, "be a number"), XiniKey.ofInt("low").check(value -> value <= high[0], "not exceed high"));
    }

    /**
     * Creates a loader with a schema.
     *
     * @param schema expected keys
     * @return loader
     */
    @NotNull
    private static XiniLoader loader(@NotNull final XiniSchema schema) {
        return Xini.loader().schema(schema).build();
    }
}
