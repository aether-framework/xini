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

package de.splatgames.aether.xini.conformance;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Checks the independent cases of one sweep in parallel.
 *
 * <p>The findings are joined in the order of the cases, whatever the order in which they were checked, so a failure
 * names the same case in every run.
 *
 * <h2>Thread safety</h2>
 * Stateless.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ParallelSweep {

    /**
     * Longest wait for the next case in seconds. A case takes milliseconds, so only a hang reaches it.
     */
    private static final long BOUND_SECONDS = 60;

    /**
     * Prevents construction of the utility class.
     */
    private ParallelSweep() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks every case, one thread for each processor.
     *
     * @param <T> type of a case
     * @param cases cases in their reported order
     * @param check check of one case, called from several threads at once
     * @return what was found
     * @throws InterruptedException if the test is interrupted
     * @throws AssertionError if a case fails with an exception or does not end
     */
    @NotNull
    static <T> Findings run(@NotNull final List<T> cases, @NotNull final Check<T> check) throws InterruptedException {
        final int threads = Runtime.getRuntime().availableProcessors();
        final BlockingQueue<Integer> workers = new LinkedBlockingQueue<>();
        for (int worker = 0; worker < threads; worker++) {
            workers.add(worker);
        }
        final ExecutorService pool = Executors.newFixedThreadPool(threads,
                Thread.ofPlatform().daemon().name("sweep-", 0).factory());
        try {
            final List<Future<Findings>> futures = new ArrayList<>(cases.size());
            for (final T item : cases) {
                futures.add(pool.submit(() -> {
                    final int worker = workers.remove();
                    try {
                        return check.check(item, worker);
                    } finally {
                        workers.add(worker);
                    }
                }));
            }
            int counted = 0;
            final Map<String, String> leaks = new TreeMap<>();
            for (int index = 0; index < futures.size(); index++) {
                final Findings found = result(futures.get(index), cases.get(index));
                counted += found.counted();
                found.leaks().forEach(leaks::putIfAbsent);
            }
            return new Findings(counted, leaks);
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * Waits for one case.
     *
     * @param future case in progress
     * @param item the case
     * @return what was found in it
     * @throws InterruptedException if the test is interrupted
     * @throws AssertionError if the case fails with an exception or does not end
     */
    @NotNull
    private static Findings result(@NotNull final Future<Findings> future, @NotNull final Object item)
            throws InterruptedException {
        try {
            return future.get(BOUND_SECONDS, TimeUnit.SECONDS);
        } catch (final ExecutionException failure) {
            throw new AssertionError("failed: " + item, failure.getCause());
        } catch (final TimeoutException failure) {
            throw new AssertionError("no result after " + BOUND_SECONDS + " s: " + item, failure);
        }
    }

    /**
     * Check of one case.
     *
     * @param <T> type of a case
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    interface Check<T> {

        /**
         * Checks one case.
         *
         * @param item the case
         * @param worker number of the thread, to give each a directory of its own
         * @return what was found
         * @throws Exception if the check itself fails
         */
        @NotNull
        Findings check(@NotNull final T item, final int worker) throws Exception;
    }

    /**
     * What was found in one case or in all.
     *
     * @param counted number the sweep has a lower limit for
     * @param leaks first leak of each group
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Findings(int counted, @NotNull @Unmodifiable Map<String, String> leaks) {

        /**
         * Finding of a case that is left out.
         */
        static final Findings NONE = new Findings(0, Map.of());

        /**
         * Keeps the leaks in the order of their groups.
         */
        @SuppressWarnings("RequireJavadocComplete")
        Findings {
            leaks = Collections.unmodifiableMap(new TreeMap<>(leaks));
        }
    }
}
