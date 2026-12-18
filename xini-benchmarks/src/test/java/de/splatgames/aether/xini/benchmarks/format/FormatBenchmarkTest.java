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

package de.splatgames.aether.xini.benchmarks.format;

import de.splatgames.aether.xini.format.XiniFormatResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Runs the format benchmarks once outside JMH for both inputs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class FormatBenchmarkTest {

    @Test
    @DisplayName("formats the compact input and leaves the formatted input unchanged, twice, for both inputs")
    void bothInputsFormatAndStayUnchanged() {
        for (final String input : new String[]{"typed", "scripted"}) {
            final FormatBenchmark.Input state = new FormatBenchmark.Input();
            state.input = input;
            try {
                state.setUp();
                final FormatBenchmark benchmark = new FormatBenchmark();
                final XiniFormatResult changed = benchmark.formatChanged(state);
                final XiniFormatResult again = benchmark.formatChanged(state);
                final XiniFormatResult unchanged = benchmark.formatUnchanged(state);
                final XiniFormatResult unchangedAgain = benchmark.formatUnchanged(state);
                assertAll(
                        () -> assertThat(changed.status()).isEqualTo(XiniFormatResult.Status.FORMATTED),
                        () -> assertThat(changed.succeeded()).isTrue(),
                        () -> assertThat(changed.diagnostics()).isEmpty(),
                        () -> assertThat(again.text()).isEqualTo(changed.text()),
                        () -> assertThat(unchanged.status()).isEqualTo(XiniFormatResult.Status.UNCHANGED),
                        () -> assertThat(unchanged.succeeded()).isTrue(),
                        () -> assertThat(unchanged.diagnostics()).isEmpty(),
                        () -> assertThat(unchangedAgain.status()).isEqualTo(XiniFormatResult.Status.UNCHANGED),
                        () -> assertThat(unchanged.text()).isEqualTo(changed.text()));
            } finally {
                state.tearDown();
            }
        }
    }

    @Test
    @DisplayName("the formatted typed input restores the spaced key lines")
    void typedOutputIsSpaced() {
        final FormatBenchmark.Input state = new FormatBenchmark.Input();
        state.input = "typed";
        try {
            state.setUp();
            assertThat(new FormatBenchmark().formatChanged(state).text())
                    .startsWith("#xini 1\n[service_0]\nport = 8000\nname = \"service-0\"\n");
        } finally {
            state.tearDown();
        }
    }

    @Test
    @DisplayName("rejects an unknown input name")
    void rejectsUnknownInput() {
        final FormatBenchmark.Input state = new FormatBenchmark.Input();
        state.input = "plain";
        try {
            assertThatIllegalArgumentException().isThrownBy(state::setUp);
        } finally {
            state.tearDown();
        }
    }

    @Test
    @DisplayName("tears down harmlessly before setup and refuses the units afterwards")
    void teardownBeforeSetupIsHarmless() {
        final FormatBenchmark.Input state = new FormatBenchmark.Input();
        assertAll(
                () -> assertThatCode(state::tearDown).doesNotThrowAnyException(),
                () -> assertThatIllegalStateException().isThrownBy(state::unformatted));
    }
}
