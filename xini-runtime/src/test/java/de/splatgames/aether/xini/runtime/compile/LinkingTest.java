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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verifies that functions are compiled once, can call each other in cycles, and appear all or not at all.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LinkingTest {

    /**
     * Functions the bodies use.
     */
    @NotNull
    private static final String ITEMS = "fn fact(n: int) -> int { if n < 2 { 1 } else { n * fact(n - 1) } }"
            + " fn even(n: int) -> boolean { if n == 0 { true } else { odd(n - 1) } }"
            + " fn odd(n: int) -> boolean { if n == 0 { false } else { even(n - 1) } }"
            + " fn fib(n: int) -> int { if n < 2 { n } else { fib(n - 1) + fib(n - 2) } }"
            + " fn shared(n: int) -> int { n + 1 } fn left() -> int { shared(1) } fn right() -> int { shared(2) }"
            + " fn unsupported() -> int { shared(1); PAIR.0 } const PAIR: (int, int) = (1, 2);\n";

    @Test
    @DisplayName("functions call themselves and each other")
    void linksCycles() {
        assertThat(Program.of(ITEMS + "fn t() -> int { fact(10) }").run(ExecutionContext.create()))
                .isEqualTo("3628800");
        assertThat(Program.of(ITEMS + "fn t() -> boolean { even(101) }").run(ExecutionContext.create()))
                .isEqualTo("false");
        assertThat(Program.of(ITEMS + "fn t() -> int { let f = fib; f(12) }").run(ExecutionContext.create()))
                .isEqualTo("144");
    }

    @Test
    @DisplayName("a long chain of functions does not deepen the compilation")
    void linksLongChains() {
        final StringBuilder items = new StringBuilder("fn f0() -> int { 7 }\n");
        for (int index = 1; index <= 150; index++) {
            items.append("fn f").append(index).append("() -> int { f").append(index - 1).append("() }\n");
        }

        assertThat(Program.of(items + "fn t() -> int { f150() }").run(ExecutionContext.create())).isEqualTo("7");
    }

    @Test
    @DisplayName("a function reached from two roots is requested once")
    void requestsOnce() {
        final Program program = Program.of(ITEMS);
        final ClosureBackend backend = ClosureBackend.create(program);
        final CompiledScript left = backend.compileBody(program.body("left"), "server.port", false, false);
        final CompiledScript right = backend.compileBody(program.body("right"), "server.port", false, false);
        final CompiledFunction shared = backend.compileFunction(program.item("shared"));

        assertThat(CompileSupport.show(left.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)))
                .isEqualTo("2");
        assertThat(CompileSupport.show(right.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)))
                .isEqualTo("3");
        assertThat(shared.call(ExecutionContext.create(), CompileSupport.ENVIRONMENT, List.of(XiniValue.of(3))))
                .isEqualTo(CallOutcome.value(XiniValue.of(4)));
        assertThat(program.requests()).containsExactly("shared");
    }

    @Test
    @DisplayName("a compilation that fails adds none of its functions and leaves the backend usable")
    void publishesAllOrNothing() {
        final Program program = Program.of(ITEMS + "fn t() -> int { unsupported() }");
        final ClosureBackend backend = ClosureBackend.create(program);

        for (int round = 0; round < 2; round++) {
            assertThatExceptionOfType(UnsupportedFormException.class)
                    .isThrownBy(() -> backend.compileBody(program.body("t"), "server.port", false, false))
                    .satisfies(refusal -> assertThat(program.at(refusal.span())).isEqualTo("PAIR"));
        }
        assertThat(program.requests()).containsExactly("unsupported", "shared", "unsupported", "shared");

        final CompiledScript left = backend.compileBody(program.body("left"), "server.port", false, false);
        assertThat(CompileSupport.show(left.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)))
                .isEqualTo("2");
        assertThat(program.requests()).hasSize(5).last().isEqualTo("shared");
    }

    @Test
    @DisplayName("eight threads may compile and run with one backend at once")
    void runsConcurrently() throws Exception {
        final Program program = Program.of(ITEMS + "fn t() -> int { let k = 3; let f = |x: int| x + k; fib(f(12)) }");
        final ClosureBackend backend = ClosureBackend.create(program);
        final CompiledScript script = backend.compileBody(program.body("t"), "server.port", false, false);
        final XiniSymbol.Item function = program.item("fact");
        final ExecutorService workers = Executors.newFixedThreadPool(8);
        try {
            final List<Future<String>> results = new ArrayList<>();
            for (int thread = 0; thread < 8; thread++) {
                results.add(workers.submit(() -> {
                    final CompiledFunction fact = backend.compileFunction(function);
                    final CallOutcome factorial = fact.call(ExecutionContext.create(), CompileSupport.ENVIRONMENT,
                            List.of(XiniValue.of(5)));
                    assertThat(factorial).isEqualTo(CallOutcome.value(XiniValue.of(120)));
                    return CompileSupport.show(script.evaluate(ExecutionContext.create(),
                            CompileSupport.ENVIRONMENT));
                }));
            }
            for (final Future<String> result : results) {
                assertThat(result.get(60, TimeUnit.SECONDS)).isEqualTo("610");
            }
        } finally {
            workers.shutdownNow();
        }
        assertThat(program.requests()).containsExactly("fib", "fact");
    }

    @Test
    @DisplayName("a source that compiles with the backend that asks it is refused, and the backend stays usable")
    void refusesToBeCalledBack() {
        final Program program = Program.of(ITEMS);
        final AtomicReference<ClosureBackend> backend = new AtomicReference<>();
        backend.set(ClosureBackend.create(new CompileSource() {
            @NotNull
            @Override
            public HirFunction function(@NotNull final XiniSymbol.Item function) {
                switch (function.name().text()) {
                    case "fact" -> backend.get().compileFunction(program.item("even"));
                    case "fib" -> backend.get().compileBody(program.body("left"), "server.port", false, false);
                    default -> {
                        // answered without the backend
                    }
                }
                return program.function(function);
            }

            @NotNull
            @Override
            public HirMethod method(@NotNull final MethodRef method) {
                return program.method(method);
            }

            @Nullable
            @Override
            public XiniValue constant(@NotNull final XiniSymbol.Item constant) {
                return program.constant(constant);
            }

            @NotNull
            @Override
            public String variantName(@NotNull final XiniSymbol.Item declaration, final int variant) {
                return program.variantName(declaration, variant);
            }

            @NotNull
            @Override
            public VariantTypes variants() {
                return program.variants();
            }
        }));

        for (final String name : List.of("fact", "fib")) {
            assertThatIllegalStateException().isThrownBy(() -> backend.get().compileFunction(program.item(name)))
                    .withMessage("a compile source must not call the backend that asks it");
        }
        assertThat(call(backend.get().compileFunction(program.item("odd")))).isEqualTo("true");
    }

    @Test
    @DisplayName("a source may wait for a check another thread has begun, while that thread waits for the backend")
    void waitsForChecksOfOtherThreads() throws Exception {
        final ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 200; round++) {
                // the functions of a new program are unchecked, so both threads demand the same checks
                final Program program = Program.of(ITEMS);
                final XiniSymbol.Item fact = program.item("fact");
                final ClosureBackend backend = ClosureBackend.create(program);
                final CyclicBarrier start = new CyclicBarrier(2);
                final Future<CompiledScript> compiling = workers.submit(() -> {
                    final CheckedBody body = program.body("right");
                    start.await(60, TimeUnit.SECONDS);
                    return backend.compileBody(body, "server.port", false, false);
                });
                final Future<CompiledFunction> checking = workers.submit(() -> {
                    start.await(60, TimeUnit.SECONDS);
                    final XiniSymbol.Item even = program.item("even");
                    final HirFunction _ = program.read("shared");
                    final CompiledFunction _ = backend.compileFunction(fact);
                    return backend.compileFunction(even);
                });

                assertThat(CompileSupport.show(compiling.get(60, TimeUnit.SECONDS).evaluate(
                        ExecutionContext.create(), CompileSupport.ENVIRONMENT))).isEqualTo("3");
                assertThat(call(checking.get(60, TimeUnit.SECONDS))).isEqualTo("false");
            }
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    @DisplayName("threads that link the same cycle at once, one of them in vain, all get complete functions")
    void linksOneCycleConcurrently() throws Exception {
        final Program program = Program.of(ITEMS
                + "fn broken(n: int) -> boolean { if n == 0 { unsupported() == 0 } else { even(n) } }");
        final List<XiniSymbol.Item> functions = List.of(program.item("even"), program.item("odd"),
                program.item("broken"));
        final ExecutorService workers = Executors.newFixedThreadPool(functions.size());
        try {
            for (int round = 0; round < 3_000; round++) {
                final ClosureBackend backend = ClosureBackend.create(program);
                final CyclicBarrier start = new CyclicBarrier(functions.size());
                final List<Future<String>> results = new ArrayList<>();
                for (final XiniSymbol.Item function : functions) {
                    results.add(workers.submit(() -> {
                        start.await(60, TimeUnit.SECONDS);
                        try {
                            return call(backend.compileFunction(function));
                        } catch (final UnsupportedFormException refusal) {
                            return refusal.form();
                        }
                    }));
                }
                final List<String> outcomes = new ArrayList<>();
                for (final Future<String> result : results) {
                    outcomes.add(result.get(60, TimeUnit.SECONDS));
                }
                assertThat(outcomes).as("round %d", round).containsExactly("false", "true", "Constant");
                assertThat(call(backend.compileFunction(functions.getFirst()))).isEqualTo("false");
            }
        } finally {
            workers.shutdownNow();
        }
    }

    /**
     * Calls a compiled function with 7.
     *
     * @param function function from an integer to a boolean
     * @return the result as text
     */
    @NotNull
    private static String call(@NotNull final CompiledFunction function) {
        final CallOutcome outcome = function.call(ExecutionContext.create(), CompileSupport.ENVIRONMENT,
                List.of(XiniValue.of(7)));
        return CompileSupport.show(((CallOutcome.Value) outcome).value());
    }
}
