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

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Bounds the time a script waits for an evaluation thread.
 *
 * <p>As a cancellation it is requested once the patience is over while the script has not begun, and stays requested.
 * The states exclude each other: a script that has begun is never cancelled by it, and one that was given up never
 * begins. The caller and the evaluation thread share an instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Handover implements Cancellation {

    /**
     * Time of the hand-over in the terms of {@link System#nanoTime()}.
     */
    private final long since;

    /**
     * Longest time until the script begins, in nanoseconds.
     */
    private final long patience;

    /**
     * Progress of the hand-over.
     */
    @NotNull
    private final AtomicReference<State> state;

    /**
     * Hands a script over now.
     *
     * @param patience longest time until it begins
     */
    Handover(@NotNull final Duration patience) {
        this.since = System.nanoTime();
        this.patience = patience.toNanos();
        this.state = new AtomicReference<>(State.WAITING);
    }

    /**
     * Claims the script for the evaluation thread.
     *
     * @return {@code false} if the script was given up and must not run
     */
    boolean begin() {
        return this.state.compareAndSet(State.WAITING, State.BEGUN);
    }

    /**
     * Gives the script up unless it has begun.
     *
     * @return {@code true} if the script never ran and never will
     */
    boolean giveUp() {
        return this.state.compareAndSet(State.WAITING, State.GIVEN_UP) || this.state.get() != State.BEGUN;
    }

    /**
     * Reports whether the patience ended before the script began.
     *
     * @return {@code true} after the wait was too long
     */
    boolean isOverdue() {
        return this.state.get() == State.OVERDUE;
    }

    /**
     * Reports whether the wait for a thread is over, and ends it when its time has come.
     *
     * @return {@code true} if the patience ended before the script began
     */
    @Override
    public boolean isCancelled() {
        if (this.state.get() == State.WAITING && System.nanoTime() - this.since >= this.patience) {
            this.state.compareAndSet(State.WAITING, State.OVERDUE);
        }
        return this.isOverdue();
    }

    /**
     * Progress of a hand-over.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum State {

        /**
         * No evaluation thread has taken the script.
         */
        WAITING,

        /**
         * The script has begun.
         */
        BEGUN,

        /**
         * The patience ended first.
         */
        OVERDUE,

        /**
         * The caller left for another reason.
         */
        GIVEN_UP
    }
}
