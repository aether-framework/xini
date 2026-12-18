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
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests saves that run while other threads change or save the same configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SaveSerialisationTest {

    /**
     * Directory of the saved file.
     */
    @TempDir
    Path directory;

    @Test
    @DisplayName("a change during a save waits for it, is not lost and stays unsaved, and readers do not wait")
    void keepsAChangeThatArrivesDuringASave() throws Exception {
        final Path file = Files.writeString(this.directory.resolve("app.xini"), "#xini 1\na = 1\nb = 1\n");
        final CountDownLatch writing = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final XiniConfig config = load(file, new DiskProbe() {
            @Override
            public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
                if (attempt == 1) {
                    writing.countDown();
                    await(release);
                }
            }
        });
        config.set("a", 2);
        final ExecutorService executor = Executors.newFixedThreadPool(2);
        final CompletableFuture<?> save;
        final CompletableFuture<?> set;
        final int readDuringSave;
        final boolean setWaits;
        try {
            save = CompletableFuture.runAsync(config::save, executor);
            assertThat(writing.await(60, TimeUnit.SECONDS)).isTrue();
            set = CompletableFuture.runAsync(() -> config.set("b", 2), executor);
            readDuringSave = config.getInt("a");
            setWaits = !set.isDone();
            release.countDown();
            CompletableFuture.allOf(save, set).get(60, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
        final String afterSave = Files.readString(file);
        final List<String> pending = config.unsavedChanges().stream().map(Object::toString).toList();
        config.save();

        assertAll(
                () -> assertThat(readDuringSave).isEqualTo(2),
                () -> assertThat(setWaits).isTrue(),
                () -> assertThat(afterSave).isEqualTo("#xini 1\na = 2\nb = 1\n"),
                () -> assertThat(pending).containsExactly("b"),
                () -> assertThat(Files.readString(file)).isEqualTo("#xini 1\na = 2\nb = 2\n"));
    }

    @Test
    @DisplayName("two saves at once write the file once")
    void savesOnce() throws Exception {
        final Path file = Files.writeString(this.directory.resolve("app.xini"), "#xini 1\na = 1\n");
        final DiskProbe probe = new DiskProbe();
        final XiniConfig config = load(file, probe);
        config.set("a", 2);
        final CyclicBarrier start = new CyclicBarrier(2);
        final ExecutorService executor = Executors.newFixedThreadPool(2);
        final List<CompletableFuture<XiniSaveResult>> saves;
        try {
            saves = List.of(saveAt(start, config, executor), saveAt(start, config, executor));
            CompletableFuture.allOf(saves.toArray(CompletableFuture[]::new)).get(60, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertAll(
                () -> assertThat(saves).extracting(save -> save.join().changed())
                        .containsExactlyInAnyOrder(true, false),
                () -> assertThat(saves).allSatisfy(save -> assertThat(save.join().hasErrors()).isFalse()),
                () -> assertThat(probe.replacements.get()).isEqualTo(1));
    }

    @Test
    @DisplayName("no change is lost while one thread writes and another one saves")
    void losesNoChange() throws Exception {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\n[t]\nk0 = -1\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        final CyclicBarrier start = new CyclicBarrier(2);
        final ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            final CompletableFuture<?> writer = CompletableFuture.runAsync(() -> {
                await(start);
                for (int key = 0; key < 60; key++) {
                    config.set("t.k" + key, key);
                }
            }, executor);
            final CompletableFuture<?> saver = CompletableFuture.runAsync(() -> {
                await(start);
                for (int round = 0; round < 15; round++) {
                    config.save();
                }
            }, executor);
            CompletableFuture.allOf(writer, saver).get(60, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
        config.save();

        final XiniConfig fresh = Xini.load(XiniSource.memory(files, "app.xini"));
        assertAll(
                () -> assertThat(fresh.keys()).hasSize(60),
                () -> assertThat(fresh.getInt("t.k0")).isZero(),
                () -> assertThat(fresh.getInt("t.k59")).isEqualTo(59),
                () -> assertThat(fresh.toMap()).isEqualTo(config.toMap()),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    /**
     * Saves in another thread after both threads arrived.
     *
     * @param start common start
     * @param config configuration to save
     * @param executor thread pool
     * @return pending outcome
     */
    @NotNull
    private static CompletableFuture<XiniSaveResult> saveAt(@NotNull final CyclicBarrier start,
                                                            @NotNull final XiniConfig config,
                                                            @NotNull final ExecutorService executor) {
        return CompletableFuture.supplyAsync(() -> {
            await(start);
            return config.trySave();
        }, executor);
    }

    /**
     * Loads a file with a given store.
     *
     * @param file root file
     * @param probe store used by saves
     * @return loaded configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final Path file, @NotNull final DiskProbe probe) {
        return ((ConfiguredLoader) Xini.loader().build()).withFileStore(probe).load(file);
    }

    /**
     * Waits at most ten seconds for a latch.
     *
     * @param latch latch to wait for
     * @throws IOException if the latch is not released in time
     */
    private static void await(@NotNull final CountDownLatch latch) throws IOException {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new IOException("the test did not release the save");
            }
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IOException("the save was interrupted", failure);
        }
    }

    /**
     * Waits at most ten seconds for the other thread.
     *
     * @param barrier common start
     * @throws AssertionError if the other thread does not arrive
     */
    private static void await(@NotNull final CyclicBarrier barrier) {
        try {
            barrier.await(60, TimeUnit.SECONDS);
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError("a thread was interrupted", failure);
        } catch (final java.util.concurrent.BrokenBarrierException | java.util.concurrent.TimeoutException failure) {
            throw new AssertionError("the other thread did not arrive", failure);
        }
    }
}
