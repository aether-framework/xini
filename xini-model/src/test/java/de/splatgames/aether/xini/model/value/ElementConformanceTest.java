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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.xini.model.type.XiniType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies positioned element-conformance failures and their confidential display.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ElementConformanceTest {

    @Test
    @DisplayName("element failure retains its range and hides offending text in display")
    void retainsRangeWithoutDisplayingValue() {
        final String marker = "ZXQJPRIVATE";
        final Conformance failure = Conformance.failure(Conformance.Outcome.UNKNOWN_UNIT,
                new XiniValue.Text(marker, XiniType.STRING, marker), XiniType.INT, "", 0);
        final ElementConformance element = new ElementConformance(12, 16, failure);

        assertThat(element.start()).isEqualTo(12);
        assertThat(element.end()).isEqualTo(16);
        assertThat(element.conformance()).isSameAs(failure);
        assertThat(element).hasToString("ElementConformance[12..16, UNKNOWN_UNIT]");
        assertThat(element.toString()).doesNotContain(marker);
    }

    @Test
    @DisplayName("element failure rejects null invalid ranges and conforming results")
    void validatesConstruction() {
        final Conformance failure = Conformance.failure(Conformance.Outcome.MISMATCH,
                XiniValue.of("bad"), XiniType.INT, "", -1);
        assertThatNullPointerException().isThrownBy(() -> new ElementConformance(0, 0, null));
        assertThatThrownBy(() -> new ElementConformance(-1, 0, failure))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ElementConformance(2, 1, failure))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ElementConformance(0, 1, Conformance.conforming(XiniValue.of(1))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
