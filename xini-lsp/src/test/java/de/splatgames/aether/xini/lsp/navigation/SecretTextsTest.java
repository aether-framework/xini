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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the cost and the cancellation of the comparison of documentation with secret values.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class SecretTextsTest {

    /**
     * Builds a value of nested interpolation openers.
     *
     * @param count how many openers
     * @return the source text of a secret value
     */
    @NotNull
    private static String nested(final int count) {
        return "'" + "${".repeat(count);
    }

    /**
     * Measures the time of creating the texts and comparing a long documentation with them.
     *
     * @param count how many openers the value has
     * @return nanoseconds
     */
    private static long time(final int count) {
        final String doc = "word ".repeat(count);
        final long start = System.nanoTime();
        final SecretTexts texts = new SecretTexts(List.of(nested(count)), true, Cancellation.none());
        texts.repeats(doc, true, Cancellation.none());
        return System.nanoTime() - start;
    }

    @Test
    @DisplayName("the cost of a value of nested openers and of a long documentation grows with their length")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void growsLinearly() {
        time(2_000);
        final long small = Math.max(time(20_000), 1_000_000L);
        final long large = time(40_000);
        assertThat(large).as("%d ns at n, %d ns at 2n", small, large).isLessThan(small * 3);
    }

    @Test
    @DisplayName("a request that is cancelled stops inside one long value")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void cancelsInsideOneValue() {
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatThrownBy(() -> new SecretTexts(List.of(nested(200_000)), true, source.token()))
                    .isInstanceOf(CancelledException.class);
        }
        final int[] polls = {0};
        final Cancellation later = () -> ++polls[0] > 1;
        assertThatThrownBy(() -> new SecretTexts(List.of("[" + "1,".repeat(100_000) + "]"), true, later))
                .isInstanceOf(CancelledException.class);
        try (CancellationSource source = CancellationSource.create()) {
            final SecretTexts texts = new SecretTexts(List.of("'abcd" + "${".repeat(10)), true, Cancellation.none());
            source.cancel();
            assertThatThrownBy(() -> texts.repeats("long text abcd", false, source.token()))
                    .isInstanceOf(CancelledException.class);
        }
    }
}
