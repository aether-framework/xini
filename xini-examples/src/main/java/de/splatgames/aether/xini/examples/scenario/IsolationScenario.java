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
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.isolation.IsolationSettings;
import de.splatgames.aether.xini.isolation.XiniIsolation;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Runs the scripts of the server's configuration files in a worker process instead of the server's own JVM.
 *
 * <p>The server reads its worker pool from {@code config/pool.xini} and the wait of its retrying client from
 * {@code config/retry.xini}; both files compute values with scripts, and the second calls the host function
 * {@code jitter_ms}. The server hands an isolation to its loader: every script then runs in a pooled worker JVM
 * started from the class path, with the grants of {@link IsolatedRetryTask}, and the server checks each answer
 * against its own state before it reads it. A script that runs away costs the read a failure, never the server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IsolationScenario {

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private IsolationScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads {@code pool.xini} and {@code retry.xini} of a configuration directory with an isolation and reads the
     * computed values.
     *
     * @param config the configuration directory of the server
     * @return the pool the server starts and the wait of its retrying client, both computed in a worker
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if a file cannot be loaded
     * @throws de.splatgames.aether.xini.exception.XiniBindException if the pool cannot be bound, a script of a pool key
     *         failing or exceeding a limit included
     * @throws de.splatgames.aether.xini.exception.XiniScriptFailedException if the script of the wait fails or exceeds
     * a limit
     */
    @NotNull
    public static List<Object> isolated(@NotNull final Path config) {
        // @formatter:off
        // @start region="scenarioIsolation"
        // The isolation lives as long as the configurations that read through it: both are read inside the block,
        // and leaving it closes the isolation and ends the worker. The pool starts with the first script.
        try (XiniIsolation isolation = XiniIsolation.builder()
                .task(IsolatedRetryTask.class)                           // the worker's grants: scripts and jitter_ms
                .settings(IsolationSettings.defaults()
                        .withWorkers(1)
                        .withWallTime(Duration.ofSeconds(10)))           // a worker that hangs is ended and replaced
                .build()) {
            final XiniLoader loader = Xini.loader()
                    .executor(isolation)                                 // adopts the task's policy
                    .limits(XiniLimits.defaults().withMaxScriptSteps(100_000))
                    .build();

            final XiniConfig poolFile = loader.load(config.resolve("pool.xini"));
            final Pool pool = poolFile.bind("pool", Pool.class);         // workers computed in the worker: 8

            final XiniConfig retryFile = loader.load(config.resolve("retry.xini"));
            final long wait = retryFile.getLong("server.wait");          // 1530: jitter_ms ran in the worker too
            return List.of(pool, wait);
        }
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="scenarioIsolationTypes"
    /**
     * The worker pool the server starts.
     *
     * @param cpus processors the pool counts on
     * @param workers worker threads, computed from the processors by the file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Pool(int cpus, int workers) {
    }
    // @end
    // @formatter:on
}
