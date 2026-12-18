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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.runtime.compile.ClosureBackend;
import de.splatgames.aether.xini.runtime.compile.Program;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.failure;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.path;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the writes of a {@code mut fn} collect in the run, are seen by its own reads, and leave the executor
 * only with a completed value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ExecutorWritesTest {

    /**
     * Key the functions write.
     */
    @NotNull
    private static final XiniPath CURRENT = path("pool.current");

    /**
     * Marker that no view of a written value may show.
     */
    @NotNull
    private static final String MARKER = "marker-" + Long.toHexString(System.nanoTime());

    /**
     * Returns a program whose {@code mut fn pool.m} can write the keys of the pool.
     *
     * @param view the configuration
     * @param secret whether the function is secret
     * @param arity number of its {@code int} parameters
     * @param body body of {@code pool.m}
     * @return the program
     */
    @NotNull
    static TestProgram program(@NotNull final MapView view, final boolean secret, final int arity,
                               @NotNull final MutatingFunction.Body body) {
        return new TestProgram().cells(ComputedCells.create(view))
                .function("pool.m", MutatingFunction.of(arity, true, body), secret)
                .writes("pool.m", "pool.current", "pool.other");
    }

    /**
     * Calls {@code pool.m} of a program over a view with every write granted.
     *
     * @param view the configuration
     * @param secret whether the function is secret
     * @param body body of {@code pool.m}
     * @param arguments arguments
     * @return the response
     */
    @NotNull
    private static ExecutionResponse call(@NotNull final MapView view, final boolean secret,
                                          @NotNull final MutatingFunction.Body body,
                                          @NotNull final XiniValue... arguments) {
        try (InProcessExecutor executor = InProcessExecutor.create(program(view, secret, arguments.length, body),
                ScriptPolicy.allow().allowWrites().build())) {
            return executor.execute(ExecutionRequest.call(path("pool.m"), List.of(arguments)));
        }
    }

    /**
     * Returns a view of the pool.
     *
     * @return the view
     */
    @NotNull
    static MapView pool() {
        return new MapView().data("pool.current", XiniValue.of(8)).data("pool.other", XiniValue.of(1))
                .data("pool.max", XiniValue.of(64));
    }

    /**
     * Body of {@code resize}: an error above the maximum, else a write of the size and {@code 0}.
     *
     * @param context context
     * @param environment environment
     * @param arguments the size
     * @return the outcome
     */
    @NotNull
    private static CallOutcome resize(@NotNull final ExecutionContext context,
                                      @NotNull final ScriptEnvironment environment,
                                      @NotNull final List<XiniValue> arguments) {
        final XiniValue size = arguments.getFirst();
        final XiniValue max = Objects.requireNonNull(environment.read(context, path("pool.max"), null), "max");
        if (Long.parseLong(size.text()) > Long.parseLong(max.text())) {
            return CallOutcome.error(XiniValue.of("too large"));
        }
        environment.write(context, CURRENT, size);
        return CallOutcome.value(XiniValue.of(0));
    }

    @Test
    @DisplayName("resize(32) returns 0 and carries its write; resize(99) returns an error and carries none")
    void resizeTable() {
        final ScriptOutcome done = call(pool(), false, ExecutorWritesTest::resize, XiniValue.of(32)).single();
        final ScriptOutcome refused = call(pool(), false, ExecutorWritesTest::resize, XiniValue.of(99)).single();

        assertAll(
                () -> assertThat(show(done)).isEqualTo("0"),
                () -> assertThat(done.writes()).containsExactly(new KeyWrite(CURRENT, XiniValue.of(32), false)),
                () -> assertThat(done.isMemoisable()).isFalse(),
                () -> assertThat(show(refused)).isEqualTo("error too large"),
                () -> assertThat(refused.writes()).isEmpty());
    }

    @Test
    @DisplayName("the run's own reads see its writes: read, get, a read of the winner's file, not of another file")
    void readYourWrites() {
        final List<String> seen = new ArrayList<>();
        final ScriptOutcome outcome = call(pool(), false, (context, environment, _) -> {
            environment.write(context, CURRENT, XiniValue.of(5));
            seen.add(Objects.requireNonNull(environment.read(context, CURRENT, null)).text());
            seen.add(Objects.requireNonNull(environment.get(context, CURRENT)).text());
            seen.add(Objects.requireNonNull(environment.read(context, CURRENT, MapView.FILE)).text());
            seen.add(String.valueOf(environment.read(context, CURRENT, ResourceId.virtual("other.xini"))));
            environment.write(context, CURRENT, XiniValue.of(6));
            environment.write(context, path("pool.other"), XiniValue.of(2));
            seen.add(Objects.requireNonNull(environment.read(context, CURRENT, null)).text());
            return CallOutcome.nothing();
        }).single();

        assertAll(
                () -> assertThat(seen).containsExactly("5", "5", "5", "null", "6"),
                () -> assertThat(outcome.writes()).containsExactly(new KeyWrite(CURRENT, XiniValue.of(6), false),
                        new KeyWrite(path("pool.other"), XiniValue.of(2), false)));
    }

    @Test
    @DisplayName("a trap after two writes leaves no write")
    void trapRollsBack() {
        final ScriptOutcome outcome = call(pool().unwritable("pool.other"), false, (context, environment, _) -> {
            environment.write(context, CURRENT, XiniValue.of(5));
            environment.write(context, CURRENT, XiniValue.of(6));
            environment.write(context, path("pool.other"), XiniValue.of(2));
            return CallOutcome.nothing();
        }).single();

        assertAll(
                () -> assertThat(failure(outcome).code()).isSameAs(XiniRuntimeCodes.WRITE_REFUSED),
                () -> assertThat(failure(outcome).message())
                        .isEqualTo("cannot write `pool.other`: `app.xini` cannot be written"),
                () -> assertThat(outcome.writes()).isEmpty());
    }

    @Test
    @DisplayName("a step limit after a write leaves no write")
    void stepLimitRollsBack() {
        final ScriptOutcome outcome = call(pool(), false, (context, environment, _) -> {
            environment.write(context, CURRENT, XiniValue.of(5));
            for (long index = 0; index < 1_000_000_000L; index++) {
                context.step();
            }
            return CallOutcome.nothing();
        }).single();

        assertAll(
                () -> assertThat(outcome).isInstanceOf(ScriptOutcome.Trapped.class),
                () -> assertThat(outcome.writes()).isEmpty());
    }

    @Test
    @DisplayName("a write of a key that refuses writes traps XINI3021 with the file")
    void unwritableKeyTraps() {
        final ScriptOutcome outcome = call(pool().unwritable("pool.current"), false, ExecutorWritesTest::resize,
                XiniValue.of(32)).single();

        assertAll(
                () -> assertThat(failure(outcome).code()).isSameAs(XiniRuntimeCodes.WRITE_REFUSED),
                () -> assertThat(failure(outcome).message())
                        .isEqualTo("cannot write `pool.current`: `app.xini` cannot be written"),
                () -> assertThat(outcome.writes()).isEmpty());
    }

    @Test
    @DisplayName("a computed key that writes ends as an internal failure and is not memoised")
    void writeFromEvaluateFails() {
        final TestProgram program = new TestProgram()
                .cells(ComputedCells.create(pool().computed("pool.free")))
                .key("pool.free", (context, environment) -> {
                    environment.write(context, CURRENT, XiniValue.of(1));
                    return XiniValue.of(1);
                });
        final ScriptOutcome outcome;
        try (InProcessExecutor executor = InProcessExecutor.create(program,
                ScriptPolicy.allow().allowWrites().build())) {
            outcome = executor.execute(TestProgram.evaluate("pool.free")).single();
        }

        assertAll(
                () -> assertThat(failure(outcome).code()).isSameAs(XiniRuntimeCodes.INTERNAL_FAILURE),
                () -> assertThat(outcome.isMemoisable()).isFalse(),
                () -> assertThat(outcome.writes()).isEmpty());
    }

    @Test
    @DisplayName("a write of a secret key is marked secret, and no view of the outcome shows its value")
    void secretWrites() {
        final MapView view = pool().secretData("pool.token", XiniValue.of("old"));
        final ExecutionResponse response = call(view, true, (context, environment, _) -> {
            environment.write(context, path("pool.token"), XiniValue.of(MARKER));
            environment.write(context, CURRENT, XiniValue.of(MARKER + "-open"));
            return CallOutcome.nothing();
        });
        final ScriptOutcome outcome = response.single();

        assertAll(
                () -> assertThat(outcome.writes()).extracting(KeyWrite::secret).containsExactly(true, false),
                () -> assertThat(outcome.toString()).doesNotContain(MARKER),
                () -> assertThat(response.toString()).doesNotContain(MARKER),
                () -> assertThat(outcome.writes().toString()).doesNotContain(MARKER));
    }

    @Test
    @DisplayName("a non-secret function that writes a secret key leaves its outcome non-secret; no view shows the text")
    void nonSecretFunctionWritingASecretKey() {
        final MapView view = pool().secretData("pool.token", XiniValue.of("old"));
        final ExecutionResponse response = call(view, false, (context, environment, _) -> {
            environment.write(context, path("pool.token"), XiniValue.of(MARKER));
            return CallOutcome.value(XiniValue.of(1));
        });
        final ScriptOutcome outcome = response.single();

        assertAll(
                () -> assertThat(outcome.isSecret()).isFalse(),
                () -> assertThat(outcome.writes()).extracting(KeyWrite::secret).containsExactly(true),
                () -> assertThat(outcome.toString()).doesNotContain(MARKER),
                () -> assertThat(TestProgram.show(outcome)).doesNotContain(MARKER),
                () -> assertThat(response.toString()).doesNotContain(MARKER),
                () -> assertThat(outcome.writes().toString()).doesNotContain(MARKER),
                () -> assertThat(outcome.writes().getFirst().toString()).doesNotContain(MARKER));
    }

    @Test
    @DisplayName("compiled writes: a Section value sees the write, and two compound writes add up")
    void compiledWrites() {
        final Program source = Program.withKeys("", """
                [pool]
                current: int = 8
                mut fn set() -> long {
                    self.current = 5;
                    let s = self;
                    match s.get("current") { Some(Value::Int(v)) => v, _ => 0L }
                }
                mut fn bump() -> int { self.current += 1; self.current += 1; self.current }
                """);
        final ClosureBackend backend = ClosureBackend.create(source);
        final MapView view = new MapView().data("pool.current", XiniValue.of(8), ResourceId.parse("mem:/app.xini"));
        final List<ScriptOutcome> outcomes = new ArrayList<>();
        for (final String name : List.of("pool.set", "pool.bump")) {
            final CompiledScript script = backend.compileBody(source.key(name), name, false, false);
            outcomes.add(call(view, false, (context, environment, _) ->
                    CallOutcome.value(Objects.requireNonNull(script.evaluate(context, environment), name))).single());
        }

        assertAll(
                () -> assertThat(show(outcomes.getFirst())).isEqualTo("5"),
                () -> assertThat(outcomes.getFirst().writes())
                        .containsExactly(new KeyWrite(CURRENT, XiniValue.of(5), false)),
                () -> assertThat(show(outcomes.getLast())).isEqualTo("10"),
                () -> assertThat(outcomes.getLast().writes())
                        .containsExactly(new KeyWrite(CURRENT, XiniValue.of(10), false)));
    }

    @Test
    @DisplayName("a check that writes ends as an internal failure and is not memoised")
    void writeFromCheckFails() {
        final TestProgram program = new TestProgram().cells(ComputedCells.create(pool()))
                .check("pool.ok", new TestProgram.HandWritten((context, environment) -> {
                    environment.write(context, CURRENT, XiniValue.of(1));
                    return XiniValue.of(true);
                }, false, false));
        final ScriptOutcome outcome;
        try (InProcessExecutor executor = InProcessExecutor.create(program,
                ScriptPolicy.allow().allowWrites().build())) {
            outcome = executor.execute(ExecutionRequest.check(List.of(path("pool.ok")))).single();
        }

        assertAll(
                () -> assertThat(failure(outcome).code()).isSameAs(XiniRuntimeCodes.INTERNAL_FAILURE),
                () -> assertThat(outcome.isMemoisable()).isFalse(),
                () -> assertThat(outcome.writes()).isEmpty());
    }

    @Test
    @DisplayName("a write the run holds no capability for ends as an internal failure and is not memoised")
    void writeWithoutCapabilityFails() {
        final MutatingFunction.Body body = (context, environment, _) -> {
            environment.write(context, CURRENT, XiniValue.of(1));
            return CallOutcome.nothing();
        };
        final TestProgram undeclared = new TestProgram().cells(ComputedCells.create(pool()))
                .function("pool.m", MutatingFunction.of(0, true, body), false);
        final TestProgram pure = new TestProgram().cells(ComputedCells.create(pool()))
                .function("pool.m", MutatingFunction.of(0, false, body), false);
        final List<ScriptOutcome> outcomes = new ArrayList<>();
        try (InProcessExecutor below = InProcessExecutor.create(undeclared,
                ScriptPolicy.allow().allowWritesBelow("pool.other").build());
             InProcessExecutor none = InProcessExecutor.create(pure, ScriptPolicy.allow().build())) {
            outcomes.add(below.execute(ExecutionRequest.call(path("pool.m"), List.of())).single());
            outcomes.add(none.execute(ExecutionRequest.call(path("pool.m"), List.of())).single());
        }

        assertThat(outcomes).allSatisfy(outcome -> {
            assertThat(failure(outcome).code()).isSameAs(XiniRuntimeCodes.INTERNAL_FAILURE);
            assertThat(outcome.isMemoisable()).isFalse();
            assertThat(outcome.writes()).isEmpty();
        });
    }

    @Test
    @DisplayName("a trap of a secret mut fn after a write is masked and carries no write")
    void secretTrapHasNoWrites() {
        final CompiledFunction failing = TestProgram.compiledFunction(
                "fn t() -> int { let m = [\"a\": 1]; m[\"" + MARKER + "\"] }");
        final ExecutionResponse response = call(pool().secretData("pool.token", XiniValue.of("old")), true,
                (context, environment, _) -> {
                    environment.write(context, path("pool.token"), XiniValue.of(MARKER));
                    return failing.call(context, environment, List.of());
                });
        final ScriptOutcome outcome = response.single();

        assertAll(
                () -> assertThat(show(outcome)).isEqualTo("XINI3005"),
                () -> assertThat(outcome.isSecret()).isTrue(),
                () -> assertThat(failure(outcome).message()).doesNotContain(MARKER),
                () -> assertThat(outcome.writes()).isEmpty(),
                () -> assertThat(response.toString()).doesNotContain(MARKER));
    }

    @Test
    @DisplayName("two runs of a secret mut fn that write different values read the same")
    void secretWritesLookAlike() {
        final List<String> texts = new ArrayList<>();
        for (final String value : List.of("first-" + MARKER, "second-value-" + MARKER)) {
            final ExecutionResponse response = call(pool().secretData("pool.token", XiniValue.of("old")), true,
                    (context, environment, _) -> {
                        environment.write(context, path("pool.token"), XiniValue.of(value));
                        return CallOutcome.nothing();
                    });
            assertThat(response.single().writes()).hasSize(1);
            texts.add(response + " " + response.single() + " " + response.single().writes());
        }

        assertThat(texts.getFirst()).isEqualTo(texts.getLast()).doesNotContain(MARKER);
    }
}
