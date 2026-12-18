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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that a blocked listener delays no other writer or reader.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ListenerOutsideLockTest {

    @Test
    @DisplayName("another thread writes and reads while a listener blocks, and the blocked thread delivers both")
    void otherThreadWritesWhileListenerBlocks() throws Exception {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\nb = 1\n");
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch proceed = new CountDownLatch(1);
        final AtomicInteger running = new AtomicInteger();
        final List<String> seen = new CopyOnWriteArrayList<>();
        config.onChange(change -> {
            final int concurrent = running.incrementAndGet();
            entered.countDown();
            final boolean released = await(proceed);
            seen.add(change.changedPaths() + " " + concurrent + " " + released + " "
                    + Thread.currentThread().getName());
            running.decrementAndGet();
        });
        final ExecutorService first = Executors.newSingleThreadExecutor(task -> new Thread(task, "first"));
        final ExecutorService second = Executors.newSingleThreadExecutor(task -> new Thread(task, "second"));
        final int read;
        final List<String> beforeRelease;
        try {
            final CompletableFuture<Void> blocked = CompletableFuture.runAsync(() -> config.set("a", 2), first);
            assertThat(entered.await(60L, TimeUnit.SECONDS)).isTrue();
            read = CompletableFuture.supplyAsync(() -> {
                config.set("b", 2);
                return config.getInt("b");
            }, second).get(60L, TimeUnit.SECONDS);
            beforeRelease = List.copyOf(seen);
            assertThat(blocked.isDone()).isFalse();
            proceed.countDown();
            blocked.get(60L, TimeUnit.SECONDS);
        } finally {
            proceed.countDown();
            first.shutdownNow();
            second.shutdownNow();
        }

        assertAll(
                () -> assertThat(read).isEqualTo(2),
                () -> assertThat(beforeRelease).isEmpty(),
                () -> assertThat(seen).containsExactly("[a] 1 true first", "[b] 1 true first"));
    }

    /**
     * Waits for a latch inside a listener.
     *
     * @param latch latch to wait for
     * @return whether the latch opened in time
     */
    private static boolean await(@NotNull final CountDownLatch latch) {
        try {
            return latch.await(60L, TimeUnit.SECONDS);
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
