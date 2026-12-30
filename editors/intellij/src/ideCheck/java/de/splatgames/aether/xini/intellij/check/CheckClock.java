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
package de.splatgames.aether.xini.intellij.check;

import org.jetbrains.annotations.NotNull;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

/**
 * Runs the steps of a check and sees to it that a failure is named before the build ends the IDE.
 *
 * <p>After the first failure the check can only end red, so all later waits together get {@link #SPARE} seconds. When
 * they are used up, the check ends with the failures it has. A step that stands still is named by a thread of its own.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CheckClock {

    /**
     * Seconds after the start of the process at which a check that still runs is ended, times the patience. The build
     * itself ends the process after 180.
     */
    private static final int LIMIT = 160;

    /**
     * Seconds that all waits after the first failure get together, times the patience.
     */
    private static final int SPARE = 20;

    /**
     * Number of calls of a thread that are printed when a step stands still.
     */
    private static final int DEPTH = 30;

    /**
     * Name of the step that runs.
     */
    @NotNull
    private static volatile String step = "the start";

    /**
     * Whether an expectation did not hold.
     */
    private static volatile boolean failed;

    /**
     * Nanoseconds that are left for the waits after a failure.
     */
    private static long spare = SPARE * LibraryIdeCheck.PATIENCE * 1_000_000_000L;

    /**
     * Prevents instances of a class with static members only.
     */
    private CheckClock() {
    }

    /**
     * Starts the thread that ends the process when the check takes too long.
     */
    static void start() {
        final Thread check = Thread.currentThread();
        final Thread clock = new Thread(() -> {
            final long started = ManagementFactory.getRuntimeMXBean().getStartTime();
            final long end = started + LIMIT * LibraryIdeCheck.PATIENCE * 1_000L;
            try {
                while (System.currentTimeMillis() < end) {
                    Thread.sleep(Math.max(1, end - System.currentTimeMillis()));
                }
            } catch (final InterruptedException stopped) {
                return;
            }
            final Map<Thread, StackTraceElement[]> threads = Thread.getAllStackTraces();
            threads.forEach((thread, calls) -> {
                if (thread == check || thread.getName().startsWith("AWT-EventQueue")) {
                    LibraryIdeCheck.say(thread.getName() + " is at " + Arrays.stream(calls).limit(DEPTH)
                            .map(StackTraceElement::toString).collect(Collectors.joining(" < ")));
                }
            });
            LibraryIdeCheck.say("FAILED the check ends in time: it still runs the step '" + step + "'");
            LibraryIdeCheck.say("failed");
            Runtime.getRuntime().halt(1);
        }, "XINI check clock");
        clock.setDaemon(true);
        clock.start();
    }

    /**
     * Runs one step and prints how long it took.
     *
     * @param name name of the step
     * @param work what the step does
     * @throws Exception if the step fails
     */
    static void step(@NotNull final String name, @NotNull final Step work) throws Exception {
        step = name;
        final long start = System.nanoTime();
        work.run();
        LibraryIdeCheck.say("step '" + name + "' took " + (System.nanoTime() - start) / 1_000_000 + " ms");
    }

    /**
     * Returns the name of the step that runs.
     *
     * @return the name
     */
    @NotNull
    static String step() {
        return step;
    }

    /**
     * Records that an expectation did not hold.
     */
    static void fail() {
        failed = true;
    }

    /**
     * Waits for a condition, and asks at least once.
     *
     * @param seconds longest time to wait; after a failure it can be less
     * @param condition condition to wait for
     * @return whether it held in time
     * @throws OutOfTimeException if a failure is recorded and the time for waits after it is used up
     * @throws Exception if the condition fails
     */
    static boolean await(final int seconds, @NotNull final Callable<Boolean> condition) throws Exception {
        final boolean late = failed;
        if (late && spare <= 0) {
            throw new OutOfTimeException();
        }
        final long start = System.nanoTime();
        final long longest = late ? Math.min(spare, seconds * 1_000_000_000L) : seconds * 1_000_000_000L;
        try {
            while (!condition.call()) {
                if (System.nanoTime() - start >= longest) {
                    return false;
                }
                Thread.sleep(100);
            }
            return true;
        } finally {
            if (late) {
                spare -= System.nanoTime() - start;
            }
        }
    }

    /**
     * Work of a step.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    interface Step {

        /**
         * Does the work.
         *
         * @throws Exception if the IDE cannot answer
         */
        void run() throws Exception;
    }

    /**
     * Ends a check that has failed and would only go on waiting.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    static final class OutOfTimeException extends Exception {

        private static final long serialVersionUID = 1L;

        /**
         * Creates the exception.
         */
        OutOfTimeException() {
            super("no time is left for waits after a failure");
        }
    }
}
