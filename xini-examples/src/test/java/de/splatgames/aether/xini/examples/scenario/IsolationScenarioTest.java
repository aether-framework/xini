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

package de.splatgames.aether.xini.examples.scenario;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.isolation.IsolationSettings;
import de.splatgames.aether.xini.isolation.XiniIsolation;
import de.splatgames.aether.xini.isolation.XiniWorkerTask;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Tests {@link IsolationScenario}: the server runs the scripts of its configuration files in a worker process.
 *
 * <p>Every case starts at least one worker JVM; each is bounded by {@link #BOUND}, worker start included, so that a
 * worker that never answers ends as a red test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IsolationScenarioTest {

    /**
     * Bound of every case that starts a worker, worker start included. A worker that hangs ends at the wall time of
     * its settings plus the start timeout and a second, and a worker whose host disappears ends when its standard
     * input closes, so the bound is never what ends a worker, only what ends a lost test.
     */
    private static final Duration BOUND = Duration.ofSeconds(60);

    /**
     * Directory the scenario files are copied to.
     */
    @TempDir
    private Path tempDir;

    /**
     * Copies the files of the server's configuration directory from the scenarios that own them: the pool from the
     * modes story and the retry file from the functions story.
     *
     * @param directory destination directory
     * @return the real path of {@code directory}, holding {@code config/pool.xini} and {@code config/retry.xini}
     */
    @NotNull
    private Path serverFiles(@NotNull final Path directory) {
        ScenarioFiles.copy(directory.resolve("config"), "functions", "retry.xini");
        return ScenarioFiles.copy(directory, "modes", "config/pool.xini");
    }

    /**
     * The pool and the wait are computed in a worker, the wait with the host function the task registers.
     */
    @Test
    @DisplayName("the pool and the wait are computed in a worker")
    void values() {
        final Path root = this.serverFiles(this.tempDir);
        final List<Object> result = assertTimeoutPreemptively(BOUND,
                () -> IsolationScenario.isolated(root.resolve("config")));
        assertEquals(List.of(new IsolationScenario.Pool(4, 8), 1530L), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    /**
     * A script that never ends stops at the step limit in the worker, the binding of the pool reports it, and the
     * next load of the same JVM still works.
     *
     * @throws IOException if the runaway file cannot be written
     */
    @Test
    @DisplayName("a runaway script ends at the limit and the next load works")
    void runawayEndsAtTheLimit() throws IOException {
        final Path runaway = this.serverFiles(this.tempDir.resolve("runaway"));
        Files.writeString(runaway.resolve("config/pool.xini"),
                "#xini 1\n#scripts allow\n\n[pool]\ncpus = 4\nworkers: int = ${ loop { } }\n",
                StandardCharsets.UTF_8);
        final XiniBindException failed = assertTimeoutPreemptively(BOUND,
                () -> assertThrows(XiniBindException.class,
                        () -> IsolationScenario.isolated(runaway.resolve("config"))));
        assertEquals("XINI3011", failed.code(), failed::render);
        assertEquals(IsolationScenario.Pool.class, failed.target());
        ScenarioFiles.assertNoMachinePath(failed.getMessage(), runaway);

        final Path good = this.serverFiles(this.tempDir.resolve("good"));
        final List<Object> result = assertTimeoutPreemptively(BOUND,
                () -> IsolationScenario.isolated(good.resolve("config")));
        assertEquals(List.of(new IsolationScenario.Pool(4, 8), 1530L), result);
    }

    /**
     * A host function of the task runs in the worker process, not in the host.
     */
    @Test
    @DisplayName("a host function of the task runs in the worker process")
    void hostFunctionRunsInTheWorker() {
        final long host = ProcessHandle.current().pid();
        final long worker = assertTimeoutPreemptively(BOUND, () -> {
            try (XiniIsolation isolation = XiniIsolation.builder()
                    .task(PidTask.class)
                    .settings(IsolationSettings.defaults().withWorkers(1))
                    .build()) {
                final XiniConfig config = Xini.loader().executor(isolation).build().load(
                        XiniSource.text("pid.xini", "#xini 1\n#scripts allow\n\nscript {\n"
                                + "    extern fn worker_pid(salt: long) -> long;\n}\n\n[s]\n"
                                + "pid: long = ${ host::worker_pid(1L) }\n"));
                return config.getLong("s.pid");
            }
        });
        assertNotEquals(host, worker);
    }

    /**
     * A worker JVM exists while the scenario's own region runs: it is a descendant process of the host, and a region
     * that runs its scripts in process starts none, so the case turns red.
     *
     * @throws Exception if the watcher cannot be joined
     */
    @Test
    @DisplayName("the scenario's own region runs its scripts in a worker process")
    void regionRunsInAWorker() throws Exception {
        final long host = ProcessHandle.current().pid();
        final Path root = this.serverFiles(this.tempDir);
        final Set<Long> workers = ConcurrentHashMap.newKeySet();
        final AtomicBoolean done = new AtomicBoolean();
        final Thread watcher = new Thread(() -> {
            while (!done.get()) {
                ProcessHandle.current().descendants().forEach(process -> workers.add(process.pid()));
                try {
                    Thread.sleep(5);
                } catch (final InterruptedException interrupted) {
                    return;
                }
            }
        }, "worker-watcher");
        watcher.setDaemon(true);
        watcher.start();
        try {
            assertTimeoutPreemptively(BOUND, () -> IsolationScenario.isolated(root.resolve("config")));
        } finally {
            done.set(true);
            watcher.join(60_000);
        }
        workers.remove(host);
        assertFalse(workers.isEmpty(), "no worker process existed while the region ran");
    }

    /**
     * The host function of the worker task and the one of the functions story give the same wait for the same file.
     */
    @Test
    @DisplayName("the task's host function equals the functions story's")
    void hostFunctionEqualsTheFunctionsStory() {
        final Path root = this.serverFiles(this.tempDir);
        final List<Object> isolated = assertTimeoutPreemptively(BOUND,
                () -> IsolationScenario.isolated(root.resolve("config")));
        final List<Object> functions = FunctionsScenario.functions(root.resolve("config/retry.xini"));
        assertEquals(functions.getFirst(), isolated.get(1));
    }

    /**
     * One isolation outlives two runaway scripts, one reached through {@code bind} and one through a typed getter,
     * and then answers good files.
     *
     * @throws IOException if a file cannot be written
     */
    @Test
    @DisplayName("one isolation recovers after runaway scripts")
    void poolRecovers() throws IOException {
        final Path root = this.serverFiles(this.tempDir);
        final Path runawayPool = root.resolve("runaway-pool.xini");
        Files.writeString(runawayPool,
                "#xini 1\n#scripts allow\n\n[pool]\ncpus = 4\nworkers: int = ${ loop { } }\n",
                StandardCharsets.UTF_8);
        final Path runawayRetry = root.resolve("runaway-retry.xini");
        Files.writeString(runawayRetry,
                "#xini 1\n#scripts allow\n\n[server]\nwait: long = ${ loop { } }\n", StandardCharsets.UTF_8);
        assertTimeoutPreemptively(BOUND, () -> {
            try (XiniIsolation isolation = XiniIsolation.builder()
                    .task(IsolatedRetryTask.class)
                    .settings(IsolationSettings.defaults().withWorkers(1).withWallTime(Duration.ofSeconds(10)))
                    .build()) {
                final XiniLoader loader = Xini.loader().executor(isolation)
                        .limits(XiniLimits.defaults().withMaxScriptSteps(100_000)).build();

                final XiniBindException bind = assertThrows(XiniBindException.class,
                        () -> loader.load(runawayPool).bind("pool", IsolationScenario.Pool.class));
                assertEquals("XINI3011", bind.code(), bind::render);

                final XiniScriptFailedException read = assertThrows(XiniScriptFailedException.class,
                        () -> loader.load(runawayRetry).getLong("server.wait"));
                assertEquals("XINI3011", read.code(), read::render);
                assertNotNull(read.failure());
                assertEquals("XINI3011", read.failure().code().id());

                assertEquals(new IsolationScenario.Pool(4, 8),
                        loader.load(root.resolve("config/pool.xini")).bind("pool", IsolationScenario.Pool.class));
                assertEquals(1530L, loader.load(root.resolve("config/retry.xini")).getLong("server.wait"));
            }
        });
    }

    /**
     * Worker task whose host function answers the process id of the process it runs in.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class PidTask extends XiniWorkerTask {

        /**
         * Creates the task with {@code worker_pid} registered.
         */
        public PidTask() {
            super(ScriptPolicy.allow()
                    .function(HostSignature.of("worker_pid", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                            call -> HostResult.of(XiniValue.of(ProcessHandle.current().pid())))
                    .build());
        }
    }
}
