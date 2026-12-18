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

package de.splatgames.aether.xini.model.condition;

import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalBranchView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable branch result validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConditionResultTest {

    @Test
    @DisplayName("branch results expose every source-free fact")
    void branchResultsExposeFacts() {
        final ConditionResult result = ConditionResult.of(TextRange.of(1, 5), TextRange.of(5, 9),
                ConditionalBranchView.Kind.IF, ConditionResult.Outcome.TAKEN, 2, -1);
        final ConditionResult equal = ConditionResult.of(TextRange.of(1, 5), TextRange.of(5, 9),
                ConditionalBranchView.Kind.IF, ConditionResult.Outcome.TAKEN, 2, -1);

        assertAll(
                () -> assertThat(result.directive()).isEqualTo(TextRange.of(1, 5)),
                () -> assertThat(result.body()).isEqualTo(TextRange.of(5, 9)),
                () -> assertThat(result.kind()).isEqualTo(ConditionalBranchView.Kind.IF),
                () -> assertThat(result.outcome()).isEqualTo(ConditionResult.Outcome.TAKEN),
                () -> assertThat(result.isActive()).isTrue(),
                () -> assertThat(result.group()).isEqualTo(2),
                () -> assertThat(result.parent()).isEqualTo(-1),
                () -> assertThat(result).isEqualTo(equal),
                () -> assertThat(result.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(result.toString()).isEqualTo("ConditionResult[IF TAKEN 5..9]"));
    }

    @Test
    @DisplayName("factory rejects invalid ranges, indexes, and null facts")
    void factoryRejectsInvalidFacts() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ConditionResult.of(
                        TextRange.of(1, 5), TextRange.of(4, 9), ConditionalBranchView.Kind.IF,
                        ConditionResult.Outcome.TAKEN, 0, -1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ConditionResult.of(
                        TextRange.of(1, 5), TextRange.of(5, 9), ConditionalBranchView.Kind.IF,
                        ConditionResult.Outcome.TAKEN, -1, -1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ConditionResult.of(
                        TextRange.of(1, 5), TextRange.of(5, 9), ConditionalBranchView.Kind.IF,
                        ConditionResult.Outcome.TAKEN, 0, -2)),
                () -> assertThatNullPointerException().isThrownBy(() -> ConditionResult.of(
                        null, TextRange.of(5, 9), ConditionalBranchView.Kind.IF,
                        ConditionResult.Outcome.TAKEN, 0, -1)),
                () -> assertThatNullPointerException().isThrownBy(() -> ConditionResult.of(
                        TextRange.of(1, 5), null, ConditionalBranchView.Kind.IF,
                        ConditionResult.Outcome.TAKEN, 0, -1)),
                () -> assertThatNullPointerException().isThrownBy(() -> ConditionResult.of(
                        TextRange.of(1, 5), TextRange.of(5, 9), null,
                        ConditionResult.Outcome.TAKEN, 0, -1)),
                () -> assertThatNullPointerException().isThrownBy(() -> ConditionResult.of(
                        TextRange.of(1, 5), TextRange.of(5, 9), ConditionalBranchView.Kind.IF,
                        null, 0, -1)));
    }
}
