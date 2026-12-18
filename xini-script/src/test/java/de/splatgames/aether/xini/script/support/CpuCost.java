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

/**
 * Measures how long the current thread computes, also where the clock of the thread advances in large steps.
 *
 * <p>Windows advances the processor time of a thread by about 15.6 milliseconds at once. Work shorter than a few steps
 * is therefore measured by the elapsed time, which is never less than the processor time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CpuCost {

    /**
     * Steps the processor time must span to be used.
     */
    private static final long STEPS = 5L;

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
     * Runs work once on the current thread.
     *
     * @param work work to measure
     * @return nanoseconds of processor time, or of elapsed time when the work is too short for the clock
     */
    public static long of(@NotNull final Runnable work) {
        final long begun = System.nanoTime();
        final long started = THREADS.getCurrentThreadCpuTime();
        work.run();
        final long spent = THREADS.getCurrentThreadCpuTime() - started;
        final long elapsed = System.nanoTime() - begun;
        return spent >= STEPS * STEP ? spent : Math.max(1L, elapsed);
    }

    /**
     * Finds the step of the clock by computing until it has advanced a few times.
     *
     * @return the smallest advance seen, in nanoseconds
     */
    private static long step() {
        long least = Long.MAX_VALUE;
        long last = THREADS.getCurrentThreadCpuTime();
        for (int seen = 0; seen < STEPS;) {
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
