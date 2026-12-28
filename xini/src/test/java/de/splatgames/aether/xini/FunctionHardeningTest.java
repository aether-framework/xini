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

import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Tests the refusals, conversions and seams of function calls that the plain call tests do not reach.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
final class FunctionHardeningTest {

    /**
     * Functions and types the cases call.
     */
    @NotNull
    private static final String FILE = """
            #xini 1
            #scripts allow
            unit Ticks: long { t = 1, sec = 20t }
            script {
              enum Mode { High, Low }
              struct Point { x: long, y: long }
            }
            [s]
            base: long = 10
            fn twice(x: long) -> long = x * 2
            fn half(x: double) -> double = x / 2.0
            fn sum(xs: List<long>) -> int = xs.len()
            fn code(m: Mode) -> long = match m { Mode::High => 1, Mode::Low => 2 }
            fn cost(t: Ticks) -> Ticks = t
            fn readBase(x: long) -> long = self.base + x
            fn maybe(x: long) -> long? = if x > 0 { Some(x) } else { None }
            fn unit(x: long) = ()
            """;

    /**
     * Record registered for the quantity type.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ticks(long count) {
    }

    /**
     * Loads the file with the given factory.
     *
     * @param factory executor factory, or {@code null} for the default
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@Nullable final ScriptExecutorFactory factory) {
        XiniLoader.Builder builder = Xini.loader().scripts(ScriptPolicy.allow().build())
                .quantity("Ticks", Ticks.class);
        if (factory != null) {
            builder = builder.executor(factory);
        }
        return builder.build().load(XiniSource.text("app.xini", FILE));
    }

    /**
     * Calls with an argument and returns the code of the refusal, through both forms.
     *
     * @param function the function
     * @param argument the argument
     * @return the code of the one refusal both forms agree on
     */
    @NotNull
    private static String refusal(@NotNull final XiniFunction function, @NotNull final Object argument) {
        final XiniCallResult result = function.tryCall(argument);
        assertThat(result.hasErrors()).as("tryCall").isTrue();
        assertThat(result.failure()).isNull();
        final XiniException thrown = assertThatExceptionOfType(XiniException.class)
                .isThrownBy(() -> function.call(argument)).actual();
        assertThat(thrown.code()).isEqualTo(result.diagnostics().getFirst().code());
        return thrown.code();
    }

    @Test
    @DisplayName("every refused argument is XINI5006 in both forms: foreign class, cycle, null element, no type name")
    void everyRefusalIs5006() {
        final XiniConfig config = load(null);
        final List<Object> cycle = new ArrayList<>();
        cycle.add(cycle);
        final List<Object> holes = new ArrayList<>();
        holes.add(1L);
        holes.add(null);

        assertThat(refusal(config.function("s.twice"), new Object())).isEqualTo("XINI5006");
        assertThat(refusal(config.function("s.twice"), new Object() { })).isEqualTo("XINI5006");
        assertThat(refusal(config.function("s.sum"), cycle)).isEqualTo("XINI5006");
        assertThat(refusal(config.function("s.sum"), holes)).isEqualTo("XINI5006");
        assertThat(refusal(config.function("s.twice"), new ArrayList<>(List.of(1L)))).isEqualTo("XINI5006");
    }

    @Test
    @DisplayName("an argument with half a surrogate pair is refused and says so")
    void refusesAnUnpairedSurrogateArgument() {
        final XiniFunction twice = load(null).function("s.twice");

        assertThat(refusal(twice, "\uD800")).isEqualTo("XINI5006");
        assertThat(twice.tryCall("\uD800").render()).contains("surrogate").doesNotContain("found String");
    }

    @Test
    @DisplayName("the type name of a refusal is never empty, and the messages read as the specification words them")
    void messagesAreExact() {
        final XiniConfig config = load(null);
        final XiniFunction twice = config.function("s.twice");

        final String anonymous = twice.tryCall(new Object() { }).render();
        final String arity = twice.tryCall(1L, 2L).render();
        final String kind = twice.tryCall("seventeen").render();

        assertThat(anonymous).doesNotContain("found ,").doesNotContain("found \n");
        assertThat(arity).contains("`s.twice` expects 1 argument").doesNotContain("1 arguments");
        assertThat(kind).contains("argument 1 of `s.twice` must be long, found").doesNotContain("seventeen");
    }

    @Test
    @DisplayName("an executor that throws is a result with a BUG diagnostic that never carries its message")
    void executorFailureIsABugResult() {
        final ScriptExecutorFactory throwing = setup -> new Delegating(
                ScriptExecutorFactory.inProcess().create(setup), () -> new IllegalStateException("leak-me"));
        final XiniFunction twice = load(throwing).function("s.twice");

        final XiniCallResult result = twice.tryCall(2L);

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.diagnostics().getFirst().code()).isEqualTo("XINI5011");
        assertThat(result.render()).doesNotContain("leak-me");
        assertThat(result.failure()).isNull();
    }

    @Test
    @DisplayName("an executor that rejects the arguments is XINI5006 in both forms")
    void executorRejectionIs5006() {
        final ScriptExecutorFactory rejecting = setup -> new Delegating(
                ScriptExecutorFactory.inProcess().create(setup), () -> new IllegalArgumentException("leak-me"));
        final XiniFunction twice = load(rejecting).function("s.twice");

        assertThat(refusal(twice, 2L)).isEqualTo("XINI5006");
        assertThat(twice.tryCall(2L).render()).doesNotContain("leak-me");
    }

    @Test
    @DisplayName("a secret XiniValue passed as an argument is revealed for the executor")
    void secretArgumentIsRevealed() {
        final XiniFunction twice = load(null).function("s.twice");

        assertThat(twice.call(Long.class, XiniValue.secret(XiniValue.of(21L)))).isEqualTo(42L);
        assertThat(twice.tryCall(XiniValue.secret(XiniValue.of(4L))).valueOrThrow()).isEqualTo(XiniValue.of(8L));
    }

    @Test
    @DisplayName("an enum constant name and a registered quantity record are arguments like set values")
    void arguments_convertLikeSet() {
        final XiniConfig config = load(null);

        assertThat(config.function("s.code").call(Long.class, "Low")).isEqualTo(2L);
        assertThat(config.function("s.code").call(Long.class, "High")).isEqualTo(1L);
        assertThat(refusal(config.function("s.code"), "Nope")).isEqualTo("XINI5006");
        assertThat(config.function("s.cost").call(Ticks.class, new Ticks(40))).isEqualTo(new Ticks(40));
        assertThat(config.function("s.cost").tryCall(new Ticks(60)).valueOrThrow().toString()).contains("3sec");
    }

    @Test
    @DisplayName("a double parameter takes int, long and float exactly, and refuses a long it cannot hold")
    void doubleParameters() {
        final XiniFunction half = load(null).function("s.half");

        assertThat(half.call(Double.class, 4)).isEqualTo(2.0);
        assertThat(half.call(Double.class, 6L)).isEqualTo(3.0);
        assertThat(half.call(Double.class, 5.0f)).isEqualTo(2.5);
        assertThat(half.call(Double.class, 3.0)).isEqualTo(1.5);
        assertThat(refusal(half, Long.MAX_VALUE)).isEqualTo("XINI5006");
    }

    @Test
    @DisplayName("an executor on another thread runs the state that is current, not the first one")
    void crossThreadExecutorSeesTheCurrentState() throws Exception {
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final ScriptExecutorFactory crossing = setup -> new Crossing(
                    ScriptExecutorFactory.inProcess().create(setup), worker);
            final XiniConfig config = load(crossing);

            assertThat(config.function("s.readBase").call(Long.class, 1L)).isEqualTo(11L);
            config.set("s.base", 20L);

            assertThat(config.function("s.readBase").call(Long.class, 1L)).isEqualTo(21L);
            assertThat(config.function("s.twice").call(Long.class, 4L)).isEqualTo(8L);
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    @DisplayName("a missing function is reported before a no-value refusal, as the other forms do")
    void resolveBeforeNoValue() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", FILE));
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().build())
                .quantity("Ticks", Ticks.class).load(XiniSource.memory(files, "app.xini"));
        final XiniFunction unit = config.function("s.unit");
        files.put("app.xini", FILE.replace("fn unit(x: long) = ()", "fn other(x: long) = ()"));
        config.reload();

        assertThat(assertThatExceptionOfType(XiniMissingKeyException.class)
                .isThrownBy(() -> unit.call(Long.class, 1L)).actual().code()).isEqualTo("XINI5000");
    }

    @Test
    @DisplayName("an optional result is named as declared and the failure of call(Class) names the function's file")
    void resultNaming() {
        final XiniFunction maybe = load(null).function("s.maybe");

        final XiniTypeException failure = assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> maybe.call(Long.class, 1L)).actual();

        assertThat(failure.code()).isEqualTo("XINI5001");
        assertThat(failure.render()).contains("long?").doesNotContain("set in memory").contains("app.xini");
    }

    @Test
    @DisplayName("a mut fn refused from a snapshot and without a grant says why, in the closed words")
    void writeRefusalReasons() {
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().build()).build().load(XiniSource.text(
                "app.xini", "#xini 1\n#scripts allow\n[p]\nsize = 1\nmut fn resize(n: int) { }\n"));

        final XiniScriptDeniedException snapshot = assertThatExceptionOfType(XiniScriptDeniedException.class)
                .isThrownBy(() -> config.snapshot().function("p.resize").call(2)).actual();
        final XiniScriptDeniedException ungranted = assertThatExceptionOfType(XiniScriptDeniedException.class)
                .isThrownBy(() -> config.function("p.resize").call(2)).actual();

        assertThat(snapshot.code()).isEqualTo("XINI5009");
        assertThat(snapshot.render()).contains("`p.resize` may not write keys: a snapshot cannot be changed");
        assertThat(ungranted.render())
                .contains("`p.resize` may not write keys: the host did not grant writing `p.resize`");
    }

    /**
     * Executor that fails every request with a given exception.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Delegating implements ScriptExecutor {

        /**
         * The real executor.
         */
        @NotNull
        private final ScriptExecutor real;

        /**
         * Supplies the exception.
         */
        @NotNull
        private final Supplier<RuntimeException> failure;

        /**
         * Creates the executor.
         *
         * @param real the real executor
         * @param failure supplies the exception to throw for calls
         */
        Delegating(@NotNull final ScriptExecutor real, @NotNull final Supplier<RuntimeException> failure) {
            this.real = real;
            this.failure = failure;
        }

        @NotNull
        @Override
        public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
            if (request.kind() == ExecutionRequest.Kind.CALL) {
                throw this.failure.get();
            }
            return this.real.execute(request);
        }

        @Override
        public void close() {
            this.real.close();
        }
    }

    /**
     * Executor that runs every request on another thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Crossing implements ScriptExecutor {

        /**
         * The real executor.
         */
        @NotNull
        private final ScriptExecutor real;

        /**
         * The other thread.
         */
        @NotNull
        private final ExecutorService worker;

        /**
         * Creates the executor.
         *
         * @param real the real executor
         * @param worker the thread that runs requests
         */
        Crossing(@NotNull final ScriptExecutor real, @NotNull final ExecutorService worker) {
            this.real = real;
            this.worker = worker;
        }

        @NotNull
        @Override
        public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
            try {
                return this.worker.submit(() -> this.real.execute(request)).get(60, TimeUnit.SECONDS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted", interrupted);
            } catch (final ExecutionException failed) {
                if (failed.getCause() instanceof final RuntimeException runtime) {
                    throw runtime;
                }
                throw new IllegalStateException(failed.getCause());
            } catch (final TimeoutException late) {
                throw new IllegalStateException("the other thread did not answer", late);
            }
        }

        @Override
        public void close() {
            this.real.close();
        }
    }
}
