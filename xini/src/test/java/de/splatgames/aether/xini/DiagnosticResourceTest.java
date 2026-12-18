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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.load.XiniLoadResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the full, uncut file identity of a facade diagnostic.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticResourceTest {

    @Test
    @DisplayName("resource is the full path of a file whose presented name is cut")
    void resourceIsNeverCut(@TempDir @NotNull final Path directory) throws IOException {
        final Path first = write(directory, "d1", "[broken\n");
        final Path second = write(directory, "d2", "[broken\n");
        Files.writeString(directory.resolve("main.xini"), "#xini 1\n#include 'd1/" + "s".repeat(60)
                + "/inc.xini'\n#include 'd2/" + "s".repeat(60) + "/inc.xini'\n");
        final XiniLoadResult result = Xini.loader().root(directory).tryLoad(directory.resolve("main.xini"));
        assertAll(
                () -> assertThat(result.diagnostics()).hasSize(2),
                () -> assertThat(result.diagnostics().get(0).file()).startsWith("..."),
                () -> assertThat(result.diagnostics().get(0).file()).isEqualTo(result.diagnostics().get(1).file()),
                () -> assertThat(result.diagnostics().get(0).resource()).isEqualTo(resource(first)),
                () -> assertThat(result.diagnostics().get(1).resource()).isEqualTo(resource(second)));
    }

    @Test
    @DisplayName("a short path is the resource as well, and a locationless diagnostic has none")
    void shortAndLocationless(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("a.xini");
        Files.writeString(file, "#xini 1\n[broken\n");
        final XiniLoadResult broken = Xini.loader().root(directory).tryLoad(file);
        final XiniLoadResult missing = Xini.loader().root(directory).tryLoad(directory.resolve("missing.xini"));
        assertAll(
                () -> assertThat(broken.diagnostics().getFirst().resource()).isEqualTo(resource(file)),
                () -> assertThat(missing.diagnostics()).isNotEmpty(),
                () -> assertThat(missing.diagnostics()).allSatisfy(diagnostic -> {
                    if (diagnostic.file() == null) {
                        assertThat(diagnostic.resource()).isNull();
                    } else {
                        assertThat(diagnostic.resource()).isNotNull();
                    }
                }));
    }

    @Test
    @DisplayName("serialization keeps the resource and equality distinguishes it")
    void serializationKeepsTheResource(@TempDir @NotNull final Path directory)
            throws IOException, ClassNotFoundException {
        final Path file = write(directory, "d1", "[broken\n");
        final XiniDiagnostic diagnostic = Xini.loader().root(directory).tryLoad(file).diagnostics().getFirst();
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(diagnostic);
        }
        final Object copy;
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            copy = input.readObject();
        }
        assertAll(
                () -> assertThat(((XiniDiagnostic) copy).resource()).isEqualTo(resource(file)),
                () -> assertThat(copy).isEqualTo(diagnostic));
    }

    /**
     * Writes a file with a long directory name below a directory.
     *
     * @param directory base directory
     * @param top first directory segment
     * @param text file text after the header
     * @return the written file
     * @throws IOException if the file cannot be written
     */
    @NotNull
    private static Path write(@NotNull final Path directory, @NotNull final String top, @NotNull final String text)
            throws IOException {
        final Path file = directory.resolve(top).resolve("s".repeat(60)).resolve("inc.xini");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "#xini 1\n" + text);
        return file;
    }

    /**
     * Returns the text under which a load reports a stored file.
     *
     * <p>A load names the real path. The identity behind it lower-cases the drive letter of Windows.
     *
     * @param file stored file
     * @return the reported path text
     * @throws IOException if the real path cannot be read
     */
    @NotNull
    private static String resource(@NotNull final Path file) throws IOException {
        return String.valueOf(ResourceId.file(file.toRealPath()).toPath());
    }
}
