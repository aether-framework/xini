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

package de.splatgames.aether.xini.runtime.host;

import de.splatgames.aether.nodes.runtime.capability.GuestRandom;
import org.jetbrains.annotations.NotNull;

/**
 * Serves one seeded random stream to several threads.
 *
 * <p>The framework's seeded stream is confined to one thread, while one load hands its capabilities to every script
 * run of the loaded file, on any thread. Every draw therefore takes a lock around the stream. {@link #nextInt(int)}
 * and {@link #nextDouble()} hold the lock for the whole draw, so that a rejection loop of {@code nextInt} consumes
 * consecutive values of the stream and a single thread draws exactly the values of
 * {@link GuestRandom#seeded(long)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LockedRandom implements GuestRandom {

    /**
     * Monitor guarding {@link #stream}.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Seeded stream, read and advanced under {@link #lock} only.
     */
    @NotNull
    private final GuestRandom stream;

    /**
     * Starts a stream at a seed.
     *
     * @param seed the seed
     */
    LockedRandom(final long seed) {
        this.stream = GuestRandom.seeded(seed);
    }

    /**
     * Draws the next value of the stream under the lock.
     *
     * @return the next value
     */
    @Override
    public long nextLong() {
        synchronized (this.lock) {
            return this.stream.nextLong();
        }
    }

    /**
     * Draws a value below a bound under the lock, consuming consecutive values of the stream.
     *
     * @param bound the exclusive positive bound
     * @return a value in {@code [0, bound)}
     * @throws IllegalArgumentException if {@code bound} is not positive
     */
    @Override
    public int nextInt(final int bound) {
        synchronized (this.lock) {
            return this.stream.nextInt(bound);
        }
    }

    /**
     * Draws a value in {@code [0, 1)} under the lock.
     *
     * @return the value
     */
    @Override
    public double nextDouble() {
        synchronized (this.lock) {
            return this.stream.nextDouble();
        }
    }

    /**
     * Names the kind of stream and never its seed.
     *
     * @return {@code GuestRandom.seeded}
     */
    @NotNull
    @Override
    public String toString() {
        return "GuestRandom.seeded";
    }
}
