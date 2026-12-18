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
package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that a computed key read by many threads at once is evaluated once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ComputedOnceTest {

    /**
     * Number of reading threads.
     */
    private static final int THREADS = 16;

    @Test
    @DisplayName("16 threads behind one latch read one computed key, which is evaluated once")
    void evaluatesOnce() throws Exception {
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("app.xini",
                "#xini 1\n#scripts allow\n[s]\na: int = 20\nb: int = ${ self.a * 2 + 2 }\n"));
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            final List<Future<Integer>> reads = new ArrayList<>();
            for (int thread = 0; thread < THREADS; thread++) {
                reads.add(pool.submit(() -> {
                    assertThat(start.await(60, TimeUnit.SECONDS)).isTrue();
                    return config.getInt("s.b");
                }));
            }
            start.countDown();
            for (final Future<Integer> read : reads) {
                assertThat(read.get(60, TimeUnit.SECONDS)).isEqualTo(42);
            }
            assertThat(((LiveConfig) config).state().scripts().log().evaluations(XiniPath.parse("s.b")))
                    .isEqualTo(1L);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
    }
}
