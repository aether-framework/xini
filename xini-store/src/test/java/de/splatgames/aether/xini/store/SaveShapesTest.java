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

import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins save shapes the generated property does not reach: several files and edits next to conditional lines.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SaveShapesTest {

    @Test
    @DisplayName("saving an include leaves the other files' bytes and every other effective value unchanged")
    void agreesAcrossFilesAfterReload() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("app.xini", "#xini 1\n#include 'base.xini'\nroot = 1\nbase = 5\n".getBytes(StandardCharsets.UTF_8));
        files.put("base.xini", "#xini 1\nbase = 1\nother = 7\n".getBytes(StandardCharsets.UTF_8));
        final SaveCorpus.State state = SaveCorpus.load(files, "app.xini");
        final PlanResult planned = state.planner().planSet(XiniPath.of("other"), XiniValue.of(8), ChangeLog.empty());
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(),
                planned.applyTo(ChangeLog.empty()));

        final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());

        final SaveCorpus.State reloaded = SaveCorpus.load(Map.of(
                "app.xini", state.store().bytes(state.path(state.evaluator()
                        .get(XiniModelQueries.SOURCE_GRAPH, state.load()).root().image().resource())),
                "base.xini", "#xini 1\nbase = 1\nother = 8\n".getBytes(StandardCharsets.UTF_8)), "app.xini");
        final var snapshot = reloaded.evaluator().get(XiniModelQueries.SNAPSHOT, reloaded.load());
        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.written()).hasSize(1),
                () -> assertThat(snapshot.find(XiniPath.of("other")).value().toJava())
                        .isEqualTo(XiniValue.of(8).toJava()),
                () -> assertThat(snapshot.find(XiniPath.of("root")).value().toJava())
                        .isEqualTo(XiniValue.of(1).toJava()),
                () -> assertThat(snapshot.find(XiniPath.of("base")).value().toJava())
                        .isEqualTo(XiniValue.of(5).toJava()));
    }

    @Test
    @DisplayName("an edit beside conditional lines changes only the key's own line")
    void editsOnlyTheKeyBesideConditionals() {
        final String text = "#xini 1\n#if X\na = 1\n#else\na = 2\n#endif\nb = 3\n";
        final SaveCorpus.State state = SaveCorpus.load(text.getBytes(StandardCharsets.UTF_8));
        final PlanResult planned = state.planner().planSet(XiniPath.of("b"), XiniValue.of(4), ChangeLog.empty());
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(),
                planned.applyTo(ChangeLog.empty()));

        final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(new String(state.store().bytes(state.path(plan.root().resource())),
                        StandardCharsets.UTF_8)).isEqualTo(text.replace("b = 3", "b = 4")));
    }
}
