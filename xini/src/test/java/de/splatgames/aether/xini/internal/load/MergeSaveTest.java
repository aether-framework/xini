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
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.exception.XiniSaveConflictException;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.internal.live.SaveOutcomeTest;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniLimits;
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
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests saving into files that someone else changed meanwhile.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class MergeSaveTest {

    /**
     * Options under test.
     */
    private static final XiniSaveOptions MERGE = XiniSaveOptions.defaults().withConflict(Conflict.MERGE);

    /**
     * Directory of disk files.
     */
    @TempDir
    Path directory;

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("changes of both sides are in the file and in the configuration")
    void keepsBothSides(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory)
                .put("app.xini", "#xini 1\na = 1\nb = 1\nvolatile v = 1\n");
        final XiniConfig config = files.load("app.xini");
        config.set("a", 2);
        config.set("v", 7);
        final List<XiniChange> seen = new ArrayList<>();
        config.onChange(seen::add);
        files.put("app.xini", "#xini 1\n; new\na = 1 ; c\nb = 5\nvolatile v = 1\nc = 6\n");

        final XiniSaveResult result = config.trySave(MERGE);

        assertAll(
                () -> assertThat(result.codes()).isEmpty(),
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(files.text("app.xini"))
                        .isEqualTo("#xini 1\n; new\na = 2 ; c\nb = 5\nvolatile v = 1\nc = 6\n"),
                () -> assertThat(config.getInt("a")).isEqualTo(2),
                () -> assertThat(config.getInt("b")).isEqualTo(5),
                () -> assertThat(config.getInt("c")).isEqualTo(6),
                () -> assertThat(config.getInt("v")).isEqualTo(7),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.isStale()).isFalse(),
                () -> assertThat(config.snapshot().revision()).isEqualTo(4L),
                () -> assertThat(seen).hasSize(1),
                () -> assertThat(seen.getFirst().cause()).isEqualTo(XiniChange.Cause.RELOAD),
                () -> assertThat(seen.getFirst().changedPaths()).extracting(Object::toString)
                        .containsExactly("b", "c"));
    }

    @Test
    @DisplayName("the change of the application wins for a key that both sides changed")
    void winsForTheSameKey() throws IOException {
        final PlacedFiles files = this.files("#xini 1\na = 1\nb = 1\n");
        final XiniConfig config = files.load("app.xini");
        config.set("a", 2);
        config.remove("b");
        files.put("app.xini", "#xini 1\na = 3\nb = 3\n");

        config.save(MERGE);

        assertThat(files.text("app.xini")).isEqualTo("#xini 1\na = 2\n");
    }

    @Test
    @DisplayName("nothing is written when the file already has the unsaved values")
    void findsItsChangesInTheFile() throws IOException {
        final PlacedFiles files = this.files("#xini 1\na = 1\nb = 1\n");
        final XiniConfig config = files.load("app.xini");
        config.set("a", 2);
        files.put("app.xini", "#xini 1\na = 2\nb = 2\n");

        final XiniSaveResult result = config.trySave(MERGE);

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.changed()).isFalse(),
                () -> assertThat(config.getInt("b")).isEqualTo(2),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\na = 2\nb = 2\n"));
    }

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("a change that does not apply any more stops the save and everything stays as it was")
    void refusesALostChange(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory)
                .put("app.xini", "#xini 1\na = 1\nb = 1\n");
        final XiniConfig config = files.load("app.xini");
        config.set("a", 2);
        config.set("b", 2);
        final XiniSnapshot before = config.snapshot();
        final List<XiniChange> seen = new ArrayList<>();
        config.onChange(seen::add);
        files.put("app.xini", "#xini 1\na: bool = true\nb = 1\n");

        final XiniSaveConflictException failure = catchThrowableOfType(XiniSaveConflictException.class,
                () -> config.save(MERGE));

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4062"),
                () -> assertThat(failure.render()).startsWith("error[XINI4062]: the change to a no longer applies")
                        .contains("XINI4001"),
                () -> assertThat(failure.diagnostics()).hasSize(1),
                () -> assertThat(failure.file().isRoot()).isTrue(),
                () -> assertThat(failure.currentHash()).hasSize(64).isNotEqualTo(failure.loadedHash()),
                () -> assertThat(failure.result().files()).extracting(XiniSaveResult.FileOutcome::status)
                        .containsExactly(XiniSaveResult.Status.CONFLICT),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\na: bool = true\nb = 1\n"),
                () -> assertThat(config.snapshot()).isSameAs(before),
                () -> assertThat(config.unsavedChanges()).hasSize(2),
                () -> assertThat(seen).isEmpty());
        config.discardChanges();
        config.reload();
        assertThat(config.getBoolean("a")).isTrue();
    }

    @Test
    @DisplayName("a volatile change that would be lost stops the save as well")
    void refusesALostVolatileChange() throws IOException {
        final PlacedFiles files = this.files("#xini 1\na = 1\nvolatile v = 1\n");
        final XiniConfig config = files.load("app.xini");
        config.set("a", 2);
        config.set("v", 2);
        files.put("app.xini", "#xini 1\na = 1\nv = 1\n");

        final XiniSaveResult result = config.trySave(MERGE);

        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI4062"),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\na = 1\nv = 1\n"),
                () -> assertThat(config.getInt("v")).isEqualTo(2),
                () -> assertThat(config.hasUnsavedChanges()).isTrue());
    }

    @Test
    @DisplayName("a file that does not load any more is not merged into")
    void refusesABrokenFile() throws IOException {
        final PlacedFiles files = this.files("#xini 1\na = 1\n");
        final XiniConfig config = files.load("app.xini");
        config.set("a", 2);
        final XiniSnapshot before = config.snapshot();
        files.put("app.xini", "#xini 1\na = 1\na = 2\n");

        final XiniSaveException failure = catchThrowableOfType(XiniSaveException.class, () -> config.save(MERGE));

        assertAll(
                () -> assertThat(failure.result().codes()).containsExactly("XINI4060", "XINI1201"),
                () -> assertThat(failure.code()).isEqualTo("XINI1201"),
                () -> assertThat(failure.result().files().getFirst().status())
                        .isEqualTo(XiniSaveResult.Status.CONFLICT),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\na = 1\na = 2\n"),
                () -> assertThat(config.snapshot()).isSameAs(before),
                () -> assertThat(config.hasUnsavedChanges()).isTrue());
    }

    @Test
    @DisplayName("a file above the limit of the loader is not merged into")
    void keepsTheLimits() throws IOException {
        final PlacedFiles files = this.files("#xini 1\na = 1\n");
        final XiniConfig config = Xini.loader().limits(XiniLimits.defaults().withMaxFileBytes(40)).build()
                .load(files.source("app.xini"));
        config.set("a", 2);
        final String large = "#xini 1\na = 1\n; 0123456789012345678901234567890123456789\n";
        files.put("app.xini", large);

        final XiniSaveResult result = config.trySave(MERGE);

        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.changed()).isFalse(),
                () -> assertThat(files.text("app.xini")).isEqualTo(large),
                () -> assertThat(config.hasUnsavedChanges()).isTrue());
    }

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("a deleted file is a conflict and is not created again")
    void refusesADeletedFile(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory).put("app.xini", "#xini 1\na = 1\n");
        final XiniConfig config = files.load("app.xini");
        config.set("a", 2);
        files.delete("app.xini");

        final XiniSaveConflictException failure = catchThrowableOfType(XiniSaveConflictException.class,
                () -> config.save(MERGE));

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4032"),
                () -> assertThat(failure.currentHash()).isNull(),
                () -> assertThat(files.text("app.xini")).isNull(),
                () -> assertThat(config.hasUnsavedChanges()).isTrue());
    }

    @Test
    @DisplayName("a second change during the merge is a conflict, and the configuration stays as it was")
    void refusesASecondChange() throws IOException {
        final PlacedFiles files = this.files("#xini 1\na = 1\nb = 1\n");
        final boolean[] armed = {false};
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("a"), XiniKey.ofInt("b").check(value -> {
            if (armed[0] && value == 2) {
                // The first check of b = 2 belongs to the load of the merge, the second to the merged content.
                armed[0] = false;
            } else if (value == 2) {
                write(files, "#xini 1\na = 1\nb = 3\n");
            }
            return true;
        }, "be a number"));
        final XiniConfig config = Xini.loader().schema(schema).build().load(files.source("app.xini"));
        config.set("a", 2);
        final XiniSnapshot before = config.snapshot();
        files.put("app.xini", "#xini 1\na = 1\nb = 2\n");
        armed[0] = true;

        final XiniSaveConflictException failure = catchThrowableOfType(XiniSaveConflictException.class,
                () -> config.save(MERGE));

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4031"),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\na = 1\nb = 3\n"),
                () -> assertThat(config.snapshot()).isSameAs(before),
                () -> assertThat(config.hasUnsavedChanges()).isTrue());
        config.save(MERGE);
        assertThat(files.text("app.xini")).isEqualTo("#xini 1\na = 2\nb = 3\n");
    }

    @Test
    @DisplayName("the schema judges the merged content, not the content without the other side's changes")
    void asksTheSchemaAboutTheMergedContent() throws IOException {
        final PlacedFiles files = this.files("#xini 1\nhigh = 10\nlow = 1\n");
        final int[] high = {0};
        final XiniConfig config = Xini.loader().schema(XiniSchema.of(XiniKey.ofInt("high").check(value -> {
            high[0] = value;
            return true;
        }, "be a number"), XiniKey.ofInt("low").check(value -> value <= high[0], "not exceed high"))).build()
                .load(files.source("app.xini"));
        config.set("low", 20);
        files.put("app.xini", "#xini 1\nhigh = 15\nlow = 1\n");
        final XiniSaveResult refused = config.trySave(MERGE);
        final boolean unsaved = config.hasUnsavedChanges();
        final String untouched = files.text("app.xini");
        files.put("app.xini", "#xini 1\nhigh = 30\nlow = 1\n");

        final XiniSaveResult merged = config.trySave(MERGE);

        assertAll(
                () -> assertThat(refused.codes()).containsExactly("XINI5062"),
                () -> assertThat(unsaved).isTrue(),
                () -> assertThat(untouched).isEqualTo("#xini 1\nhigh = 15\nlow = 1\n"),
                () -> assertThat(merged.hasErrors()).isFalse(),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\nhigh = 30\nlow = 20\n"),
                () -> assertThat(config.getInt("high")).isEqualTo(30));
    }

    @Test
    @DisplayName("a merge that fails half way continues with the new files and keeps the rest unsaved")
    void continuesAfterAPartialMerge() throws IOException {
        final PlacedFiles files = this.files("#xini 1\n#include 'other.xini'\na = 1\nb = 1\n")
                .put("other.xini", "#xini 1\n[o]\nk = 1\n");
        final XiniConfig config = ((ConfiguredLoader) Xini.loader().build()).withFileStore(new DiskProbe() {
            @Override
            public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
                if (attempt == 2) {
                    throw new IOException("test");
                }
            }
        }).load(files.source("app.xini"));
        config.set("a", 2);
        config.set("o.k", 2);
        files.put("app.xini", "#xini 1\n#include 'other.xini'\na = 1\nb = 5\n");

        final XiniSaveResult partial = config.trySave(MERGE);
        final int unsaved = config.unsavedChanges().size();
        final int foreign = config.getInt("b");
        config.save();

        assertAll(
                () -> assertThat(partial.hasErrors()).isTrue(),
                () -> assertThat(partial.writtenFiles()).hasSize(1),
                () -> assertThat(unsaved).isEqualTo(1),
                () -> assertThat(foreign).isEqualTo(5),
                () -> assertThat(files.text("app.xini"))
                        .isEqualTo("#xini 1\n#include 'other.xini'\na = 2\nb = 5\n"),
                () -> assertThat(files.text("other.xini")).isEqualTo("#xini 1\n[o]\nk = 2\n"));
    }

    /**
     * Replaces the root file from inside a check.
     *
     * @param files stored files
     * @param text new content
     */
    private static void write(@NotNull final PlacedFiles files, @NotNull final String text) {
        try {
            files.put("app.xini", text);
        } catch (final IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }
    }

    /**
     * Creates disk files with one root.
     *
     * @param text content of the root
     * @return files
     * @throws IOException if the disk refuses
     */
    @NotNull
    private PlacedFiles files(@NotNull final String text) throws IOException {
        return new PlacedFiles(SaveOutcomeTest.Place.DISK, this.directory).put("app.xini", text);
    }
}
