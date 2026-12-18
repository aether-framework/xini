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

package de.splatgames.aether.xini;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Tests which kept changes a reload drops when a check fails under an executor that does not report what the keys
 * behind a check read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ReplayWithoutReadsTest {

    /**
     * Files with computed keys between the data and the checks.
     */
    @NotNull
    private static final String FILE = """
            #xini 1
            #scripts allow
            [s]
            x: int = 1
            y: int = 1
            other: int = 1
            floor: int = 0
            lim: int = 1000
            dx: int = ${ self.x * 2 }
            dy: int = ${ self.y * 2 }
            df: int = ${ self.floor * 2 }
            check below = self.dx < self.lim
            check too = self.dy < self.lim
            check above = self.dx >= self.df
            """;

    /**
     * Files with two keys, whose number a check bounds.
     */
    @NotNull
    private static final String BUDGET = """
            #xini 1
            #scripts allow
            [s]
            q: int = 1
            cnt: int = ${ self.keys().len() }
            check few = self.cnt < 90
            """;

    /**
     * The same files with one more key and a check that allows no further one.
     */
    @NotNull
    private static final String FULLER = BUDGET.replace("q: int = 1\n", "q: int = 1\nq2: int = 1\n")
            .replace("< 90", "< 4");

    /**
     * Loads files with an executor.
     *
     * @param files the files
     * @param executor the executor, without the one that runs its requests
     * @param keys greatest number of keys
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final XiniMemoryFiles files, @NotNull final Silent executor,
                                   final int keys) {
        return Xini.loader().scripts(ScriptPolicy.allow().build()).limits(XiniLimits.defaults().withMaxKeys(keys))
                .executor(setup -> executor.running(ScriptExecutorFactory.inProcess().create(setup))).build()
                .load(XiniSource.memory(files, "app.xini"));
    }

    /**
     * Sets keys, loads other files and returns what the reload dropped.
     *
     * @param file the files after the changes
     * @param changes keys and values in turn
     * @return the configuration after the reload, and the dropped paths
     */
    @NotNull
    private static Reloaded reload(@NotNull final String file, @NotNull final Object... changes) {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", FILE);
        final AtomicInteger checks = new AtomicInteger();
        final XiniConfig config = load(files, new Silent(false, null, checks), 1_000);
        for (int index = 0; index < changes.length; index += 2) {
            config.set((String) changes[index], (int) changes[index + 1]);
        }
        files.put("app.xini", file);
        checks.set(0);
        final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending());
        assertThat(result.hasErrors()).as(result.render()).isFalse();
        return new Reloaded(config, result.droppedChanges().stream().map(XiniPath::toString).toList(),
                result.render(), checks.get());
    }

    /**
     * Returns the files with another limit.
     *
     * @param limit the limit
     * @return the text
     */
    @NotNull
    private static String limited(final int limit) {
        return FILE.replace("lim: int = 1000", "lim: int = " + limit);
    }

    @Test
    @DisplayName("only the change that breaks the check is dropped, and the reason names the check")
    void onlyTheCauseIsDropped() {
        final Reloaded reloaded = reload(limited(20), "s.x", 50, "s.other", 2);

        assertThat(reloaded.dropped()).containsExactly("s.x");
        assertThat(reloaded.rendered()).contains("the check `s.below` fails with this change");
        assertThat(reloaded.config().getInt("s.dx")).isEqualTo(2);
        assertThat(reloaded.config().getInt("s.other")).isEqualTo(2);
    }

    @Test
    @DisplayName("two changes that break a check each are both dropped")
    void everyCauseIsDropped() {
        final Reloaded reloaded = reload(limited(20), "s.x", 50, "s.other", 2, "s.y", 60);

        assertThat(reloaded.dropped()).containsExactly("s.x", "s.y");
        assertThat(reloaded.config().getInt("s.other")).isEqualTo(2);
    }

    @Test
    @DisplayName("two changes that break the same check each are both dropped, others stay")
    void causesOfOneCheckAreDropped() {
        final Reloaded reloaded = reload(limited(20).replace("check below = self.dx < self.lim",
                "check below = self.dx < self.lim && self.dy < self.lim").replace("check too = self.dy < self.lim\n",
                ""), "s.x", 50, "s.other", 2, "s.y", 60);

        assertThat(reloaded.dropped()).containsExactly("s.x", "s.y");
        assertThat(reloaded.config().getInt("s.other")).isEqualTo(2);
    }

    @Test
    @DisplayName("changes that are valid only together stay when a third one is dropped")
    void changesValidTogetherStay() {
        final Reloaded reloaded = reload(limited(200), "s.x", 30, "s.floor", 20, "s.y", 400);

        assertThat(reloaded.dropped()).containsExactly("s.y");
        assertThat(reloaded.config().getInt("s.floor")).isEqualTo(20);
        assertThat(reloaded.config().getInt("s.x")).isEqualTo(30);
    }

    @Test
    @DisplayName("of two changes that break a check only together, the one made first stays")
    void laterOfTwoIsDropped() {
        final Reloaded reloaded = reload(FILE.replace("check below = self.dx < self.lim",
                "check below = self.dx + self.dy < 100"), "s.x", 30, "s.other", 2, "s.y", 30);

        assertThat(reloaded.dropped()).containsExactly("s.y");
        assertThat(reloaded.config().getInt("s.x")).isEqualTo(30);
    }

    @Test
    @DisplayName("one cause among many changes is found within the bound on the attempts")
    void causeAmongManyChanges() {
        final List<Object> changes = new ArrayList<>(List.of("s.x", 50));
        for (int index = 0; index < 70; index++) {
            changes.add("s.n" + index);
            changes.add(index);
        }
        final Reloaded reloaded = reload(limited(20), changes.toArray());

        assertThat(reloaded.dropped()).containsExactly("s.x");
        assertThat(reloaded.config().getInt("s.n69")).isEqualTo(69);
    }

    @Test
    @DisplayName("beyond the bound on the attempts the changes that are not accepted are dropped")
    void boundOfTheAttempts() {
        final List<Object> changes = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            changes.add("s.n" + index);
            changes.add(index);
        }
        final Reloaded reloaded = reload(FILE + "cnt: int = ${ self.keys().len() }\ncheck few = self.cnt < 40\n",
                changes.toArray());

        // The first changes that fit stay: the file has nine keys.
        assertThat(reloaded.dropped()).hasSize(70).startsWith("s.n30").endsWith("s.n99");
        assertThat(reloaded.config().getInt("s.cnt")).isEqualTo(39);
        assertThat(reloaded.checks()).isLessThanOrEqualTo(4 * 70);
    }

    @Test
    @DisplayName("an executor that bounds its requests ends the search with that bound")
    void boundOfTheTime() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", FILE);
        final XiniConfig config = load(files, new Silent(false, Duration.ZERO, new AtomicInteger()), 1_000);
        config.set("s.x", 50);
        config.set("s.other", 2);
        files.put("app.xini", limited(20));

        final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending());

        assertThat(result.droppedChanges()).containsExactly(XiniPath.parse("s.x"), XiniPath.parse("s.other"));
        assertThat(config.getInt("s.dx")).isEqualTo(2);
    }

    @Test
    @DisplayName("a check that ran out of time or lost its worker runs once more before a change is dropped")
    void interruptedCheckRunsAgain() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", FILE);
        final AtomicInteger lost = new AtomicInteger();
        final XiniConfig config = load(files, new Silent(false, null, new AtomicInteger(), lost), 1_000);
        config.set("s.x", 3);
        files.put("app.xini", limited(500));
        // The load of the new files runs three checks, the replay the next ones.
        lost.set(4);

        final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending());

        assertThat(lost).as("one check was lost").hasNonPositiveValue();
        assertThat(result.droppedChanges()).isEmpty();
        assertThat(config.getInt("s.dx")).isEqualTo(6);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("a change the key budget refused stays dropped when a check drops another one")
    void refusedChangeDoesNotComeBack(final boolean reports) {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", BUDGET);
        final XiniConfig config = load(files, new Silent(reports, null, new AtomicInteger()), 4);
        config.set("s.a", 50);
        config.set("s.b", 60);
        files.put("app.xini", FULLER);

        final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending());

        assertThat(result.hasErrors()).as(result.render()).isFalse();
        assertThat(result.droppedChanges()).containsExactly(XiniPath.parse("s.a"), XiniPath.parse("s.b"));
        assertThat(result.render()).contains("the check `s.few` fails with this change").contains("limited to 4 keys");
        assertThat(config.getInt("s.cnt")).isEqualTo(3);
        assertThat(config.hasUnsavedChanges()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("a merging save writes nothing when the key budget and a check refuse changes")
    void mergeRefusedByBudgetAndCheck(final boolean reports) {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", BUDGET);
        final XiniConfig config = load(files, new Silent(reports, null, new AtomicInteger()), 4);
        config.set("s.a", 50);
        config.set("s.b", 60);
        files.put("app.xini", FULLER);

        final XiniSaveResult result = config.trySave(
                XiniSaveOptions.defaults().withConflict(XiniSaveOptions.Conflict.MERGE));

        assertThat(result.codes()).contains("XINI4062");
        assertThat(result.hasErrors()).isTrue();
        assertThat(files.text("app.xini")).isEqualTo(FULLER);
        assertThat(config.getInt("s.cnt")).isEqualTo(4);
        assertThat(config.unsavedChanges()).containsExactly(XiniPath.parse("s.a"), XiniPath.parse("s.b"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("a document is not saved when the key budget and a check refuse unsaved changes on top of it")
    void documentRefusedByBudgetAndCheck(final boolean reports) {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", BUDGET);
        final XiniConfig config = load(files, new Silent(reports, null, new AtomicInteger()), 4);
        final XiniDocument document = config.document().withText(FULLER, Cancellation.NONE);
        config.set("s.a", 50);
        config.set("s.b", 60);

        final XiniSaveException refused = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(document));

        assertThat(refused).isNotNull();
        assertThat(refused.diagnostics()).extracting(XiniDiagnostic::code).containsExactly("XINI4062");
        assertThat(files.text("app.xini")).isEqualTo(BUDGET);
        assertThat(config.getInt("s.cnt")).isEqualTo(4);
        assertThat(config.unsavedChanges()).containsExactly(XiniPath.parse("s.a"), XiniPath.parse("s.b"));
    }

    /**
     * Result of one reload.
     *
     * @param config the configuration after it
     * @param dropped the dropped paths
     * @param rendered the rendered result
     * @param checks number of checks the reload ran
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Reloaded(@NotNull XiniConfig config, @NotNull List<String> dropped, @NotNull String rendered,
                            int checks) {
    }

    /**
     * Runs scripts in the process and says what it is told to about itself.
     *
     * @param executor the executor that runs them, or {@code null} before one is created
     * @param reportsReads whether it claims to report every read
     * @param bound bound it names for a request, or {@code null}
     * @param checks counts the checks
     * @param lost number of checks until one is lost, not positive after that
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Silent(@Nullable ScriptExecutor executor, boolean reportsReads, @Nullable Duration bound,
                          @NotNull AtomicInteger checks, @NotNull AtomicInteger lost) implements ScriptExecutor {

        /**
         * Describes an executor that loses no check.
         *
         * @param reportsReads whether it claims to report every read
         * @param bound bound it names for a request, or {@code null}
         * @param checks counts the checks
         */
        Silent(final boolean reportsReads, @Nullable final Duration bound, @NotNull final AtomicInteger checks) {
            this(reportsReads, bound, checks, new AtomicInteger());
        }

        /**
         * Describes an executor.
         *
         * @param reportsReads whether it claims to report every read
         * @param bound bound it names for a request, or {@code null}
         * @param checks counts the checks
         * @param lost number of checks until one is lost
         */
        Silent(final boolean reportsReads, @Nullable final Duration bound, @NotNull final AtomicInteger checks,
               @NotNull final AtomicInteger lost) {
            this(null, reportsReads, bound, checks, lost);
        }

        /**
         * Returns this executor with the one that runs its requests.
         *
         * @param running the executor
         * @return the complete executor
         */
        @NotNull
        Silent running(@NotNull final ScriptExecutor running) {
            return new Silent(running, this.reportsReads, this.bound, this.checks, this.lost);
        }

        /**
         * Passes a request on, or loses it.
         *
         * @param request the request
         * @return the response
         */
        @NotNull
        @Override
        public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
            if (request.kind() == ExecutionRequest.Kind.CHECK) {
                this.checks.incrementAndGet();
                if (this.lost.get() > 0 && this.lost.decrementAndGet() == 0) {
                    return ExecutionResponse.of(List.of(ScriptOutcome.trapped(ScriptFailure.of(
                            XiniRuntimeCodes.DEADLINE, Diagnostic.builder(XiniRuntimeCodes.DEADLINE,
                                    Message.text("lost")).build()), ScriptStats.none())));
                }
            }
            return Objects.requireNonNull(this.executor, "executor").execute(request);
        }

        /**
         * Returns the bound of a request.
         *
         * @return the bound, or {@code null}
         */
        @Nullable
        @Override
        public Duration requestBoundOrNull() {
            return this.bound;
        }

        /**
         * Closes the executor that runs the scripts.
         */
        @Override
        public void close() {
            Objects.requireNonNull(this.executor, "executor").close();
        }
    }
}
