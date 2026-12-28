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

import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests delivery through a listener executor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ListenerExecutorTest {

    @Test
    @DisplayName("one task delivers every waiting change in order and the next write submits another")
    void oneTaskDeliversEveryWaitingChange() {
        final List<Runnable> tasks = new ArrayList<>();
        final XiniConfig config = load(tasks::add);
        final List<String> seen = new ArrayList<>();
        config.onChange(change -> seen.add(change.toString()));

        config.set("a", 2);
        config.set("a", 3);
        config.set("a", 4);
        final int submitted = tasks.size();
        final int before = seen.size();
        tasks.getFirst().run();
        final List<String> first = List.copyOf(seen);
        config.set("a", 5);
        tasks.getFirst().run();
        final int repeated = seen.size();
        tasks.getLast().run();

        assertAll(
                () -> assertThat(submitted).isEqualTo(1),
                () -> assertThat(before).isZero(),
                () -> assertThat(first).containsExactly("XiniChange[SET, 1 key, revision 1 -> 2]",
                        "XiniChange[SET, 1 key, revision 2 -> 3]", "XiniChange[SET, 1 key, revision 3 -> 4]"),
                () -> assertThat(tasks).hasSize(2),
                () -> assertThat(repeated).isEqualTo(3),
                () -> assertThat(seen).hasSize(4).last().isEqualTo("XiniChange[SET, 1 key, revision 4 -> 5]"),
                () -> assertThat(tasks.getFirst().toString()).isEqualTo("XINI change delivery"));
    }

    @Test
    @DisplayName("waiting changes are not limited and none is dropped while the task has not run")
    void waitingChangesAreNotLimited() {
        final List<Runnable> tasks = new ArrayList<>();
        final XiniConfig config = load(tasks::add);
        final AtomicInteger seen = new AtomicInteger();
        config.onChange(change -> seen.incrementAndGet());

        for (int value = 2; value < 5_002; value++) {
            config.set("a", value);
        }
        tasks.getFirst().run();

        assertAll(
                () -> assertThat(tasks).hasSize(1),
                () -> assertThat(seen).hasValue(5_000));
    }

    @Test
    @DisplayName("without listeners nothing is submitted")
    void nothingIsSubmittedWithoutListeners() {
        final List<Runnable> tasks = new ArrayList<>();
        final XiniConfig config = load(tasks::add);

        config.set("a", 2);

        assertThat(tasks).isEmpty();
    }

    @Test
    @DisplayName("an executor that runs on the calling thread behaves like the default")
    void directExecutorBehavesLikeTheDefault() {
        final XiniConfig config = load(Runnable::run);
        final List<String> seen = new ArrayList<>();
        config.onChange("a", change -> {
            config.set("b", 2);
            seen.add("first " + change.changedPaths());
        });
        config.onChange(change -> seen.add("second " + change.changedPaths()));

        config.set("a", 2);

        assertThat(seen).containsExactly("first [a]", "second [a]", "second [b]");
    }

    @Test
    @DisplayName("a rejected task loses no change and runs nothing afterwards")
    void rejectedTaskLosesNoChange() throws Exception {
        final AtomicBoolean rejecting = new AtomicBoolean(true);
        final List<Runnable> rejected = new CopyOnWriteArrayList<>();
        final RejectedExecutionException refusal = new RejectedExecutionException("full");
        final XiniConfig config = load(task -> {
            if (rejecting.get()) {
                rejected.add(task);
                throw refusal;
            }
            task.run();
        });
        final List<String> seen = new CopyOnWriteArrayList<>();
        final List<Throwable> handled = new CopyOnWriteArrayList<>();
        config.onChange(change -> seen.add(change.toString()));
        final Thread writer = new Thread(() -> config.set("a", 2), "rejected-writer");
        writer.setDaemon(true);
        writer.setUncaughtExceptionHandler((thread, failure) -> handled.add(failure));
        writer.start();
        writer.join(60_000L);
        assertThat(writer.isAlive()).isFalse();

        final int written = config.getInt("a");
        rejected.getFirst().run();
        final int late = seen.size();
        rejecting.set(false);
        config.set("a", 3);

        assertAll(
                () -> assertThat(written).isEqualTo(2),
                () -> assertThat(handled).hasSize(1),
                () -> assertThat(handled.getFirst()).isSameAs(refusal),
                () -> assertThat(late).isZero(),
                () -> assertThat(seen).containsExactly("XiniChange[SET, 1 key, revision 1 -> 2]",
                        "XiniChange[SET, 1 key, revision 2 -> 3]"));
    }

    @Test
    @DisplayName("a later write that changes nothing submits the waiting changes again")
    void equalWriteRetriesAfterRejection() {
        final List<Runnable> tasks = new ArrayList<>();
        final AtomicBoolean rejecting = new AtomicBoolean(true);
        final XiniConfig config = load(task -> {
            if (rejecting.get()) {
                throw new RejectedExecutionException();
            }
            tasks.add(task);
        });
        final List<String> seen = new ArrayList<>();
        config.onChange(change -> seen.add(change.toString()));
        final Thread.UncaughtExceptionHandler original = Thread.currentThread().getUncaughtExceptionHandler();
        final List<Throwable> handled = new ArrayList<>();
        Thread.currentThread().setUncaughtExceptionHandler((thread, failure) -> handled.add(failure));
        try {
            config.set("a", 2);
        } finally {
            Thread.currentThread().setUncaughtExceptionHandler(original);
        }
        rejecting.set(false);
        config.set("a", 2);

        assertThat(handled).hasSize(1);
        assertThat(tasks).hasSize(1);
        tasks.getFirst().run();
        assertThat(seen).containsExactly("XiniChange[SET, 1 key, revision 1 -> 2]");
    }

    @Test
    @DisplayName("a change queued while a submission is being rejected is submitted again without a further write")
    void changeQueuedDuringRejectionIsSubmittedAgain() throws Exception {
        final CountDownLatch submitting = new CountDownLatch(1);
        final CountDownLatch written = new CountDownLatch(1);
        final AtomicInteger submissions = new AtomicInteger();
        final XiniConfig config = load(task -> {
            if (submissions.incrementAndGet() == 1) {
                submitting.countDown();
                await(written);
                throw new RejectedExecutionException("full");
            }
            task.run();
        });
        final List<String> seen = new CopyOnWriteArrayList<>();
        final List<Throwable> handled = new CopyOnWriteArrayList<>();
        config.onChange(change -> seen.add(change.toString()));
        final Thread writer = new Thread(() -> config.set("a", 2), "rejected-writer");
        writer.setDaemon(true);
        writer.setUncaughtExceptionHandler((thread, failure) -> handled.add(failure));
        writer.start();
        assertThat(submitting.await(60, TimeUnit.SECONDS)).isTrue();

        config.set("b", 2);
        final int during = submissions.get();
        written.countDown();
        writer.join(60_000L);

        assertAll(
                () -> assertThat(writer.isAlive()).isFalse(),
                () -> assertThat(during).isEqualTo(1),
                () -> assertThat(submissions).hasValue(2),
                () -> assertThat(handled).singleElement().isInstanceOf(RejectedExecutionException.class),
                () -> assertThat(seen).containsExactly("XiniChange[SET, 1 key, revision 1 -> 2]",
                        "XiniChange[SET, 1 key, revision 2 -> 3]"));
    }

    @Test
    @DisplayName("an executor that rejects for good is asked at most twice by one write, even if it writes itself")
    void permanentRejectionDoesNotLoop() throws Exception {
        final AtomicReference<XiniConfig> target = new AtomicReference<>();
        final AtomicInteger submissions = new AtomicInteger();
        final AtomicBoolean rejecting = new AtomicBoolean(true);
        final AtomicBoolean writing = new AtomicBoolean();
        final XiniConfig config = load(task -> {
            final int submission = submissions.incrementAndGet();
            if (!rejecting.get()) {
                task.run();
                return;
            }
            // The bound keeps a notifier that submits without end from hanging this test.
            if (writing.get() && submission < 50) {
                target.get().set("b", 100 + submission);
            }
            throw new RejectedExecutionException("closed");
        });
        target.set(config);
        final List<Long> seen = new CopyOnWriteArrayList<>();
        final List<Throwable> handled = new CopyOnWriteArrayList<>();
        config.onChange(change -> seen.add(change.current().revision()));
        final List<Integer> counts = new CopyOnWriteArrayList<>();
        final Thread writer = new Thread(() -> {
            config.set("a", 2);
            counts.add(submissions.get());
            writing.set(true);
            config.set("a", 3);
            counts.add(submissions.get());
        }, "rejected-writer");
        writer.setDaemon(true);
        writer.setUncaughtExceptionHandler((thread, failure) -> handled.add(failure));
        writer.start();
        writer.join(60_000L);
        assertThat(writer.isAlive()).isFalse();
        final int early = seen.size();
        rejecting.set(false);
        config.set("a", 4);

        assertAll(
                () -> assertThat(counts).containsExactly(1, 3),
                () -> assertThat(handled).hasSize(3),
                () -> assertThat(early).isZero(),
                () -> assertThat(seen).containsExactly(2L, 3L, 4L, 5L, 6L));
    }

    @Test
    @DisplayName("an executor that runs the task and then throws delivers once and submits nothing again")
    void taskThatRanBeforeTheFailureIsNotSubmittedAgain() throws Exception {
        final AtomicInteger submissions = new AtomicInteger();
        final XiniConfig config = load(task -> {
            submissions.incrementAndGet();
            task.run();
            throw new RejectedExecutionException("after the run");
        });
        final List<String> seen = new CopyOnWriteArrayList<>();
        final List<Throwable> handled = new CopyOnWriteArrayList<>();
        config.onChange("a", change -> config.set("b", 2));
        config.onChange(change -> seen.add(change.changedPaths().toString()));
        final Thread writer = new Thread(() -> config.set("a", 2), "failing-writer");
        writer.setDaemon(true);
        writer.setUncaughtExceptionHandler((thread, failure) -> handled.add(failure));
        writer.start();
        writer.join(60_000L);

        assertAll(
                () -> assertThat(writer.isAlive()).isFalse(),
                () -> assertThat(submissions).hasValue(1),
                () -> assertThat(handled).hasSize(1),
                () -> assertThat(seen).containsExactly("[a]", "[b]"));
    }

    @Test
    @DisplayName("a task that is run again while it delivers stays the only one in charge")
    void taskRunAgainDuringItsDeliveryStaysInCharge() {
        final List<Runnable> tasks = new ArrayList<>();
        final XiniConfig config = load(tasks::add);
        final List<String> seen = new ArrayList<>();
        config.onChange("a", change -> {
            tasks.getFirst().run();
            config.set("b", 2);
        });
        config.onChange(change -> seen.add(change.changedPaths().toString()));

        config.set("a", 2);
        tasks.getFirst().run();

        assertAll(
                () -> assertThat(tasks).hasSize(1),
                () -> assertThat(seen).containsExactly("[a]", "[b]"));
    }

    /**
     * Waits a bounded time for a latch.
     *
     * @param latch latch to wait for
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new AssertionError("the latch did not open");
            }
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    /**
     * Loads the fixture with an executor.
     *
     * @param executor listener executor
     * @return new configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final Executor executor) {
        return Xini.loader().listenerExecutor(executor)
                .load(XiniSource.text("app.xini", "#xini 1\na = 1\nb = 1\n"));
    }
}
