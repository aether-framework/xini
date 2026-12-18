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

import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.live.XiniSnapshot;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests delivery order and registration under concurrent writers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class PublicationOrderTest {

    /**
     * Number of registration races.
     */
    private static final int ROUNDS = 500;

    @Test
    @DisplayName("concurrent writers produce a gapless chain of changes")
    void concurrentWritersProduceGaplessChain() throws Exception {
        final XiniConfig config = Xini.parse("#xini 1\nbase = 1\n");
        final XiniSnapshot loaded = config.snapshot();
        final List<XiniChange> seen = Collections.synchronizedList(new ArrayList<>());
        config.onChange(seen::add);
        final CyclicBarrier start = new CyclicBarrier(4);
        final ExecutorService executor = Executors.newFixedThreadPool(4);
        final List<CompletableFuture<Void>> writers = new ArrayList<>();
        try {
            for (int writer = 0; writer < 4; writer++) {
                final int index = writer;
                writers.add(CompletableFuture.runAsync(() -> {
                    meet(start);
                    for (int key = 0; key < 200; key++) {
                        config.set("t" + index + ".k" + key, key);
                    }
                }, executor));
            }
            CompletableFuture.allOf(writers.toArray(CompletableFuture[]::new)).get(60L, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(seen).hasSize(800);
        XiniSnapshot before = loaded;
        for (int index = 0; index < 800; index++) {
            final XiniChange change = seen.get(index);
            assertThat(change.previous()).isSameAs(before);
            assertThat(change.current().revision()).isEqualTo(index + 2L);
            assertThat(change.changedPaths()).hasSize(1);
            before = change.current();
        }
        assertThat(before).isSameAs(config.snapshot());
    }

    @Test
    @DisplayName("a thread that registers and then reads the old state is told about the new one")
    void registrationLosesNoChange() throws Exception {
        final ExecutorService executor = Executors.newFixedThreadPool(2);
        final AtomicInteger lost = new AtomicInteger();
        final AtomicInteger repeated = new AtomicInteger();
        try {
            for (int round = 0; round < ROUNDS; round++) {
                final XiniConfig config = Xini.parse("#xini 1\na = 1\n");
                final AtomicInteger calls = new AtomicInteger();
                final CyclicBarrier start = new CyclicBarrier(2);
                final CompletableFuture<Void> writer = CompletableFuture.runAsync(() -> {
                    meet(start);
                    config.set("a", 2);
                }, executor);
                final CompletableFuture<Integer> reader = CompletableFuture.supplyAsync(() -> {
                    meet(start);
                    config.onChange(change -> calls.incrementAndGet());
                    return config.snapshot().getInt("a");
                }, executor);
                writer.get(10L, TimeUnit.SECONDS);
                if (reader.get(10L, TimeUnit.SECONDS) == 1 && calls.get() == 0) {
                    lost.incrementAndGet();
                }
                if (calls.get() > 1) {
                    repeated.incrementAndGet();
                }
            }
        } finally {
            executor.shutdownNow();
        }

        assertAll(
                () -> assertThat(lost).hasValue(0),
                () -> assertThat(repeated).hasValue(0));
    }

    /**
     * Starts the participating threads together.
     *
     * @param barrier common start
     */
    private static void meet(@NotNull final CyclicBarrier barrier) {
        try {
            barrier.await(60L, TimeUnit.SECONDS);
        } catch (final Exception failure) {
            throw new AssertionError("the participants did not start together", failure);
        }
    }
}
