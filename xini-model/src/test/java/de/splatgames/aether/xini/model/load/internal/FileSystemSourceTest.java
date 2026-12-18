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
package de.splatgames.aether.xini.model.load.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies the reasons the file-system source gives for a failed read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FileSystemSourceTest {

    /**
     * Reads one path through a source whose only root is the given directory.
     *
     * @param root granted root
     * @param file path to read
     * @return reason of the failed read
     */
    @NotNull
    private static String reason(@NotNull final Path root, @NotNull final Path file) {
        final FileSystemSource source = new FileSystemSource(ResourcePolicy.builder().allowRoot(root).build());
        final LoadProblem problem = source.read(ResourceId.file(file), Cancellation.none()).problem();
        assertThat(problem).isNotNull();
        return ReadReasons.of(problem.detail());
    }

    @Test
    @DisplayName("a directory is named as one on every platform")
    void namesADirectory(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.toRealPath();
        final Path folder = Files.createDirectory(root.resolve("conf.xini"));
        assertThat(reason(root, folder)).isEqualTo("is a directory");
    }

    @Test
    @DisplayName("a denied directory is named as one, while a denied file and a refused path keep their reasons")
    void keepsOtherDenials(@TempDir @NotNull final Path directory) throws IOException {
        assumeTrue(directory.getFileSystem().supportedFileAttributeViews().contains("posix"),
                "denying access needs POSIX permissions");
        final Path root = Files.createDirectory(directory.toRealPath().resolve("root"));
        final Path outside = Files.createDirectory(root.resolveSibling("outside"));
        final Path folder = Files.createDirectory(root.resolve("conf.xini"));
        final Path file = Files.writeString(root.resolve("app.xini"), "#xini 1\n");
        Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("---------"));
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"));
        try {
            assumeFalse(Files.isReadable(file), "this user reads every file");
            assertAll(
                    () -> assertThat(reason(root, folder)).isEqualTo("is a directory"),
                    () -> assertThat(reason(root, file)).isEqualTo("access denied"),
                    () -> assertThat(reason(root, outside)).isNotEqualTo("is a directory"));
        } finally {
            Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"));
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        }
    }
}
