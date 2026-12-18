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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cancellation polling while bytes are delivered.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PollingInputStreamTest {

    @Test
    @DisplayName("the token is checked before the first read")
    void checksBeforeFirstRead() throws IOException {
        final AtomicInteger checks = new AtomicInteger();
        final PollingInputStream stream = new PollingInputStream(new ByteArrayInputStream(new byte[]{1}),
                () -> {
                    checks.incrementAndGet();
                    return false;
                });

        assertThat(stream.read()).isEqualTo(1);
        assertThat(checks).hasValue(1);
    }

    @Test
    @DisplayName("the token is checked once before reading and at every delivered mebibyte")
    void checksAfterEachMebibyte() throws IOException {
        final AtomicInteger checks = new AtomicInteger();
        final PollingInputStream stream = new PollingInputStream(new ByteArrayInputStream(new byte[3 * 1_048_576]),
                () -> {
                    checks.incrementAndGet();
                    return false;
                });
        final byte[] buffer = new byte[65_536];
        while (stream.read(buffer, 0, buffer.length) >= 0) {
            // Reading to EOF triggers the check at the final delivered-byte threshold.
        }

        assertThat(checks).hasValue(4);
    }

    @Test
    @DisplayName("closing the polling view does not close its caller-owned stream")
    void doesNotOwnTheStream() throws IOException {
        final TrackingStream delegate = new TrackingStream();
        final PollingInputStream stream = new PollingInputStream(delegate, () -> false);

        stream.close();
        stream.close();

        assertAll(
                () -> assertThat(delegate.closeCount).isZero(),
                () -> assertThat(stream.read()).isEqualTo(-1));
    }

    /**
     * Counts close calls without providing content.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TrackingStream extends ByteArrayInputStream {

        /**
         * Number of close calls.
         */
        private int closeCount;

        /**
         * Creates an empty stream.
         */
        private TrackingStream() {
            super(new byte[0]);
        }

        /**
         * Records closure without changing readability.
         */
        @Override
        public void close() {
            this.closeCount++;
        }
    }
}
