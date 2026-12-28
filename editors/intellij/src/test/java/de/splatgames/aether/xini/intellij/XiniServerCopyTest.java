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

package de.splatgames.aether.xini.intellij;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies the content-addressed copy of the language-server jar on the local file system.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniServerCopyTest {

    @Test
    @DisplayName("copies the jar below a directory named by its digest")
    void copiesBelowDigest(@TempDir @NotNull final Path temporary) throws Exception {
        final Path source = Files.writeString(temporary.resolve("source.jar"), "server build one");
        final Path root = temporary.resolve("cache").resolve("server");

        final Path copy = XiniServerCopy.install(source, root);

        assertEquals(root.resolve(XiniServerCopy.digest(source).substring(0, 16)).resolve("xini-lsp-all.jar"), copy);
        assertEquals("server build one", Files.readString(copy));
        assertEquals(List.of(copy), listFiles(root));
    }

    @Test
    @DisplayName("reuses an existing copy of the same build without writing it again")
    void reusesExistingCopy(@TempDir @NotNull final Path temporary) throws Exception {
        final Path source = Files.writeString(temporary.resolve("source.jar"), "server build one");
        final Path root = temporary.resolve("root");
        final Path first = XiniServerCopy.install(source, root);
        final FileTime marker = FileTime.fromMillis(1_000_000L);
        Files.setLastModifiedTime(first, marker);

        final Path second = XiniServerCopy.install(source, root);

        assertEquals(first, second);
        assertEquals(marker, Files.getLastModifiedTime(second));
    }

    @Test
    @DisplayName("replaces a truncated copy of the same build")
    void replacesTruncatedCopy(@TempDir @NotNull final Path temporary) throws Exception {
        final Path source = Files.writeString(temporary.resolve("source.jar"), "server build one");
        final Path root = temporary.resolve("root");
        final Path copy = XiniServerCopy.install(source, root);
        Files.writeString(copy, "server");

        final Path again = XiniServerCopy.install(source, root);

        assertEquals(copy, again);
        assertEquals("server build one", Files.readString(again));
        assertEquals(List.of(copy), listFiles(root));
    }

    @Test
    @DisplayName("replaces a copy that was altered in place and kept its size")
    void replacesAlteredCopy(@TempDir @NotNull final Path temporary) throws Exception {
        final Path source = Files.writeString(temporary.resolve("source.jar"), "server build one");
        final Path root = temporary.resolve("root");
        final Path copy = XiniServerCopy.install(source, root);
        Files.writeString(copy, "server build 0ne");

        final Path again = XiniServerCopy.install(source, root);

        assertEquals("server build one", Files.readString(again));
    }

    @Test
    @DisplayName("gives a different build its own directory")
    void separatesBuilds(@TempDir @NotNull final Path temporary) throws Exception {
        final Path root = temporary.resolve("root");
        final Path one = XiniServerCopy.install(Files.writeString(temporary.resolve("one.jar"), "build one"), root);
        final Path two = XiniServerCopy.install(Files.writeString(temporary.resolve("two.jar"), "build two"), root);

        assertNotEquals(one.getParent(), two.getParent());
        assertEquals("build one", Files.readString(one));
        assertEquals("build two", Files.readString(two));
    }

    @Test
    @DisplayName("computes the SHA-256 digest in lowercase hexadecimal")
    void computesDigest(@TempDir @NotNull final Path temporary) throws Exception {
        final Path file = Files.writeString(temporary.resolve("abc"), "abc");

        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", XiniServerCopy.digest(file));
    }

    @Test
    @DisplayName("rejects a missing source")
    void rejectsMissingSource(@TempDir @NotNull final Path temporary) {
        assertThrows(NoSuchFileException.class,
                () -> XiniServerCopy.install(temporary.resolve("missing.jar"), temporary.resolve("root")));
    }

    /**
     * Lists the regular files below a directory in a stable order.
     *
     * @param root directory to walk
     * @return the regular files, sorted
     * @throws IOException if the directory cannot be walked
     */
    @NotNull
    private static List<Path> listFiles(@NotNull final Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(Files::isRegularFile).sorted().toList();
        }
    }
}
