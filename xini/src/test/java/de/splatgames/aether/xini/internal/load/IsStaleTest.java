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

import de.splatgames.aether.xini.DiskProbe;
import de.splatgames.aether.xini.PlacedFiles;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.internal.live.SaveOutcomeTest;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the comparison of the loaded files with the stored ones.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class IsStaleTest {

    /**
     * Directory of the files on disk.
     */
    @TempDir
    Path directory;

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("a changed, longer, shorter or missing file is stale, unsaved changes and saves are not")
    void comparesEveryFile(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory)
                .put("app.xini", "#xini 1\n#include 'other.xini'\na = 1\n").put("other.xini", "#xini 1\nb = 1\n");
        final XiniConfig config = files.load("app.xini");

        assertThat(config.isStale()).isFalse();
        config.set("a", 2);
        config.set("b", 2);
        assertThat(config.isStale()).isFalse();
        config.save();
        assertThat(config.isStale()).isFalse();
        files.put("other.xini", "#xini 1\nb = 3\n");
        assertThat(config.isStale()).isTrue();
        files.put("other.xini", "#xini 1\nb = 2\n; more\n");
        assertThat(config.isStale()).isTrue();
        files.put("other.xini", "");
        assertThat(config.isStale()).isTrue();
        files.delete("other.xini");
        assertThat(config.isStale()).isTrue();
        files.put("other.xini", "#xini 1\nb = 2\n");
        assertThat(config.isStale()).isFalse();
        files.put("app.xini", "#xini 1\na = 9\n");
        assertThat(config.isStale()).isTrue();
        config.reload();
        assertThat(config.isStale()).isFalse();
    }

    @Test
    @DisplayName("a new modification time alone is not stale")
    void ignoresTheModificationTime() throws IOException {
        final Path file = Files.writeString(this.directory.resolve("app.xini"), "#xini 1\na = 1\n");
        final XiniConfig config = Xini.load(file);

        Files.setLastModifiedTime(file, FileTime.fromMillis(86_400_000L));

        assertThat(config.isStale()).isFalse();
    }

    @Test
    @DisplayName("a file that this configuration is writing is not stale")
    void ignoresItsOwnSave() throws Exception {
        final Path file = Files.writeString(this.directory.resolve("app.xini"), "#xini 1\na = 1\n");
        final CountDownLatch written = new CountDownLatch(1);
        final CountDownLatch finish = new CountDownLatch(1);
        final XiniConfig config = ((ConfiguredLoader) Xini.loader().build()).withFileStore(new DiskProbe() {
            @Override
            public void replace(@NotNull final Path temp, @NotNull final Path target) throws IOException {
                super.replace(temp, target);
                written.countDown();
                try {
                    if (!finish.await(60, TimeUnit.SECONDS)) {
                        throw new IOException("the test did not release the save");
                    }
                } catch (final InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new IOException(failure);
                }
            }
        }).load(file);
        config.set("a", 2);
        final AtomicReference<Boolean> stale = new AtomicReference<>();
        final Thread saver = Thread.ofPlatform().daemon().start(config::save);
        assertThat(written.await(60, TimeUnit.SECONDS)).isTrue();

        final Thread reader = Thread.ofPlatform().daemon().start(() -> stale.set(config.isStale()));
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (stale.get() == null && reader.getState() != Thread.State.WAITING && System.nanoTime() < end) {
            Thread.onSpinWait();
        }
        finish.countDown();
        saver.join(60_000);
        reader.join(60_000);

        assertThat(stale.get()).isFalse();
        Files.writeString(file, "#xini 1\na = 3\n");
        assertThat(config.isStale()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(XiniSaveOptions.Conflict.class)
    @DisplayName("a save compares only the files it writes; a change in another file stays visible as stale")
    void staysStaleAfterASaveOfAnotherFile(@NotNull final XiniSaveOptions.Conflict conflict) throws IOException {
        final PlacedFiles files = new PlacedFiles(SaveOutcomeTest.Place.DISK, this.directory)
                .put("app.xini", "#xini 1\n#include 'other.xini'\na = 1\n").put("other.xini", "#xini 1\nb = 1\n");
        final XiniConfig config = files.load("app.xini");
        config.set("a", 2);
        files.put("other.xini", "#xini 1\nb = 7\n");

        final XiniSaveResult result = config.trySave(XiniSaveOptions.defaults().withConflict(conflict));

        assertThat(result.codes()).isEmpty();
        assertThat(files.text("app.xini")).isEqualTo("#xini 1\n#include 'other.xini'\na = 2\n");
        assertThat(files.text("other.xini")).isEqualTo("#xini 1\nb = 7\n");
        assertThat(config.getInt("b")).isEqualTo(1);
        assertThat(config.isStale()).isTrue();
        config.reload();
        assertThat(config.getInt("b")).isEqualTo(7);
    }

    @Test
    @DisplayName("a symbolic link that leads to another file is stale, also with the same content")
    void followsTheLink() throws IOException {
        final Path first = Files.writeString(this.directory.resolve("first.xini"), "#xini 1\na = 1\n");
        final Path second = Files.writeString(this.directory.resolve("second.xini"), "#xini 1\na = 1\n");
        final Path link = this.directory.resolve("app.xini");
        try {
            Files.createSymbolicLink(link, first);
        } catch (final IOException | UnsupportedOperationException unsupported) {
            Assumptions.abort("the file system has no symbolic links");
        }
        final XiniConfig config = Xini.load(link);
        assertThat(config.isStale()).isFalse();

        Files.delete(link);
        Files.createSymbolicLink(link, second);

        assertThat(config.isStale()).isTrue();
        config.reload();
        assertThat(config.isStale()).isFalse();
        config.set("a", 2);
        config.save();
        assertThat(Files.readString(first)).isEqualTo("#xini 1\na = 1\n");
        assertThat(Files.readString(second)).isEqualTo("#xini 1\na = 2\n");
    }

    @Test
    @DisplayName("text held by the configuration never is")
    void heldTextIsNeverStale() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\n");
        config.set("a", 2);
        config.save();

        assertThat(config.isStale()).isFalse();
    }
}
