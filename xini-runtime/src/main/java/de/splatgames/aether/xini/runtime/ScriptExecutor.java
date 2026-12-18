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

package de.splatgames.aether.xini.runtime;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;

/**
 * Executes bounded checked-script work behind a host-selectable execution boundary.
 *
 * <p>Every request produces one outcome per target in request order. A language trap, resource limit, deadline,
 * cancellation, internal defect or worker failure is represented by {@link ScriptOutcome.Trapped}; these conditions do
 * not escape as Java exceptions. A {@link VirtualMachineError} of the calling process does, above all an
 * {@link OutOfMemoryError}, except that a script which uses up its stack is a trapped outcome. There is then no
 * response and no further target runs, but the executor stays usable. Implementations observe both
 * {@link ExecutionRequest#cancellation()} and interruption of the calling thread. An observed interrupt is
 * cancellation and its interrupt status is restored before return.
 *
 * <p>Implementations are thread-safe. {@link #close()} is idempotent and releases resources owned by the executor.
 * Calls begun after closure fail with {@link IllegalStateException}; closing may coordinate with in-flight calls but
 * must remain bounded by implementation policy. A host may supply an in-process or isolated implementation. Callers at
 * a facade boundary validate every returned response with {@link ExecutionResponse#answers(ExecutionRequest)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public interface ScriptExecutor extends AutoCloseable {

    /**
     * Executes one bounded request and waits for all target outcomes.
     *
     * @param request validated work, limits, overlay and cancellation
     * @return one outcome per request target in request order
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws IllegalStateException if the executor has been closed
     */
    @NotNull
    @Blocking
    ExecutionResponse execute(@NotNull final ExecutionRequest request);

    /**
     * Reports whether the reads of every outcome are complete: the request's own and, for each computed key an
     * evaluation read, those behind that key are known to the configuration.
     *
     * <p>A configuration asks this to decide what a change reaches. With complete reads it keeps the values a change
     * does not reach and runs only the checks that read a changed key. Without them it evaluates every computed key
     * again when it is read after a change, and runs every check again in every commit; inside one published state a
     * value is still evaluated once. The answer is the same for the whole life of the executor.
     *
     * @return {@code false} unless the implementation overrides it; an executor that evaluates in the process of the
     *         configuration through its program, or delegates to one that does, may return {@code true}
     */
    default boolean reportsReads() {
        return false;
    }

    /**
     * Returns how long one request with one target may take, if the deadline of its limits does not say so.
     *
     * <p>The evaluations of a configuration run one after the other, and a script that waits for another one waits for
     * the request of that script, not for its own deadline. Under an executor whose requests are bounded by their
     * deadlines the two are the same, and a wait that uses up the deadline fails with {@code XINI3015}. An executor
     * that needs time beside the script, for example to start a process and load the files there, returns the longest
     * time a request takes with all of it; a waiting read or call then waits that long and fails with
     * {@code XINI3027} afterwards. The time applies to one wait, so with several threads in front of it a read may
     * give up although each of their requests ended in time. The answer is the same for the whole life of the
     * executor.
     *
     * @return a positive duration, or {@code null}, the default, if the deadline of a request bounds it
     */
    @Nullable
    default Duration requestBoundOrNull() {
        return null;
    }

    /**
     * Idempotently releases resources owned by this executor.
     */
    @Override
    void close();
}
