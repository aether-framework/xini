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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Counts how often the computed keys of one configuration were evaluated and how often a cell answered instead.
 *
 * <p>One log serves a configuration and every state derived from it. An evaluation is counted when the body of a key
 * begins, for a host request and for a nested read alike, whether it ends with a result or not; a hit is counted when
 * a settled cell answers a read. The counters only grow.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use. A reader may see the counts of a run that is still going on.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ComputedCells#log()
 */
@ApiStatus.Experimental
public final class EvaluationLog {

    /**
     * Evaluations per key.
     */
    @NotNull
    private final ConcurrentMap<XiniPath, LongAdder> evaluations = new ConcurrentHashMap<>();

    /**
     * Answers from a cell per key.
     */
    @NotNull
    private final ConcurrentMap<XiniPath, LongAdder> hits = new ConcurrentHashMap<>();

    /**
     * Evaluations of all keys.
     */
    @NotNull
    private final LongAdder total = new LongAdder();

    /**
     * Creates an empty log.
     */
    EvaluationLog() {
    }

    /**
     * Returns how often the body of a key began.
     *
     * @param key path of a computed key
     * @return the number of evaluations, {@code 0} for a key never evaluated
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Range(from = 0, to = Long.MAX_VALUE)
    public long evaluations(@NotNull final XiniPath key) {
        final LongAdder count = this.evaluations.get(Objects.requireNonNull(key, "key"));
        return count == null ? 0L : count.sum();
    }

    /**
     * Returns how often a settled cell answered a read of a key.
     *
     * @param key path of a computed key
     * @return the number of hits, {@code 0} for a key never answered from its cell
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Range(from = 0, to = Long.MAX_VALUE)
    public long hits(@NotNull final XiniPath key) {
        final LongAdder count = this.hits.get(Objects.requireNonNull(key, "key"));
        return count == null ? 0L : count.sum();
    }

    /**
     * Returns how often the body of any key began.
     *
     * @return the number of evaluations of all keys
     */
    @Range(from = 0, to = Long.MAX_VALUE)
    public long total() {
        return this.total.sum();
    }

    /**
     * Counts one evaluation.
     *
     * @param key path of the key whose body begins
     */
    void evaluated(@NotNull final XiniPath key) {
        this.evaluations.computeIfAbsent(key, _ -> new LongAdder()).increment();
        this.total.increment();
    }

    /**
     * Counts one answer from a cell.
     *
     * @param key path of the key whose cell answered
     */
    void hit(@NotNull final XiniPath key) {
        this.hits.computeIfAbsent(key, _ -> new LongAdder()).increment();
    }

    /**
     * Describes the log.
     *
     * @return the total number of evaluations
     */
    @NotNull
    @Override
    public String toString() {
        return "EvaluationLog[total=" + this.total.sum() + ']';
    }
}
