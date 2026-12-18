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
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a computed worker count of the server under the script mode each deployment profile grants.
 *
 * <p>The file {@code config/pool.xini} of the server requests {@code allow} and computes its worker pool from the
 * number of processors. The host decides: a host that grants nothing gets the plain keys and a denial for the
 * computed one, a host that grants {@code text} gets the script source to show, and only a host that grants
 * {@code allow} runs the script. The stricter of header and host applies, and a header that requests nothing means
 * {@code deny}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModesScenario {

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private ModesScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads {@code config/pool.xini} once per deployment profile: production grants {@code deny}, staging {@code text}
     * and development {@code allow}.
     *
     * @param file the pool file to load
     * @return under {@code deny} the processors, whether the workers are computed, the reason and the effective mode of
     *         the denial; under {@code text} the script source and the reason of the denial; under {@code allow} the
     *         pool before and after the processors change
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     * @throws de.splatgames.aether.xini.exception.XiniTypeException if a value has the wrong type
     */
    @NotNull
    public static List<Object> modes(@NotNull final Path file) {
        // @formatter:off
        // @start region="scenarioModes"
        final List<Object> seen = new ArrayList<>();

        // 1. Production grants nothing: effective mode DENY. The file loads; plain keys work.
        final XiniConfig denied = Xini.loader().scripts(Profile.PRODUCTION.scripts()).load(file);
        seen.add(denied.getInt("pool.cpus"));                             // 4
        seen.add(denied.isComputed("pool.workers"));                      // true
        try {
            denied.getInt("pool.workers", 2);                             // the fallback does not apply
        } catch (final XiniScriptDeniedException exception) {
            seen.add(exception.reason());                                 // HOST_GRANTS_DENY
            seen.add(exception.effectiveMode());                          // DENY
        }

        // 2. Staging grants TEXT: nothing runs, the source is available on request only.
        final XiniConfig text = Xini.loader().scripts(Profile.STAGING.scripts()).load(file);
        seen.add(text.getScriptText("pool.workers").source());            // " self.cpus * 2 "
        try {
            text.getInt("pool.workers");                                  // still throws: a script is not an int
        } catch (final XiniScriptDeniedException exception) {
            seen.add(exception.reason());                                 // HOST_GRANTS_TEXT
        }

        // 3. Development grants ALLOW: evaluated on first read, memoised, type-checked at load.
        final XiniConfig allowed = Xini.loader().scripts(Profile.DEVELOPMENT.scripts()).load(file);
        seen.add(new Pool(allowed.getInt("pool.cpus"), allowed.getInt("pool.workers")));   // 4 and 8
        allowed.set("pool.cpus", 16);
        seen.add(new Pool(allowed.getInt("pool.cpus"), allowed.getInt("pool.workers")));   // 16 and 32: cpus is read
        return List.copyOf(seen);
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="scenarioModesTypes"
    /**
     * The deployment profile of the server, which decides what the host grants to the scripts of its files.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Profile {

        /**
         * A live deployment: scripts neither run nor show their source.
         */
        PRODUCTION(ScriptMode.DENY),

        /**
         * A staging deployment: the source of a script can be shown to the operator, nothing runs.
         */
        STAGING(ScriptMode.TEXT),

        /**
         * A developer machine: scripts run.
         */
        DEVELOPMENT(ScriptMode.ALLOW);

        /**
         * The script mode the host grants in this profile.
         */
        private final ScriptMode scripts;

        /**
         * Creates a profile.
         *
         * @param scripts the script mode the host grants
         */
        Profile(@NotNull final ScriptMode scripts) {
            this.scripts = scripts;
        }

        /**
         * Returns the script mode the host grants in this profile.
         *
         * @return the mode
         */
        @NotNull
        public ScriptMode scripts() {
            return this.scripts;
        }
    }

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
