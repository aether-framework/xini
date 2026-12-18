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
 * Verifies inferred-value state invariants, structural identity and redacted descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InferredValueTest {

    @Test
    @DisplayName("successful bare inference retains classification and value")
    void exposesBareResult() {
        final InferredValue inferred = ValueInference.inferBare("42", 7);

        assertAll(
                () -> assertThat(inferred.form()).isEqualTo(InferredValue.Form.BARE),
                () -> assertThat(inferred.status()).isEqualTo(InferredValue.Status.VALUE),
                () -> assertThat(inferred.value()).isNotNull().extracting(XiniValue::toJava).isEqualTo(42),
                () -> assertThat(inferred.literal()).isNotNull(),
                () -> assertThat(inferred.steps()).isEqualTo(1),
                () -> assertThat(inferred.toString()).doesNotContain("42"));
    }

    @Test
    @DisplayName("results compare structurally without exposing finding payloads")
    void comparesStructurally() {
        final ValueFinding finding = new ValueFinding(ValueFinding.Kind.BARE_ELEMENT,
                1, 4, -1, -1, "secret", null, null);
        final InferredValue left = new InferredValue(InferredValue.Form.LIST, InferredValue.Status.REJECTED,
                null, null, List.of(finding), false, 2);
        final InferredValue right = new InferredValue(InferredValue.Form.LIST, InferredValue.Status.REJECTED,
                null, null, List.of(finding), false, 2);

        assertAll(
                () -> assertThat(left).isEqualTo(right),
                () -> assertThat(left.hashCode()).isEqualTo(right.hashCode()),
                () -> assertThat(left.toString()).doesNotContain("secret"));
    }

    @Test
    @DisplayName("constructor rejects inconsistent status and bare classification")
    void rejectsInconsistentState() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new InferredValue(
                        InferredValue.Form.STRING, InferredValue.Status.VALUE, null, null, List.of(), false, 1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new InferredValue(
                        InferredValue.Form.BARE, InferredValue.Status.SYNTAX, null, null, List.of(), false, 1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new InferredValue(
                        InferredValue.Form.LIST, InferredValue.Status.REJECTED, null, null, List.of(), false, 0)));
    }
}
