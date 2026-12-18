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

import de.splatgames.aether.xini.event.XiniChangeListener;
import de.splatgames.aether.xini.event.XiniSubscription;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the end of a change subscription.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SubscriptionCloseTest {

    @Test
    @DisplayName("a listener that closes itself completes its call and skips queued changes")
    void closingItselfSkipsQueuedChanges() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\nb = 1\n");
        final List<String> log = new ArrayList<>();
        final List<XiniSubscription> own = new ArrayList<>();
        own.add(config.onChange(change -> {
            config.set("b", 2);
            own.getFirst().close();
            log.add("closing " + change.changedPaths());
        }));
        config.onChange(change -> log.add("other " + change.changedPaths()));

        config.set("a", 2);

        assertThat(log).containsExactly("closing [a]", "other [a]", "other [b]");
    }

    @Test
    @DisplayName("a listener closed before its turn is not called")
    void closedBeforeItsTurnIsNotCalled() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\n");
        final List<String> log = new ArrayList<>();
        final List<XiniSubscription> victim = new ArrayList<>();
        config.onChange(change -> {
            log.add("first");
            victim.getFirst().close();
        });
        victim.add(config.onChange(change -> log.add("victim")));
        config.onChange(change -> log.add("third"));

        config.set("a", 2);

        assertThat(log).containsExactly("first", "third");
    }

    @Test
    @DisplayName("closing twice is harmless and leaves an equal registration alone")
    void closingTwiceIsHarmless() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\n");
        final List<String> log = new ArrayList<>();
        final XiniChangeListener listener = change -> log.add("called");
        final XiniSubscription first = config.onChange(listener);
        config.onChange(listener);
        final String open = first.toString();

        first.close();
        first.close();
        config.set("a", 2);

        assertAll(
                () -> assertThat(log).containsExactly("called"),
                () -> assertThat(open).isEqualTo("XiniSubscription[open]"),
                () -> assertThat(first.toString()).isEqualTo("XiniSubscription[closed]"));
    }

    @Test
    @DisplayName("close does not wait for a running call and lets no later one start")
    void closeDoesNotWait() throws Exception {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\n");
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch proceed = new CountDownLatch(1);
        final List<String> log = new CopyOnWriteArrayList<>();
        final XiniSubscription subscription = config.onChange(change -> {
            entered.countDown();
            log.add(await(proceed) + " " + change.current().getInt("a"));
        });
        final ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            final CompletableFuture<Void> delivering = CompletableFuture.runAsync(() -> config.set("a", 2), executor);
            assertThat(entered.await(10L, TimeUnit.SECONDS)).isTrue();
            config.set("a", 3);
            CompletableFuture.runAsync(subscription::close, executor).get(10L, TimeUnit.SECONDS);
            assertThat(delivering.isDone()).isFalse();
            proceed.countDown();
            delivering.get(10L, TimeUnit.SECONDS);
            config.set("a", 4);
        } finally {
            proceed.countDown();
            executor.shutdownNow();
        }

        assertThat(log).containsExactly("true 2");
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
