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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.compile.Program;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.compiled;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.compiledFunction;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.evaluate;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.failure;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.path;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies how results, traps and defects become outcomes, and what the executor refuses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InProcessExecutorTest {

    /**
     * Evaluator of the tests.
     */
    @NotNull
    private final Evaluator evaluator = Evaluator.builder().maxThreads(1).unresponsiveGrace(Duration.ofSeconds(30))
            .build();

    @AfterEach
    void closeEvaluator() {
        this.evaluator.close();
    }

    @Test
    @DisplayName("targets are answered in order of the request, and a failing one leaves the next its full limits")
    void answersInOrder() {
        final TestProgram program = new TestProgram()
                .key("a", (context, _) -> {
                    context.step(10);
                    return XiniValue.of(1);
                })
                .key("b", compiled("fn t() -> int { loop { } }"))
                .key("c", (context, _) -> {
                    context.step(10);
                    return XiniValue.of(3);
                })
                .key("d", compiled("fn t() { }"));
        final ExecutionRequest request = evaluate("c", "b", "a", "d")
                .withLimits(ScriptLimits.defaults().withMaxSteps(10));

        final ExecutionResponse response = this.execute(program, request);

        assertThat(response.answers(request)).isTrue();
        assertThat(response.outcomes()).extracting(TestProgram::show).containsExactly("3", "XINI3011", "1", "nothing");
        assertThat(response.outcome(0).stats().steps()).isEqualTo(10L);
        assertThat(program.opened()).isEqualTo(4);
    }

    @Test
    @DisplayName("a second execution gives equal outcomes apart from the time")
    void repeats() {
        final TestProgram program = new TestProgram()
                .key("a", compiled("fn t() -> Map<string, List<int>> { [\"x\": [1, 2], \"y\": []] }"))
                .key("b", compiled("fn f(n: int) -> int { 1 / n } fn t() -> int { f(0) }"));
        final ExecutionRequest request = evaluate("a", "b");

        final List<ScriptOutcome> first = this.execute(program, request).outcomes();
        final List<ScriptOutcome> second = this.execute(program, request).outcomes();

        assertThat(second.getFirst()).isInstanceOf(ScriptOutcome.Value.class);
        assertThat(((ScriptOutcome.Value) second.getFirst()).value())
                .isEqualTo(((ScriptOutcome.Value) first.getFirst()).value());
        assertThat(failure(second.getLast())).isEqualTo(failure(first.getLast()));
        for (int index = 0; index < 2; index++) {
            assertThat(second.get(index).stats().steps()).isEqualTo(first.get(index).stats().steps());
            assertThat(second.get(index).stats().allocationUnits())
                    .isEqualTo(first.get(index).stats().allocationUnits());
            assertThat(second.get(index).reads()).isEqualTo(first.get(index).reads());
        }
    }

    @Test
    @DisplayName("checks and calls are looked up in their own name spaces")
    void separatesKinds() {
        final TestProgram program = new TestProgram()
                .key("same", compiled("fn t() -> int { 1 }"))
                .check("same", compiled("fn t() -> boolean { true }"))
                .function("same", compiledFunction("fn t(n: int) -> int { n * 2 }"), false);

        assertThat(show(this.execute(program, evaluate("same")).single())).isEqualTo("1");
        assertThat(show(this.execute(program, ExecutionRequest.check(List.of(path("same")))).single()))
                .isEqualTo("true");
        assertThat(show(this.execute(program, ExecutionRequest.call(path("same"), List.of(XiniValue.of(21))))
                .single())).isEqualTo("42");
    }

    @Test
    @DisplayName("the results of a call become a value, nothing or the returned error")
    void translatesCallResults() {
        final FunctionSignature signature = FunctionSignature.of("f", List.of(), CheckType.UNIT);
        final TestProgram program = new TestProgram()
                .function("value", new TestProgram.HandWrittenFunction(signature,
                        () -> CallOutcome.value(XiniValue.of(5))), false)
                .function("nothing", new TestProgram.HandWrittenFunction(signature, CallOutcome::nothing), false)
                .function("error", new TestProgram.HandWrittenFunction(signature,
                        () -> CallOutcome.error(XiniValue.of("broken"))), false);

        assertThat(show(this.call(program, "value"))).isEqualTo("5");
        assertThat(show(this.call(program, "nothing"))).isEqualTo("nothing");
        final ScriptOutcome error = this.call(program, "error");
        assertThat(show(error)).isEqualTo("error broken");
        assertThat(error.isSecret()).isFalse();
    }

    @Test
    @DisplayName("a trap keeps its code, message, place and calls")
    void translatesTraps() {
        final Program text = Program.of("fn f(n: int) -> int {\n1 / n\n}\nfn t() -> int { f(0) }");
        final TestProgram program = new TestProgram().key("a", text.compile());

        final ScriptOutcome outcome = this.execute(program, evaluate("a")).single();

        final ScriptFailure failure = failure(outcome);
        assertThat(failure.code()).isSameAs(XiniRuntimeCodes.DIVISION_BY_ZERO);
        assertThat(failure.message()).isEqualTo("division by zero");
        assertThat(text.at(failure.diagnostic().anchorSpan())).isEqualTo("1 / n");
        assertThat(failure.guestStack()).hasSize(2).first().asString().contains("f");
        assertThat(failure.cause()).isNull();
        assertThat(outcome.stats().steps()).isPositive();
    }

    @Test
    @DisplayName("endless recursion through nested expressions ends by count, and the next script runs")
    void countsNesting() {
        final String nested = "1 + (".repeat(60) + "f(n + 0)" + ")".repeat(60);
        final TestProgram program = new TestProgram()
                .key("deep", compiled("fn f(n: int) -> int { " + nested + " } fn t() -> int { f(1) }"))
                .key("plain", compiled("fn t() -> int { 7 }"));
        final ExecutionRequest request = evaluate("deep", "plain").withLimits(ScriptLimits.defaults()
                .withMaxSteps(1_000_000_000L).withMaxCallDepth(100_000).withDeadline(Duration.ofMinutes(2)));

        try (InProcessExecutor executor = InProcessExecutor.create(program)) {
            final ExecutionResponse response = executor.execute(request);

            assertThat(response.outcomes()).extracting(TestProgram::show).containsExactly("XINI3017", "7");
            final ScriptFailure failure = failure(response.outcome(0));
            assertThat(failure.keyChain()).extracting(Object::toString).containsExactly("deep");
            assertThat(failure.message()).isEqualTo("evaluation of `deep` nests too deeply");
            assertThat(notes(failure)).anyMatch(note -> note.contains("may nest 100000 levels deep"));
            assertThat(failure.diagnostic().trace()).isNotEmpty();
        }
    }

    @Test
    @DisplayName("each limit names itself, its value, the method that changes it and the key it ended")
    void namesLimits() {
        final TestProgram program = new TestProgram()
                .key("steps", (context, _) -> {
                    context.step(11);
                    return null;
                })
                .key("units", (context, _) -> {
                    context.allocate(21);
                    return null;
                })
                .key("depth", compiled("fn f(n: int) -> int { f(n) } fn t() -> int { f(1) }"))
                .key("output", (context, _) -> {
                    context.output(1);
                    return null;
                });
        final ExecutionResponse response = this.execute(program, evaluate("steps", "units", "depth", "output")
                .withLimits(ScriptLimits.defaults().withMaxSteps(10).withMaxAllocationUnits(20).withMaxCallDepth(4)));

        assertLimit(response.outcome(0), "XINI3011", "step limit of 10 exceeded while evaluating `steps`",
                "ScriptLimits.withMaxSteps", "AN0650");
        assertLimit(response.outcome(1), "XINI3013",
                "allocation limit exceeded (a request for 21 units exceeds what is left of the limit of 20 units)",
                "ScriptLimits.withMaxAllocationUnits", "AN0653");
        assertLimit(response.outcome(2), "XINI3012", "call depth limit of 4 exceeded",
                "ScriptLimits.withMaxCallDepth", "AN0651");
        assertLimit(response.outcome(3), "XINI3014", "output limit of 0 characters exceeded",
                "a script has no output", "AN0655");
        assertThat(response.outcomes()).as("each limit trap names the key it ended")
                .extracting(outcome -> failure(outcome).keyChain().stream().map(Object::toString).toList())
                .containsExactly(List.of("steps"), List.of("units"), List.of("depth"), List.of("output"));
    }

    @Test
    @DisplayName("the evaluation gets the limits of the request, not those of the evaluator")
    void passesLimits() {
        final List<ExecutionLimits> seen = new ArrayList<>();
        final TestProgram program = new TestProgram().key("a", (context, _) -> {
            seen.add(context.limits());
            return null;
        });
        final ExecutionRequest request = evaluate("a").withLimits(ScriptLimits.defaults().withMaxSteps(11)
                .withMaxCallDepth(12).withMaxAllocationUnits(13).withDeadline(Duration.ofSeconds(140)));

        try (Evaluator other = Evaluator.builder().limits(ExecutionLimits.UNLIMITED).callerThread().build();
             InProcessExecutor executor = InProcessExecutor.create(program, other)) {
            assertThat(show(executor.execute(request).single())).isEqualTo("nothing");
        }

        final ExecutionLimits limits = seen.getFirst();
        assertThat(limits.maxSteps()).isEqualTo(11L);
        assertThat(limits.maxCallDepth()).isEqualTo(12);
        assertThat(limits.maxAllocationUnits()).isEqualTo(13L);
        assertThat(limits.maxOutputChars()).isZero();
        assertThat(limits.deadline()).isEqualTo(Duration.ofSeconds(140));
        assertThat(limits.checkWindow()).isEqualTo(1_024);
    }

    @Test
    @DisplayName("reads, secrecy and volatility are those of the run and its script")
    void attachesMetadata() {
        final TestProgram program = new TestProgram().key("a", new TestProgram.HandWritten((context, environment) -> {
            environment.read(context, path("z"));
            environment.read(context, path("b"));
            return environment.read(context, path("z"));
        }, true, true));
        final ExecutionRequest request = evaluate("a").withOverlay(Map.of(path("z"), XiniValue.of(9)));

        final ScriptOutcome outcome = this.execute(program, request).single();

        assertThat(show(outcome)).isEqualTo("9");
        assertThat(outcome.reads()).containsExactly(path("b"), path("z"));
        assertThat(outcome.isSecret()).isTrue();
        assertThat(outcome.isVolatile()).isTrue();
    }

    @Test
    @DisplayName("a defect is an internal failure with its cause and without its text")
    void translatesDefects() {
        final IllegalStateException defect = new IllegalStateException("marker");
        final TestProgram program = new TestProgram()
                .key("run", (_, _) -> {
                    throw defect;
                })
                .lazyKey("compile", () -> {
                    throw defect;
                })
                .lazyKey("cancelled", () -> {
                    throw CancelledException.shared();
                })
                .key("wrapped", (_, _) -> XiniValue.secret(XiniValue.of("marker")))
                .key("good", compiled("fn t() -> int { 1 }"));

        final ExecutionResponse response = this.execute(program,
                evaluate("run", "compile", "cancelled", "wrapped", "good"));

        assertThat(response.outcomes()).extracting(TestProgram::show)
                .containsExactly("XINI3026", "XINI3026", "XINI3016", "XINI3026", "1");
        for (int index = 0; index < 2; index++) {
            final ScriptFailure failure = failure(response.outcome(index));
            // nobody can say whether a key is secret whose look-up failed
            assertThat(failure.cause()).isSameAs(index == 0 ? defect : null);
            assertThat(failure.causeType()).isEqualTo("java.lang.IllegalStateException");
            assertThat(response.outcome(index).isSecret()).isEqualTo(index == 1);
            assertThat(failure.kind()).isEqualTo(ScriptFailure.Kind.INTERNAL);
            assertThat(failure.diagnostic().toString() + notes(failure) + failure)
                    .doesNotContain("marker").doesNotContain("IllegalState");
        }
    }

    @Test
    @DisplayName("a target whose look-up uses up the stack or hits an error fails alone")
    void keepsErrorsOfLookUps() {
        final TestProgram program = new TestProgram()
                .key("good", compiled("fn t() -> int { 1 }"))
                .lazyKey("deep", () -> compiled("fn t() -> int { " + endless(0) + " }"))
                .lazyKey("broken", () -> {
                    throw new NoClassDefFoundError("marker");
                })
                .key("last", compiled("fn t() -> int { 2 }"));

        final ExecutionResponse response = this.execute(program, evaluate("good", "deep", "broken", "last"));

        assertThat(response.outcomes()).extracting(TestProgram::show)
                .containsExactly("1", "XINI3017", "XINI3026", "2");
        assertThat(response.outcome(1).isSecret()).isTrue();
        assertThat(response.outcome(2).isSecret()).isTrue();
        assertThat(failure(response.outcome(2)).causeType()).isEqualTo("java.lang.NoClassDefFoundError");
        assertThat(response.toString() + response.outcomes()).doesNotContain("marker");
    }

    @Test
    @DisplayName("an environment that cannot be opened because of an error fails its target alone")
    void keepsErrorsOfEnvironments() {
        final TestProgram program = new TestProgram().key("a", compiled("fn t() -> int { 1 }"));

        assertThat(show(this.execute(program.opening(() -> endless(0)), evaluate("a")).single()))
                .isEqualTo("XINI3017");
        assertThat(show(this.execute(program.opening(() -> {
            throw new NoClassDefFoundError("marker");
        }), evaluate("a")).single())).isEqualTo("XINI3026");
        assertThat(show(this.execute(program.opening(() -> { }), evaluate("a")).single())).isEqualTo("1");
    }

    @Test
    @DisplayName("an exhausted heap during a look-up reaches the caller unchanged")
    void passesOutOfMemoryOfLookUps() {
        final OutOfMemoryError prepared = new OutOfMemoryError("prepared");
        final TestProgram program = new TestProgram().lazyKey("bad", () -> {
            throw prepared;
        }).key("good", compiled("fn t() -> int { 1 }"));

        assertThatThrownBy(() -> this.execute(program, evaluate("good", "bad"))).isSameAs(prepared);
        assertThat(show(this.execute(program, evaluate("good")).single())).isEqualTo("1");
    }

    @Test
    @DisplayName("a key that is read more than a million times is one read")
    void countsRepeatedReadsOnce() {
        final TestProgram program = new TestProgram().key("a", (context, environment) -> {
            for (int read = 0; read <= ScriptOutcome.MAX_READS; read++) {
                environment.read(context, path("z"));
            }
            return XiniValue.of(1);
        });

        final ScriptOutcome outcome = this.execute(program, evaluate("a")).single();

        assertThat(show(outcome)).isEqualTo("1");
        assertThat(outcome.reads()).containsExactly(path("z"));
    }

    @Test
    @DisplayName("an exception of the caller's cancellation reaches the caller and is not taken for a closed evaluator")
    void passesExceptionsOfTheCancellation() {
        final IllegalStateException own = new IllegalStateException("own");
        final AtomicBoolean broken = new AtomicBoolean();
        final CountDownLatch asked = new CountDownLatch(1);
        final TestProgram program = new TestProgram()
                .key("a", (_, _) -> XiniValue.of(1))
                .key("b", (_, _) -> {
                    broken.set(true);
                    try {
                        assertThat(asked.await(60L, TimeUnit.SECONDS)).isTrue();
                    } catch (final InterruptedException _) {
                        Thread.currentThread().interrupt();
                    }
                    return XiniValue.of(2);
                });
        final ExecutionRequest request = evaluate("a", "b").withCancellation(() -> {
            if (broken.get()) {
                asked.countDown();
                throw own;
            }
            return false;
        });

        assertThatThrownBy(() -> this.execute(program, request)).isSameAs(own);
        assertThat(show(this.execute(program, evaluate("a")).single())).isEqualTo("1");
    }

    @Test
    @DisplayName("an exhausted heap reaches the caller unchanged and leaves the executor usable")
    void passesOutOfMemory() {
        final OutOfMemoryError prepared = new OutOfMemoryError("prepared");
        final TestProgram program = new TestProgram()
                .key("bad", (_, _) -> {
                    throw prepared;
                })
                .key("good", compiled("fn t() -> int { 1 }"));
        try (InProcessExecutor caller = InProcessExecutor.callerThread(program);
             InProcessExecutor pool = InProcessExecutor.create(program, this.evaluator)) {
            for (final InProcessExecutor executor : List.of(caller, pool)) {
                assertThatThrownBy(() -> executor.execute(evaluate("bad", "good"))).isSameAs(prepared);
                assertThat(show(executor.execute(evaluate("good")).single())).isEqualTo("1");
            }
        }
    }

    @Test
    @DisplayName("nested values leave as unmodifiable copies that a second run does not change")
    void copiesValues() {
        final CompiledScript nested = compiled("fn t() -> List<Map<string, List<int>>> {"
                + " let mut a = [[\"x\": [1, 2]]]; a }");
        final TestProgram program = new TestProgram().key("a", nested);

        final XiniValue first = this.value(program);
        final XiniValue.ListValue list = (XiniValue.ListValue) first;
        final XiniValue.MapValue map = (XiniValue.MapValue) list.elements().getFirst();
        final XiniValue.ListValue inner = (XiniValue.ListValue) Objects.requireNonNull(map.entries().get("x"));

        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> list.elements().removeFirst());
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> map.entries().remove("x"));
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> inner.elements().removeFirst());
        assertThat(this.value(program)).isEqualTo(first).isNotSameAs(first);
        assertThat(first).isEqualTo(XiniValue.of(List.of(XiniValue.of(Map.of("x",
                XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2))))))));
    }

    @Test
    @DisplayName("a function is no result: the checker refuses it, and the executor reports one as a defect")
    void refusesFunctionsAsResults() {
        assertThat(Program.of("fn t() -> int { |x| x }").accepts("t")).isFalse();

        final Object closure = new Object();
        final TestProgram program = new TestProgram()
                .key("a", (context, _) -> Values.toModel(context, closure, XiniType.INT, VariantTypes.NONE));
        assertThat(show(this.execute(program, evaluate("a")).single())).isEqualTo("XINI3026");
    }

    @Test
    @DisplayName("null arguments are refused")
    void refusesNull() {
        final TestProgram program = new TestProgram();
        assertThatNullPointerException().isThrownBy(() -> InProcessExecutor.create(null)).withMessage("program");
        assertThatNullPointerException().isThrownBy(() -> InProcessExecutor.callerThread(null)).withMessage("program");
        assertThatNullPointerException().isThrownBy(() -> InProcessExecutor.create(null, this.evaluator))
                .withMessage("program");
        assertThatNullPointerException().isThrownBy(() -> InProcessExecutor.create(program, (Evaluator) null))
                .withMessage("evaluator");
        assertThatNullPointerException().isThrownBy(() -> InProcessExecutor.create(program, (ScriptPolicy) null))
                .withMessage("policy");
        assertThatNullPointerException().isThrownBy(() -> InProcessExecutor.create(program, this.evaluator, null))
                .withMessage("policy");
        try (InProcessExecutor executor = InProcessExecutor.create(program, this.evaluator)) {
            assertThatNullPointerException().isThrownBy(() -> executor.execute(null)).withMessage("request");
        }
    }

    @Test
    @DisplayName("a load with errors gets no executor, and its good script is not even compiled")
    void refusesLoadsWithErrors() {
        final TestProgram program = new TestProgram().key("good", (_, _) -> null).withErrors();

        assertThatIllegalArgumentException().isThrownBy(() -> InProcessExecutor.create(program))
                .withMessage("a load with errors runs no script");
        assertThatIllegalArgumentException().isThrownBy(() -> InProcessExecutor.create(program, this.evaluator));
        assertThatIllegalArgumentException().isThrownBy(() -> InProcessExecutor.callerThread(program));
        assertThat(program.lookUps()).isZero();
    }

    @Test
    @DisplayName("an unknown target or a wrong number of arguments is refused before anything runs")
    void refusesUnknownTargets() {
        final TestProgram program = new TestProgram()
                .key("a", compiled("fn t() -> int { 1 }"))
                .function("f", compiledFunction("fn t(n: int) -> int { n }"), false);
        try (InProcessExecutor executor = InProcessExecutor.create(program, this.evaluator)) {
            assertThatIllegalArgumentException().isThrownBy(() -> executor.execute(evaluate("a", "b")))
                    .withMessage("no computed key has the path b");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> executor.execute(ExecutionRequest.check(List.of(path("a")))))
                    .withMessage("no check has the path a");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> executor.execute(ExecutionRequest.call(path("a"), List.of())))
                    .withMessage("no function has the path a");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> executor.execute(ExecutionRequest.call(path("f"), List.of())))
                    .withMessage("the function f takes 1 arguments, not 0");
        }
        assertThat(program.opened()).isZero();
    }

    @Test
    @DisplayName("a closed executor refuses requests and leaves the evaluator of the host open")
    void closes() {
        final TestProgram program = new TestProgram().key("a", (_, _) -> null);
        final InProcessExecutor executor = InProcessExecutor.create(program, this.evaluator);

        executor.close();
        executor.close();

        assertThatIllegalStateException().isThrownBy(() -> executor.execute(evaluate("a")))
                .withMessage("the executor is closed");
        assertThat(show(this.execute(program, evaluate("a")).single())).isEqualTo("nothing");
    }

    @Test
    @DisplayName("a closed evaluator is an error of the host at the first target and a cancellation later")
    void noticesClosedEvaluator() {
        final Evaluator own = Evaluator.builder().callerThread().build();
        final TestProgram program = new TestProgram()
                .key("a", (_, _) -> null)
                .key("closing", (_, _) -> {
                    own.close();
                    return XiniValue.of(1);
                });
        try (InProcessExecutor executor = InProcessExecutor.create(program, own)) {
            assertThat(executor.execute(evaluate("closing", "a")).outcome(1)).extracting(TestProgram::show)
                    .isEqualTo("XINI3016");
            assertThatIllegalStateException().isThrownBy(() -> executor.execute(evaluate("a")));
        } finally {
            own.close();
        }
    }

    @ParameterizedTest
    @DisplayName("only the evaluator of the framework answers for an exhausted stack")
    @ValueSource(strings = {"eval", "compile", "value"})
    void catchesNoStackOverflow(@NotNull final String name) throws IOException {
        final Path sources = Path.of("src/main/java/de/splatgames/aether/xini/runtime", name);
        try (Stream<Path> files = Files.list(sources)) {
            final List<Path> java = files.filter(file -> file.toString().endsWith(".java")).toList();
            assertThat(java).isNotEmpty();
            for (final Path file : java) {
                assertThat(Files.readString(file)).as("%s", file)
                        .doesNotContainPattern("catch\\s*\\([^)]*\\b(StackOverflowError|VirtualMachineError|Error"
                                + "|Throwable)\\b");
            }
        }
    }

    /**
     * Calls itself until the stack is used up.
     *
     * @param depth number of active calls
     * @return never anything
     */
    @SuppressWarnings("InfiniteRecursion")
    private static int endless(final int depth) {
        return endless(depth + 1) + 1;
    }

    /**
     * Executes a request on the evaluator of the test.
     *
     * @param program scripts
     * @param request request
     * @return the response
     */
    @NotNull
    private ExecutionResponse execute(@NotNull final TestProgram program, @NotNull final ExecutionRequest request) {
        try (InProcessExecutor executor = InProcessExecutor.create(program, this.evaluator)) {
            return executor.execute(request);
        }
    }

    /**
     * Calls a function without arguments.
     *
     * @param program scripts
     * @param name name of the function
     * @return the outcome
     */
    @NotNull
    private ScriptOutcome call(@NotNull final TestProgram program, @NotNull final String name) {
        return this.execute(program, ExecutionRequest.call(path(name), List.of())).single();
    }

    /**
     * Evaluates the key {@code a}.
     *
     * @param program scripts
     * @return its value
     */
    @NotNull
    private XiniValue value(@NotNull final TestProgram program) {
        return ((ScriptOutcome.Value) this.execute(program, evaluate("a")).single()).value();
    }

    /**
     * Returns the notes and helps of a failure.
     *
     * @param failure failure
     * @return their texts
     */
    @NotNull
    private static List<String> notes(@NotNull final ScriptFailure failure) {
        final Diagnostic diagnostic = failure.diagnostic();
        final List<String> texts = new ArrayList<>();
        diagnostic.notes().forEach(note -> texts.add(note.message().toPlainString()));
        return texts;
    }

    @Test
    @DisplayName("an unresponsive run commits nothing, not even a nested read that completed; a finished run does")
    void settlesNothingOfAnUnresponsiveRun() {
        final CountDownLatch release = new CountDownLatch(1);
        try (Evaluator impatient = Evaluator.builder().maxThreads(1).unresponsiveGrace(Duration.ofMillis(100)).build();
             CellsFixture fixture = new CellsFixture()) {
            fixture.program.key("b", CellsFixture.sum("x")).key("stuck", (context, environment) -> {
                CellsFixture.read(context, environment, "b");
                final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60L);
                while (release.getCount() > 0L && System.nanoTime() < end) {
                    try {
                        release.await(10L, TimeUnit.MILLISECONDS);
                    } catch (final InterruptedException _) {
                        // The script ignores its stop.
                    }
                }
                return XiniValue.of(1);
            }).key("done", CellsFixture.sum("b"));
            fixture.start(new MapView().data("x", XiniValue.of(1)).computed("b").computed("stuck").computed("done"),
                    InProcessExecutor.create(fixture.program, impatient));

            final ScriptOutcome lost = fixture.run(evaluate("stuck").withLimits(ScriptLimits.defaults()
                    .withMaxSteps(Long.MAX_VALUE).withDeadline(Duration.ofMillis(300))));
            release.countDown();

            assertThat(show(lost)).isEqualTo("XINI3023");
            assertThat(fixture.settled("b")).isNull();
            assertThat(fixture.settled("stuck")).isNull();
            assertThat(show(fixture.read("done"))).isEqualTo("1");
            assertThat(fixture.settled("b")).isNotNull();
            assertThat(fixture.evaluations("b")).isEqualTo(2L);
        } finally {
            release.countDown();
        }
    }

    /**
     * Requires a failure by a limit.
     *
     * @param outcome outcome
     * @param code id of its code
     * @param message its message
     * @param hint text a note or help contains
     * @param framework code of the evaluator a note contains
     */
    private static void assertLimit(@NotNull final ScriptOutcome outcome, @NotNull final String code,
                                    @NotNull final String message, @NotNull final String hint,
                                    @NotNull final String framework) {
        final ScriptFailure failure = failure(outcome);
        assertThat(failure.code().id()).isEqualTo(code);
        assertThat(failure.message()).isEqualTo(message);
        assertThat(notes(failure)).anyMatch(note -> note.contains(hint)).anyMatch(note -> note.contains(framework));
        assertThat(outcome.isMemoisable()).isFalse();
    }
}
