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
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.exception.XiniSaveConflictException;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.internal.access.EditResults;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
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
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that a save never writes a file that a symbolic link does not lead to any more.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class RetargetedLinkTest {

    /**
     * Directory of the files.
     */
    @TempDir
    Path directory;

    @ParameterizedTest
    @EnumSource(XiniSaveOptions.Conflict.class)
    @DisplayName("a link of the root that leads to another file is a conflict, and only merging writes the new file")
    void guardsTheRoot(@NotNull final XiniSaveOptions.Conflict conflict) throws IOException {
        this.write("v1.xini", "#xini 1\nk = 1\nz = 1\n");
        this.write("v2.xini", "#xini 1\nk = 1\nz = 7\n");
        final Path link = this.link("app.xini", "v1.xini");
        final XiniConfig config = Xini.load(link);
        config.set("k", 2);
        this.link("app.xini", "v2.xini");

        final XiniSaveResult result = config.trySave(XiniSaveOptions.defaults().withConflict(conflict));

        assertThat(this.read("v1.xini")).isEqualTo("#xini 1\nk = 1\nz = 1\n");
        if (conflict == XiniSaveOptions.Conflict.MERGE) {
            assertAll(
                    () -> assertThat(result.codes()).isEmpty(),
                    () -> assertThat(this.read("v2.xini")).isEqualTo("#xini 1\nk = 2\nz = 7\n"),
                    () -> assertThat(config.getInt("z")).isEqualTo(7),
                    () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                    () -> assertThat(config.isStale()).isFalse());
        } else {
            assertAll(
                    () -> assertThat(result.codes()).containsExactly("XINI4031"),
                    () -> assertThat(EditResults.failure(result)).isInstanceOf(XiniSaveConflictException.class),
                    () -> assertThat(result.render()).contains("its path leads to another file now"),
                    () -> assertThat(result.files()).extracting(XiniSaveResult.FileOutcome::status)
                            .containsExactly(XiniSaveResult.Status.CONFLICT),
                    () -> assertThat(this.read("v2.xini")).isEqualTo("#xini 1\nk = 1\nz = 7\n"),
                    () -> assertThat(config.getInt("k")).isEqualTo(2),
                    () -> assertThat(config.hasUnsavedChanges()).isTrue());
        }
    }

    @ParameterizedTest
    @CsvSource({"FAIL, one", "OVERWRITE, one", "MERGE, one", "FAIL, root", "OVERWRITE, root"})
    @DisplayName("the same holds for an included file behind a link, and for the files on the way to a changed one")
    void guardsAnIncludedFile(@NotNull final XiniSaveOptions.Conflict conflict, @NotNull final String moved)
            throws IOException {
        final boolean root = moved.equals("root");
        this.write("main1.xini", "#xini 1\n#include 'one.xini'\nz = 1\n");
        this.write("main2.xini", "#xini 1\nz = 2\n");
        this.write("v1.xini", "#xini 1\nk = 1\n");
        this.write("v2.xini", "#xini 1\nk = 1\ny = 7\n");
        this.link("one.xini", "v1.xini");
        final XiniConfig config = Xini.load(this.link("app.xini", "main1.xini"));
        config.set("k", 2);
        assertThat(config.isStale()).isFalse();
        this.link(root ? "app.xini" : "one.xini", root ? "main2.xini" : "v2.xini");

        assertThat(config.isStale()).isTrue();
        final XiniSaveResult result = config.trySave(XiniSaveOptions.defaults().withConflict(conflict));

        assertThat(this.read("v1.xini")).isEqualTo("#xini 1\nk = 1\n");
        if (conflict == XiniSaveOptions.Conflict.MERGE) {
            assertAll(
                    () -> assertThat(result.codes()).isEmpty(),
                    () -> assertThat(this.read("v2.xini")).isEqualTo("#xini 1\nk = 2\ny = 7\n"),
                    () -> assertThat(config.getInt("y")).isEqualTo(7),
                    () -> assertThat(config.isStale()).isFalse());
        } else {
            assertAll(
                    () -> assertThat(result.codes()).containsExactly("XINI4031"),
                    () -> assertThat(this.read("v2.xini")).isEqualTo("#xini 1\nk = 1\ny = 7\n"),
                    () -> assertThat(config.hasUnsavedChanges()).isTrue());
        }
    }

    @ParameterizedTest
    @EnumSource(XiniSaveOptions.Conflict.class)
    @DisplayName("a document is never written to either file")
    void guardsADocument(@NotNull final XiniSaveOptions.Conflict conflict) throws IOException {
        final String text = "#xini 1\nk = 1\n";
        this.write("v1.xini", text);
        this.write("v2.xini", text);
        final Path link = this.link("app.xini", "v1.xini");
        final XiniConfig config = Xini.loader().saveOptions(XiniSaveOptions.defaults().withConflict(conflict)).build()
                .load(link);
        final XiniDocument document = config.document().withText("#xini 1\nk = 5\n", Cancellation.NONE);
        this.link("app.xini", "v2.xini");

        final XiniSaveException refused = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(document));

        assertAll(
                () -> assertThat(refused).isInstanceOf(XiniSaveConflictException.class),
                () -> assertThat(this.read("v1.xini")).isEqualTo(text),
                () -> assertThat(this.read("v2.xini")).isEqualTo(text),
                () -> assertThat(config.getInt("k")).isEqualTo(1));
        this.link("app.xini", "v1.xini");
        config.saveDocument(document);
        assertThat(this.read("v1.xini")).isEqualTo("#xini 1\nk = 5\n");
    }

    @Test
    @DisplayName("a link that leads nowhere is a conflict while the loaded file still exists")
    void guardsADanglingLink() throws IOException {
        this.write("v1.xini", "#xini 1\nk = 1\n");
        final XiniConfig config = Xini.load(this.link("app.xini", "v1.xini"));
        config.set("k", 2);
        this.link("app.xini", "missing.xini");

        final XiniSaveResult result = config.trySave(XiniSaveOptions.defaults()
                .withConflict(XiniSaveOptions.Conflict.OVERWRITE));

        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI4031"),
                () -> assertThat(this.read("v1.xini")).isEqualTo("#xini 1\nk = 1\n"),
                () -> assertThat(config.isStale()).isTrue());
    }

    /**
     * Writes one file.
     *
     * @param name file name
     * @param text content
     * @throws IOException if the disk refuses
     */
    private void write(@NotNull final String name, @NotNull final String text) throws IOException {
        Files.writeString(this.directory.resolve(name), text);
    }

    /**
     * Reads one file.
     *
     * @param name file name
     * @return content
     * @throws IOException if the disk refuses
     */
    @NotNull
    private String read(@NotNull final String name) throws IOException {
        return Files.readString(this.directory.resolve(name));
    }

    /**
     * Creates a symbolic link or replaces it.
     *
     * @param name name of the link
     * @param target file name it leads to
     * @return path of the link
     * @throws IOException if the disk refuses
     */
    @NotNull
    private Path link(@NotNull final String name, @NotNull final String target) throws IOException {
        final Path link = this.directory.resolve(name);
        Files.deleteIfExists(link);
        try {
            return Files.createSymbolicLink(link, this.directory.resolve(target));
        } catch (final IOException | UnsupportedOperationException unsupported) {
            return Assumptions.abort("the file system has no symbolic links");
        }
    }
}
