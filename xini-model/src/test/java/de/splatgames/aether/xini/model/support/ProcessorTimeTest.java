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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the test helper judges work by its processor time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProcessorTimeTest {

    @Test
    @DisplayName("time spent waiting does not count against the limit")
    void waitingIsFree() {
        final AtomicBoolean done = new AtomicBoolean();

        ProcessorTime.within(Duration.ofMillis(300), () -> {
            Thread.sleep(600);
            done.set(true);
        });

        assertThat(done).isTrue();
    }

    @Test
    @DisplayName("work that computes beyond the limit fails")
    void computingBeyondLimitFails() {
        assertThatThrownBy(() -> ProcessorTime.within(Duration.ofMillis(50), () -> {
            while (!Thread.currentThread().isInterrupted()) {
                Thread.onSpinWait();
            }
        })).isInstanceOf(AssertionError.class).hasMessageContaining("the limit is 50 ms");
    }

    @Test
    @DisplayName("work that ended beyond the limit before anybody looked fails")
    void overrunAfterTheFactFails() {
        assertThatThrownBy(() -> ProcessorTime.within(Duration.ZERO, () -> {
            // thread times can advance in steps of many milliseconds
            final long start = System.nanoTime();
            while (ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() == 0L
                    && System.nanoTime() - start < Duration.ofSeconds(10).toNanos()) {
                Thread.onSpinWait();
            }
        })).isInstanceOf(AssertionError.class).hasMessageContaining("the limit is 0 ms");
    }

    @Test
    @DisplayName("work that waits beyond the hang bound fails")
    void hangFails() {
        final CountDownLatch never = new CountDownLatch(1);

        assertThatThrownBy(() -> ProcessorTime.within(Duration.ofSeconds(10), Duration.ofMillis(200), 0L,
                () -> never.await(60, TimeUnit.SECONDS)))
                .isInstanceOf(AssertionError.class).hasMessageStartingWith("the work did not end");
    }

    @Test
    @DisplayName("the hang bound ends work before a silent build is stopped")
    void hangBoundIsBelowSilenceBound() {
        assertThat(ProcessorTime.HANG).isLessThanOrEqualTo(Duration.ofSeconds(90));
    }

    @Test
    @DisplayName("a processor time that was not measured fails instead of passing every limit")
    void unmeasuredTimeFails() {
        assertAll(
                () -> assertThat(ProcessorTime.measured(0L)).isZero(),
                () -> assertThatThrownBy(() -> ProcessorTime.measured(-1L)).isInstanceOf(AssertionError.class)
                        .hasMessageContaining("is not measured"));
    }

    @Test
    @DisplayName("work that allocates beyond its limit fails")
    void allocatingBeyondLimitFails() {
        final AtomicReference<byte[]> kept = new AtomicReference<>();

        assertAll(
                () -> AllocatedBytes.within(1L << 20, () -> kept.set(new byte[1 << 10])),
                () -> assertThatThrownBy(() -> AllocatedBytes.within(1L << 20, () -> kept.set(new byte[1 << 21])))
                        .isInstanceOf(AssertionError.class).hasMessageContaining("the limit is 1048576 bytes"));
    }

    @Test
    @DisplayName("a failure of the work reaches the test")
    void failuresAreRethrown() {
        final AssertionError error = new AssertionError("wrong");
        final IllegalStateException unchecked = new IllegalStateException("state");
        final IOException checked = new IOException("io");

        assertAll(
                () -> assertThatThrownBy(() -> ProcessorTime.within(Duration.ofSeconds(10), () -> {
                    throw error;
                })).isSameAs(error),
                () -> assertThatThrownBy(() -> ProcessorTime.within(Duration.ofSeconds(10), () -> {
                    throw unchecked;
                })).isSameAs(unchecked),
                () -> assertThatThrownBy(() -> ProcessorTime.within(Duration.ofSeconds(10), () -> {
                    throw checked;
                })).isInstanceOf(AssertionError.class).hasCause(checked));
    }
}
