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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.DiskProbe;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Tests that a secret leaves a save only into the file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SaveSecretTest {

    /**
     * Text of the secret that is set.
     */
    private static final String MARKER = "Q7vK9mR2pL4x";

    /**
     * Text of the secret in the loaded file.
     */
    private static final String OLD = "W3nB8sT6yH1z";

    /**
     * Directory of the disk file.
     */
    @TempDir
    Path directory;

    @Test
    @DisplayName("previews, results, conflicts and failures hide both the old and the new secret")
    void hidesSecrets() throws IOException {
        final Path file = this.directory.resolve("app.xini");
        final String text = "#xini 1\n[auth]\nsecret password = \"" + OLD + "\"\n";
        Files.writeString(file, text);
        final boolean[] broken = {true};
        final XiniConfig config = ((ConfiguredLoader) Xini.loader().build()).withFileStore(new DiskProbe() {
            @Override
            public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
                if (broken[0]) {
                    throw new IOException("test");
                }
            }
        }).load(file);
        config.set("auth.password", MARKER);
        config.set("auth.second", MARKER);
        final List<String> surfaces = new ArrayList<>();

        describe(surfaces, config.previewSave());
        final XiniSaveException failed = catchThrowableOfType(XiniSaveException.class, config::save);
        describe(surfaces, failed);
        Files.writeString(file, "#xini 1\n[auth]\nsecret password = \"" + OLD + MARKER + "\"\n");
        final XiniSaveException conflict = catchThrowableOfType(XiniSaveException.class, config::save);
        describe(surfaces, conflict);
        Files.writeString(file, "#xini 1\n[auth]\nsecret password: int = 5\n");
        describe(surfaces, catchThrowableOfType(XiniSaveException.class, () -> config.save(
                XiniSaveOptions.defaults().withConflict(XiniSaveOptions.Conflict.MERGE))));
        Files.writeString(file, text);
        final XiniDocument document = config.document();
        for (final String broke : List.of("secret password: int = \"" + MARKER + "\"",
                "secret password = " + MARKER + " [", "secret password = \"" + MARKER + "x\"")) {
            describe(surfaces, catchThrowableOfType(XiniSaveException.class, () -> config.saveDocument(
                    document.withText("#xini 1\n[auth]\n" + broke + "\n", Cancellation.NONE))));
        }
        broken[0] = false;
        final XiniSaveResult saved = config.trySave(XiniSaveOptions.defaults());
        describe(surfaces, saved);

        assertThat(saved.hasErrors()).isFalse();
        assertThat(saved.files().getFirst().edits()).isNotEmpty();
        assertThat(Files.readString(file)).contains("secret password = \"" + MARKER + "\"");
        assertNoWindow(surfaces, MARKER);
        assertNoWindow(surfaces, OLD);
    }

    /**
     * Collects every view of a failed save.
     *
     * @param surfaces collected texts
     * @param failure exception of the save
     * @throws IOException if serialization fails
     */
    private static void describe(@NotNull final List<String> surfaces, @NotNull final XiniSaveException failure)
            throws IOException {
        surfaces.add(failure.toString());
        surfaces.add(String.valueOf(failure.getMessage()));
        surfaces.add(failure.render());
        surfaces.add(failure.summary());
        surfaces.add(failure.diagnostics().toString());
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(failure);
        }
        surfaces.add(bytes.toString(StandardCharsets.ISO_8859_1));
        describe(surfaces, failure.result());
    }

    /**
     * Collects every view of a save result.
     *
     * @param surfaces collected texts
     * @param result outcome of a save
     */
    private static void describe(@NotNull final List<String> surfaces, @NotNull final XiniSaveResult result) {
        surfaces.add(result.toString());
        surfaces.add(result.render());
        surfaces.add(result.diagnostics().toString());
        surfaces.add(result.files().toString());
        result.files().forEach(file -> file.edits().forEach(edit -> surfaces.add(edit.replacement())));
    }

    /**
     * Requires every four-character window of a secret to be absent.
     *
     * @param surfaces collected texts
     * @param secret secret text
     */
    private static void assertNoWindow(@NotNull final List<String> surfaces, @NotNull final String secret) {
        for (int offset = 0; offset <= secret.length() - 4; offset++) {
            final String window = secret.substring(offset, offset + 4);
            assertThat(surfaces).allSatisfy(surface -> assertThat(surface).doesNotContain(window));
        }
    }
}
