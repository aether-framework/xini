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

import de.splatgames.aether.xini.live.XiniSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests lock-free readers and atomic state publication under concurrent edits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ConsistentReadTest {

    @Test
    @DisplayName("reader does not wait for an open writer and sees no candidate state")
    void readerDoesNotWaitForAnOpenWriterAndSeesNoCandidateState() throws Exception {
        final XiniConfig config = Xini.parse("#xini 1\na = 40\nb = 60\n");
        final CountDownLatch candidateReady = new CountDownLatch(1);
        final CountDownLatch releaseWriter = new CountDownLatch(1);
        final AtomicReference<Throwable> writerFailure = new AtomicReference<>();
        final Thread writer = new Thread(() -> {
            try {
                config.edit(transaction -> {
                    transaction.set("a", 20);
                    transaction.set("b", 80);
                    candidateReady.countDown();
                    try {
                        if (!releaseWriter.await(60L, TimeUnit.SECONDS)) {
                            throw new AssertionError("writer release was not signalled before timeout");
                        }
                    } catch (final InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError("writer was interrupted", failure);
                    }
                });
            } catch (final Throwable failure) {
                writerFailure.set(failure);
            }
        }, "xini-open-writer");
        writer.start();
        assertThat(candidateReady.await(60L, TimeUnit.SECONDS))
                .as("writer reached its open candidate state").isTrue();

        final XiniSnapshot during = config.snapshot();
        releaseWriter.countDown();
        writer.join(60_000L);

        assertAll(
                () -> assertThat(during.getInt("a")).isEqualTo(40),
                () -> assertThat(during.getInt("b")).isEqualTo(60),
                () -> assertThat(writer.isAlive()).as("writer completed before timeout").isFalse(),
                () -> assertThat(writerFailure.get()).isNull(),
                () -> assertThat(config.getInt("a")).isEqualTo(20),
                () -> assertThat(config.getInt("b")).isEqualTo(80));
    }

    @Test
    @DisplayName("concurrent readers observe whole snapshots and monotonic revisions")
    void concurrentReadersObserveWholeSnapshotsAndMonotonicRevisions() throws Exception {
        final XiniConfig config = Xini.parse("#xini 1\na = 40\nb = 60\n");
        final ExecutorService executor = Executors.newFixedThreadPool(6);
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch writersDone = new CountDownLatch(2);
        final ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();
        final List<CompletableFuture<Void>> tasks = new ArrayList<>();
        try {
            for (int writer = 0; writer < 2; writer++) {
                final int writerIndex = writer;
                tasks.add(CompletableFuture.runAsync(() -> {
                    try {
                        if (!start.await(60L, TimeUnit.SECONDS)) {
                            throw new AssertionError("writer start was not signalled before timeout");
                        }
                        for (int iteration = 0; iteration < 2_000; iteration++) {
                            final int value = 1_000 + writerIndex * 2_000 + iteration;
                            config.edit(transaction -> {
                                transaction.set("a", value);
                                transaction.set("b", 100 - value);
                            });
                        }
                    } catch (final Throwable failure) {
                        failures.add(failure);
                    } finally {
                        writersDone.countDown();
                    }
                }, executor));
            }
            for (int reader = 0; reader < 4; reader++) {
                tasks.add(CompletableFuture.runAsync(() -> {
                    try {
                        if (!start.await(60L, TimeUnit.SECONDS)) {
                            throw new AssertionError("reader start was not signalled before timeout");
                        }
                        long revision = 1L;
                        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20L);
                        while (writersDone.getCount() > 0L) {
                            if (System.nanoTime() >= deadline) {
                                throw new AssertionError("writers did not finish before reader timeout");
                            }
                            final XiniSnapshot snapshot = config.snapshot();
                            if (snapshot.getInt("a") + snapshot.getInt("b") != 100) {
                                throw new AssertionError("reader observed a partial edit");
                            }
                            if (snapshot.revision() < revision) {
                                throw new AssertionError("reader revision moved backwards");
                            }
                            revision = snapshot.revision();
                        }
                    } catch (final Throwable failure) {
                        failures.add(failure);
                    }
                }, executor));
            }
            start.countDown();
            CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new)).get(60L, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertAll(
                () -> assertThat(failures).isEmpty(),
                () -> assertThat(config.getInt("a") + config.getInt("b")).isEqualTo(100),
                () -> assertThat(config.snapshot().revision()).isEqualTo(4_001L));
    }
}
