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

package de.splatgames.aether.xini.runtime.internal;

import de.splatgames.aether.nodes.runtime.Evaluator;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;

/**
 * Holds the evaluator every executor of the process shares unless the host supplies one.
 *
 * <p>The evaluator is created at the first request and is never closed. Its threads are daemon threads, so they do not
 * keep a process alive.
 *
 * <p>A host function that ignores its stop keeps its thread until it returns. The evaluator therefore has several
 * threads even in a process that sees one processor, so that the scripts after such a function still run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SharedEvaluator {

    /**
     * Stack size of an evaluation thread in bytes, on which the greatest nesting a script may reach fits.
     */
    private static final long STACK_BYTES = 64L * 1_024L * 1_024L;

    /**
     * Time a script that ignores its stop gets before its thread is given up.
     */
    @NotNull
    private static final Duration GRACE = Duration.ofSeconds(1L);

    /**
     * Least number of evaluation threads, however few processors the process sees.
     */
    private static final int MIN_THREADS = 8;

    /**
     * Prevents construction of the holder.
     *
     * @throws AssertionError always
     */
    private SharedEvaluator() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the shared evaluator.
     *
     * @return the one evaluator of the process, which no caller closes
     */
    @NotNull
    public static Evaluator get() {
        return Holder.EVALUATOR;
    }

    /**
     * Delays the creation of the evaluator until it is needed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Holder {

        /**
         * The shared evaluator.
         */
        @NotNull
        private static final Evaluator EVALUATOR = Evaluator.builder()
                .maxThreads(Math.max(MIN_THREADS, Runtime.getRuntime().availableProcessors()))
                .stackSize(STACK_BYTES)
                .unresponsiveGrace(GRACE)
                .build();

        /**
         * Prevents construction of the holder.
         *
         * @throws AssertionError always
         */
        private Holder() {
            throw new AssertionError("no instances");
        }
    }
}
