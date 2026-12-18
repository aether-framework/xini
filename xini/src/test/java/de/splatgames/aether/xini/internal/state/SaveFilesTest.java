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
package de.splatgames.aether.xini.internal.state;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.store.io.XiniFileStore;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the store that mixes disk files with in-memory slots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SaveFilesTest {

    /**
     * Identity of the in-memory file.
     */
    private static final ResourceId RESOURCE = ResourceId.parse("mem:/app.xini");

    /**
     * Store under test.
     */
    @NotNull
    private final SaveFiles files = new SaveFiles(XiniFileStore.disk());

    /**
     * Content of the in-memory file.
     */
    @NotNull
    private final Content content = new Content();

    @Test
    @DisplayName("a replacement reaches the slot only with the last step and leaves no temporary file")
    void replacesASlot() throws IOException {
        this.files.bind(RESOURCE, this.content);
        final Path path = this.path();
        final Path temporary = this.files.createTemp(path);

        this.files.write(temporary, new byte[] {2, 3});
        this.files.copyPermissions(path, temporary);
        final byte[] beforeReplace = this.read(path);
        this.files.replace(temporary, path);
        this.files.forceDirectory(path.getParent());

        assertAll(
                () -> assertThat(beforeReplace).containsExactly(1),
                () -> assertThat(this.read(path)).containsExactly(2, 3),
                () -> assertThat(this.files.realPath(path)).isEqualTo(path),
                () -> assertThat(path).doesNotExist(),
                () -> assertThatThrownBy(() -> this.files.newInputStream(temporary))
                        .isInstanceOf(NoSuchFileException.class),
                () -> assertThatThrownBy(() -> this.files.replace(temporary, path))
                        .isInstanceOf(NoSuchFileException.class));
    }

    @Test
    @DisplayName("a missing or read-only slot is reported, and binding again keeps the path")
    void reportsSlotStates() {
        this.files.bind(RESOURCE, this.content);
        final Path path = this.path();
        this.content.bytes = null;
        this.content.writable = false;

        assertAll(
                () -> assertThat(this.files.readOnly()).containsExactly(RESOURCE),
                () -> assertThat(this.files.isWritable(path)).isFalse(),
                () -> assertThatThrownBy(() -> this.files.newInputStream(path))
                        .isInstanceOf(NoSuchFileException.class));
        this.files.bind(RESOURCE, new Content());
        assertAll(
                () -> assertThat(this.files.readOnly()).isEmpty(),
                () -> assertThat(this.path()).isEqualTo(path),
                () -> assertThat(this.files.isWritable(path)).isTrue());
    }

    @Test
    @DisplayName("disk files keep their path and go to the disk")
    void delegatesDiskFiles(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = Files.writeString(directory.resolve("a.xini"), "a");

        assertAll(
                () -> assertThat(this.files.path(ResourceId.file(file))).isEqualTo(file),
                () -> assertThat(this.files.path(RESOURCE)).isNull(),
                () -> assertThat(this.read(file)).containsExactly('a'),
                () -> assertThat(this.files.isWritable(file)).isTrue(),
                () -> assertThat(this.files.readOnly()).isEmpty());
    }

    /**
     * Returns the path of the bound resource.
     *
     * @return synthetic path
     * @throws AssertionError if nothing is bound
     */
    @NotNull
    private Path path() {
        final Path path = this.files.path(RESOURCE);
        if (path == null) {
            throw new AssertionError("the resource is not bound");
        }
        return path;
    }

    /**
     * Reads one file through the store.
     *
     * @param path file to read
     * @return content
     * @throws IOException if reading fails
     */
    @NotNull
    private byte[] read(@NotNull final Path path) throws IOException {
        try (InputStream input = this.files.newInputStream(path)) {
            return input.readAllBytes();
        }
    }

    /**
     * Holds the bytes of one in-memory file.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Content implements SaveFiles.Slot {

        /**
         * Current bytes, or null for a deleted file.
         */
        private byte @Nullable [] bytes = {1};

        /**
         * Whether the file accepts writes.
         */
        private boolean writable = true;

        /**
         * Returns the bytes.
         *
         * @return current bytes or null
         */
        @Override
        public byte @Nullable [] read() {
            return this.bytes;
        }

        /**
         * Returns the mark.
         *
         * @return writability
         */
        @Override
        public boolean isWritable() {
            return this.writable;
        }

        /**
         * Replaces the bytes.
         *
         * @param value new content
         */
        @Override
        public void write(@NotNull final byte[] value) {
            this.bytes = value;
        }
    }
}
