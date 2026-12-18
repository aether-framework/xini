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
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies range indexing, nesting validation, and branch exclusion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ActiveItemsTest {

    @Test
    @DisplayName("nested branch ranges support activity and innermost lookup")
    void nestedBranchRangesSupportLookup() {
        final ActiveItems items = nested();

        assertAll(
                () -> assertThat(items.inactiveRanges()).containsExactly(
                        TextRange.of(30, 45), TextRange.of(100, 150)),
                () -> assertThat(items.isActive(29)).isTrue(),
                () -> assertThat(items.isActive(30)).isFalse(),
                () -> assertThat(items.isActive(44)).isFalse(),
                () -> assertThat(items.isActive(45)).isTrue(),
                () -> assertThat(items.isActive(150)).isTrue(),
                () -> assertThat(items.branchAt(9)).isEqualTo(-1),
                () -> assertThat(items.branchAt(20)).isEqualTo(0),
                () -> assertThat(items.branchAt(40)).isEqualTo(1),
                () -> assertThat(items.branchAt(60)).isEqualTo(2),
                () -> assertThat(items.branchAt(95)).isEqualTo(-1),
                () -> assertThat(items.branchAt(110)).isEqualTo(3),
                () -> assertThat(items.isConditional(60)).isTrue(),
                () -> assertThat(items.isConditional(151)).isFalse());
    }

    @Test
    @DisplayName("exclusion is symmetric across nested and outer siblings")
    void exclusionIsSymmetric() {
        final ActiveItems items = nested();

        assertAll(
                () -> assertThat(items.excludes(40, 60)).isTrue(),
                () -> assertThat(items.excludes(60, 40)).isTrue(),
                () -> assertThat(items.excludes(40, 110)).isTrue(),
                () -> assertThat(items.excludes(20, 60)).isFalse(),
                () -> assertThat(items.excludes(20, 20)).isFalse(),
                () -> assertThat(items.excludes(20, 151)).isFalse());
    }

    @Test
    @DisplayName("inactive enclosing bodies subsume active and inactive nested ranges")
    void inactiveEnclosingBodiesSubsumeNestedRanges() {
        final ConditionResult outer = result(
                0, 1, 10, 100, ConditionResult.Outcome.NOT_TAKEN, 0, -1);
        final List<ConditionResult> activeNested = List.of(outer,
                result(20, 21, 30, 50, ConditionResult.Outcome.TAKEN, 1, 0));
        final List<ConditionResult> inactiveNested = List.of(outer,
                result(20, 21, 30, 50, ConditionResult.Outcome.NOT_EVALUATED, 1, 0));
        final XiniSymbols symbols = XiniSymbols.of("x", "x", 25);

        assertAll(
                () -> assertThat(ActiveItems.of(symbols, activeNested, true).inactiveRanges())
                        .containsExactly(TextRange.of(10, 100)),
                () -> assertThat(ActiveItems.of(symbols, inactiveNested, true).inactiveRanges())
                        .containsExactly(TextRange.of(10, 100)));
    }

    @Test
    @DisplayName("result validation rejects ordering, parents, sibling parents, and overlaps")
    void resultValidationRejectsInvalidRelations() {
        final XiniSymbols symbols = XiniSymbols.of("x", "x", 25);
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ActiveItems.of(symbols, List.of(
                        result(5, 6, 6, 8, ConditionResult.Outcome.TAKEN, 0, -1),
                        result(1, 2, 2, 4, ConditionResult.Outcome.TAKEN, 1, -1)), true)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ActiveItems.of(symbols, List.of(
                        result(1, 2, 2, 9, ConditionResult.Outcome.TAKEN, 0, 0)), true)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ActiveItems.of(symbols, List.of(
                        result(1, 2, 2, 20, ConditionResult.Outcome.TAKEN, 0, -1),
                        result(3, 4, 4, 6, ConditionResult.Outcome.TAKEN, 1, 0),
                        result(7, 8, 8, 10, ConditionResult.Outcome.TAKEN, 1, -1)), true)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ActiveItems.of(symbols, List.of(
                        result(1, 2, 2, 20, ConditionResult.Outcome.TAKEN, 0, -1),
                        result(3, 4, 4, 6, ConditionResult.Outcome.TAKEN, 1, -1)), true)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ActiveItems.of(symbols, List.of(
                        result(1, 2, 2, 10, ConditionResult.Outcome.TAKEN, 0, -1),
                        result(3, 4, 4, 12, ConditionResult.Outcome.TAKEN, 1, -1)), true)));
    }

    @Test
    @DisplayName("factories reject null tables, lists, and condition elements")
    void factoriesRejectNullArguments() {
        final XiniSymbols symbols = XiniSymbols.of("x", "x", 25);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ActiveItems.unconditional(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> ActiveItems.of(null, List.of(), true)),
                () -> assertThatNullPointerException().isThrownBy(() -> ActiveItems.of(symbols, null, true)),
                () -> assertThatNullPointerException().isThrownBy(() -> ActiveItems.of(
                        symbols, Collections.singletonList(null), true)));
    }

    @Test
    @DisplayName("unconditional results reject negative public offsets")
    void unconditionalResultsRejectNegativeOffsets() {
        final XiniSymbols symbols = XiniSymbols.of("x", "x", 25);
        final ActiveItems items = ActiveItems.unconditional(symbols);

        assertAll(
                () -> assertThat(items.symbols()).isSameAs(symbols),
                () -> assertThat(items.isEvaluated()).isFalse(),
                () -> assertThat(items.conditions()).isEmpty(),
                () -> assertThat(items.inactiveRanges()).isEmpty(),
                () -> assertThat(items.isActive(Integer.MAX_VALUE)).isTrue(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> items.isActive(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> items.branchAt(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> items.excludes(-1, 0)));
    }

    @NotNull
    private static ActiveItems nested() {
        final List<ConditionResult> conditions = List.of(
                result(0, 10, 10, 90, ConditionResult.Outcome.TAKEN, 0, -1),
                result(20, 30, 30, 45, ConditionResult.Outcome.NOT_TAKEN, 1, 0),
                result(45, 50, 50, 80, ConditionResult.Outcome.TAKEN, 1, 0),
                result(90, 100, 100, 150, ConditionResult.Outcome.NOT_TAKEN, 0, -1));
        return ActiveItems.of(XiniSymbols.of("x", "x", 25), conditions, true);
    }

    @NotNull
    private static ConditionResult result(final int directiveStart, final int directiveEnd,
                                          final int bodyStart, final int bodyEnd,
                                          @NotNull final ConditionResult.Outcome outcome, final int group,
                                          final int parent) {
        return ConditionResult.of(TextRange.of(directiveStart, directiveEnd), TextRange.of(bodyStart, bodyEnd),
                group == 0 && directiveStart == 90 ? ConditionalBranchView.Kind.ELSE
                        : ConditionalBranchView.Kind.IF,
                outcome, group, parent);
    }
}
