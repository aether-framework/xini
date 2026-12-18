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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a script either begins or is given up, never both.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HandoverTest {

    @Test
    @DisplayName("a script that began is not cancelled by the wait, however long it runs")
    void begins() {
        final Handover handover = new Handover(Duration.ofNanos(1));

        assertThat(handover.begin()).isTrue();
        assertThat(handover.isCancelled()).isFalse();
        assertThat(handover.isOverdue()).isFalse();
        assertThat(handover.giveUp()).isFalse();
        assertThat(handover.begin()).isFalse();
    }

    @Test
    @DisplayName("after its patience the wait is cancelled, and a late script does not begin")
    void becomesOverdue() {
        final Handover handover = new Handover(Duration.ofNanos(1));
        final long start = System.nanoTime();
        while (System.nanoTime() - start < 1L) {
            Thread.onSpinWait();
        }

        assertThat(handover.isCancelled()).isTrue();
        assertThat(handover.isOverdue()).isTrue();
        assertThat(handover.begin()).isFalse();
        assertThat(handover.giveUp()).isTrue();
    }

    @Test
    @DisplayName("a script given up before its patience ended never begins")
    void isGivenUp() {
        final Handover handover = new Handover(Duration.ofHours(1));

        assertThat(handover.isCancelled()).isFalse();
        assertThat(handover.giveUp()).isTrue();
        assertThat(handover.giveUp()).isTrue();
        assertThat(handover.begin()).isFalse();
        assertThat(handover.isOverdue()).isFalse();
    }
}
