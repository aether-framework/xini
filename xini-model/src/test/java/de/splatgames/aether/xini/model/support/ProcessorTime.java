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

package de.splatgames.aether.xini.model.support;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Bounds the processor time of test work.
 *
 * <p>A limit on elapsed time also measures what other programs do on the same machine. Here the work runs on a thread
 * of its own and only the processor time of that thread counts. A second, far higher bound on elapsed time ends work
 * that waits instead of computing.
 *
 * <p>Garbage collection and compilation run on threads of the virtual machine and are not counted. Work that allocates
 * far too much can therefore stay within its limit; {@link AllocatedBytes} bounds that separately.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProcessorTime {

    /**
     * Elapsed time after which work counts as hung, whether it computes or waits.
     *
     * <p>A build without output is stopped after two minutes. The bound is lower, so that the test names itself first.
     */
    static final Duration HANG = Duration.ofSeconds(90);

    /**
     * Time between two looks at the processor time of running work.
     */
    private static final Duration POLL = Duration.ofMillis(100);

    /**
     * Measures the processor time of threads.
     */
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private ProcessorTime() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs work on a thread with the default stack size.
     *
     * @param limit processor time the work may use
     * @param work work to run
     * @throws AssertionError if the work fails an assertion, uses more processor time or hangs
     */
    public static void within(@NotNull final Duration limit, @NotNull final Work work) {
        within(limit, HANG, 0L, work);
    }

    /**
     * Runs work on a thread with a chosen stack size.
     *
     * @param limit processor time the work may use
     * @param stackBytes stack size in bytes, or zero for the default
     * @param work work to run
     * @throws AssertionError if the work fails an assertion, uses more processor time or hangs
     */
    public static void within(@NotNull final Duration limit, final long stackBytes, @NotNull final Work work) {
        within(limit, HANG, stackBytes, work);
    }

    /**
     * Runs work under both bounds and passes its failure on.
     *
     * @param limit processor time the work may use
     * @param hang elapsed time after which the work counts as hung
     * @param stackBytes stack size in bytes, or zero for the default
     * @param work work to run
     * @throws AssertionError if the work fails an assertion, uses more processor time or hangs
     */
    static void within(@NotNull final Duration limit, @NotNull final Duration hang, final long stackBytes,
                       @NotNull final Work work) {
        Objects.requireNonNull(limit, "limit");
        Objects.requireNonNull(hang, "hang");
        Objects.requireNonNull(work, "work");
        final long _ = measured(THREADS.getCurrentThreadCpuTime());
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicLong total = new AtomicLong();
        final Thread thread = new Thread(null, () -> {
            try {
                work.run();
            } catch (final Throwable thrown) {
                failure.set(thrown);
            } finally {
                total.set(THREADS.getCurrentThreadCpuTime());
            }
        }, "processor-time", stackBytes);
        thread.setDaemon(true);
        final long start = System.nanoTime();
        thread.start();
        long used = 0L;
        boolean ended = false;
        try {
            while (!ended && used <= limit.toNanos() && System.nanoTime() - start < hang.toNanos()) {
                ended = thread.join(POLL);
                used = Math.max(used, THREADS.getThreadCpuTime(thread.threadId()));
            }
        } catch (final InterruptedException interrupted) {
            thread.interrupt();
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for the work", interrupted);
        }
        if (!ended) {
            final AssertionError error = new AssertionError("the work did not end; it used " + used / 1_000_000L
                    + " ms of processor time, the limit is " + limit.toMillis() + " ms, and "
                    + (System.nanoTime() - start) / 1_000_000L + " ms passed");
            // the place where the work stands says more than the place that waited for it
            error.setStackTrace(thread.getStackTrace());
            thread.interrupt();
            throw error;
        }
        rethrow(failure.get());
        if (measured(total.get()) > limit.toNanos()) {
            throw new AssertionError("the work used " + total.get() / 1_000_000L
                    + " ms of processor time, the limit is " + limit.toMillis() + " ms");
        }
    }

    /**
     * Returns a measured processor time, or fails when the virtual machine did not measure it.
     *
     * @param nanos processor time, negative when the measurement is disabled
     * @return the processor time
     * @throws AssertionError if the time was not measured
     */
    static long measured(final long nanos) {
        if (nanos < 0L) {
            throw new AssertionError("the processor time of threads is not measured here, so no limit can be checked");
        }
        return nanos;
    }

    /**
     * Passes the failure of the work on to the test thread.
     *
     * @param failure failure of the work, or {@code null}
     * @throws AssertionError if the failure is a checked exception
     */
    private static void rethrow(@Nullable final Throwable failure) {
        if (failure instanceof final Error error) {
            throw error;
        }
        if (failure instanceof final RuntimeException exception) {
            throw exception;
        }
        if (failure != null) {
            throw new AssertionError("the work failed", failure);
        }
    }

    /**
     * Describes work that may fail with any exception.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Work {

        /**
         * Runs the work.
         *
         * @throws Exception if the work fails
         */
        void run() throws Exception;
    }
}
