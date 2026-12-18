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

import com.sun.management.ThreadMXBean;
import org.jetbrains.annotations.NotNull;

import java.lang.management.ManagementFactory;
import java.util.Objects;

/**
 * Bounds the memory that test work allocates.
 *
 * <p>The bytes allocated by the calling thread are counted, whether they are still in use or not. The number does not
 * depend on the load of the machine or on garbage collection. Work on other threads is not counted.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AllocatedBytes {

    /**
     * Counts the bytes allocated by threads.
     */
    private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private AllocatedBytes() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs work on the calling thread and judges its allocations afterwards.
     *
     * @param limit number of bytes the work may allocate
     * @param work work to run
     * @throws AssertionError if the work allocates more or allocations are not counted
     * @throws Exception if the work fails
     */
    public static void within(final long limit, @NotNull final ProcessorTime.Work work) throws Exception {
        Objects.requireNonNull(work, "work");
        final long before = THREADS.getCurrentThreadAllocatedBytes();
        if (before < 0L) {
            throw new AssertionError("the allocations of threads are not counted here, so no limit can be checked");
        }
        work.run();
        final long allocated = THREADS.getCurrentThreadAllocatedBytes() - before;
        if (allocated > limit) {
            throw new AssertionError("the work allocated " + allocated + " bytes, the limit is " + limit + " bytes");
        }
    }
}
