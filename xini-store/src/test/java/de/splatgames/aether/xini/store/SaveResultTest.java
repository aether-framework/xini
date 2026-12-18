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
 * Verifies immutable result accessors and value-free summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SaveResultTest {

    @Test
    @DisplayName("successful result accessors expose hashes, image and unmodifiable lists")
    void exposesSuccessfulResult() {
        final SaveCorpus.State state = SaveCorpus.load("#xini 1\nk = 1\n".getBytes(StandardCharsets.UTF_8));
        final ChangeLog log = state.planner().planSet(XiniPath.of("k"), XiniValue.of(2), ChangeLog.empty())
                .applyTo(ChangeLog.empty());
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());
        final SaveResult.FileResult file = result.files().getFirst();

        assertAll(
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.isCancelled()).isFalse(),
                () -> assertThat(result.written()).containsExactly(file.resource()),
                () -> assertThat(file.status()).isEqualTo(SaveResult.Status.WRITTEN),
                () -> assertThat(file.beforeHash()).isEqualTo(plan.root().expected().sha256()),
                () -> assertThat(file.afterHash()).isEqualTo(plan.root().planned().sha256()),
                () -> assertThat(file.currentHash()).isNull(),
                () -> assertThat(file.image()).isSameAs(plan.root().after()),
                () -> assertThat(file).hasToString("FileResult[" + file.resource() + " WRITTEN]"),
                () -> assertThat(result).hasToString("SaveResult[1 files, 1 written, 0 errors]"),
                () -> assertThatThrownBy(() -> result.files().clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> result.written().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }
}
