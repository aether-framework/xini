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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.compiled;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.compiledFunction;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.evaluate;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.failure;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.path;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that an outcome of a secret script shows nothing the script computed, however it ends.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutorSecretTest {

    /**
     * Text that must not leave a secret script.
     */
    @NotNull
    private static final String MARKER = "hunter2";

    @ParameterizedTest(name = "{1}")
    @DisplayName("a failing secret script keeps its code and loses what its text says")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            fn at(k: string) -> int { let m = ["a": 1]; m[k] } fn t() -> int { at("hunter2") } ~ XINI3005
            fn t() -> int { let m = ["a": 1]; m["hunter2"] }                     ~ XINI3005
            """)
    void masksTraps(@NotNull final String items, @NotNull final String code) {
        final TestProgram open = new TestProgram().key("a", compiled(items, false))
                .function("f", compiledFunction(items), false);
        final TestProgram secret = new TestProgram().key("a", compiled(items, true))
                .function("f", compiledFunction(items), true);

        for (final ExecutionRequest request : List.of(evaluate("a"), ExecutionRequest.call(path("f"), List.of()))) {
            // Without the mark the text is there, so its absence below proves something.
            final ScriptOutcome shown = execute(open, request).single();
            assertThat(failure(shown).message()).contains(MARKER);
            assertThat(shown.isSecret()).isFalse();

            final ExecutionResponse response = execute(secret, request);
            assertThat(show(response.single())).isEqualTo(code);
            assertMasked(response);
            assertThat(failure(response.single()).guestStack()).isNotEmpty();
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the string form of a secret outcome does not tell how much work the script did")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            value      ~ fn t() -> int { let mut n = 0; while n < LOOPS { n += 1; } 1 }
            nothing    ~ fn t() { let mut n = 0; while n < LOOPS { n += 1; } }
            trap       ~ fn t() -> int { let mut n = 0; while n < LOOPS { n += 1; } 1 / (n - n) }
            length     ~ fn t() { let mut n = 0; let mut s = "a"; while n < LOOPS { n += 1; } loop { s = s + s; } }
            """)
    void hidesCounters(@NotNull final String kind, @NotNull final String items) {
        final CompiledScript shorter = compiled(items.replace("LOOPS", "3"), true);
        final CompiledScript longer = compiled(items.replace("LOOPS", "40"), true);
        final ExecutionResponse few = execute(new TestProgram().key("a", shorter), evaluate("a"));
        final ExecutionResponse many = execute(new TestProgram().key("a", longer), evaluate("a"));

        assertThat(few.single().stats().steps()).as(kind).isNotEqualTo(many.single().stats().steps());
        assertThat(few.single().toString()).isEqualTo(many.single().toString());
        assertThat(few.toString()).isEqualTo(many.toString());
    }

    @Test
    @DisplayName("the string form of a secret outcome does not tell how many keys the script has read")
    void hidesReads() {
        final List<String> texts = new ArrayList<>();
        for (int reads = 0; reads < 2; reads++) {
            final int count = reads;
            final TestProgram program = new TestProgram().key("a", new TestProgram.HandWritten((context, view) -> {
                for (int index = 0; index < count; index++) {
                    view.read(context, path("b"));
                }
                return null;
            }, true, false));
            final ScriptOutcome outcome = execute(program, evaluate("a")).single();
            assertThat(outcome.reads()).hasSize(count);
            texts.add(outcome.toString());
        }
        assertThat(texts.getFirst()).isEqualTo(texts.getLast());
    }

    @Test
    @DisplayName("a defect in a secret script loses its cause as well")
    void masksDefects() {
        final Supplier<CallOutcome> defect = () -> {
            throw new IllegalStateException(MARKER);
        };
        final TestProgram program = new TestProgram()
                .key("a", new TestProgram.HandWritten((_, _) -> {
                    throw new IllegalStateException(MARKER);
                }, true, false))
                .function("f", new TestProgram.HandWrittenFunction(FunctionSignature.of("f", List.of(),
                        CheckType.UNIT), defect), true);

        for (final ExecutionRequest request : List.of(evaluate("a"), ExecutionRequest.call(path("f"), List.of()))) {
            final ExecutionResponse response = execute(program, request);
            assertThat(show(response.single())).isEqualTo("XINI3026");
            assertThat(failure(response.single()).cause()).isNull();
            assertMasked(response);
        }
    }

    @Test
    @DisplayName("a target whose look-up fails counts as secret and tells only the class of the exception")
    void masksFailedLookUps() {
        final ScriptProgram program = new ScriptProgram() {

            @Override
            public boolean hasErrors() {
                return false;
            }

            @NotNull
            @Override
            public CompiledScript computed(@NotNull final XiniPath key) {
                throw new IllegalStateException(MARKER, new IllegalArgumentException(MARKER));
            }

            @NotNull
            @Override
            public CompiledScript check(@NotNull final XiniPath check) {
                throw new IllegalStateException(MARKER);
            }

            @NotNull
            @Override
            public CompiledFunction function(@NotNull final XiniPath function) {
                throw new IllegalStateException(MARKER);
            }

            @Override
            public boolean isSecretFunction(@NotNull final XiniPath function) {
                throw new IllegalStateException(MARKER);
            }

            @Override
            public boolean isVolatileFunction(@NotNull final XiniPath function) {
                throw new IllegalStateException(MARKER);
            }

            @NotNull
            @Override
            public Set<XiniPath> writeTargets(@NotNull final XiniPath function) {
                throw new IllegalStateException(MARKER);
            }

            @NotNull
            @Override
            public RunEnvironment open(@NotNull final ExecutionRequest request) {
                throw new AssertionError("nothing runs");
            }
        };

        for (final ExecutionRequest request : List.of(evaluate("a"), ExecutionRequest.check(List.of(path("a"))),
                ExecutionRequest.call(path("f"), List.of()))) {
            final ExecutionResponse response = execute(program, request);
            assertThat(show(response.single())).isEqualTo("XINI3026");
            assertMasked(response);
            assertThat(failure(response.single()).causeType()).isEqualTo("java.lang.IllegalStateException");
        }
    }

    @Test
    @DisplayName("a key that is not looked up any more counts as secret")
    void marksSkippedLookUps() {
        final CancellationSource stopped = CancellationSource.create();
        stopped.cancel();
        final TestProgram program = new TestProgram().key("a", compiled("fn t() -> int { 1 }"));

        final ExecutionResponse response = execute(program, evaluate("a").withCancellation(stopped.token()));

        assertThat(show(response.single())).isEqualTo("XINI3016");
        assertThat(program.lookUps()).isZero();
        assertMasked(response);
    }

    @Test
    @DisplayName("a secret value and a secret returned error are given only by their own accessors")
    void marksValues() {
        final TestProgram program = new TestProgram()
                .key("a", compiled("fn t() -> string { \"hunter2\" }", true))
                .function("f", new TestProgram.HandWrittenFunction(FunctionSignature.of("f", List.of(),
                        CheckType.UNIT), () -> CallOutcome.error(XiniValue.of(MARKER))), true);

        final ExecutionResponse value = execute(program, evaluate("a"));
        assertThat(value.single().isSecret()).isTrue();
        assertThat(show(value.single())).isEqualTo("hunter2");
        assertThat(value + " " + value.single()).doesNotContain(MARKER);

        final ExecutionResponse error = execute(program, ExecutionRequest.call(path("f"), List.of()));
        assertThat(error.single().isSecret()).isTrue();
        assertThat(show(error.single())).isEqualTo("error hunter2");
        assertThat(error + " " + error.single()).doesNotContain(MARKER);
    }

    /**
     * Executes a request.
     *
     * @param program scripts
     * @param request request
     * @return the response
     */
    @NotNull
    private static ExecutionResponse execute(@NotNull final ScriptProgram program,
                                             @NotNull final ExecutionRequest request) {
        try (InProcessExecutor executor = InProcessExecutor.callerThread(program)) {
            return executor.execute(request.withLimits(ScriptLimits.strict()));
        }
    }

    /**
     * Requires that the marker is in no part of a failed secret outcome.
     *
     * @param response response with one outcome
     */
    private static void assertMasked(@NotNull final ExecutionResponse response) {
        final ScriptOutcome outcome = response.single();
        final ScriptFailure failure = failure(outcome);
        assertThat(outcome.isSecret()).isTrue();
        assertThat(failure.cause()).isNull();
        assertThat(failure.diagnostic().notes()).isEmpty();
        assertThat(failure.diagnostic().labels()).allMatch(label -> !label.toString().contains(MARKER));
        assertThat(String.join("\n", response.toString(), outcome.toString(), failure.toString(), failure.message(),
                failure.diagnostic().toString(), failure.diagnostic().message().toPlainString(),
                failure.diagnostic().trace().toString(), failure.guestStack().toString())).doesNotContain(MARKER);
    }
}
