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

package de.splatgames.aether.xini.model.load.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * Adds bounded cancellation polling to an input stream without taking ownership of it.
 *
 * <p>The token is checked before the first read and after every additional mebibyte delivered. The interval matches the
 * framework file-system resolver so file and class-path reads offer the same cancellation granularity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PollingInputStream extends FilterInputStream {

    /**
     * Delivered-byte interval between cancellation checks.
     */
    private static final long POLL_INTERVAL = 1_048_576L;

    /**
     * Cooperative token checked by read operations.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Number of bytes delivered to the caller.
     */
    private long delivered;

    /**
     * Delivered-byte threshold for the next check.
     */
    private long nextCheck;

    /**
     * Wraps a stream without owning or closing it.
     *
     * @param in the stream to read
     * @param cancellation the token to poll
     * @throws NullPointerException if an argument is {@code null}
     */
    public PollingInputStream(@NotNull final InputStream in, @NotNull final Cancellation cancellation) {
        super(Objects.requireNonNull(in, "in"));
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Checks cancellation when the next delivered-byte threshold has been reached.
     */
    private void poll() {
        if (this.delivered >= this.nextCheck) {
            this.cancellation.checkCancelled();
            this.nextCheck = (this.delivered / POLL_INTERVAL + 1L) * POLL_INTERVAL;
        }
    }

    /**
     * Reads one byte after any due cancellation check.
     *
     * @return the unsigned byte, or {@code -1} at end of stream
     * @throws IOException if the delegate read fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Override
    public int read() throws IOException {
        this.poll();
        final int result = super.read();
        if (result >= 0) {
            this.delivered++;
        }
        return result;
    }

    /**
     * Reads a byte range after any due cancellation check.
     *
     * @param bytes the destination buffer
     * @param offset the first destination index
     * @param length the maximum byte count
     * @return the delivered count, or {@code -1} at end of stream
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws IndexOutOfBoundsException if the range is outside the array
     * @throws IOException if the delegate read fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Override
    public int read(@NotNull final byte @NotNull [] bytes, final int offset, final int length) throws IOException {
        this.poll();
        final int count = super.read(bytes, offset, length);
        if (count > 0) {
            this.delivered += count;
        }
        return count;
    }

    /**
     * Leaves the caller-owned delegate open.
     */
    @Override
    public void close() {
        // Ownership remains with the caller that opened the underlying resource.
    }
}
