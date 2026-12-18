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

package de.splatgames.aether.xini.store;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Timeout;

import java.util.Arrays;

/**
 * Fuzzes the bounded save generator through independent contract oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SavePropertyFuzzTest {

    /**
     * Generates one bounded fixture and checks the complete deterministic save property.
     *
     * @param data arbitrary fuzz bytes
     */
    @FuzzTest(maxDuration = "30s")
    @Timeout(60)
    void savePreservesTheContract(@NotNull final FuzzedDataProvider data) {
        final byte[] remaining = data.consumeRemainingAsBytes();
        final byte[] input = Arrays.copyOf(remaining, Math.min(remaining.length, SaveCorpus.MAX_INPUT));
        SavePropertyTest.check(input);
    }

    /**
     * Generates one quantity key and checks that its saved literal has the requested count.
     *
     * @param data arbitrary fuzz bytes
     */
    @FuzzTest(maxDuration = "30s")
    @Timeout(60)
    void respelledQuantityKeepsTheCount(@NotNull final FuzzedDataProvider data) {
        final byte[] remaining = data.consumeRemainingAsBytes();
        SaveQuantityPropertyTest.check(Arrays.copyOf(remaining,
                Math.min(remaining.length, QuantityCorpus.MAX_INPUT)));
    }
}
