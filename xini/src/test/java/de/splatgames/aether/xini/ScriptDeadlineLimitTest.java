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

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the script deadline range and mapping; enforcement is exercised when computed values are read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptDeadlineLimitTest {

    @Test
    void oneNanosecondAndOneHourAreAccepted() {
        final XiniLimits minimum = XiniLimits.defaults().withScriptDeadline(Duration.ofNanos(1));
        final XiniLimits maximum = minimum.withScriptDeadline(Duration.ofHours(1));
        assertThat(minimum.scriptDeadline()).isEqualTo(Duration.ofNanos(1));
        assertThat(maximum.script().deadline()).isEqualTo(Duration.ofHours(1));
        assertThatThrownBy(() -> maximum.withScriptDeadline(Duration.ofHours(1).plusNanos(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
