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
package de.splatgames.aether.xini.isolation.internal;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.isolation.wire.QuantityCatalog;
import de.splatgames.aether.xini.isolation.wire.WireExtra;
import de.splatgames.aether.xini.isolation.wire.WireOutcome;
import de.splatgames.aether.xini.isolation.wire.WorkerRequest;
import de.splatgames.aether.xini.isolation.wire.WorkerResponse;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.RunEnvironment;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.eval.StateImage;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks hand-built worker answers against the state of an in-process load, without a worker process.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ResponseValidatorTest {

    /**
     * Catalog of a load without quantity types.
     */
    private static final QuantityCatalog NONE = QuantityCatalog.of(List.of());

    /**
     * Request for {@code s.b}.
     */
    private static final ExecutionRequest B = ExecutionRequest.evaluate(XiniPath.parse("s.b"));

    /**
     * Request for the secret {@code s.t}.
     */
    private static final ExecutionRequest T = ExecutionRequest.evaluate(XiniPath.parse("s.t"));

    /**
     * An honest answer is taken, an extra for a computed key with it.
     */
    @Test
    void honestAnswerIsTaken() {
        final ResponseValidator.Answer answer = validate(B, WorkerResponse.of(List.of(value(XiniValue.of(2))),
                List.of(new WireExtra(XiniPath.parse("s.c"), value(XiniValue.of(4))))));

        assertThat(answer).isNotNull();
        assertThat(((ScriptOutcome.Value) answer.outcomes().getFirst()).value()).isEqualTo(XiniValue.of(2));
        assertThat(answer.extras()).containsOnlyKeys(XiniPath.parse("s.c"));
    }

    /**
     * Each kind of wrong answer is refused.
     */
    @Test
    void wrongAnswersAreRefused() {
        assertThat(validate(B, WorkerResponse.of(List.of(value(XiniValue.of(2)), value(XiniValue.of(2))))))
                .isNull();
        assertThat(validate(B, WorkerResponse.of(List.of(value(XiniValue.of("two")))))).isNull();
        assertThat(validate(B, WorkerResponse.of(List.of(WireOutcome.of(
                ScriptOutcome.value(XiniValue.of(2), ScriptStats.none()).withWrites(List.of(
                        new KeyWrite(XiniPath.parse("s.a"), XiniValue.of(5), false))), NONE, -1))))).isNull();
        assertThat(validate(B, WorkerResponse.of(List.of(value(XiniValue.of(2))),
                List.of(new WireExtra(XiniPath.parse("s.a"), value(XiniValue.of(1))))))).isNull();
        assertThat(validate(B, WorkerResponse.of(List.of(value(XiniValue.of(2))),
                List.of(new WireExtra(XiniPath.parse("s.c"), value(XiniValue.of("four"))))))).isNull();
        assertThat(validate(T, WorkerResponse.of(List.of(value(XiniValue.of("hunter2")))))).isNull();
    }

    /**
     * An extra for a computed key that has no value is taken, as a key without a value is a fact of the state.
     */
    @Test
    void extraWithoutValueIsTaken() {
        final ResponseValidator.Answer answer = validate(B, WorkerResponse.of(List.of(value(XiniValue.of(2))),
                List.of(new WireExtra(XiniPath.parse("s.c"),
                        WireOutcome.of(ScriptOutcome.nothing(ScriptStats.none()), NONE, -1)))));

        assertThat(answer).isNotNull();
        assertThat(answer.extras().get(XiniPath.parse("s.c"))).isInstanceOf(ScriptOutcome.Nothing.class);
    }

    /**
     * The answer of a check is a verdict: a value of another type is refused, a boolean or nothing is taken.
     */
    @Test
    void checkAnswersAreVerdicts() {
        final ExecutionRequest check = ExecutionRequest.check(List.of(XiniPath.parse("s.b")));

        assertThat(validate(check, WorkerResponse.of(List.of(value(XiniValue.of(2)))))).isNull();
        assertThat(validate(check, WorkerResponse.of(List.of(value(XiniValue.of(true)))))).isNotNull();
        assertThat(validate(check, WorkerResponse.of(List.of(
                WireOutcome.of(ScriptOutcome.nothing(ScriptStats.none()), NONE, -1))))).isNotNull();
    }

    /**
     * A worker that never answers is told to stop when the caller gives up, so its run does not go on.
     */
    @Test
    void abandonedRunIsCancelledInTheWorker() {
        final List<de.splatgames.aether.nodes.control.Cancellation> tokens = new java.util.ArrayList<>();
        final IsolatedExecutor executor = new IsolatedExecutor(fixtureProgram(), (request, options, sources, token) -> {
            tokens.add(token);
            return new java.util.concurrent.CompletableFuture<>();
        }, Duration.ofSeconds(1L), Duration.ofMillis(200L), false);

        final List<ScriptOutcome> outcomes = executor.execute(B).outcomes();

        assertThat(((ScriptOutcome.Trapped) outcomes.getFirst()).failure().code().id()).isEqualTo("XINI6005");
        assertThat(tokens).hasSize(1);
        assertThat(tokens.getFirst().isCancelled()).isTrue();
    }

    /**
     * A secret key answered as a secret is taken and stays secret.
     */
    @Test
    void secretAnswerStaysSecret() {
        final ResponseValidator.Answer answer = validate(T, WorkerResponse.of(List.of(WireOutcome.of(
                ScriptOutcome.value(XiniValue.of("hunter2"), ScriptStats.none()).withSecret(true), NONE, -1))));

        assertThat(answer).isNotNull();
        assertThat(answer.outcomes().getFirst().isSecret()).isTrue();
    }

    /**
     * A failure the host makes for a run without an answer is secret exactly for a secret key, as in process.
     */
    @Test
    void hostMadeFailureOfASecretKeyIsSecret() {
        final IsolatedExecutor executor = new IsolatedExecutor(fixtureProgram(), (request, options, sources, token) -> {
            throw new IllegalStateException("closed");
        }, Duration.ofSeconds(1L), Duration.ofSeconds(2L), false);

        assertThat(executor.execute(T).single().isSecret()).isTrue();
        assertThat(executor.execute(B).single().isSecret()).isFalse();
    }

    /**
     * A program without an image answers {@code XINI6007} for every target and sends nothing.
     */
    @Test
    void programWithoutImageIsNotShippable() {
        final IsolatedExecutor executor = new IsolatedExecutor(new NoImage(), (request, options, sources, token) -> {
            throw new AssertionError("nothing may be sent");
        }, Duration.ofSeconds(1L), Duration.ofSeconds(2L), false);

        final List<ScriptOutcome> outcomes = executor.execute(ExecutionRequest.evaluate(List.of(
                XiniPath.parse("s.a"), XiniPath.parse("s.b")))).outcomes();

        assertThat(outcomes).extracting(outcome -> ((ScriptOutcome.Trapped) outcome).failure().code().id())
                .containsExactly("XINI6007", "XINI6007");
    }

    /**
     * Validates an answer to a request against an in-process load of the fixture.
     *
     * @param request the request
     * @param response the answer
     * @return the taken answer, or {@code null}
     */
    @Nullable
    private static ResponseValidator.Answer validate(@NotNull final ExecutionRequest request,
                                                     @NotNull final WorkerResponse response) {
        final ScriptProgram program = fixtureProgram();
        final StateImage image = program.image();
        assertThat(image).isNotNull();
        return ResponseValidator.validate(request, WorkerRequest.of(request, List.of(), NONE), response, List.of(),
                NONE, program, image);
    }

    /**
     * Loads the fixture in process and returns its program.
     *
     * @return the program of the load
     */
    @NotNull
    private static ScriptProgram fixtureProgram() {
        final AtomicReference<ScriptProgram> program = new AtomicReference<>();
        final ScriptExecutorFactory capture = new ScriptExecutorFactory() {

            /**
             * Grants scripts.
             *
             * @return the policy
             */
            @NotNull
            @Override
            public ScriptPolicy policy() {
                return ScriptPolicy.allow().build();
            }

            /**
             * Keeps the program and runs in process.
             *
             * @param setup the setup
             * @return the executor
             */
            @NotNull
            @Override
            public ScriptExecutor create(@NotNull final ExecutorSetup setup) {
                program.set(setup.program());
                return ScriptExecutorFactory.inProcess().create(setup);
            }
        };
        assertThat(Xini.loader().executor(capture).build().load(XiniSource.text("app.xini",
                "#xini 1\n#scripts allow\n[s]\na: int = 1\nb: int = ${ self.a + 1 }\nc: int = ${ self.b * 2 }\n"
                        + "secret t: string = ${ \"hunter2\" }\n")).getInt("s.c")).isEqualTo(4);
        return program.get();
    }

    /**
     * Encodes a plain value outcome.
     *
     * @param value the value
     * @return the wire outcome
     */
    @NotNull
    private static WireOutcome value(@NotNull final XiniValue value) {
        return WireOutcome.of(ScriptOutcome.value(value, ScriptStats.none()), NONE, -1);
    }

    /**
     * A program that offers no image of its state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NoImage implements ScriptProgram {

        /**
         * Has no errors.
         *
         * @return {@code false}
         */
        @Override
        public boolean hasErrors() {
            return false;
        }

        /**
         * Has no computed keys.
         *
         * @param key the key
         * @return {@code null}
         */
        @Nullable
        @Override
        public CompiledScript computed(@NotNull final XiniPath key) {
            return null;
        }

        /**
         * Has no checks.
         *
         * @param check the check
         * @return {@code null}
         */
        @Nullable
        @Override
        public CompiledScript check(@NotNull final XiniPath check) {
            return null;
        }

        /**
         * Has no functions.
         *
         * @param function the function
         * @return {@code null}
         */
        @Nullable
        @Override
        public CompiledFunction function(@NotNull final XiniPath function) {
            return null;
        }

        /**
         * Has no secret functions.
         *
         * @param function the function
         * @return {@code false}
         */
        @Override
        public boolean isSecretFunction(@NotNull final XiniPath function) {
            return false;
        }

        /**
         * Has no volatile functions.
         *
         * @param function the function
         * @return {@code false}
         */
        @Override
        public boolean isVolatileFunction(@NotNull final XiniPath function) {
            return false;
        }

        /**
         * Has no write targets.
         *
         * @param function the function
         * @return no targets
         */
        @NotNull
        @Override
        public @Unmodifiable Set<XiniPath> writeTargets(@NotNull final XiniPath function) {
            return Set.of();
        }

        /**
         * Opens nothing.
         *
         * @param request the request
         * @return never
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public RunEnvironment open(@NotNull final ExecutionRequest request) {
            throw new UnsupportedOperationException("no environment");
        }
    }
}
