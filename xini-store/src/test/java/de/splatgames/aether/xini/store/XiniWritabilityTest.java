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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the complete writability truth table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniWritabilityTest {

    @Test
    @DisplayName("canSet accepts only writable and volatile-only verdicts")
    void exposesCanSetTruthTable() {
        assertThat(XiniWritability.values()).extracting(XiniWritability::canSet).containsExactly(
                true, true, false, false, false, false, false, false);
    }

    @Test
    @DisplayName("source verdicts are exactly the four file outcomes")
    void exposesSourceVerdictTruthTable() {
        assertThat(XiniWritability.values()).extracting(XiniWritability::isSourceVerdict).containsExactly(
                true, false, false, false, true, true, true, false);
    }
}
