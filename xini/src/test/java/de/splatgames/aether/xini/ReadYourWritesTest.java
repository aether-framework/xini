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

/**
 * Tests publication visibility from each direct writer to its following read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ReadYourWritesTest {

    @Test
    @DisplayName("each writer immediately reads its own published value")
    void eachWriterImmediatelyReadsItsOwnPublishedValue() throws Exception {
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
                    final String path = "thread" + writerIndex;
                    for (int value = 0; value < 500; value++) {
                        config.set(path, value);
                        if (config.getInt(path) != value) {
                            throw new AssertionError("writer did not observe its published value");
                        }
                    }
                }, executor));
            }
            start.countDown();
            CompletableFuture.allOf(writers.toArray(CompletableFuture[]::new)).get(60L, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(config.unsavedChanges()).hasSize(8);
    }
}
