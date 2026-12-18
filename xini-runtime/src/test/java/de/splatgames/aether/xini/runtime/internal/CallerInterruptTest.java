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

package de.splatgames.aether.xini.runtime.internal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that an interrupt of the caller is remembered and given back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CallerInterruptTest {

    @AfterEach
    void clearInterrupt() {
        final boolean _ = Thread.interrupted();
    }

    @Test
    @DisplayName("an interrupt that something else cleared is set again")
    void restores() {
        final CallerInterrupt interrupt = new CallerInterrupt();
        Thread.currentThread().interrupt();

        assertThat(interrupt.observe()).isTrue();
        assertThat(Thread.interrupted()).isTrue();
        assertThat(interrupt.observe()).isTrue();
        assertThat(Thread.currentThread().isInterrupted()).isFalse();

        interrupt.restore();
        assertThat(Thread.interrupted()).isTrue();
    }

    @Test
    @DisplayName("a thread that was not interrupted stays so")
    void restoresNothing() {
        final CallerInterrupt interrupt = new CallerInterrupt();

        assertThat(interrupt.observe()).isFalse();
        interrupt.restore();
        assertThat(Thread.interrupted()).isFalse();
    }
}
