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
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.io.FaultyFileStore;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies planning, two-phase conflict checks, execution ordering and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniStoreTest {

    @Test
    @DisplayName("an empty log performs no file-store operation")
    void leavesStoreUntouchedForEmptyLog() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final FaultyFileStore observed = new FaultyFileStore(state.store());
        final XiniStore store = XiniStore.builder().fileStore(observed).paths(state::path).build();

        final SavePlan plan = store.plan(state.evaluator(), state.load(), ChangeLog.empty());
        final SaveResult result = store.save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(plan.isEmpty()).isTrue(),
                () -> assertThat(result.files()).isEmpty(),
                () -> assertThat(result.changed()).isFalse(),
                () -> assertThat(observed.operations()).isEmpty());
    }

    @Test
    @DisplayName("planning opens no store and saving installs verified bytes")
    void plansThenWritesOneUpdate() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final FaultyFileStore observed = new FaultyFileStore(state.store());
        final XiniStore store = XiniStore.builder().fileStore(observed).paths(state::path).build();
        final ChangeLog log = set(state, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2));

        final SavePlan plan = store.plan(state.evaluator(), state.load(), log);
        final int operationsAfterPlan = observed.operations().size();
        final SaveResult result = store.save(plan, XiniSaveOptions.defaults());
        final Path path = state.path(plan.root().resource());

        assertAll(
                () -> assertThat(operationsAfterPlan).isZero(),
                () -> assertThat(plan.files()).hasSize(1),
                () -> assertThat(plan.hasErrors()).isFalse(),
                () -> assertThat(plan.root().edits()).hasSize(1),
                () -> assertThat(result.files().getFirst().status()).isEqualTo(SaveResult.Status.WRITTEN),
                () -> assertThat(result.written()).containsExactly(plan.root().resource()),
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(state.store().bytes(path)).containsExactly(
                        "#xini 1\nk = 2\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("a new section before an EOF character passes the reparse check")
    void savesNewSectionBeforeEofCharacter() {
        final SaveCorpus.State state = state("#xini 1\n[s]\nk = 1\n\u001a");
        final ChangeLog log = set(state, ChangeLog.empty(), XiniPath.of("t", "x"), XiniValue.of(2));

        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());
        final Path path = state.path(plan.root().resource());

        assertAll(
                () -> assertThat(plan.hasErrors()).isFalse(),
                () -> assertThat(result.files().getFirst().status()).isEqualTo(SaveResult.Status.WRITTEN),
                () -> assertThat(state.store().bytes(path)).containsExactly(
                        "#xini 1\n[s]\nk = 1\n[t]\nx = 2\n\u001a".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("an insertion preserves an unterminated final line at store level")
    void insertsAfterNoFinalNewline() {
        final SaveCorpus.State state = state("#xini 1\n[s]\na = 1");
        final ChangeLog log = set(state, ChangeLog.empty(), XiniPath.of("s", "b"), XiniValue.of(2));

        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(state.store().bytes(state.path(plan.root().resource()))).containsExactly(
                        "#xini 1\n[s]\na = 1\nb = 2".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("new keys in one new section become one grouped store edit")
    void groupsNewSectionInsertions() {
        final SaveCorpus.State state = state("#xini 1\n[s]\na = 1\n");
        ChangeLog log = set(state, ChangeLog.empty(), XiniPath.of("t", "x"), XiniValue.of(2));
        log = set(state, log, XiniPath.of("t", "y"), XiniValue.of(3));

        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(plan.root().edits()).hasSize(1),
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(state.store().bytes(state.path(plan.root().resource()))).containsExactly(
                        "#xini 1\n[s]\na = 1\n[t]\nx = 2\ny = 3\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("FAIL and MERGE report an external conflict before any write")
    void refusesExternalChangesForFailAndMerge() {
        final SaveCorpus.State failState = state("#xini 1\nk = 1\n");
        final ChangeLog failLog = set(failState, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2));
        final SavePlan failPlan = failState.xiniStore().plan(failState.evaluator(), failState.load(), failLog);
        final Path failPath = failState.path(failPlan.root().resource());
        failState.store().put(failPath, "external\n".getBytes(StandardCharsets.UTF_8));

        final SaveResult fail = failState.xiniStore().save(failPlan, XiniSaveOptions.defaults());

        final SaveCorpus.State mergeState = state("#xini 1\nk = 1\n");
        final ChangeLog mergeLog = set(mergeState, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2));
        final SavePlan mergePlan = mergeState.xiniStore().plan(mergeState.evaluator(), mergeState.load(), mergeLog);
        final Path mergePath = mergeState.path(mergePlan.root().resource());
        mergeState.store().put(mergePath, "external\n".getBytes(StandardCharsets.UTF_8));
        final SaveResult merge = mergeState.xiniStore().save(mergePlan,
                XiniSaveOptions.defaults().withConflict(XiniSaveOptions.Conflict.MERGE));

        assertAll(
                () -> assertThat(fail.files().getFirst().status()).isEqualTo(SaveResult.Status.CONFLICT),
                () -> assertThat(fail.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI4031"),
                () -> assertThat(merge.files().getFirst().status()).isEqualTo(SaveResult.Status.CONFLICT),
                () -> assertThat(mergeState.store().bytes(mergePath)).containsExactly(
                        "external\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("OVERWRITE replaces an external modification and records the event")
    void overwritesExternalChangeWhenAllowed() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final ChangeLog log = set(state, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2));
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final Path path = state.path(plan.root().resource());
        state.store().put(path, "external\n".getBytes(StandardCharsets.UTF_8));

        final SaveResult result = state.xiniStore().save(plan,
                XiniSaveOptions.defaults().withConflict(XiniSaveOptions.Conflict.OVERWRITE));

        assertAll(
                () -> assertThat(result.files().getFirst().status()).isEqualTo(SaveResult.Status.WRITTEN),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI4042"),
                () -> assertThat(state.store().bytes(path)).containsExactly(
                        "#xini 1\nk = 2\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("a second-file conflict prevents the first write")
    void checksEveryFileBeforeWriting() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("app.xini", "#xini 1\n#include 'base.xini'\nroot = 1\n".getBytes(StandardCharsets.UTF_8));
        files.put("base.xini", "#xini 1\nbase = 1\n".getBytes(StandardCharsets.UTF_8));
        final SaveCorpus.State state = SaveCorpus.load(files, "app.xini");
        ChangeLog log = ChangeLog.empty();
        log = set(state, log, XiniPath.of("base"), XiniValue.of(2));
        log = set(state, log, XiniPath.of("root"), XiniValue.of(2));
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final SavePlan.FilePlan second = plan.files().get(1);
        state.store().put(state.path(second.resource()), "external\n".getBytes(StandardCharsets.UTF_8));

        final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(result.files()).extracting(SaveResult.FileResult::status)
                        .containsExactly(SaveResult.Status.NOT_ATTEMPTED, SaveResult.Status.CONFLICT),
                () -> assertThat(state.store().bytes(state.path(plan.files().getFirst().resource())))
                        .containsExactly("#xini 1\nbase = 1\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("cancellation before writing throws and cancellation after one write returns a result")
    void distinguishesCancellationBoundary() {
        final SaveCorpus.State earlyState = state("#xini 1\nk = 1\n");
        final ChangeLog earlyLog = set(earlyState, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2));
        final SavePlan earlyPlan = earlyState.xiniStore().plan(earlyState.evaluator(), earlyState.load(), earlyLog);
        final CancellationSource early = CancellationSource.create();
        early.cancel();

        assertThatThrownBy(() -> earlyState.xiniStore().save(
                earlyPlan, XiniSaveOptions.defaults(), early.token()))
                .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class);

        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("app.xini", "#xini 1\n#include 'base.xini'\nroot = 1\n".getBytes(StandardCharsets.UTF_8));
        files.put("base.xini", "#xini 1\nbase = 1\n".getBytes(StandardCharsets.UTF_8));
        final SaveCorpus.State state = SaveCorpus.load(files, "app.xini");
        ChangeLog log = ChangeLog.empty();
        log = set(state, log, XiniPath.of("base"), XiniValue.of(2));
        log = set(state, log, XiniPath.of("root"), XiniValue.of(2));
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final FaultyFileStore cancelling = new FaultyFileStore(state.store());
        final XiniStore store = XiniStore.builder().fileStore(cancelling).paths(state::path).build();
        final Cancellation afterFirstReplace = () -> cancelling.calls(FaultyFileStore.Op.REPLACE) > 0;

        final SaveResult result = store.save(plan, XiniSaveOptions.defaults(), afterFirstReplace);

        assertAll(
                () -> assertThat(result.isCancelled()).isTrue(),
                () -> assertThat(result.files()).extracting(SaveResult.FileResult::status)
                        .containsExactly(SaveResult.Status.WRITTEN, SaveResult.Status.NOT_ATTEMPTED),
                () -> assertThat(result.written()).containsExactly(plan.files().getFirst().resource()),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI4041"));
    }

    @Test
    @DisplayName("writer retries are bounded and reported after five attempts")
    void reportsReplacementRefusal() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final ChangeLog log = set(state, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2));
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        final FaultyFileStore faulty = new FaultyFileStore(state.store())
                .fail(FaultyFileStore.Op.REPLACE, 5, () -> new AccessDeniedException("denied"));
        final XiniStore store = XiniStore.builder().fileStore(faulty).paths(state::path).build();

        final SaveResult result = store.save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(result.files().getFirst().status()).isEqualTo(SaveResult.Status.FAILED),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI4033"),
                () -> assertThat(faulty.calls(FaultyFileStore.Op.REPLACE)).isEqualTo(5),
                () -> assertThat(faulty.sleeps()).containsExactly(10L, 50L, 250L, 1_000L));
    }

    @Test
    @DisplayName("saveTo writes a clean root without reading the loaded target")
    void writesCleanRootToAnotherTarget() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), ChangeLog.empty());
        final Path target = Path.of("/mem/copy.xini");

        final SaveResult result = state.xiniStore().saveTo(
                plan, target, XiniSaveOptions.defaults(), Cancellation.NONE);

        assertAll(
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(result.written()).isEmpty(),
                () -> assertThat(result.files().getFirst().target()).isEqualTo(target.toAbsolutePath()),
                () -> assertThat(state.store().bytes(target)).containsExactly(
                        "#xini 1\nk = 1\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("saveTo writes a reparsed dirty root when a separate dirty include has an error")
    void writesVerifiedRootDespiteSeparateDirtyIncludeError() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("app.xini", "#xini 1\n#include 'base.xini'\nroot = 1\n".getBytes(StandardCharsets.UTF_8));
        files.put("base.xini", "#xini 1\nbase = 1\n".getBytes(StandardCharsets.UTF_8));
        final SaveCorpus.State state = SaveCorpus.load(files, "app.xini");
        ChangeLog log = set(state, ChangeLog.empty(), XiniPath.of("base"), XiniValue.of(2));
        log = set(state, log, XiniPath.of("root"), XiniValue.of(2));
        final var rootResource = state.evaluator().get(XiniModelQueries.SOURCE_GRAPH, state.load()).root()
                .image().resource();
        final XiniStore store = XiniStore.builder().fileStore(state.store())
                .paths(resource -> resource.equals(rootResource) ? state.path(resource) : null).build();

        final SavePlan plan = store.plan(state.evaluator(), state.load(), log);
        final Path target = Path.of("/mem/root-copy.xini");
        final SaveResult result = store.saveTo(plan, target, XiniSaveOptions.defaults(), Cancellation.NONE);

        assertAll(
                () -> assertThat(plan.hasErrors()).isTrue(),
                () -> assertThat(plan.root().diagnostics()).isEmpty(),
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(state.store().bytes(target)).containsExactly(
                        "#xini 1\n#include 'base.xini'\nroot = 2\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("a typed key without a value is saved with a delimiter behind its type")
    void savesValueOfDelimiterLessDeclaration() {
        final List<DeclarationCase> cases = List.of(
                new DeclarationCase("k: int? ; c\n", XiniPath.of("k"), XiniValue.of(5), "k: int? = 5 ; c\n"),
                new DeclarationCase("k: int?", XiniPath.of("k"), XiniValue.of(5), "k: int? = 5"),
                new DeclarationCase("a=1\nk:int?\n", XiniPath.of("k"), XiniValue.of(5), "a=1\nk:int?=5\n"),
                new DeclarationCase("[s]\na.k: string?\n", XiniPath.of("s", "a", "k"), XiniValue.of("x y"),
                        "[s]\na.k: string? = \"x y\"\n"));
        for (final DeclarationCase row : cases) {
            final SaveCorpus.State state = state("#xini 1\n" + row.before());
            final ChangeLog log = set(state, ChangeLog.empty(), row.path(), row.value());

            final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
            final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());

            assertAll(row.before(),
                    () -> assertThat(plan.diagnostics()).isEmpty(),
                    () -> assertThat(result.isSuccess()).isTrue(),
                    () -> assertThat(new String(state.store().bytes(state.path(plan.root().resource())),
                            StandardCharsets.UTF_8)).isEqualTo("#xini 1\n" + row.after()));
        }
    }

    /**
     * Describes one declaration without a value and its saved line.
     *
     * @param before loaded text behind the header
     * @param path changed key
     * @param value requested value
     * @param after saved text behind the header
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DeclarationCase(@NotNull String before, @NotNull XiniPath path, @NotNull XiniValue value,
                                   @NotNull String after) {
    }

    /**
     * Loads one UTF-8 source string.
     *
     * @param text source text
     * @return test state
     */
    @NotNull
    private static SaveCorpus.State state(@NotNull final String text) {
        return SaveCorpus.load(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Plans and applies one set operation to a log.
     *
     * @param state loaded test state
     * @param log current log
     * @param path changed key
     * @param value requested value
     * @return updated log
     */
    @NotNull
    private static ChangeLog set(@NotNull final SaveCorpus.State state, @NotNull final ChangeLog log,
                                 @NotNull final XiniPath path, @NotNull final XiniValue value) {
        final PlanResult planned = state.planner().planSet(path, value, log);
        assertThat(planned.outcome()).isEqualTo(PlanResult.Outcome.PLANNED);
        return planned.applyTo(log);
    }
}
