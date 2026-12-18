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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests serialization of concurrent direct writers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class WriterSerialisationTest {

    @Test
    @DisplayName("concurrent distinct insertions lose no state")
    void concurrentDistinctInsertionsLoseNoState() throws Exception {
        final XiniConfig config = Xini.parse("#xini 1\nbase = 1\n");
        final ExecutorService executor = Executors.newFixedThreadPool(8);
        final CountDownLatch start = new CountDownLatch(1);
        final List<CompletableFuture<Void>> writers = new ArrayList<>();
        try {
            for (int writer = 0; writer < 8; writer++) {
                final int writerIndex = writer;
                writers.add(CompletableFuture.runAsync(() -> {
                    try {
                        if (!start.await(60L, TimeUnit.SECONDS)) {
                            throw new AssertionError("writer start was not signalled before timeout");
                        }
                    } catch (final InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError("writer was interrupted", failure);
                    }
                    for (int key = 0; key < 200; key++) {
                        config.set("threads.t" + writerIndex + ".k" + key, writerIndex * 1_000 + key);
                    }
                }, executor));
            }
            start.countDown();
            CompletableFuture.allOf(writers.toArray(CompletableFuture[]::new)).get(60L, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertAll(
                () -> assertThat(config.snapshot().revision()).isEqualTo(1_601L),
                () -> assertThat(config.unsavedChanges()).hasSize(1_600),
                () -> assertThat(config.getInt("threads.t0.k0")).isEqualTo(0),
                () -> assertThat(config.getInt("threads.t7.k199")).isEqualTo(7_199));
    }
}
