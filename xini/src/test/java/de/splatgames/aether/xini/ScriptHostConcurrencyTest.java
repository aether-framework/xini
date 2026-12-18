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

import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests readers, changes from Java and writing function calls of one configuration on several threads at once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
final class ScriptHostConcurrencyTest {

    /**
     * Pool whose two keys a check holds equal and another bounds.
     */
    @NotNull
    private static final String POOL = """
            #xini 1
            #scripts allow
            [pool]
            volatile a: int = 0
            volatile b: int = 0
            max: int = 100
            mut fn pair(n: int) -> int {
                self.a = n;
                self.b = n;
                n
            }
            check bounds = self.a <= self.max
            check same = self.a == self.b
            """;

    /**
     * Number of working threads.
     */
    private static final int THREADS = 4;

    /**
     * Processor time each thread works for.
     */
    private static final long CPU_NANOS = TimeUnit.SECONDS.toNanos(2L);

    /**
     * Wall time after which a thread stops even if it got less processor time.
     */
    private static final long WALL_NANOS = TimeUnit.SECONDS.toNanos(20L);

    /**
     * Reports whether a snapshot satisfies both checks of the pool.
     *
     * @param snapshot the snapshot
     * @return the violation, or {@code null} if both checks hold
     */
    @Nullable
    private static String violation(@NotNull final XiniSnapshot snapshot) {
        final int a = snapshot.getInt("pool.a");
        final int b = snapshot.getInt("pool.b");
        if (a != b) {
            return "half a batch: a=" + a + ", b=" + b + " at revision " + snapshot.revision();
        }
        if (a > 100) {
            return "bound broken: a=" + a + " at revision " + snapshot.revision();
        }
        return null;
    }

    /**
     * Works on the configuration with one of four operations at a time until the thread had its processor time.
     *
     * @param config the configuration
     * @param seed the seed of the thread
     * @param problems collects every violation and unexpected failure
     * @param operations counts the operations done
     */
    private static void work(@NotNull final XiniConfig config, final long seed, @NotNull final List<String> problems,
                             @NotNull final AtomicInteger operations) {
        final ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        final long startCpu = bean.getCurrentThreadCpuTime();
        final long startWall = System.nanoTime();
        final Random random = new Random(seed);
        final XiniFunction pair = config.function("pool.pair");
        while (bean.getCurrentThreadCpuTime() - startCpu < CPU_NANOS && System.nanoTime() - startWall < WALL_NANOS) {
            final int value = random.nextInt(150);
            try {
                switch (random.nextInt(4)) {
                    case 0 -> {
                        final String found = violation(config.snapshot());
                        if (found != null) {
                            problems.add(found);
                        }
                    }
                    case 1 -> {
                        final XiniEditResult result = config.tryEdit(transaction -> {
                            transaction.set("pool.a", value);
                            transaction.set("pool.b", value);
                        });
                        if (!result.hasErrors() && value > 100) {
                            problems.add("an edit beyond the bound committed: " + value);
                        }
                    }
                    case 2 -> {
                        final XiniEditResult result = config.trySet("pool.a", value);
                        if (!result.hasErrors() && value > 100) {
                            problems.add("a set beyond the bound committed: " + value);
                        }
                    }
                    default -> {
                        final XiniCallResult result = pair.tryCall(value);
                        if (!result.hasErrors() && value > 100) {
                            problems.add("a call beyond the bound returned: " + value);
                        }
                    }
                }
            } catch (final RuntimeException unexpected) {
                problems.add(unexpected.getClass().getName() + ": " + unexpected.getMessage());
            }
            operations.incrementAndGet();
        }
    }

    @Test
    @DisplayName("readers, sets and mut fn calls on four threads: every published state satisfies every check")
    void everyPublishedStateIsChecked() throws InterruptedException {
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build())
                .limits(XiniLimits.defaults().withScriptDeadline(Duration.ofSeconds(5L))).build()
                .load(XiniSource.text("app.xini", POOL));
        final List<String> problems = new CopyOnWriteArrayList<>();
        final AtomicInteger published = new AtomicInteger();
        config.onChange((final XiniChange change) -> {
            published.incrementAndGet();
            final String found = violation(change.current());
            if (found != null) {
                problems.add("published " + found);
            }
        });
        final AtomicInteger operations = new AtomicInteger();
        final CountDownLatch finished = new CountDownLatch(THREADS);
        final List<Thread> threads = new ArrayList<>();
        for (int index = 0; index < THREADS; index++) {
            final long seed = 0x5EEDL + index;
            final Thread thread = new Thread(() -> {
                try {
                    work(config, seed, problems, operations);
                } finally {
                    finished.countDown();
                }
            }, "worker-" + index);
            threads.add(thread);
            thread.start();
        }

        final boolean ended = finished.await(60L, TimeUnit.SECONDS);
        for (final Thread thread : threads) {
            thread.join(60_000L);
        }

        assertThat(ended).as("every worker ended, no deadlock").isTrue();
        assertThat(threads).noneMatch(Thread::isAlive);
        assertThat(problems).isEmpty();
        assertThat(operations.get()).isPositive();
        assertThat(published.get()).isPositive();
        assertThat(violation(config.snapshot())).isNull();
    }
}
