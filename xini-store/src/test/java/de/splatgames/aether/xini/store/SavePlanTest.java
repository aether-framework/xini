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

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable plan accessors, summaries, masking-independent edit equality and mixed line counting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SavePlanTest {

    @Test
    @DisplayName("plan accessors and lists are immutable")
    void exposesImmutablePlan() {
        final SaveCorpus.State state = SaveCorpus.load("#xini 1\nk = 1\n".getBytes(StandardCharsets.UTF_8));
        final PlanResult planned = state.planner().planSet(XiniPath.of("k"), XiniValue.of(2), ChangeLog.empty());
        final ChangeLog log = planned.applyTo(ChangeLog.empty());
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);

        assertAll(
                () -> assertThat(plan.load()).isEqualTo(state.load()),
                () -> assertThat(plan.log()).isEqualTo(log),
                () -> assertThat(plan.root()).isSameAs(plan.files().getFirst()),
                () -> assertThat(plan.root().isDirty()).isTrue(),
                () -> assertThat(plan.root().isChanged()).isTrue(),
                () -> assertThat(plan.root().planned()).isNotNull(),
                () -> assertThat(plan).hasToString("SavePlan[1 files, 1 changes, 0 errors]"),
                () -> assertThatThrownBy(() -> plan.files().clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> plan.root().edits().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("mixed terminators count CRLF once and a split CR at its own line")
    void countsMixedLines() {
        final String text = "#xini 1\r\na = 1\rb = 2\nc = 3";
        final SaveCorpus.State state = SaveCorpus.load(text.getBytes(StandardCharsets.UTF_8));
        final ChangeLog log = state.planner().planSet(XiniPath.of("c"), XiniValue.of(4), ChangeLog.empty())
                .applyTo(ChangeLog.empty());

        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final SavePlan.Edit edit = plan.root().edits().getFirst();
        final SavePlan.Edit equal = new SavePlan.Edit(edit.offset(), edit.length(), 4, edit.replacement(), false);

        assertAll(
                () -> assertThat(edit.line()).isEqualTo(4),
                () -> assertThat(edit).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(edit).hasToString(
                        "Edit[" + edit.offset() + ".." + (edit.offset() + edit.length()) + ", line 4]"));
    }
}
