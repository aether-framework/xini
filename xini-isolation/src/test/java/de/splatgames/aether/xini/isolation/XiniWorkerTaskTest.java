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

package de.splatgames.aether.xini.isolation;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.isolation.wire.QuantityCatalog;
import de.splatgames.aether.xini.isolation.wire.WireExtra;
import de.splatgames.aether.xini.isolation.wire.WireFile;
import de.splatgames.aether.xini.isolation.wire.WireOutcome;
import de.splatgames.aether.xini.isolation.wire.WorkerRequest;
import de.splatgames.aether.xini.isolation.wire.WorkerResponse;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Tests the worker task against a context of its own, without a worker process.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniWorkerTaskTest {

    /**
     * Identity under which the host loaded the root.
     */
    private static final ResourceId ROOT = ResourceId.parse("file:///srv/app/app.xini");

    /**
     * Identity of the included file.
     */
    private static final ResourceId PART = ResourceId.parse("file:///srv/app/part.xini");

    /**
     * Root text: a computed chain, a trap and an include.
     */
    private static final String APP = "#xini 1\n#scripts allow\n#include 'part.xini'\n[s]\na: int = 1\n"
            + "b: int = ${ self.a + 1 }\nc: int = ${ self.b * 2 }\ne: int = ${ 1 / 0 }\n";

    /**
     * Included text.
     */
    private static final String PART_TEXT = "#xini 1\n[p]\nq = 7\n";

    /**
     * A target whose turn does not come is secret when its script is: the host rejects the whole answer otherwise.
     */
    @Test
    void aTargetLeftWithoutTimeKeepsItsSecrecy() {
        final ScriptExecutor unused = (ScriptExecutor) Proxy.newProxyInstance(ScriptExecutor.class.getClassLoader(),
                new Class<?>[]{ScriptExecutor.class}, (proxy, method, arguments) -> {
                    throw new AssertionError("no time is left to run");
                });
        final ExecutionRequest request = ExecutionRequest.evaluate(List.of(
                XiniPath.parse("s.open"), XiniPath.parse("s.hidden")));

        final List<ScriptOutcome> outcomes = XiniWorkerTask.each(unused, request, System.nanoTime() - 1L,
                target -> target.equals(XiniPath.parse("s.hidden"))).outcomes();

        assertThat(outcomes).extracting(ScriptOutcome::isSecret).containsExactly(false, true);
    }

    /**
     * Evaluates the requested key, and returns a computed key it read as an extra answer.
     */
    @Test
    void answersAndAddsTheComputedKeysItRead() {
        final FakeContext context = context(APP);
        final WorkerResponse response = new XiniWorkerTask().run(request(ExecutionRequest.evaluate(
                XiniPath.parse("s.c")), ScriptMode.ALLOW), context);

        assertThat(response.outcomes()).hasSize(1);
        final WireOutcome outcome = response.outcomes().getFirst();
        assertThat(outcome.kind()).isEqualTo(WireOutcome.Kind.VALUE);
        assertThat(value(outcome)).isEqualTo(XiniValue.of(4));
        assertThat(response.extras()).extracting(WireExtra::key).containsExactly(XiniPath.parse("s.b"));
        assertThat(value(response.extras().getFirst().outcome())).isEqualTo(XiniValue.of(2));
        assertThat(context.diagnostics.snapshot().all()).isEmpty();
    }

    /**
     * A request with several targets answers each of them, in request order.
     */
    @Test
    void answersEveryTargetInOrder() {
        final FakeContext context = context(APP);
        final WorkerResponse response = new XiniWorkerTask().run(request(ExecutionRequest.evaluate(List.of(
                XiniPath.parse("s.c"), XiniPath.parse("s.b"))), ScriptMode.ALLOW), context);

        assertThat(response.outcomes()).extracting(XiniWorkerTaskTest::value)
                .containsExactly(XiniValue.of(4), XiniValue.of(2));
        assertThat(response.extras()).isEmpty();
    }

    /**
     * A trap reports its diagnostic with labels in the sources the host sent.
     */
    @Test
    void reportsATrapAgainstTheSentSources() {
        final FakeContext context = context(APP);
        final WorkerResponse response = new XiniWorkerTask().run(request(ExecutionRequest.evaluate(
                XiniPath.parse("s.e")), ScriptMode.ALLOW), context);

        final WireOutcome outcome = response.outcomes().getFirst();
        assertThat(outcome.kind()).isEqualTo(WireOutcome.Kind.TRAPPED);
        assertThat(outcome.failure().diagnostic()).isZero();
        final List<Diagnostic> emitted = context.diagnostics.snapshot().all();
        assertThat(emitted).hasSize(1);
        assertThat(emitted.getFirst().labels()).isNotEmpty();
        for (final Label label : emitted.getFirst().labels()) {
            assertThat(label.span().unit()).isEqualTo(context.sources.get("f1").id());
        }
        assertThat(response.extras()).isEmpty();
    }

    /**
     * A mode the worker does not apply to a file fails the run with XINI6008.
     */
    @Test
    void failsWhenAModeDoesNotApply() {
        final FakeContext context = context(APP);
        assertThatExceptionOfType(Failed.class).isThrownBy(() -> new XiniWorkerTask().run(
                request(ExecutionRequest.evaluate(XiniPath.parse("s.b")), ScriptMode.TEXT), context));
        assertThat(context.diagnostics.snapshot().codeIds()).containsExactly("XINI6008");
    }

    /**
     * A read of a computed key in a file whose scripts do not run is a trap with the code of the in-process run.
     */
    @Test
    void readOfAFileWithoutScriptsTraps() {
        final SourceMap map = SourceMap.create();
        final Map<String, SourceUnit> sources = new LinkedHashMap<>();
        sources.put("f0", map.addRoot(SourceText.of("part.xini", "#xini 1\n#scripts text\n[p]\nc: int = ${ 1 }\n")));
        sources.put("f1", map.addRoot(SourceText.of("app.xini", "#xini 1\n#scripts allow\n#include 'part.xini'\n"
                + "[s]\nv: long = ${ match root.get(\"p.c\") { Some(Value::Int(v)) => v, _ => 0L } }\n")));
        final FakeContext context = new FakeContext(sources);
        final WorkerResponse response = new XiniWorkerTask().run(WorkerRequest.of(
                ExecutionRequest.evaluate(XiniPath.parse("s.v")),
                List.of(new WireFile("f0", PART, ScriptMode.TEXT), new WireFile("f1", ROOT, ScriptMode.ALLOW)),
                QuantityCatalog.of(List.of())), context);

        assertThat(response.outcomes().getFirst().kind()).isEqualTo(WireOutcome.Kind.TRAPPED);
        assertThat(response.outcomes().getFirst().failure().code()).isEqualTo("XINI3019");
    }

    /**
     * Checks of an included file and of its includer are answered.
     */
    @Test
    void answersChecksOfAnIncludedFileAndItsIncluder() {
        final SourceMap map = SourceMap.create();
        final Map<String, SourceUnit> sources = new LinkedHashMap<>();
        sources.put("f0", map.addRoot(SourceText.of("part.xini",
                "#xini 1\n#scripts allow\n[a]\nn: int = 3\ncheck base_ok = self.n > 0\n")));
        sources.put("f1", map.addRoot(SourceText.of("app.xini", "#xini 1\n#scripts allow\n#include 'part.xini'\n"
                + "[a]\ncheck input_ok = self.n < 10\n")));
        final FakeContext context = new FakeContext(sources);
        final WorkerResponse response = new XiniWorkerTask().run(WorkerRequest.of(
                ExecutionRequest.check(List.of(XiniPath.parse("a.input_ok"))),
                List.of(new WireFile("f0", PART, ScriptMode.ALLOW), new WireFile("f1", ROOT, ScriptMode.ALLOW)),
                QuantityCatalog.of(List.of())), context);

        assertThat(response.outcomes()).hasSize(1);
        assertThat(context.diagnostics.snapshot().all()).isEmpty();
    }

    /**
     * A key read by a name the script looks up is reported by the answer of the key whose script read it.
     */
    @Test
    void reportsAReadByNameWithItsOwnKey() {
        final FakeContext context = context("#xini 1\n#scripts allow\n#include 'part.xini'\n[s]\nx: int = 1\n"
                + "y: long = ${ match root.get(\"s.x\") { Some(Value::Int(v)) => v, _ => 0L } }\n"
                + "z: long = ${ self.y * 2 }\n");
        final WorkerResponse response = new XiniWorkerTask().run(request(ExecutionRequest.evaluate(
                XiniPath.parse("s.z")), ScriptMode.ALLOW), context);

        assertThat(response.outcomes().getFirst().reads()).containsExactly(XiniPath.parse("s.y"));
        assertThat(response.extras()).hasSize(1);
        assertThat(response.extras().getFirst().key()).isEqualTo(XiniPath.parse("s.y"));
        assertThat(response.extras().getFirst().outcome().reads()).containsExactly(XiniPath.parse("s.x"));
    }

    /**
     * A file set the worker's load does not reproduce fails the run with XINI6006.
     */
    @Test
    void failsWhenTheLoadDiffers() {
        final FakeContext context = context("#xini 1\n#scripts allow\n[s]\nb: int = ${ 2 }\n");
        assertThatExceptionOfType(Failed.class).isThrownBy(() -> new XiniWorkerTask().run(
                request(ExecutionRequest.evaluate(XiniPath.parse("s.b")), ScriptMode.ALLOW), context));
        assertThat(context.diagnostics.snapshot().codeIds()).containsExactly("XINI6006");
    }

    /**
     * A file key without a source fails the run with XINI6006.
     */
    @Test
    void failsWhenASourceIsMissing() {
        final FakeContext context = new FakeContext(Map.of("f0",
                SourceUnit.standalone(SourceText.of("part.xini", PART_TEXT))));
        assertThatExceptionOfType(Failed.class).isThrownBy(() -> new XiniWorkerTask().run(
                request(ExecutionRequest.evaluate(XiniPath.parse("s.b")), ScriptMode.ALLOW), context));
        assertThat(context.diagnostics.snapshot().codeIds()).containsExactly("XINI6006");
    }

    /**
     * Root text with a chain of three computed keys over one plain key.
     */
    private static final String CHAIN = "#xini 1\n#scripts allow\n#include 'part.xini'\n[s]\na: int = 1\n"
            + "b: int = ${ self.a + 1 }\nc: int = ${ self.b + 1 }\nd: int = ${ self.c + 1 }\n";

    /**
     * The answer of a target and of every key behind it report what the script of that one key read.
     */
    @Test
    void reportsTheReadsOfEachKeyAlone() {
        final WorkerResponse response = new XiniWorkerTask().run(request(ExecutionRequest.evaluate(
                XiniPath.parse("s.d")), ScriptMode.ALLOW), context(CHAIN));

        assertThat(response.outcomes().getFirst().reads()).containsExactly(XiniPath.parse("s.c"));
        assertThat(response.extras()).extracting(WireExtra::key)
                .containsExactly(XiniPath.parse("s.c"), XiniPath.parse("s.b"));
        assertThat(response.extras().getFirst().outcome().reads()).containsExactly(XiniPath.parse("s.b"));
        assertThat(response.extras().getLast().outcome().reads()).containsExactly(XiniPath.parse("s.a"));
        assertThat(response.outcomes().getFirst().isVolatile()).isFalse();
    }

    /**
     * When the bound on the evaluated keys stops the round, the target keeps its answer and the keys evaluated until
     * then are sent.
     */
    @Test
    void aStoppedRoundCostsOnlyTheKeysLeftOut() {
        final WorkerResponse response = new XiniWorkerTask(ScriptPolicy.allow().build(), 1).run(request(
                ExecutionRequest.evaluate(XiniPath.parse("s.d")), ScriptMode.ALLOW), context(CHAIN));

        assertThat(response.outcomes().getFirst().isVolatile()).isFalse();
        assertThat(value(response.outcomes().getFirst())).isEqualTo(XiniValue.of(4));
        assertThat(response.extras()).extracting(WireExtra::key).containsExactly(XiniPath.parse("s.c"));
    }

    /**
     * Live changes are part of the state the worker loads: a script sees the changed value, the inserted key in the
     * listing and not the removed one, and a check that fails on the files' own values does not stop the load.
     */
    @Test
    void liveChangesArePartOfTheState() {
        final String text = "#xini 1\n#scripts allow\n#include 'part.xini'\n[s]\na: int = 1\ngone = 1\n"
                + "n = ${ self.keys() }\nd: int = ${ self.a + 1 }\ncheck ok = self.a > 5\n";
        final Map<XiniPath, XiniValue> changes = new LinkedHashMap<>();
        changes.put(XiniPath.parse("s.z"), XiniValue.of(1));
        changes.put(XiniPath.parse("s.a"), XiniValue.of(41));
        changes.put(XiniPath.parse("s.b"), XiniValue.of(2));
        final WorkerRequest request = request(ExecutionRequest.evaluate(List.of(XiniPath.parse("s.d"),
                XiniPath.parse("s.n"))), ScriptMode.ALLOW).withChanges(changes, QuantityCatalog.empty())
                .withRemoved(List.of(XiniPath.parse("s.gone")));

        final WorkerResponse response = new XiniWorkerTask().run(request, context(text));

        assertThat(value(response.outcomes().getFirst())).isEqualTo(XiniValue.of(42));
        assertThat(value(response.outcomes().getLast())).isEqualTo(XiniValue.of(List.of(XiniValue.of("a"),
                XiniValue.of("n"), XiniValue.of("d"), XiniValue.of("z"), XiniValue.of("b"))));
    }

    /**
     * The time a load took counts against the run: when it used the run up, the target is still answered, and no key
     * beside it is evaluated.
     */
    @Test
    void loadTimeLeavesNoTimeForExtras() {
        final FakeContext context = new FakeContext(context(APP).sources, Duration.ofMillis(400L), 300L);
        final WorkerResponse response = new XiniWorkerTask().run(request(ExecutionRequest.evaluate(
                XiniPath.parse("s.c")), ScriptMode.ALLOW), context);

        assertThat(value(response.outcomes().getFirst())).isEqualTo(XiniValue.of(4));
        assertThat(response.outcomes().getFirst().isVolatile()).isFalse();
        assertThat(response.extras()).isEmpty();
    }

    /**
     * Decodes the value of an answered outcome.
     *
     * @param outcome the wire outcome
     * @return its value
     */
    @NotNull
    private static XiniValue value(@NotNull final WireOutcome outcome) {
        return ((ScriptOutcome.Value) outcome.toScriptOutcome(QuantityCatalog.of(List.of()), List.of())).value();
    }

    /**
     * Builds a request over the include and the root, in the order a load finishes them.
     *
     * @param execution the runtime request
     * @param rootMode the mode sent for the root
     * @return the worker request
     */
    @NotNull
    private static WorkerRequest request(@NotNull final ExecutionRequest execution,
                                         @NotNull final ScriptMode rootMode) {
        return WorkerRequest.of(execution, List.of(new WireFile("f0", PART, ScriptMode.DENY),
                new WireFile("f1", ROOT, rootMode)), QuantityCatalog.of(List.of()));
    }

    /**
     * Builds a context whose sources hold a root text and the include.
     *
     * @param root the root text
     * @return the context
     */
    @NotNull
    private static FakeContext context(@NotNull final String root) {
        final SourceMap map = SourceMap.create();
        final SourceUnit part = map.addRoot(SourceText.of("part.xini", PART_TEXT));
        final Map<String, SourceUnit> sources = new LinkedHashMap<>();
        sources.put("f0", part);
        sources.put("f1", map.addRoot(SourceText.of("app.xini", root)));
        return new FakeContext(sources);
    }

    /**
     * Thrown where the framework would end a run as failed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Failed extends RuntimeException {

        /**
         * Serial version of the exception.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the exception.
         */
        Failed() {
            super("failed", null, false, false);
        }
    }

    /**
     * Context with fixed sources and its own diagnostics.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FakeContext implements TaskContext {

        /**
         * Sources by key.
         */
        @NotNull
        private final Map<String, SourceUnit> sources;

        /**
         * Diagnostics of the run.
         */
        @NotNull
        private final Diagnostics diagnostics = Diagnostics.create();

        /**
         * Deadline of the run.
         */
        @NotNull
        private final Duration deadline;

        /**
         * Time every request for a source takes, in milliseconds.
         */
        private final long sourceMillis;

        /**
         * Creates a context with a deadline far away and sources at hand.
         *
         * @param sources sources by key
         */
        FakeContext(@NotNull final Map<String, SourceUnit> sources) {
            this(sources, Duration.ofMinutes(1L), 0L);
        }

        /**
         * Creates a context whose sources take time.
         *
         * @param sources sources by key
         * @param deadline deadline of the run
         * @param sourceMillis time every request for a source takes
         */
        FakeContext(@NotNull final Map<String, SourceUnit> sources, @NotNull final Duration deadline,
                    final long sourceMillis) {
            this.sources = sources;
            this.deadline = deadline;
            this.sourceMillis = sourceMillis;
        }

        /**
         * Not used by the task.
         *
         * @return never returns
         */
        @NotNull
        @Override
        public Budget budget() {
            throw new UnsupportedOperationException("budget");
        }

        /**
         * Not used by the task.
         *
         * @return never returns
         */
        @NotNull
        @Override
        public IsolationBudget isolationBudget() {
            throw new UnsupportedOperationException("isolationBudget");
        }

        /**
         * Returns the deadline of the run.
         *
         * @return the deadline
         */
        @NotNull
        @Override
        public Duration deadline() {
            return this.deadline;
        }

        /**
         * Returns a cancellation that never fires.
         *
         * @return no cancellation
         */
        @NotNull
        @Override
        public Cancellation cancellation() {
            return Cancellation.none();
        }

        /**
         * Returns the diagnostics of the run.
         *
         * @return the diagnostics
         */
        @NotNull
        @Override
        public Diagnostics diagnostics() {
            return this.diagnostics;
        }

        /**
         * Returns a source by key.
         *
         * @param key the key
         * @return the source
         */
        @NotNull
        @Override
        public SourceUnit source(@NotNull final String key) {
            LockSupport.parkNanos(Duration.ofMillis(this.sourceMillis).toNanos());
            final SourceUnit unit = this.sources.get(key);
            if (unit == null) {
                throw new IllegalArgumentException("no source " + key);
            }
            return unit;
        }

        /**
         * Returns the source keys.
         *
         * @return the keys
         */
        @NotNull
        @Override
        public List<String> sourceKeys() {
            return List.copyOf(this.sources.keySet());
        }

        /**
         * Not used by the task.
         *
         * @return never returns
         */
        @NotNull
        @Override
        public JsonValue config() {
            throw new UnsupportedOperationException("config");
        }

        /**
         * Not used by the task.
         *
         * @return never returns
         */
        @NotNull
        @Override
        public Appendable log() {
            throw new UnsupportedOperationException("log");
        }

        /**
         * Ends the run as failed.
         *
         * @param <O> the return type
         * @return never returns
         */
        @NotNull
        @Override
        public <O> O fail() {
            throw new Failed();
        }

        /**
         * Ends the run at a budget.
         *
         * @param <O> the return type
         * @param kind the budget
         * @return never returns
         */
        @NotNull
        @Override
        public <O> O exceeded(@NotNull final BudgetKind kind) {
            throw new Failed();
        }
    }
}
