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

package de.splatgames.aether.xini.runtime;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable ordered executor responses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionResponseTest {

    @Test
    @DisplayName("responses preserve request-order outcomes as an immutable snapshot")
    void preservesOutcomes() {
        final ScriptOutcome first = ScriptOutcome.value(XiniValue.of(1), ScriptStats.none());
        final ScriptOutcome second = ScriptOutcome.nothing(ScriptStats.none());
        final List<ScriptOutcome> input = new java.util.ArrayList<>(List.of(first, second));
        final ExecutionResponse response = ExecutionResponse.of(input);
        input.clear();

        assertAll(
                () -> assertThat(response.outcomes()).containsExactly(first, second),
                () -> assertThat(response.outcome(0)).isSameAs(first),
                () -> assertThat(response.outcome(1)).isSameAs(second),
                () -> assertThatThrownBy(() -> response.outcomes().add(first))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> response.outcome(2))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("response lists are nonempty bounded and contain no nulls")
    void validatesOutcomes() {
        final ScriptOutcome outcome = ScriptOutcome.nothing(ScriptStats.none());

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ExecutionResponse.of(List.of()))
                        .withMessage("outcomes must contain between 1 and 1000000 values: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ExecutionResponse.of(
                        Collections.nCopies(1_000_001, outcome)))
                        .withMessage("outcomes must contain between 1 and 1000000 values: 1000001"),
                () -> assertThatNullPointerException().isThrownBy(() -> ExecutionResponse.of(
                        java.util.Arrays.asList(outcome, null)))
                        .withMessage("outcomes[1]"),
                () -> assertThatNullPointerException().isThrownBy(() -> ExecutionResponse.of(
                        (List<ScriptOutcome>) null)).withMessage("outcomes"),
                () -> assertThatNullPointerException().isThrownBy(() -> ExecutionResponse.of(
                        (ScriptOutcome) null)).withMessage("outcome"));
    }

    @Test
    @DisplayName("single returns exactly one outcome and rejects multi-target responses")
    void returnsSingleOutcome() {
        final ScriptOutcome first = ScriptOutcome.nothing(ScriptStats.none());
        final ScriptOutcome second = ScriptOutcome.value(XiniValue.of(2), ScriptStats.none());

        assertAll(
                () -> assertThat(ExecutionResponse.of(first).single()).isSameAs(first),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> ExecutionResponse.of(List.of(first, second)).single())
                        .withMessage("single outcome required, but response has 2"));
    }

    @Test
    @DisplayName("answers compares outcome count with target count")
    void validatesRequestCardinality() {
        final ScriptOutcome outcome = ScriptOutcome.nothing(ScriptStats.none());
        final ExecutionResponse one = ExecutionResponse.of(outcome);
        final ExecutionResponse two = ExecutionResponse.of(List.of(outcome, outcome));
        final ExecutionRequest request = ExecutionRequest.evaluate(List.of(
                XiniPath.of("a"), XiniPath.of("b")));

        assertAll(
                () -> assertThat(one.answers(request)).isFalse(),
                () -> assertThat(two.answers(request)).isTrue(),
                () -> assertThatNullPointerException().isThrownBy(() -> one.answers(null))
                        .withMessage("request"));
    }

    @Test
    @DisplayName("equality hash and string form use ordered outcomes")
    void hasStructuralValueSemantics() {
        final ScriptOutcome first = ScriptOutcome.nothing(ScriptStats.none());
        final ScriptOutcome second = ScriptOutcome.value(XiniValue.of(2), ScriptStats.none());
        final ExecutionResponse baseline = ExecutionResponse.of(List.of(first, second));
        final ExecutionResponse equal = ExecutionResponse.of(List.of(first, second));
        final ExecutionResponse reversed = ExecutionResponse.of(List.of(second, first));

        assertAll(
                () -> assertThat(baseline).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(baseline).isNotEqualTo(reversed),
                () -> assertThat(baseline.hashCode()).isNotEqualTo(reversed.hashCode()),
                () -> assertThat(baseline).isNotEqualTo(null),
                () -> assertThat(baseline).hasToString("ExecutionResponse[outcomes=2]"));
    }
}
