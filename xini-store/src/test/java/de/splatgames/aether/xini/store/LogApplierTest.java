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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.store.plan.WriteTarget;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies translation of planned definition, insertion and removal targets to one edit batch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LogApplierTest {

    @Test
    @DisplayName("definition update and removal produce literal resulting text")
    void appliesDefinitionChanges() {
        final SaveCorpus.State state = state("#xini 1\n[s]\na = 1\nb = 2\n");
        ChangeLog log = apply(state.planner().planSet(XiniPath.of("s", "a"), XiniValue.of(3),
                ChangeLog.empty()), ChangeLog.empty());
        log = apply(state.planner().planRemove(XiniPath.of("s", "b"), CommentPolicy.ATTACHED, log), log);

        final LogApplier.Applied applied = LogApplier.apply(document(state), log.changes(), Cancellation.NONE);

        assertAll(
                () -> assertThat(applied.failure()).isNull(),
                () -> assertThat(applied.text().text()).isEqualTo("#xini 1\n[s]\na = 3\n"));
    }

    @Test
    @DisplayName("an insertion after an entry appears on the next line")
    void insertsAfterEntry() {
        final SaveCorpus.State state = state("#xini 1\n[s]\na = 1\n");
        final ChangeLog log = apply(state.planner().planSet(XiniPath.of("s", "b"), XiniValue.of(2),
                ChangeLog.empty()), ChangeLog.empty());

        final LogApplier.Applied applied = LogApplier.apply(document(state), log.changes(), Cancellation.NONE);

        assertThat(applied.text().text()).isEqualTo("#xini 1\n[s]\na = 1\nb = 2\n");
    }

    @Test
    @DisplayName("two additions to one new section share its header in log order")
    void groupsNewSectionInsertions() {
        final SaveCorpus.State state = state("#xini 1\na = 1\n");
        ChangeLog log = apply(state.planner().planSet(XiniPath.of("new", "first"), XiniValue.of(1),
                ChangeLog.empty()), ChangeLog.empty());
        log = apply(state.planner().planSet(XiniPath.of("new", "second"), XiniValue.of(2), log), log);

        final LogApplier.Applied applied = LogApplier.apply(document(state), log.changes(), Cancellation.NONE);

        assertThat(applied.text().text()).isEqualTo("#xini 1\na = 1\n\n[new]\nfirst = 1\nsecond = 2\n");
    }

    @Test
    @DisplayName("a key for an existing body stands above a new section, whatever the order of the changes")
    void insertsKeysBeforeNewSections() {
        final List<XiniPath> paths = List.of(XiniPath.of("sec", "k"), XiniPath.of("a"), XiniPath.of("other", "k"));
        for (final String source : List.of("#xini 1\nz = 1\n", "#xini 1\nz = 1")) {
            final List<String> texts = new java.util.ArrayList<>();
            for (final List<Integer> order : List.of(List.of(1, 0, 2), List.of(0, 1, 2), List.of(0, 2, 1))) {
                final SaveCorpus.State state = state(source);
                ChangeLog log = ChangeLog.empty();
                for (final int index : order) {
                    log = apply(state.planner().planSet(paths.get(index),
                            XiniValue.secret(XiniValue.of(index)), log), log);
                }
                final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
                assertThat(plan.hasErrors()).as("%s %s", order, plan.diagnostics()).isFalse();
                assertThat(plan.root().edits()).allMatch(SavePlan.Edit::isMasked);
                texts.add(plan.root().after().text().asString());
            }

            assertThat(texts).as(source).containsOnly(texts.getFirst());
            assertThat(texts.getFirst()).startsWith("#xini 1\nz = 1\na = 1\n\n[sec]\nk = 0\n\n[other]\nk = 2");
        }
    }

    @Test
    @DisplayName("an override redirected into a file stands above a section added before it")
    void insertsRedirectedOverrideBeforeNewSection() {
        final java.util.Map<String, byte[]> files = new java.util.LinkedHashMap<>();
        files.put("base.xini", "#xini 1\na = 1\n".getBytes(StandardCharsets.UTF_8));
        files.put("app.xini", "#xini 1\n#include 'base.xini'\n".getBytes(StandardCharsets.UTF_8));
        final SaveCorpus.State state = SaveCorpus.load(files, "app.xini");
        final EditPlanner planner = EditPlanner.builder(state.evaluator(), state.load())
                .policy(request -> XiniWriteDecision.writeTo(state.planner().files().getFirst()))
                .fileStore(state.store()).build();
        ChangeLog log = apply(planner.planSet(XiniPath.of("sec", "k"), XiniValue.of(1), ChangeLog.empty()),
                ChangeLog.empty());
        log = apply(planner.planSet(XiniPath.of("a"), XiniValue.of(2), log), log);

        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);

        assertThat(plan.hasErrors()).as("%s", plan.diagnostics()).isFalse();
        assertThat(plan.root().after().text().asString())
                .isEqualTo("#xini 1\n#include 'base.xini'\na = 2\n\n[sec]\nk = 1\n");
    }

    @Test
    @DisplayName("a section anchor inserts directly after its header")
    void insertsAfterSectionHeader() {
        final SaveCorpus.State state = state("#xini 1\n[empty]\n[next]\nx = 1\n");
        final ChangeLog log = apply(state.planner().planSet(XiniPath.of("empty", "a"), XiniValue.of(1),
                ChangeLog.empty()), ChangeLog.empty());

        final LogApplier.Applied applied = LogApplier.apply(document(state), log.changes(), Cancellation.NONE);

        assertThat(applied.text().text()).isEqualTo("#xini 1\n[empty]\na = 1\n[next]\nx = 1\n");
    }

    @Test
    @DisplayName("a foreign structural anchor returns a failure value")
    void rejectsForeignAnchor() {
        final SaveCorpus.State current = state("#xini 1\na = 1\n");
        final SaveCorpus.State foreign = state("#xini 1\nb = 1\n");
        final PendingChange foreignChange = foreign.planner().planSet(
                XiniPath.of("b"), XiniValue.of(2), ChangeLog.empty()).change();
        final WriteTarget foreignTarget = foreignChange.targets().getFirst();
        final WriteTarget target = WriteTarget.definition(document(current).image().resource(),
                foreignTarget.anchor(), 2, false);
        final PendingChange malformed = new PendingChange(XiniWriteRequest.Kind.UPDATE, XiniPath.of("a"),
                XiniValue.of(2), List.of(target), "2", null, List.of(), false);

        final LogApplier.Applied applied = LogApplier.apply(document(current), List.of(malformed), Cancellation.NONE);

        assertAll(
                () -> assertThat(applied.text()).isNull(),
                () -> assertThat(applied.failure()).isEqualTo(
                        "the validated change log does not apply to the loaded tree"),
                () -> assertThat(applied.toString()).doesNotContain("2"));
    }

    /**
     * Loads one source fixture.
     *
     * @param text source text
     * @return loaded state
     */
    @NotNull
    private static SaveCorpus.State state(@NotNull final String text) {
        return SaveCorpus.load(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Returns the loaded root document.
     *
     * @param state test state
     * @return root document
     */
    @NotNull
    private static XiniDocument document(@NotNull final SaveCorpus.State state) {
        return state.evaluator().get(de.splatgames.aether.xini.model.query.XiniModelQueries.SOURCE_GRAPH,
                state.load()).root();
    }

    /**
     * Applies one successful planner result.
     *
     * @param result planned result
     * @param log prior log
     * @return updated log
     */
    @NotNull
    private static ChangeLog apply(@NotNull final PlanResult result, @NotNull final ChangeLog log) {
        assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.PLANNED);
        return result.applyTo(log);
    }
}
