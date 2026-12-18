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

package de.splatgames.aether.xini.architecture.support;

import de.splatgames.aether.xini.architecture.support.ListingFile.Entry;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies UTF-8 listing parsing and source line preservation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ListingFileTest {

    /**
     * Test-owned synthetic repository directory.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("a missing file yields null")
    void returnsNullForMissingFile() {
        final Repository repository = repository();

        assertThat(ListingFile.read(repository, "missing.txt")).isNull();
    }

    @Test
    @DisplayName("comments and blank lines are omitted while line numbers and inner hashes remain")
    void readsSignificantLines() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("xini-syntax")
                .file("list.txt", "# h\n\n  a  \nb # c\n")
                .build();

        final ListingFile listing = ListingFile.read(repository, "list.txt");
        assertThat(listing).isNotNull();
        assertThat(listing.relativePath()).isEqualTo("list.txt");
        assertThat(listing.entries()).containsExactly(new Entry(3, "a"), new Entry(4, "b # c"));
    }

    @Test
    @DisplayName("CRLF input preserves the same logical line numbers")
    void readsCrLfLines() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("xini-syntax")
                .file("list.txt", "# h\r\n\r\n  a  \r\nb # c\r\n")
                .build();

        assertThat(ListingFile.read(repository, "list.txt").entries())
                .containsExactly(new Entry(3, "a"), new Entry(4, "b # c"));
    }

    @Test
    @DisplayName("malformed UTF-8 becomes an unchecked input failure")
    void rejectsMalformedUtf8() throws IOException {
        final Repository repository = repository();
        Files.write(repository.root().resolve("list.txt"), new byte[]{(byte) 0xC3, 0x28});

        assertThatThrownBy(() -> ListingFile.read(repository, "list.txt"))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessage("cannot read list.txt");
    }

    @Test
    @DisplayName("a directory at the listing path yields null")
    void returnsNullForDirectory() throws IOException {
        final Repository repository = repository();
        Files.createDirectory(repository.root().resolve("list.txt"));

        assertThat(ListingFile.read(repository, "list.txt")).isNull();
    }

    @Test
    @DisplayName("repository and path are required")
    void rejectsNull() {
        final Repository repository = repository();

        assertThatThrownBy(() -> ListingFile.read(null, "list.txt"))
                .isInstanceOf(NullPointerException.class).hasMessage("repository");
        assertThatThrownBy(() -> ListingFile.read(repository, null))
                .isInstanceOf(NullPointerException.class).hasMessage("relativePath");
    }

    /**
     * Creates a minimal repository without a listing file.
     *
     * @return synthetic repository
     */
    @NotNull
    private Repository repository() {
        return SyntheticRepository.in(this.directory).module("xini-syntax").build();
    }
}
