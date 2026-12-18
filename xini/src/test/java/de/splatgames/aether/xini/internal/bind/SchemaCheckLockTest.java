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
package de.splatgames.aether.xini.internal.bind;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.PlacedFiles;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.internal.live.SaveOutcomeTest;
import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import de.splatgames.aether.xini.store.XiniSaveOptions.Conflict;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.IntConsumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests schema checks that use the configuration they check, or that fail.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SchemaCheckLockTest {

    /**
     * Content of the only file.
     */
    private static final String TEXT = "#xini 1\nk = 1\nother = 1\n";

    /**
     * Directory of disk files.
     */
    @TempDir
    Path directory;

    /**
     * Code that the check of {@code k} runs, or null.
     */
    @Nullable
    private IntConsumer inCheck;

    @ParameterizedTest
    @EnumSource(Conflict.class)
    @DisplayName("a change made by a check during a save is saved with the others")
    void savesAChangeMadeByACheck(@NotNull final Conflict conflict) throws IOException {
        final PlacedFiles files = this.files();
        final XiniConfig config = this.load(files);
        config.set("k", 2);
        this.inCheck = value -> config.set("other", 7);

        config.save(XiniSaveOptions.defaults().withConflict(conflict));

        assertAll(
                () -> assertThat(config.getInt("other")).isEqualTo(7),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\nk = 2\nother = 7\n"));
    }

    @Test
    @DisplayName("a change made by a check during a merge is saved with the others")
    void mergesAChangeMadeByACheck() throws IOException {
        final PlacedFiles files = this.files();
        final XiniConfig config = this.load(files);
        config.set("k", 2);
        files.put("app.xini", "#xini 1\nk = 3\nother = 1\nnew = 1\n");
        this.inCheck = value -> {
            if (value == 3) {
                config.set("other", 7);
            }
        };

        config.save(XiniSaveOptions.defaults().withConflict(Conflict.MERGE));

        assertAll(
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\nk = 2\nother = 7\nnew = 1\n"),
                () -> assertThat(config.getInt("other")).isEqualTo(7),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a change made by a check while a document is saved stays, also for a key the document changed")
    void keepsAChangeMadeWhileADocumentIsSaved() throws IOException {
        final PlacedFiles files = this.files();
        final XiniConfig config = this.load(files);
        final XiniDocument document = config.document();
        final XiniDocument edited = document.withText(document.text().replace("k = 1", "k = 3"), Cancellation.NONE);
        this.inCheck = value -> {
            this.inCheck = null;
            config.set("k", 9);
        };

        config.saveDocument(edited);

        assertAll(
                () -> assertThat(files.text("app.xini")).startsWith("#xini 1\nk = 3\n"),
                () -> assertThat(config.getInt("k")).isEqualTo(9),
                () -> assertThat(config.hasUnsavedChanges()).isTrue());
    }

    @ParameterizedTest
    @EnumSource(Operation.class)
    @DisplayName("a check may wait for another thread that changes the configuration")
    void letsAnotherThreadWrite(@NotNull final Operation operation) throws IOException {
        final PlacedFiles files = this.files();
        final XiniConfig config = this.load(files);
        config.set("k", 2);
        final boolean[] finished = {true};
        this.inCheck = value -> {
            final Thread writer = Thread.ofPlatform().daemon().start(() -> config.set("other", 7));
            try {
                finished[0] &= writer.join(java.time.Duration.ofSeconds(60));
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        };

        operation.run(config, this.directory);

        assertAll(
                () -> assertThat(finished[0]).isTrue(),
                () -> assertThat(config.getInt("other")).isEqualTo(7));
    }

    @Test
    @DisplayName("a reload without keepPending reports a change that a check made as discarded")
    void reportsAChangeMadeDuringAReload() throws IOException {
        final XiniConfig config = this.load(this.files());
        this.inCheck = value -> config.set("other", 7);

        final XiniReloadResult result = config.tryReload();

        assertAll(
                () -> assertThat(result.discardedChanges()).containsExactly(XiniPath.parse("other")),
                () -> assertThat(config.getInt("other")).isEqualTo(1));
    }

    @Test
    @DisplayName("a reload starts again when the files were saved while it read them")
    void reloadsWhatWasSavedMeanwhile() throws IOException {
        final PlacedFiles files = this.files();
        final XiniConfig config = this.load(files);
        final boolean[] armed = {true};
        this.inCheck = value -> {
            if (armed[0]) {
                armed[0] = false;
                config.set("k", 5);
                config.save();
            }
        };

        config.reload();

        assertAll(
                () -> assertThat(config.getInt("k")).isEqualTo(5),
                () -> assertThat(config.isStale()).isFalse(),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\nk = 5\nother = 1\n"));
    }

    @ParameterizedTest
    @EnumSource(Conflict.class)
    @DisplayName("a save gives up when every check changes the configuration, and keeps all changes")
    void givesUp(@NotNull final Conflict conflict) throws IOException {
        final PlacedFiles files = this.files();
        final XiniConfig config = this.load(files);
        config.set("k", 2);
        final int[] count = {10};
        this.inCheck = value -> config.set("other", count[0]++);

        final XiniSaveException failure = catchThrowableOfType(XiniSaveException.class,
                () -> config.save(XiniSaveOptions.defaults().withConflict(conflict)));

        this.inCheck = null;
        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4063"),
                () -> assertThat(failure.result().changed()).isFalse(),
                () -> assertThat(files.text("app.xini")).isEqualTo(TEXT),
                () -> assertThat(config.getInt("other")).isEqualTo(count[0] - 1),
                () -> assertThat(config.unsavedChanges()).hasSize(2));
    }

    @Test
    @DisplayName("a reload gives up when every check saves the files")
    void givesUpReloading() throws IOException {
        final PlacedFiles files = this.files();
        final XiniConfig config = this.load(files);
        final int[] count = {10};
        this.inCheck = value -> {
            if (value == 1) {
                config.set("other", count[0]++);
                final IntConsumer outer = this.inCheck;
                this.inCheck = null;
                config.save();
                this.inCheck = outer;
            }
        };

        final XiniReloadResult result = config.tryReload();

        this.inCheck = null;
        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI4060", "XINI4063"),
                () -> assertThat(config.getInt("other")).isEqualTo(count[0] - 1),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\nk = 1\nother = " + (count[0] - 1)
                        + "\n"));
    }

    @ParameterizedTest
    @EnumSource(Conflict.class)
    @DisplayName("an error thrown by a check leaves the file and the changes as they were")
    void survivesAnErrorBeforeTheWrite(@NotNull final Conflict conflict) throws IOException {
        final PlacedFiles files = this.files();
        final XiniConfig config = this.load(files);
        final XiniSaveOptions options = XiniSaveOptions.defaults().withConflict(conflict);
        config.set("k", 2);
        this.inCheck = value -> {
            throw new AssertionError("test");
        };

        assertThatThrownBy(() -> config.save(options)).isInstanceOf(AssertionError.class).hasMessage("test");

        assertThat(files.text("app.xini")).isEqualTo(TEXT);
        assertThat(config.unsavedChanges()).containsExactly(XiniPath.parse("k"));
        this.inCheck = null;
        config.save(options);
        assertThat(files.text("app.xini")).isEqualTo("#xini 1\nk = 2\nother = 1\n");
    }

    @Test
    @DisplayName("no check runs after a file was written")
    void runsNoCheckAfterTheWrite() throws IOException {
        final PlacedFiles files = this.files();
        final XiniConfig config = this.load(files);
        config.set("k", 2);
        this.inCheck = value -> {
            if (!TEXT.equals(read(files))) {
                throw new AssertionError("a check ran after the write");
            }
        };

        config.save();

        assertThat(config.hasUnsavedChanges()).isFalse();
    }

    /**
     * Reads the only file from inside a check.
     *
     * @param files stored files
     * @return content, or null when the file is missing
     */
    @Nullable
    private static String read(@NotNull final PlacedFiles files) {
        try {
            return files.text("app.xini");
        } catch (final IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }
    }

    /**
     * Creates the file on disk.
     *
     * @return files
     * @throws IOException if the disk refuses
     */
    @NotNull
    private PlacedFiles files() throws IOException {
        return new PlacedFiles(SaveOutcomeTest.Place.DISK, this.directory).put("app.xini", TEXT);
    }

    /**
     * Loads the file with a schema whose check runs the code of the test.
     *
     * @param files stored files
     * @return loaded configuration
     */
    @NotNull
    private XiniConfig load(@NotNull final PlacedFiles files) {
        return Xini.loader().schema(XiniSchema.of(XiniKey.ofInt("k").check(value -> {
            final IntConsumer code = this.inCheck;
            if (code != null) {
                code.accept(value);
            }
            return true;
        }, "be a number"))).build().load(files.source("app.xini"));
    }

    /**
     * Operations that run schema checks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Operation {

        /**
         * Writes the files.
         */
        SAVE {
            @Override
            void run(@NotNull final XiniConfig config, @NotNull final Path directory) {
                config.save();
            }
        },

        /**
         * Writes another file.
         */
        SAVE_TO {
            @Override
            void run(@NotNull final XiniConfig config, @NotNull final Path directory) {
                config.saveTo(directory.resolve("copy.xini"));
            }
        },

        /**
         * Writes a document.
         */
        SAVE_DOCUMENT {
            @Override
            void run(@NotNull final XiniConfig config, @NotNull final Path directory) {
                config.saveDocument(config.document());
            }
        },

        /**
         * Reads the files.
         */
        RELOAD {
            @Override
            void run(@NotNull final XiniConfig config, @NotNull final Path directory) {
                config.reload(ReloadOptions.defaults().keepPending());
            }
        };

        /**
         * Runs the operation.
         *
         * @param config configuration
         * @param directory directory for other files
         */
        abstract void run(@NotNull final XiniConfig config, @NotNull final Path directory);
    }
}
