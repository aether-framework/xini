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

package de.splatgames.aether.xini.script.support;

import org.jetbrains.annotations.NotNull;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Measures how long the current thread computes, also where the clock of the thread advances in large steps.
 *
 * <p>Windows advances the processor time of a thread by about 15.6 milliseconds at once. Work of a few milliseconds
 * therefore reads as nothing or as a whole step. Such work is repeated, each time on fresh state, until all runs
 * together span {@value #STEPS} steps, and the cost is their mean. Only processor time is used: a comparison of two
 * costs never mixes it with the elapsed time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CpuCost {

    /**
     * Steps of the clock that a measurement must span, so that one step more or less changes a cost by a few per cent.
     */
    private static final long STEPS = 32L;

    /**
     * Fewest runs of a measurement.
     */
    private static final int LEAST_RUNS = 3;

    /**
     * Most runs of a measurement, which a clock that does not advance would exceed.
     */
    private static final int MOST_RUNS = 10_000;

    /**
     * Measures the processor time of threads.
     */
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    /**
     * Nanoseconds by which the processor time advances at once.
     */
    private static final long STEP = step();

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private CpuCost() {
        throw new AssertionError("no instances");
    }

    /**
     * Measures work on the current thread.
     *
     * @param fresh prepares one run, on state that no earlier run has touched; preparing is not measured
     * @return nanoseconds of processor time for one run: of the fastest one if every run spans {@value #STEPS} steps of
     *         the clock, else the mean of all runs
     * @throws AssertionError if the clock does not advance
     */
    public static long of(@NotNull final Supplier<? extends Runnable> fresh) {
        return of(fresh, THREADS::getCurrentThreadCpuTime, STEP);
    }

    /**
     * Measures work with a given clock.
     *
     * @param fresh prepares one run
     * @param clock nanoseconds that advance while the work computes
     * @param step nanoseconds by which the clock advances at once
     * @return nanoseconds for one run, at least one
     * @throws AssertionError if the clock does not advance far enough in the most runs
     */
    static long of(@NotNull final Supplier<? extends Runnable> fresh, @NotNull final LongSupplier clock,
                   final long step) {
        Objects.requireNonNull(fresh, "fresh");
        Objects.requireNonNull(clock, "clock");
        long least = Long.MAX_VALUE;
        long total = 0L;
        int runs = 0;
        while (runs < LEAST_RUNS || total < STEPS * step) {
            if (runs == MOST_RUNS) {
                throw new AssertionError("the processor time advanced by " + total + " ns in " + runs + " runs");
            }
            final Runnable work = fresh.get();
            final long started = clock.getAsLong();
            work.run();
            final long spent = clock.getAsLong() - started;
            least = Math.min(least, spent);
            total += spent;
            runs++;
        }
        return Math.max(1L, least >= STEPS * step ? least : total / runs);
    }

    /**
     * Finds the step of the clock by computing until it has advanced a few times.
     *
     * @return the smallest advance seen, in nanoseconds
     */
    private static long step() {
        long least = Long.MAX_VALUE;
        long last = THREADS.getCurrentThreadCpuTime();
        for (int seen = 0; seen < 5;) {
            final long now = THREADS.getCurrentThreadCpuTime();
            if (now > last) {
                least = Math.min(least, now - last);
                last = now;
                seen++;
            }
        }
        return least;
    }
}
