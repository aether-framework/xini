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
package de.splatgames.aether.xini.model.load;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies finite model load limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoadLimitsTest {
    @Test
    @DisplayName("default and strict presets expose their literal bounds")
    void presets() {
        final LoadLimits defaults = LoadLimits.defaults();
        final LoadLimits strict = LoadLimits.strict();
        assertAll(
                () -> assertThat(defaults.maxIncludeDepth()).isEqualTo(16),
                () -> assertThat(defaults.maxFiles()).isEqualTo(256),
                () -> assertThat(defaults.maxFileBytes()).isEqualTo(1_048_576),
                () -> assertThat(defaults.maxTotalBytes()).isEqualTo(16_777_216L),
                () -> assertThat(defaults.maxKeys()).isEqualTo(100_000),
                () -> assertThat(defaults.maxHeaderSymbols()).isEqualTo(1_024),
                () -> assertThat(defaults.maxIncludeRequests()).isEqualTo(10_000),
                () -> assertThat(defaults.maxLoadSteps()).isEqualTo(10_000_000L),
                () -> assertThat(strict.maxIncludeDepth()).isEqualTo(4),
                () -> assertThat(strict.maxFiles()).isEqualTo(32),
                () -> assertThat(strict.maxKeys()).isEqualTo(10_000),
                () -> assertThat(strict.maxIncludeRequests()).isEqualTo(1_000));
    }

    @Test
    @DisplayName("copy methods validate their inclusive finite ranges")
    void copyRanges() {
        final LoadLimits limits = LoadLimits.defaults().withMaxIncludeDepth(0).withMaxFiles(1)
                .withMaxFileBytes(1).withMaxTotalBytes(1).withMaxKeys(1).withMaxHeaderSymbols(1)
                .withMaxIncludeRequests(1).withMaxLoadSteps(1);
        assertAll(
                () -> assertThat(limits.maxLoadSteps()).isEqualTo(1),
                () -> assertThat(limits.maxIncludeRequests()).isEqualTo(1),
                () -> assertThat(LoadLimits.defaults().maxKeys()).isEqualTo(100_000),
                () -> assertThatThrownBy(() -> limits.withMaxKeys(0)).isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxKeys must be in [1, 1000000]: 0"),
                () -> assertThatThrownBy(() -> limits.withMaxIncludeRequests(0))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> limits.withMaxIncludeRequests(1_000_001))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThat(limits.withMaxIncludeRequests(1_000_000).maxIncludeRequests())
                        .isEqualTo(1_000_000));
    }
}
