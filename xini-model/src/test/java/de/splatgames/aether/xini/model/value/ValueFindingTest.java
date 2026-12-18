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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies value-finding range, payload, severity and redaction contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueFindingTest {

    @Test
    @DisplayName("related findings shift both half-open ranges")
    void shiftsRanges() {
        final ValueFinding finding = new ValueFinding(ValueFinding.Kind.ELEMENT_TYPE_MISMATCH,
                2, 4, 0, 1, "int", "string", null);

        assertThat(finding.shifted(10)).isEqualTo(new ValueFinding(ValueFinding.Kind.ELEMENT_TYPE_MISMATCH,
                12, 14, 10, 11, "int", "string", null));
    }

    @Test
    @DisplayName("finding kinds distinguish errors from retained warnings")
    void distinguishesErrors() {
        final ValueFinding warning = new ValueFinding(ValueFinding.Kind.SUSPICIOUS_ESCAPE,
                1, 3, -1, -1, "\\n", null, null);
        final ValueFinding error = new ValueFinding(ValueFinding.Kind.BARE_ELEMENT,
                1, 3, -1, -1, "secret", null, null);

        assertAll(
                () -> assertThat(warning.isError()).isFalse(),
                () -> assertThat(error.isError()).isTrue(),
                () -> assertThat(warning.toString()).doesNotContain("\\n"),
                () -> assertThat(error.toString()).doesNotContain("secret"));
    }

    @Test
    @DisplayName("constructor rejects mismatched payloads and partial related ranges")
    void rejectsInvalidShapes() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new ValueFinding(
                        ValueFinding.Kind.BARE_ELEMENT, 0, 1, -1, -1, null, null, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new ValueFinding(
                        ValueFinding.Kind.DUPLICATE_MAP_KEY, 0, 1, 0, -1, "key", null, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new ValueFinding(
                        ValueFinding.Kind.UNKNOWN_ESCAPE, 2, 1, -1, -1, null, null, null)));
    }

    @Test
    @DisplayName("shift rejects negative and overflowing coordinates")
    void rejectsInvalidShift() {
        final ValueFinding finding = new ValueFinding(ValueFinding.Kind.UNKNOWN_ESCAPE,
                0, 1, -1, -1, null, null, null);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> finding.shifted(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> finding.shifted(Integer.MAX_VALUE)));
    }
}
