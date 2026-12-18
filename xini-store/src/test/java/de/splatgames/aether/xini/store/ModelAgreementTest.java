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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every prospective-model agreement rule against independently loaded snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModelAgreementTest {

    @Test
    @DisplayName("a correct update agrees and a different value names the changed path")
    void comparesChangedValue() {
        final SaveCorpus.State old = state("#xini 1\nk = 1\n");
        final ChangeLog log = old.planner().planSet(XiniPath.of("k"), XiniValue.of(2), ChangeLog.empty())
                .applyTo(ChangeLog.empty());
        final Loaded correct = loaded(state("#xini 1\nk = 2\n"));
        final Loaded wrong = loaded(state("#xini 1\nk = 3\n"));

        final ModelAgreement.Mismatch accepted = ModelAgreement.check(snapshot(old), correct.snapshot(), log,
                correct.levels(), Cancellation.NONE);
        final ModelAgreement.Mismatch mismatch = ModelAgreement.check(snapshot(old), wrong.snapshot(), log,
                wrong.levels(), Cancellation.NONE);

        assertAll(
                () -> assertThat(accepted).isNull(),
                () -> assertThat(mismatch).isEqualTo(new ModelAgreement.Mismatch(
                        XiniPath.of("k"), log.changes().getFirst().targets().getFirst().file())));
    }

    @Test
    @DisplayName("a requested removal must be absent")
    void detectsMissingRemoval() {
        final SaveCorpus.State old = state("#xini 1\nk = 1\n");
        final ChangeLog log = old.planner().planRemove(XiniPath.of("k"), CommentPolicy.ATTACHED,
                ChangeLog.empty()).applyTo(ChangeLog.empty());
        final Loaded unchanged = loaded(state("#xini 1\nk = 1\n"));

        final ModelAgreement.Mismatch mismatch = ModelAgreement.check(snapshot(old), unchanged.snapshot(), log,
                unchanged.levels(), Cancellation.NONE);

        assertThat(mismatch.path()).isEqualTo(XiniPath.of("k"));
    }

    @Test
    @DisplayName("a changed key must still be won by its target file")
    void detectsWrongWinningFile() {
        final Map<String, byte[]> oldFiles = new LinkedHashMap<>();
        oldFiles.put("app.xini", "#xini 1\n#include 'base.xini'\n".getBytes(StandardCharsets.UTF_8));
        oldFiles.put("base.xini", "#xini 1\nk = 1\n".getBytes(StandardCharsets.UTF_8));
        final SaveCorpus.State old = SaveCorpus.load(oldFiles, "app.xini");
        final ChangeLog log = old.planner().planSet(XiniPath.of("k"), XiniValue.of(2), ChangeLog.empty())
                .applyTo(ChangeLog.empty());
        final Map<String, byte[]> freshFiles = new LinkedHashMap<>();
        freshFiles.put("app.xini", "#xini 1\n#include 'base.xini'\nk = 2\n".getBytes(StandardCharsets.UTF_8));
        freshFiles.put("base.xini", "#xini 1\nk = 2\n".getBytes(StandardCharsets.UTF_8));
        final Loaded fresh = loaded(SaveCorpus.load(freshFiles, "app.xini"));

        final ModelAgreement.Mismatch mismatch = ModelAgreement.check(snapshot(old), fresh.snapshot(), log,
                fresh.levels(), Cancellation.NONE);

        assertAll(
                () -> assertThat(mismatch.path()).isEqualTo(XiniPath.of("k")),
                () -> assertThat(mismatch.file()).isEqualTo(log.changes().getFirst().targets().getFirst().file()));
    }

    @Test
    @DisplayName("an override in another file may move its key to that file's place in the order")
    void acceptsOrderOfRedirectedOverride() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("app.xini", "#xini 1\n#include 'base.xini'\n".getBytes(StandardCharsets.UTF_8));
        files.put("base.xini", "#xini 1\na = 1\nb = 1\nc = 1\n".getBytes(StandardCharsets.UTF_8));
        final SaveCorpus.State state = SaveCorpus.load(files, "app.xini");
        final EditPlanner planner = EditPlanner.builder(state.evaluator(), state.load())
                .policy(XiniWritePolicy.rootOverride()).build();
        final ChangeLog log = planner.planSet(XiniPath.of("b"), XiniValue.of(2), ChangeLog.empty())
                .applyTo(ChangeLog.empty());

        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        files.put("app.xini", "#xini 1\n#include 'base.xini'\nb = 2\n".getBytes(StandardCharsets.UTF_8));
        files.put("base.xini", "#xini 1\nc = 1\nb = 1\na = 1\n".getBytes(StandardCharsets.UTF_8));
        final Loaded reordered = loaded(SaveCorpus.load(files, "app.xini"));
        final ModelAgreement.Mismatch mismatch = ModelAgreement.check(snapshot(state), reordered.snapshot(), log,
                reordered.levels(), Cancellation.NONE);

        assertAll(
                () -> assertThat(plan.diagnostics()).isEmpty(),
                () -> assertThat(plan.root().after().text().asString())
                        .isEqualTo("#xini 1\n#include 'base.xini'\nb = 2\n"),
                () -> assertThat(mismatch.path()).isEqualTo(XiniPath.of("a")));
    }

    @Test
    @DisplayName("untouched scripts, typed or moved to another line, do not stop the save of other keys")
    void acceptsUntouchedScripts() {
        final SaveCorpus.State state = state("#xini 1\na = 1\nb = 1\nx: int = ${ 1 }\ny = ${ 2 }\n");
        final ChangeLog updated = state.planner().planSet(XiniPath.of("a"), XiniValue.of(22), ChangeLog.empty())
                .applyTo(ChangeLog.empty());
        final ChangeLog log = state.planner().planRemove(XiniPath.of("b"), CommentPolicy.ATTACHED, updated)
                .applyTo(updated);

        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);

        assertAll(
                () -> assertThat(plan.diagnostics()).isEmpty(),
                () -> assertThat(plan.root().after().text().asString())
                        .isEqualTo("#xini 1\na = 22\nx: int = ${ 1 }\ny = ${ 2 }\n"));
    }

    @Test
    @DisplayName("a modifier on an untouched key may move with its line")
    void acceptsMovedModifiers() {
        for (final String below : List.of("secret l = 1\n", "required l = 1\n", "secret l = ${ 1 }\n",
                "secret [s]\nl = 1\n", "deprecated(\"use m\") l = 1\n", "open(a.b) l = 1\n")) {
            final SaveCorpus.State old = state("#xini 1\nb = 1\n" + below);
            final ChangeLog log = old.planner().planSet(XiniPath.of("b"), XiniValue.of(22), ChangeLog.empty())
                    .applyTo(ChangeLog.empty());

            final SavePlan plan = old.xiniStore().plan(old.evaluator(), old.load(), log);

            assertAll(below,
                    () -> assertThat(plan.hasErrors()).as("%s", plan.diagnostics()).isFalse(),
                    () -> assertThat(plan.root().after().text().asString()).isEqualTo("#xini 1\nb = 22\n" + below));
        }
    }

    @Test
    @DisplayName("a modifier lost, added or changed on an untouched key disagrees")
    void detectsChangedModifiers() {
        final Map<String, String> changed = new LinkedHashMap<>();
        changed.put("secret l = 1", "l = 1");
        changed.put("l = 1", "final l = 1");
        changed.put("required l = 1", "secret l = 1");
        changed.put("deprecated(\"use m\") l = 1", "deprecated(\"use n\") l = 1");
        changed.put("deprecated l = 1", "deprecated(\"use n\") l = 1");
        changed.put("open(a.b) l = 1", "open(a.c) l = 1");
        changed.put("open(a) l = 1", "open(\"a\") l = 1");
        changed.put("open(a.b) l = 2", "open l = 2");
        changed.forEach((before, after) -> {
            final SaveCorpus.State old = state("#xini 1\nb = 1\n" + before + "\n");
            final ChangeLog log = old.planner().planSet(XiniPath.of("b"), XiniValue.of(22), ChangeLog.empty())
                    .applyTo(ChangeLog.empty());
            final Loaded fresh = loaded(state("#xini 1\nb = 22\n" + after + "\n"));

            assertThat(ModelAgreement.check(snapshot(old), fresh.snapshot(), log, fresh.levels(),
                    Cancellation.NONE)).as("%s -> %s", before, after).extracting(ModelAgreement.Mismatch::path)
                    .isEqualTo(XiniPath.of("l"));
        });
    }

    @Test
    @DisplayName("an unplanned extra path and reordered unaffected paths disagree")
    void detectsExtraAndReorderedPaths() {
        final SaveCorpus.State old = state("#xini 1\na = 1\nb = 2\n");
        final Loaded extra = loaded(state("#xini 1\na = 1\nb = 2\nc = 3\n"));
        final Loaded reordered = loaded(state("#xini 1\nb = 2\na = 1\n"));

        final ModelAgreement.Mismatch extraMismatch = ModelAgreement.check(snapshot(old), extra.snapshot(),
                ChangeLog.empty(), extra.levels(), Cancellation.NONE);
        final ModelAgreement.Mismatch orderMismatch = ModelAgreement.check(snapshot(old), reordered.snapshot(),
                ChangeLog.empty(), reordered.levels(), Cancellation.NONE);

        assertAll(
                () -> assertThat(extraMismatch.path()).isEqualTo(XiniPath.of("c")),
                () -> assertThat(orderMismatch.path()).isEqualTo(XiniPath.of("a")));
    }

    @Test
    @DisplayName("a new occurrence of an error code violates the multiset baseline")
    void detectsNewErrorCode() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final Loaded loaded = loaded(state);
        final XiniDocument root = state.evaluator().get(XiniModelQueries.SOURCE_GRAPH, state.load()).root();
        final Diagnostic error = SaveReports.reparseMismatch(root.unit().id(), root.image().resource());

        final ModelAgreement.Mismatch mismatch = ModelAgreement.check(loaded.snapshot(), loaded.snapshot(),
                ChangeLog.empty(), loaded.levels(), List.of(), List.of(error), Cancellation.NONE);

        assertThat(mismatch).isEqualTo(new ModelAgreement.Mismatch(XiniPath.root(), root.image().resource()));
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
     * Returns a state's resolved snapshot.
     *
     * @param state loaded state
     * @return resolved snapshot
     */
    @NotNull
    private static XiniResolvedSnapshot snapshot(@NotNull final SaveCorpus.State state) {
        return state.evaluator().get(XiniModelQueries.SNAPSHOT, state.load());
    }

    /**
     * Collects one state's snapshot and language-level map.
     *
     * @param state loaded state
     * @return model comparison fixture
     */
    @NotNull
    private static Loaded loaded(@NotNull final SaveCorpus.State state) {
        final Map<ResourceId, XiniLevel> levels = new LinkedHashMap<>();
        for (final XiniDocument document : state.evaluator().get(
                XiniModelQueries.SOURCE_GRAPH, state.load()).documents()) {
            levels.put(document.image().resource(), document.level());
        }
        return new Loaded(snapshot(state), levels);
    }

    /**
     * Retains one comparison snapshot and its file levels.
     *
     * @param snapshot resolved snapshot
     * @param levels language levels by resource
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Loaded(@NotNull XiniResolvedSnapshot snapshot,
                          @NotNull Map<ResourceId, XiniLevel> levels) {

        /**
         * Validates and copies comparison components.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Loaded {
            levels = Map.copyOf(levels);
        }
    }
}
