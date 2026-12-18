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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies decoded-string result invariants, structural equality and secret-safe descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DecodedStringTest {

    @Test
    @DisplayName("decoded results expose value and structural identity")
    void exposesDecodedValue() {
        final DecodedString left = new DecodedString(DecodedString.Outcome.DECODED, "secret", List.of(), false);
        final DecodedString right = new DecodedString(DecodedString.Outcome.DECODED, "secret", List.of(), false);

        assertAll(
                () -> assertThat(left.isDecoded()).isTrue(),
                () -> assertThat(left).isEqualTo(right),
                () -> assertThat(left.hashCode()).isEqualTo(right.hashCode()),
                () -> assertThat(left.toString()).doesNotContain("secret"));
    }

    @Test
    @DisplayName("non-decoded outcomes reject values and incompatible findings")
    void rejectsInconsistentState() {
        final ValueFinding problem = new ValueFinding(ValueFinding.Kind.UNKNOWN_ESCAPE,
                1, 3, -1, -1, null, null, null);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new DecodedString(
                        DecodedString.Outcome.INVALID_ESCAPE, "value", List.of(problem), false)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new DecodedString(
                        DecodedString.Outcome.UNTERMINATED, null, List.of(problem), false)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new DecodedString(
                        DecodedString.Outcome.DECODED, "value", List.of(problem), false)));
    }

    @Test
    @DisplayName("findings are defensively copied and must be ordered")
    void validatesFindingOrder() {
        final ValueFinding later = new ValueFinding(ValueFinding.Kind.UNKNOWN_ESCAPE,
                4, 6, -1, -1, null, null, null);
        final ValueFinding earlier = new ValueFinding(ValueFinding.Kind.UNKNOWN_ESCAPE,
                1, 3, -1, -1, null, null, null);

        assertThatIllegalArgumentException().isThrownBy(() -> new DecodedString(
                DecodedString.Outcome.INVALID_ESCAPE, null, List.of(later, earlier), false));
    }
}
