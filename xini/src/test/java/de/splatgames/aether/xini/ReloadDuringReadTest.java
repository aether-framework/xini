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
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that readers never see a mixture of two loads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ReloadDuringReadTest {

    @Test
    @DisplayName("snapshots taken during reloads are complete and their revisions never go back")
    void readsWholeStates() throws Exception {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\na = 0\nb = 0\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        final AtomicBoolean done = new AtomicBoolean();
        final ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            final List<Future<Integer>> readers = new ArrayList<>();
            for (int reader = 0; reader < 3; reader++) {
                readers.add(executor.submit(() -> {
                    long revision = 0L;
                    int mixed = 0;
                    while (!done.get()) {
                        final XiniSnapshot snapshot = config.snapshot();
                        if (snapshot.getInt("a") != snapshot.getInt("b") || snapshot.revision() < revision) {
                            mixed++;
                        }
                        revision = snapshot.revision();
                    }
                    return mixed;
                }));
            }
            for (int round = 1; round <= 100; round++) {
                files.put("app.xini", "#xini 1\na = " + round + "\nb = " + round + '\n');
                config.reload();
            }
            done.set(true);
            for (final Future<Integer> reader : readers) {
                assertThat(reader.get(60L, TimeUnit.SECONDS)).isZero();
            }
            assertThat(config.getInt("a")).isEqualTo(100);
            assertThat(config.snapshot().revision()).isEqualTo(101L);
        } finally {
            done.set(true);
            executor.shutdownNow();
            assertThat(executor.awaitTermination(60L, TimeUnit.SECONDS)).isTrue();
        }
    }
}
