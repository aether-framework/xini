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
import de.splatgames.aether.xini.runtime.ScriptFailure;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies the failures of a call that waits for the writer lock of its configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CallFailuresTest {

    @Test
    @DisplayName("a wait that used up the deadline is XINI3015, a cancelled wait XINI3016, both naming the function")
    void namesTheCodes() {
        final XiniPath function = XiniPath.parse("pool.resize");

        final ScriptFailure busy = CallFailures.lockBusy(function, Duration.ofMillis(250L));
        final ScriptFailure cancelled = CallFailures.lockCancelled(function);

        assertAll(
                () -> assertThat(busy.code().id()).isEqualTo("XINI3015"),
                () -> assertThat(busy.kind()).isEqualTo(ScriptFailure.Kind.DEADLINE),
                () -> assertThat(busy.diagnostic().message().toPlainString()).contains("pool.resize"),
                () -> assertThat(cancelled.code().id()).isEqualTo("XINI3016"),
                () -> assertThat(cancelled.kind()).isEqualTo(ScriptFailure.Kind.CANCELLED),
                () -> assertThat(cancelled.diagnostic().message().toPlainString()).contains("pool.resize"));
    }

    @Test
    @DisplayName("null arguments are refused")
    void refusesNull() {
        assertAll(
                () -> assertThrows(NullPointerException.class, () -> CallFailures.lockBusy(null, Duration.ZERO)),
                () -> assertThrows(NullPointerException.class,
                        () -> CallFailures.lockBusy(XiniPath.parse("f"), null)),
                () -> assertThrows(NullPointerException.class, () -> CallFailures.lockCancelled(null)));
    }
}
