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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Isolated results equal the in-process results of the same files, codes included.
 *
 * <p>Every isolation is closed in the test that opened it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
final class IsolatedGapsTest {

    /**
     * Settings with one worker.
     */
    private static final IsolationSettings ONE = IsolationSettings.defaults().withWorkers(1);

    /**
     * A read of a computed key of a file whose scripts do not run traps with the same code as in process.
     */
    @Test
    void readOfAFileWithoutScriptsTrapsWithTheInProcessCode() {
        final Map<String, String> files = Map.of(
                "input.xini", "#xini 1\n#include 'low.xini'\n#scripts allow\n[a]\n"
                        + "v: long = ${ match root.get(\"computed\") { Some(Value::Int(v)) => v, _ => 0L } }\n",
                "low.xini", "#xini 1\n#module low\n#scripts text\ndata: int = 1\ncomputed: int = ${ 1 }\n");
        final List<String> inProcess = codes(files, null, false, "a.v");
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            assertThat(inProcess).hasSize(1);
            assertThat(inProcess.getFirst()).startsWith("XINI3019");
            assertThat(codes(files, isolation, false, "a.v")).isEqualTo(inProcess);
        }
    }

    /**
     * Checks of an included file and of its includer run in the worker like in process.
     */
    @Test
    void checksOfIncludedAndIncludingFileRunInTheWorker() {
        final Map<String, String> files = Map.of(
                "input.xini", "#xini 1\n#scripts allow\n#include 'base.xini'\n[a]\ncheck input_ok = self.n < 10\n",
                "base.xini", "#xini 1\n#scripts allow\n[a]\nn: int = 3\ncheck base_ok = self.n > 0\n");
        final List<String> inProcess = codes(files, null, true, "a.base_ok", "a.input_ok");
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            assertThat(inProcess).hasSize(2);
            assertThat(codes(files, isolation, true, "a.base_ok", "a.input_ok")).isEqualTo(inProcess);
        }
    }

    /**
     * Executes one request against the files and describes every outcome by its kind and code.
     *
     * @param files the files, the root is {@code input.xini}
     * @param isolation the isolation, or {@code null} for the in-process executor
     * @param check whether the request is a check
     * @param paths the targets
     * @return one description per target
     */
    @NotNull
    private static List<String> codes(@NotNull final Map<String, String> files,
                                      @Nullable final XiniIsolation isolation, final boolean check,
                                      @NotNull final String... paths) {
        final ScriptExecutorFactory plain = ScriptExecutorFactory.inProcess();
        final Keep keep = new Keep(isolation == null ? plain : isolation);
        assertThat(Xini.loader().scripts(ScriptPolicy.allow().build()).executor(keep).build()
                .tryLoad(XiniSource.memory(XiniMemoryFiles.of(files), "input.xini"))).isNotNull();
        final ScriptExecutor executor = keep.executor();
        final List<XiniPath> targets = new ArrayList<>();
        for (final String path : paths) {
            targets.add(XiniPath.parse(path));
        }
        final List<String> described = new ArrayList<>();
        if (check) {
            for (final XiniPath target : targets) {
                described.add(describe(executor.execute(ExecutionRequest.check(List.of(target))).single()));
            }
        } else {
            for (final XiniPath target : targets) {
                described.add(describe(executor.execute(ExecutionRequest.evaluate(target)).single()));
            }
        }
        return described;
    }

    /**
     * Describes an outcome by its code, or by its class when it carries none.
     *
     * @param outcome the outcome
     * @return the description
     */
    @NotNull
    private static String describe(@NotNull final ScriptOutcome outcome) {
        return outcome instanceof final ScriptOutcome.Trapped trapped ? trapped.failure().code().id()
                + "|" + trapped.failure().diagnostic().notes()
                : outcome.getClass().getSimpleName();
    }

    /**
     * A factory that keeps the executor it creates.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Keep implements ScriptExecutorFactory {

        /**
         * The factory that creates.
         */
        @NotNull
        private final ScriptExecutorFactory delegate;

        /**
         * The created executor.
         */
        private ScriptExecutor created;

        /**
         * Creates the factory.
         *
         * @param delegate the factory that creates
         */
        Keep(@NotNull final ScriptExecutorFactory delegate) {
            this.delegate = delegate;
        }

        /**
         * Returns the delegate's policy.
         *
         * @return the policy
         */
        @NotNull
        @Override
        public ScriptPolicy policy() {
            return this.delegate.policy();
        }

        /**
         * Creates and keeps an executor.
         *
         * @param setup the setup
         * @return the executor
         */
        @NotNull
        @Override
        public synchronized ScriptExecutor create(@NotNull final ExecutorSetup setup) {
            this.created = this.delegate.create(setup);
            return this.created;
        }

        /**
         * Returns the kept executor.
         *
         * @return the executor
         */
        @NotNull
        synchronized ScriptExecutor executor() {
            return this.created;
        }
    }
}
