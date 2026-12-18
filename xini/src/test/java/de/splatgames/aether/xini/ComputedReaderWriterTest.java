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
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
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
 * Tests computed reads while another thread writes their inputs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ComputedReaderWriterTest {

    /**
     * A chain {@code c} reads {@code b} reads {@code a}.
     */
    private static final String CHAIN = "#xini 1\n#scripts allow\n[s]\na: int = 0\nb: int = ${ self.a + 1 }\n"
            + "c: int = ${ self.b + 1 }\n";

    /**
     * Number of writes of the writer.
     */
    private static final int WRITES = 40;

    @Test
    @DisplayName("a concurrent reader sees only consistent values, and every read after a set sees that set")
    void readerDuringSet() throws Exception {
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("app.xini", CHAIN));
        final AtomicBoolean done = new AtomicBoolean();
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<List<Integer>> reader = pool.submit(() -> {
                final List<Integer> seen = new ArrayList<>();
                while (!done.get() && seen.size() < 1_000_000) {
                    final XiniSnapshot snapshot = config.snapshot();
                    final int a = snapshot.getInt("s.a");
                    final int c = snapshot.getInt("s.c");
                    seen.add(c - a);
                }
                return seen;
            });
            for (int value = 1; value <= WRITES; value++) {
                config.set("s.a", value);
                final int expected = value + 2;
                final Future<Integer> other = pool.submit(() -> config.getInt("s.c"));
                assertThat(config.getInt("s.c")).isEqualTo(expected);
                assertThat(other.get(60, TimeUnit.SECONDS)).isEqualTo(expected);
            }
            done.set(true);
            final List<Integer> seen = reader.get(60, TimeUnit.SECONDS);
            assertThat(seen).isNotEmpty().containsOnly(2);
        } finally {
            done.set(true);
            pool.shutdownNow();
            assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    @DisplayName("a reader of the live configuration sees values that only grow, and a snapshot reader c == a + 2")
    void liveReaderDuringSet() throws Exception {
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("app.xini", CHAIN));
        final AtomicBoolean done = new AtomicBoolean();
        final ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            final Future<Boolean> live = pool.submit(() -> {
                int last = 0;
                int reads = 0;
                while (!done.get() && reads++ < 200_000) {
                    final int c = config.getInt("s.c");
                    if (c < last || c < 2 || c > WRITES + 2) {
                        return false;
                    }
                    last = c;
                }
                return true;
            });
            final Future<Boolean> fresh = pool.submit(() -> {
                int reads = 0;
                while (!done.get() && reads++ < 200_000) {
                    final XiniSnapshot snapshot = config.snapshot();
                    if (snapshot.getInt("s.c") != snapshot.getInt("s.a") + 2) {
                        return false;
                    }
                }
                return true;
            });
            for (int value = 1; value <= WRITES; value++) {
                config.set("s.a", value);
            }
            done.set(true);
            assertThat(live.get(60, TimeUnit.SECONDS)).isTrue();
            assertThat(fresh.get(60, TimeUnit.SECONDS)).isTrue();
        } finally {
            done.set(true);
            pool.shutdownNow();
            assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
    }
}
