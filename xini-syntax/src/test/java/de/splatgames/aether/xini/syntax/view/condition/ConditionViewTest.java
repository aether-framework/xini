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

package de.splatgames.aether.xini.syntax.view.condition;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies condition expression access and recovery state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionViewTest {

    @Test
    @DisplayName("a complete condition exposes one well-formed expression")
    void accessesExpression() {
        final ConditionView condition = ConditionalGroupViewTest.group("#if A && B\n#endif\n")
                .branches().getFirst().directive().condition();

        assertThat(condition.expression()).isNotNull();
        assertThat(condition.isWellFormed()).isTrue();
        assertThat(condition.toString()).doesNotContain("A && B");
    }

    @Test
    @DisplayName("a recovered condition remains safe to inspect")
    void handlesRecovery() {
        final ConditionView condition = ConditionalGroupViewTest.group("#if A &&\n#endif\n")
                .branches().getFirst().directive().condition();

        assertThat(condition.expression()).isNotNull();
        assertThat(condition.isWellFormed()).isFalse();
    }

    @Test
    @DisplayName("a chained comparison makes its condition and group malformed")
    void rejectsChainedComparison() {
        final ConditionalGroupView group = ConditionalGroupViewTest.group("#if a == b == c\n#endif\n");
        final ConditionView condition = group.branches().getFirst().directive().condition();

        assertThat(condition.expression()).isNotNull();
        assertThat(condition.isWellFormed()).isFalse();
        assertThat(group.isWellFormed()).isFalse();
    }
}
