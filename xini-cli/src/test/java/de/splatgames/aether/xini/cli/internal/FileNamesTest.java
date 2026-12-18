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


package de.splatgames.aether.xini.cli.internal;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the names under which the command line shows the files of a load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FileNamesTest {

    @Test
    @Tag("symlink")
    @DisplayName("a file below a working directory that is spelled through a link is shown relative to it")
    void linkedWorkingDirectory(@TempDir @NotNull final Path directory) throws IOException {
        final Path real = Files.createDirectories(directory.resolve("real"));
        final Path linked = directory.resolve("linked");
        try {
            Files.createSymbolicLink(linked, real);
        } catch (final IOException | UnsupportedOperationException exception) {
            Assumptions.abort("symbolic links are unavailable: " + exception);
        }
        final XiniDiagnostic inside = broken(Files.createDirectories(real.resolve("sub")).resolve("app.xini"));
        final XiniDiagnostic outside = broken(directory.resolve("other.xini"));

        assertAll(
                () -> assertThat(new FileNames(real).name(inside)).isEqualTo(Path.of("sub", "app.xini").toString()),
                () -> assertThat(new FileNames(linked).name(inside)).isEqualTo(Path.of("sub", "app.xini").toString()),
                () -> assertThat(new FileNames(linked).name(outside)).isEqualTo(
                        Path.of(String.valueOf(outside.resource())).toString()));
    }

    /**
     * Writes a file with a type error and returns the finding about it.
     *
     * @param file file to create
     * @return the first diagnostic of its load
     * @throws IOException if the file cannot be written
     */
    @NotNull
    private static XiniDiagnostic broken(@NotNull final Path file) throws IOException {
        Files.writeString(file, "#xini 1\nport: int = 'text'\n");
        return Xini.tryLoad(file).diagnostics().getFirst();
    }
}
