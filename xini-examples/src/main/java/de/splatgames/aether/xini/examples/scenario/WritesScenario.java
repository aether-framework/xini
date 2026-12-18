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
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Records the attempts of a retrying client through a function of its file that writes a key.
 *
 * <p>The file {@code config/retry.xini} of the client keeps the attempts in the volatile key {@code attempts}, writes
 * it through the {@code mut fn record}, and guards it with the check {@code few}. A writing function runs only when
 * the host grants writes, which the deployment profile decides; otherwise the file still loads, warns, and every call
 * is denied. A call whose write breaks the check fails as a whole and changes nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WritesScenario {

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private WritesScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads {@code config/retry.xini} under a deployment profile and calls {@code server.record}.
     *
     * @param file the retry file to load
     * @param profile the deployment profile, which decides whether the host grants writes to scripts
     * @return in development the recorded value, the attempts after it, the failure kind of a call that breaks the
     *         check, the attempts after that and the settings the client reads at the end; in production the code of
     *         the load warning, the reason of the denial, the attempts, unchanged, and the settings
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     */
    @NotNull
    public static List<Object> writes(@NotNull final Path file, @NotNull final Profile profile) {
        // @formatter:off
        // @start region="scenarioWrites"
        final List<Object> seen = new ArrayList<>();
        final XiniLoadResult loaded = Xini.loader().scripts(profile.policy()).build().tryLoad(file);
        final XiniConfig config = loaded.configOrThrow();
        final XiniFunction record = config.function("server.record");

        if (profile == Profile.DEVELOPMENT) {
            seen.add(record.call(Long.class, 2L));                        // 2
            seen.add(config.getLong("server.attempts"));                  // 2: written in one change of cause SCRIPT
            try {
                record.call(Long.class, 99L);                             // breaks check few
            } catch (final XiniScriptFailedException exception) {
                seen.add(exception.failure().kind());                     // CHECK_FAILED
            }
            seen.add(config.getLong("server.attempts"));                  // still 2: the call changed nothing
        } else {
            seen.addAll(loaded.codes());                                  // "XINI2610" per writing function: it warns
            try {
                record.call(Long.class, 2L);
            } catch (final XiniScriptDeniedException exception) {
                seen.add(exception.reason());                             // WRITE_NOT_GRANTED
            }
            seen.add(config.getLong("server.attempts"));                  // 0
        }
        seen.add(config.bind("server", RetryState.class));                // what the client reads in either profile
        return List.copyOf(seen);
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="scenarioWritesTypes"
    /**
     * The deployment profile of the client, which decides whether its scripts may write.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Profile {

        /**
         * A live deployment: scripts run, but only read.
         */
        PRODUCTION(ScriptPolicy.allow().build()),

        /**
         * A developer machine: scripts run and may write keys.
         */
        DEVELOPMENT(ScriptPolicy.allow().allowWrites().build());

        /**
         * The policy the host applies in this profile.
         */
        private final ScriptPolicy policy;

        /**
         * Creates a profile.
         *
         * @param policy the policy the host applies
         */
        Profile(@NotNull final ScriptPolicy policy) {
            this.policy = policy;
        }

        /**
         * Returns the policy the host applies in this profile.
         *
         * @return the policy
         */
        @NotNull
        public ScriptPolicy policy() {
            return this.policy;
        }
    }

    /**
     * The retry settings of the client, as the application reads them.
     *
     * @param retries how often a request is retried
     * @param attempts how many attempts were recorded
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RetryState(long retries, long attempts) {
    }
    // @end
    // @formatter:on
}
