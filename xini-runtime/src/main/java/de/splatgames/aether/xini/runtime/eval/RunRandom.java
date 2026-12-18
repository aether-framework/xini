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

import de.splatgames.aether.nodes.runtime.capability.GuestRandom;
import org.jetbrains.annotations.NotNull;

/**
 * The random source one run sees: a view of the stream of the executor that stops drawing once the run has ended.
 *
 * <p>A run that the executor abandons, because it did not answer its deadline, may still be executing on a thread the
 * executor no longer owns. Such a thread must not move the stream the later runs draw from, so the executor closes
 * the view when the run is over and every draw after that fails instead of reaching the stream.
 *
 * <p>The view is thread-safe. Draws go to the source one at a time, so a draw is never split by the close.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RunRandom implements GuestRandom {

    /**
     * The stream of the executor.
     */
    @NotNull
    private final GuestRandom source;

    /**
     * Whether the run has ended.
     */
    private boolean closed;

    /**
     * Creates the view.
     *
     * @param source the stream of the executor
     */
    RunRandom(@NotNull final GuestRandom source) {
        this.source = source;
    }

    /**
     * Ends the view; every later draw fails.
     */
    synchronized void close() {
        this.closed = true;
    }

    /**
     * Draws the next 64-bit value of the stream.
     *
     * @return the next value
     * @throws IllegalStateException if the run has ended
     */
    @Override
    public synchronized long nextLong() {
        this.open();
        return this.source.nextLong();
    }

    /**
     * Draws an integer below a bound from the stream.
     *
     * @param bound the exclusive positive upper bound
     * @return a value in {@code [0, bound)}
     * @throws IllegalStateException if the run has ended
     */
    @Override
    public synchronized int nextInt(final int bound) {
        this.open();
        return this.source.nextInt(bound);
    }

    /**
     * Draws a double in {@code [0, 1)} from the stream.
     *
     * @return the next value
     * @throws IllegalStateException if the run has ended
     */
    @Override
    public synchronized double nextDouble() {
        this.open();
        return this.source.nextDouble();
    }

    /**
     * Fails when the run has ended.
     *
     * @throws IllegalStateException if the run has ended
     */
    private void open() {
        if (this.closed) {
            throw new IllegalStateException("the run has ended");
        }
    }
}
