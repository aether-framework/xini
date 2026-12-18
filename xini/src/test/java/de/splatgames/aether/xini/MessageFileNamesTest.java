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

import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that no message of a load names a file by a tail of its absolute path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MessageFileNamesTest {

    /**
     * Creates a deep directory whose segments the tests must never find in a message.
     *
     * @param directory temporary directory
     * @return the deep directory
     * @throws IOException if it cannot be created
     */
    @NotNull
    private static Path deep(@NotNull final Path directory) throws IOException {
        return Files.createDirectories(directory.resolve("segment-alpha-1000").resolve("segment-beta-2000")
                .resolve("segment-gamma-3000").resolve("segment-delta-4000").resolve("segment-epsilon-5000"));
    }

    /**
     * Asserts that a text names no directory above the load root and carries no cut name.
     *
     * @param text message text
     * @param deep directory of the load root
     */
    private static void assertsNoParent(@NotNull final String text, @NotNull final Path deep) {
        final List<String> parents = new ArrayList<>();
        for (Path parent = deep; parent != null && parent.getFileName() != null; parent = parent.getParent()) {
            parents.add(parent.getFileName().toString());
        }
        assertAll(
                () -> assertThat(text).doesNotContain("...").doesNotContain(deep.toString()),
                () -> parents.forEach(segment -> assertThat(text).doesNotContain(segment)));
    }

    /**
     * Lists the diagnostics of a load failure as code, file and position.
     *
     * @param thrown the failure
     * @return one entry per diagnostic
     */
    @NotNull
    private static List<String> listed(@NotNull final Throwable thrown) {
        return ((XiniLoadException) thrown).diagnostics().stream()
                .map(d -> d.code() + " " + d.file() + " " + d.line() + ":" + d.column()).toList();
    }

    @Test
    @DisplayName("an include cycle in the exception message names the files relative to the load root")
    void cycleMessageNamesRelativeFiles(@TempDir @NotNull final Path directory) throws IOException {
        final Path deep = deep(directory);
        Files.createDirectories(deep.resolve("sub"));
        Files.writeString(deep.resolve("first.xini"), "#xini 1\n#include 'sub/second.xini'\n[a]\nk = 1\n");
        Files.writeString(deep.resolve("sub").resolve("second.xini"), "#xini 1\n#include '../first.xini'\n[b]\n");
        final Throwable thrown = catchThrowable(() -> Xini.loader().load(deep.resolve("first.xini")));
        assertThat(thrown).isInstanceOf(XiniLoadException.class);
        final String message = thrown.getMessage();
        assertAll(
                () -> assertThat(listed(thrown)).containsExactly("XINI1406 sub/second.xini 2:10"),
                () -> assertThat(message).contains("XINI1406").contains("first.xini -> sub/second.xini -> first.xini"),
                () -> assertsNoParent(message, deep));
    }

    @Test
    @DisplayName("an unreadable root names the file by its own name, never by a tail of its path")
    void unreadableRootNamesTheFile(@TempDir @NotNull final Path directory) throws IOException {
        final Path deep = deep(directory);
        final Throwable thrown = catchThrowable(() -> Xini.loader().load(deep.resolve("missing.xini")));
        assertThat(thrown).isInstanceOf(XiniLoadException.class);
        assertAll(
                () -> assertThat(listed(thrown)).containsExactly("XINI1405 null 0:0"),
                () -> assertThat(thrown.getMessage()).contains("missing.xini"),
                () -> assertsNoParent(thrown.getMessage(), deep));
    }

    @Test
    @DisplayName("a directory as root is named by its own name, never by a tail of its path")
    void directoryRootNamesTheFile(@TempDir @NotNull final Path directory) throws IOException {
        final Path deep = deep(directory);
        final Throwable thrown = catchThrowable(() -> Xini.loader().load(deep));
        assertThat(thrown).isInstanceOf(XiniLoadException.class);
        assertAll(
                () -> assertThat(listed(thrown)).containsExactly("XINI1405 null 0:0"),
                () -> assertThat(thrown.getMessage()).contains("file segment-epsilon-5000 cannot be read")
                        .doesNotContain("segment-delta-4000").doesNotContain("...")
                        .doesNotContain(directory.toString()));
    }

    @Test
    @DisplayName("an unreadable file in the include graph is named relative to the load root")
    void unreadableIncludeNamesRelativeFile(@TempDir @NotNull final Path directory) throws IOException {
        final Path deep = deep(directory);
        Files.writeString(deep.resolve("main.xini"), "#xini 1\n#include 'bad.xini'\n[a]\nk = 1\n");
        Files.write(deep.resolve("bad.xini"), new byte[] {'#', 'x', 'i', 'n', 'i', ' ', '1', '\n', (byte) 0xFF,
                (byte) 0xFE, (byte) 0x80, '\n'});
        final Throwable thrown = catchThrowable(() -> Xini.loader().load(deep.resolve("main.xini")));
        assertThat(thrown).isInstanceOf(XiniLoadException.class);
        assertAll(
                () -> assertThat(listed(thrown)).containsExactly("XINI0010 main.xini 2:10"),
                () -> assertThat(thrown.getMessage()).contains("bad.xini"),
                () -> assertsNoParent(thrown.getMessage(), deep));
    }

    @Test
    @DisplayName("an unreadable file and a missing file below a subdirectory of the root are named alike, with a slash")
    void bothNamingPathsAgree(@TempDir @NotNull final Path directory) throws IOException {
        final Path deep = Files.createDirectories(deep(directory).resolve("sub"));
        Files.write(deep.resolve("bad.xini"), new byte[] {'#', 'x', 'i', 'n', 'i', ' ', '1', '\n', (byte) 0xFF});
        final XiniLoader loader = Xini.loader().root(deep.getParent()).build();
        final Throwable unreadable = catchThrowable(() -> loader.load(deep.resolve("bad.xini")));
        final Throwable missing = catchThrowable(() -> loader.load(deep.resolve("gone.xini")));
        assertAll(
                () -> assertThat(listed(unreadable)).containsExactly("XINI0010 null 0:0"),
                () -> assertThat(unreadable.getMessage()).contains("sub/bad.xini"),
                () -> assertThat(listed(missing)).containsExactly("XINI1405 null 0:0"),
                () -> assertThat(missing.getMessage()).contains("sub/gone.xini"));
    }

    @Test
    @DisplayName("two files named server.xini in different folders are told apart in the type message")
    void sameNamedFilesAreDistinguished(@TempDir @NotNull final Path directory) throws IOException {
        final Path sub = Files.createDirectories(directory.resolve("sub"));
        Files.writeString(sub.resolve("server.xini"), "#xini 1\nx: int = 1\n");
        final Path root = Files.writeString(directory.resolve("server.xini"),
                "#xini 1\n#include 'sub/server.xini'\nx: long = 2\n");
        final XiniLoadResult result = Xini.loader().root(directory).build().tryLoad(root);
        assertThat(result.diagnostics()).extracting(XiniDiagnostic::code, XiniDiagnostic::message)
                .anySatisfy(pair -> assertThat(pair.toString()).contains("XINI1108").contains("sub/server.xini"));
    }
}
