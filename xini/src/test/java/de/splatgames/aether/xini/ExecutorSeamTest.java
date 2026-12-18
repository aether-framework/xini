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

import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests when the loader asks a host's executor factory for an executor, and what it does with a factory that fails.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ExecutorSeamTest {

    /**
     * A file with a plain key and a computed key that reads it.
     */
    private static final String SCRIPTED =
            "#xini 1\n#scripts allow\nbase: int = 20\ndouble: int = ${ self.base * 2 }\n";

    /**
     * Text of a factory failure that must never be rendered.
     */
    private static final String LEAK = "factory-message-leak";

    /**
     * Directory of the files of one test.
     */
    @TempDir
    private Path directory;

    @Test
    @DisplayName("the factory makes one executor per load and per reload, never one per read, set or save")
    void oncePerLoadAndReload() throws IOException {
        final CountingFactory factory = new CountingFactory();
        final ScriptPolicy policy = ScriptPolicy.allow().build();
        final XiniConfig config = Xini.loader().scripts(policy).executor(factory).load(this.file(SCRIPTED));

        assertThat(config.getInt("double")).isEqualTo(40);
        assertThat(config.getInt("double")).isEqualTo(40);
        assertThat(factory.setups).hasSize(1);
        config.set("base", 21);
        assertThat(config.getInt("double")).isEqualTo(42);
        config.save();
        assertThat(config.getInt("double")).isEqualTo(42);
        config.set("base", 22);
        assertThat(config.getInt("double")).isEqualTo(44);
        assertThat(factory.setups).hasSize(1);
        config.reload();
        assertThat(config.getInt("double")).isEqualTo(42);

        assertAll(
                () -> assertThat(factory.setups).hasSize(2),
                () -> assertThat(factory.setups).allSatisfy(setup -> {
                    assertThat(setup.policy()).isSameAs(policy);
                    assertThat(setup.program()).isNotNull();
                }),
                () -> assertThat(factory.executors).hasSize(2));
    }

    @Test
    @DisplayName("an executor that does not report its reads keeps answers for one state and runs every check again")
    void unreportedReadsKeepNothingAcrossStates() {
        final String text = "#xini 1\n#scripts allow\na: int = 1\nb: int = 1\nd: int = ${ self.a + 1 }\n"
                + "check on_a = self.a < 10\ncheck on_b = self.b < 10\n";
        final List<ExecutionRequest> requests = new CopyOnWriteArrayList<>();
        final ScriptExecutorFactory silent = setup -> {
            final ScriptExecutor real = ScriptExecutorFactory.inProcess().create(setup);
            return new ScriptExecutor() {

                /**
                 * Records and answers a request.
                 *
                 * @param request the request
                 * @return the answer of the real executor
                 */
                @NotNull
                @Override
                public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
                    requests.add(request);
                    return real.execute(request);
                }

                /**
                 * Closes the real executor.
                 */
                @Override
                public void close() {
                    real.close();
                }
            };
        };
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).executor(silent)
                .load(XiniSource.text("app.xini", text));
        requests.clear();

        assertThat(config.getInt("d")).isEqualTo(2);
        assertThat(config.getInt("d")).isEqualTo(2);
        assertThat(requests).extracting(ExecutionRequest::kind).containsExactly(ExecutionRequest.Kind.EVALUATE);
        requests.clear();
        config.set("b", 2);
        assertThat(requests).extracting(ExecutionRequest::kind)
                .containsExactly(ExecutionRequest.Kind.CHECK, ExecutionRequest.Kind.CHECK);
        requests.clear();
        assertThat(config.getInt("d")).isEqualTo(2);
        assertThat(requests).hasSize(1);
    }

    @Test
    @DisplayName("a load in which no script runs asks the factory for nothing")
    void scriptFreeLoadsAskNothing() {
        final CountingFactory factory = new CountingFactory();
        final XiniLoader loader = Xini.loader().scripts(ScriptMode.ALLOW).executor(factory).build();

        loader.load(XiniSource.text("app.ini", "[a]\nk = v\n"));
        loader.load(XiniSource.text("app.xini", "#xini 1\n#scripts text\nv: int = ${ 1 }\n"));

        assertThat(factory.setups).isEmpty();
    }

    @Test
    @DisplayName("a factory that throws fails the load with the internal code, and its message is not rendered")
    void throwingFactoryFailsTheLoad() {
        final ScriptExecutorFactory factory = _ -> {
            throw new IllegalStateException(LEAK);
        };

        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).executor(factory).build()
                .tryLoad(XiniSource.text("app.xini", SCRIPTED));

        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.codes()).containsExactly("XINI5011"),
                () -> assertThat(result.render()).doesNotContain(LEAK),
                () -> assertThat(result.configOrNull()).isNull());
    }

    @Test
    @DisplayName("a factory that returns no executor fails the load with the internal code")
    void nullFactoryFailsTheLoad() {
        final ScriptExecutorFactory factory = _ -> nothing();

        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).executor(factory).build()
                .tryLoad(XiniSource.text("app.xini", SCRIPTED));

        assertThat(result.codes()).containsExactly("XINI5011");
    }

    @Test
    @DisplayName("a save checks the planned files against the grants of the host, so a granted function stays bound")
    void saveKeepsTheGrants() throws IOException {
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(HostSignature.of("twice", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                        call -> HostResult.of(XiniValue.of(call.getLong(0) * 2)))
                .build();
        final Path path = this.directory.resolve("app.xini");
        Files.writeString(path, "#xini 1\n#scripts allow\nscript {\n  extern fn twice(x: long) -> long;\n}\n"
                + "base: long = 4\nv: long = ${ host::twice(self.base) }\n", StandardCharsets.UTF_8);
        final XiniConfig config = Xini.loader().scripts(policy).load(XiniSource.file(path));

        config.set("base", 5L);
        final XiniSaveResult saved = config.trySave();

        assertAll(
                () -> assertThat(saved.codes()).isEmpty(),
                () -> assertThat(config.getLong("v")).isEqualTo(10L),
                () -> assertThat(Files.readString(path, StandardCharsets.UTF_8)).contains("base: long = 5"));
    }

    @Test
    @DisplayName("a registration with a named type matches the struct the file declares, and the call runs")
    void namedRegistrationRuns() {
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(HostSignature.of("sum", FunctionResultType.of(XiniType.LONG), XiniType.named("Point")),
                        call -> {
                            final XiniValue.Struct point = (XiniValue.Struct) call.argument(0);
                            return HostResult.of(XiniValue.of(((XiniValue.Int) point.fields().get(0)).value()
                                    .add(((XiniValue.Int) point.fields().get(1)).value()).longValueExact()));
                        })
                .build();

        final XiniConfig config = Xini.loader().scripts(policy).load(XiniSource.text("app.xini",
                "#xini 1\n#scripts allow\nscript {\n  struct Point { x: long, y: long }\n"
                        + "  extern fn sum(p: Point) -> long;\n}\nv: long = ${ host::sum(Point { x: 3, y: 4 }) }\n"));

        assertThat(config.getLong("v")).isEqualTo(7L);
    }

    /**
     * Writes a file of this test and returns its source.
     *
     * @param text content
     * @return the source of the file
     * @throws IOException if the file cannot be written
     */
    @NotNull
    private XiniSource file(@NotNull final String text) throws IOException {
        final Path path = this.directory.resolve("app.xini");
        Files.writeString(path, text, StandardCharsets.UTF_8);
        return XiniSource.file(path);
    }

    /**
     * Returns no executor, as a faulty factory does.
     *
     * @return {@code null}
     */
    @Nullable
    @SuppressWarnings("DataFlowIssue")
    private static ScriptExecutor nothing() {
        return null;
    }

    @Test
    @DisplayName("the loader builder adopts the policy of a deciding factory and refuses a different one")
    void builderAdoptsOrRefusesThePolicy() {
        final ScriptExecutorFactory factory = new ScriptExecutorFactory() {

            /**
             * Runs scripts in the process.
             *
             * @param setup program and policy of the load
             * @return an in-process executor
             */
            @NotNull
            @Override
            public ScriptExecutor create(@NotNull final ExecutorSetup setup) {
                return ScriptExecutorFactory.inProcess().create(setup);
            }

            /**
             * Decides an allowing policy that grants random numbers.
             *
             * @return the decided policy
             */
            @NotNull
            @Override
            public ScriptPolicy policy() {
                return DECIDED;
            }
        };

        assertThatIllegalStateException()
                .isThrownBy(() -> Xini.loader().executor(factory).scripts(ScriptMode.ALLOW).build())
                .withMessage("the loader's script policy differs from the executor's: random only in the executor");
        assertThatIllegalStateException()
                .isThrownBy(() -> Xini.loader().scripts(ScriptMode.ALLOW).executor(factory).build())
                .withMessage("the loader's script policy differs from the executor's: random only in the executor");
        final XiniConfig config = Xini.loader().executor(factory).load(XiniSource.text("""
                #xini 1
                #scripts allow
                k: int = ${ 1 }
                """));
        assertThat(config.getInt("k")).isEqualTo(1);
    }

    /**
     * Policy decided by the factory of {@link #builderAdoptsOrRefusesThePolicy()}.
     */
    @NotNull
    private static final ScriptPolicy DECIDED = ScriptPolicy.allow().random(5L).build();

    /**
     * Factory that records every setup and every executor it made.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingFactory implements ScriptExecutorFactory {

        /**
         * Setups in the order the loader passed them.
         */
        @NotNull
        private final List<ExecutorSetup> setups = new CopyOnWriteArrayList<>();

        /**
         * Executors in the order they were made.
         */
        @NotNull
        private final List<ScriptExecutor> executors = new CopyOnWriteArrayList<>();

        /**
         * Makes the default executor and records it.
         *
         * @param setup program and policy of the load
         * @return the default executor
         */
        @NotNull
        @Override
        public ScriptExecutor create(@NotNull final ExecutorSetup setup) {
            this.setups.add(setup);
            final ScriptExecutor executor = ScriptExecutorFactory.inProcess().create(setup);
            this.executors.add(executor);
            return executor;
        }
    }
}
