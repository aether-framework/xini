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
 * Verifies branch classification and direct child selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionalBranchViewTest {

    @Test
    @DisplayName("branches classify forms and expose only direct items")
    void accessesDirectItems() {
        final ConditionalGroupView group = ConditionalGroupViewTest.group("""
                #if A
                root = 1
                #if B
                nested = 2
                #endif
                #else
                [named]
                value = 3
                #endif
                """);
        final ConditionalBranchView first = group.branches().getFirst();
        final ConditionalBranchView fallback = group.branches().getLast();

        assertThat(first.branchKind()).isEqualTo(ConditionalBranchView.Kind.IF);
        assertThat(first.directive()).isNotNull();
        assertThat(first.entries()).hasSize(1);
        assertThat(first.conditionalGroups()).hasSize(1);
        assertThat(first.sections()).isEmpty();
        assertThat(fallback.branchKind()).isEqualTo(ConditionalBranchView.Kind.ELSE);
        assertThat(fallback.sections()).hasSize(1);
        assertThat(fallback.entries()).isEmpty();
        assertThat(first.directives()).isEmpty();
        assertThat(first.functions()).isEmpty();
        assertThat(first.checks()).isEmpty();
        assertThat(first.scriptBlocks()).isEmpty();
    }
}
