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

package de.splatgames.aether.xini.store.io;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the in-memory store used as a writer oracle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MemoryFileStoreTest {

    @Test
    @DisplayName("the fixture creates writes replaces forces waits and deletes according to the seam")
    void followsTheSeam() throws Exception {
        final MemoryFileStore store = new MemoryFileStore();
        final Path target = Path.of("/conf/app.ini").toAbsolutePath();
        final Path temp = store.createTemp(target);

        store.write(temp, "new".getBytes(StandardCharsets.UTF_8));
        store.replace(temp, target);
        store.forceDirectory(target.getParent());
        store.sleep(50);
        store.delete(target);

        assertAll(
                () -> assertThat(temp.getFileName().toString()).isEqualTo(".xini-0000000000000001.tmp"),
                () -> assertThat(store.created()).containsExactly(temp),
                () -> assertThat(store.paths()).isEmpty(),
                () -> assertThat(store.forcedDirectories()).containsExactly(target.getParent()),
                () -> assertThat(store.sleeps()).containsExactly(50L),
                () -> assertThat(store.deleted()).containsExactly(target));
    }

    @Test
    @DisplayName("fixture data is copied and read-only paths are rejected")
    void copiesDataAndTracksWritability() {
        final MemoryFileStore store = new MemoryFileStore();
        final Path target = Path.of("/conf/app.ini").toAbsolutePath();
        final byte[] bytes = "old".getBytes(StandardCharsets.UTF_8);
        store.put(target, bytes);
        bytes[0] = 'x';
        store.readOnly(target);

        assertAll(
                () -> assertThat(store.bytes(target)).containsExactly('o', 'l', 'd'),
                () -> assertThat(store.isWritable(target)).isFalse(),
                () -> assertThat(store.paths()).isEqualTo(Set.of(target)),
                () -> assertThat(store.created()).isEqualTo(List.of()));
    }
}
