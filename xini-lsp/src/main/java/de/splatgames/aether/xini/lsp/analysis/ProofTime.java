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

package de.splatgames.aether.xini.lsp.analysis;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Tells how many changes one request may still check.
 *
 * <p>An editor asks at every move of the caret. So a request begins another check only when one that takes as long as
 * the longest load so far ends within 150 milliseconds of the start. The first check always runs, because without it a
 * long file would have no fix at all. Independent of the time, a request checks at most eight changes, and fewer in a
 * file of more than 500 lines.
 *
 * <h2>Thread safety</h2>
 * An instance serves one request on one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ProofTime {

    /**
     * Largest number of changes that one request checks.
     */
    static final int MAX_PROOFS = 8;

    /**
     * Lines of the largest file in which changes are checked.
     */
    private static final int MAX_LINES = 4_000;

    /**
     * Time after which no further check begins.
     */
    private static final long LIMIT = TimeUnit.MILLISECONDS.toNanos(150);

    /**
     * The clock, in nanoseconds.
     */
    @NotNull
    private final LongSupplier clock;

    /**
     * When the request began.
     */
    private final long start;

    /**
     * How many checks may still begin.
     */
    private int left;

    /**
     * Whether a check has begun.
     */
    private boolean hasBegun;

    /**
     * Duration of the longest load so far, or -1 before the first.
     */
    private long longest = -1;

    /**
     * Starts the time of a request.
     *
     * @param text the text of the file
     * @param clock the clock, in nanoseconds
     * @throws NullPointerException if an argument is {@code null}
     */
    ProofTime(@NotNull final String text, @NotNull final LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.start = clock.getAsLong();
        final long lines = Math.max(1, Objects.requireNonNull(text, "text").lines().limit(MAX_LINES + 1L).count());
        this.left = (int) Math.min(MAX_PROOFS, MAX_LINES / lines);
    }

    /**
     * Reports whether another check may be possible.
     *
     * @return whether the file is short enough and the request has checks left
     */
    boolean isChecked() {
        return this.left > 0;
    }

    /**
     * Reports whether there is time for some more loads.
     *
     * @param loads the number of loads
     * @return whether they end in time if each takes as long as the longest so far; {@code true} before the first load
     */
    boolean allows(final int loads) {
        return this.longest < 0 || this.clock.getAsLong() - this.start + this.longest * loads <= LIMIT;
    }

    /**
     * Begins a check if there is time for it.
     *
     * @return whether the check may run; {@code true} for the first one unless the file is too long
     */
    boolean begin() {
        if (this.left <= 0 || this.hasBegun && !this.allows(1)) {
            return false;
        }
        this.hasBegun = true;
        this.left--;
        return true;
    }

    /**
     * Reports whether the time of the request is over.
     *
     * @return whether it is
     */
    boolean isOver() {
        return this.clock.getAsLong() - this.start > LIMIT;
    }

    /**
     * Reads the clock before a load.
     *
     * @return the time to pass to {@link #loaded}
     */
    long now() {
        return this.clock.getAsLong();
    }

    /**
     * Remembers how long a load took.
     *
     * @param since the time before the load
     */
    void loaded(final long since) {
        this.longest = Math.max(this.longest, this.clock.getAsLong() - since);
    }
}
