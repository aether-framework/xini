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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.load.XiniLimits;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the script call-depth range and mapping; enforcement is exercised when computed values are read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MaxScriptCallDepthLimitTest {

    @Test
    void boundaryDepthMapsToScriptLimits() {
        final XiniLimits limits = XiniLimits.defaults().withMaxScriptCallDepth(100_000);
        assertThat(limits.maxScriptCallDepth()).isEqualTo(100_000);
        assertThat(limits.script().maxCallDepth()).isEqualTo(100_000);
        assertThatThrownBy(() -> limits.withMaxScriptCallDepth(100_001))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
