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
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.io.FaultyFileStore;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Drives the save outcomes that map file-level failures to statuses and diagnostics through {@link XiniStore}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniStoreOutcomeTest {

    @Test
    @DisplayName("a write failure in the second of three changed files reports the incomplete save")
    void reportsIncompleteSaveAfterLaterFailure() {
        final SaveCorpus.State state = threeFiles();
        final SavePlan plan = changeAll(state);
        final FaultyFileStore faulty = new FaultyFileStore(state.store()).pass(FaultyFileStore.Op.REPLACE, 1)
                .fail(FaultyFileStore.Op.REPLACE, 5, () -> new AccessDeniedException("denied"));
        final XiniStore store = XiniStore.builder().fileStore(faulty).paths(state::path).build();

        final SaveResult result = store.save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(plan.files()).hasSize(3),
                () -> assertThat(result.files()).extracting(SaveResult.FileResult::status).containsExactly(
                        SaveResult.Status.WRITTEN, SaveResult.Status.FAILED, SaveResult.Status.NOT_ATTEMPTED),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI4033", "XINI4041"),
                () -> assertThat(result.diagnostics().toString()).contains("written=\"1\"", "total=\"3\""));
    }

    @Test
    @DisplayName("a plan saved twice reports an external-change conflict the second time")
    void refusesSecondSaveOfTheSamePlan() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(),
                set(state, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2)));

        final SaveResult first = state.xiniStore().save(plan, XiniSaveOptions.defaults());
        final SaveResult second = state.xiniStore().save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(first.isSuccess()).isTrue(),
                () -> assertThat(second.files().getFirst().status()).isEqualTo(SaveResult.Status.CONFLICT),
                () -> assertThat(state.store().bytes(state.path(plan.root().resource())))
                        .containsExactly("#xini 1\nk = 2\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("a change log of another load is refused")
    void refusesForeignLog() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final SaveCorpus.State other = SaveCorpus.load(
                Map.of("other.xini", "#xini 1\nk = 1\n".getBytes(StandardCharsets.UTF_8)), "other.xini");
        final ChangeLog foreign = set(other, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2));

        assertThatThrownBy(() -> state.xiniStore().plan(state.evaluator(), state.load(), foreign))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a read-only file fails the save with a write diagnostic and no write")
    void reportsNotWritableFile() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(),
                set(state, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2)));
        state.store().readOnly(state.path(plan.root().resource()));

        final SaveResult result = state.xiniStore().save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(result.files().getFirst().status()).isEqualTo(SaveResult.Status.FAILED),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI4035"),
                () -> assertThat(state.store().bytes(state.path(plan.root().resource())))
                        .containsExactly("#xini 1\nk = 1\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("a file without a path is reported at plan time and blocks the save")
    void reportsFileWithoutPath() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final ChangeLog log = set(state, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2));
        final XiniStore store = XiniStore.builder().fileStore(state.store()).paths(resource -> null).build();

        final SavePlan plan = store.plan(state.evaluator(), state.load(), log);
        final SaveResult result = store.save(plan, XiniSaveOptions.defaults());

        assertAll(
                () -> assertThat(plan.hasErrors()).isTrue(),
                () -> assertThat(plan.root().diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI4003"),
                () -> assertThat(result.isSuccess()).isFalse());
    }

    @Test
    @DisplayName("a file without a path is refused naming the changed key, with the file in a note")
    void reportsFileWithoutPathNamingTheKey() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final ChangeLog log = set(state, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2));
        final XiniStore store = XiniStore.builder().fileStore(state.store()).paths(resource -> null).build();

        final SavePlan plan = store.plan(state.evaluator(), state.load(), log);
        final Diagnostic refusal = plan.root().diagnostics().getFirst();

        assertAll(
                () -> assertThat(refusal.code().id()).isEqualTo("XINI4003"),
                () -> assertThat(refusal.message().toPlainString())
                        .isEqualTo("`k` cannot be written: the file has no path in this store"),
                () -> assertThat(refusal.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("the change would be written to `" + plan.root().resource() + "`"));
    }

    @Test
    @DisplayName("a store without atomic replacement rewrites in place only when allowed")
    void appliesInPlaceFallbackOption() {
        final SaveCorpus.State allowedState = state("#xini 1\nk = 1\n");
        final SavePlan allowedPlan = allowedState.xiniStore().plan(allowedState.evaluator(), allowedState.load(),
                set(allowedState, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2)));
        final FaultyFileStore allowedFaulty = new FaultyFileStore(allowedState.store()).fail(
                FaultyFileStore.Op.REPLACE, 1, () -> new AtomicMoveNotSupportedException("a", "b", "no"));
        final SaveResult allowed = XiniStore.builder().fileStore(allowedFaulty).paths(allowedState::path).build()
                .save(allowedPlan, XiniSaveOptions.defaults().withInPlaceFallback(true));

        final SaveCorpus.State deniedState = state("#xini 1\nk = 1\n");
        final SavePlan deniedPlan = deniedState.xiniStore().plan(deniedState.evaluator(), deniedState.load(),
                set(deniedState, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2)));
        final FaultyFileStore deniedFaulty = new FaultyFileStore(deniedState.store()).fail(
                FaultyFileStore.Op.REPLACE, 1, () -> new AtomicMoveNotSupportedException("a", "b", "no"));
        final SaveResult denied = XiniStore.builder().fileStore(deniedFaulty).paths(deniedState::path).build()
                .save(deniedPlan, XiniSaveOptions.defaults().withInPlaceFallback(false));

        assertAll(
                () -> assertThat(allowed.files().getFirst().status()).isEqualTo(SaveResult.Status.WRITTEN_IN_PLACE),
                () -> assertThat(allowed.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI4039"),
                () -> assertThat(denied.files().getFirst().status()).isEqualTo(SaveResult.Status.FAILED),
                () -> assertThat(denied.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI4034"));
    }

    @Test
    @DisplayName("a failed rewrite in place says that the file may hold part of the new text")
    void reportsTornRewriteInPlace() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(),
                set(state, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2)));
        final XiniSaveOptions options = XiniSaveOptions.defaults().withInPlaceFallback(true);

        final SaveResult failed = XiniStore.builder().fileStore(torn(state, new AccessDeniedException("denied")))
                .paths(state::path).build().save(plan, options);

        assertAll(
                () -> assertThat(failed.files().getFirst().status()).isEqualTo(SaveResult.Status.FAILED),
                () -> assertThat(failed.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI4035"),
                () -> assertThat(failed.diagnostics().getFirst().notes()).extracting(Object::toString)
                        .anySatisfy(note -> assertThat(note).contains("the file may hold only part of the new text")));
    }

    @Test
    @DisplayName("an interrupted rewrite in place is a failure and no cancellation")
    void reportsInterruptedRewriteInPlace() {
        final SaveCorpus.State state = state("#xini 1\nk = 1\n");
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(),
                set(state, ChangeLog.empty(), XiniPath.of("k"), XiniValue.of(2)));
        final XiniSaveOptions options = XiniSaveOptions.defaults().withInPlaceFallback(true);

        final SaveResult saved = XiniStore.builder().fileStore(torn(state, new ClosedByInterruptException()))
                .paths(state::path).build().save(plan, options);
        final boolean savedInterrupted = Thread.interrupted();
        final SaveResult savedTo = XiniStore.builder().fileStore(torn(state, new ClosedByInterruptException()))
                .paths(state::path).build().saveTo(plan, state.path(plan.root().resource()), options,
                        Cancellation.NONE);
        final boolean savedToInterrupted = Thread.interrupted();

        assertAll(
                () -> assertThat(saved.files().getFirst().status()).isEqualTo(SaveResult.Status.FAILED),
                () -> assertThat(saved.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI4035"),
                () -> assertThat(saved.diagnostics().getFirst().notes()).isNotEmpty(),
                () -> assertThat(savedInterrupted).isTrue(),
                () -> assertThat(savedTo.files().getFirst().status()).isEqualTo(SaveResult.Status.FAILED),
                () -> assertThat(savedTo.diagnostics().getFirst().notes()).isNotEmpty(),
                () -> assertThat(savedToInterrupted).isTrue());
    }

    @Test
    @DisplayName("a prospective evaluator reads the replaced text and keeps the other files")
    void evaluatesReplacedText() {
        final SaveCorpus.State state = threeFiles();
        final SavePlan plan = changeAll(state);
        final SavePlan.FilePlan first = plan.files().getFirst();

        final XiniResolvedSnapshot fresh = XiniStore.prospect(state.evaluator(), state.load(),
                Map.of(first.resource(), first.after()), Cancellation.NONE)
                .get(XiniModelQueries.SNAPSHOT, state.load());

        assertAll(
                () -> assertThat(fresh.isLoaded()).isTrue(),
                () -> assertThat(fresh.files()).extracting(file -> file.contentHash())
                        .contains(first.planned().sha256())
                        .doesNotContain(first.expected().sha256())
                        .contains(plan.files().get(1).expected().sha256()),
                () -> assertThatThrownBy(() -> XiniStore.prospect(state.evaluator(), state.load(),
                        Map.of(ResourceId.parse("mem:/foreign.xini"), first.after()), Cancellation.NONE))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    /**
     * Creates a store that cannot replace atomically and fails while it rewrites the target.
     *
     * @param state loaded fixture whose store receives the other calls
     * @param failure failure of the rewrite
     * @return faulty store
     */
    @NotNull
    private static FaultyFileStore torn(@NotNull final SaveCorpus.State state, @NotNull final IOException failure) {
        return new FaultyFileStore(state.store())
                .fail(FaultyFileStore.Op.REPLACE, 1, () -> new AtomicMoveNotSupportedException("a", "b", "no"))
                .pass(FaultyFileStore.Op.WRITE, 1)
                .fail(FaultyFileStore.Op.WRITE, 1, () -> failure);
    }

    /**
     * Loads a root with two includes.
     *
     * @return test state
     */
    @NotNull
    private static SaveCorpus.State threeFiles() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("app.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\nroot = 1\n"
                .getBytes(StandardCharsets.UTF_8));
        files.put("a.xini", "#xini 1\na = 1\n".getBytes(StandardCharsets.UTF_8));
        files.put("b.xini", "#xini 1\nb = 1\n".getBytes(StandardCharsets.UTF_8));
        return SaveCorpus.load(files, "app.xini");
    }

    /**
     * Plans one change in every file of a three-file load.
     *
     * @param state loaded test state
     * @return plan over all three files
     */
    @NotNull
    private static SavePlan changeAll(@NotNull final SaveCorpus.State state) {
        ChangeLog log = ChangeLog.empty();
        for (final String key : List.of("a", "b", "root")) {
            log = set(state, log, XiniPath.of(key), XiniValue.of(2));
        }
        return state.xiniStore().plan(state.evaluator(), state.load(), log);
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
