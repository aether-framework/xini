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
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks a file against the keys an application declares and reports every mistake of a start-up at once.
 *
 * <p>The schema declares three typed keys with defaults and a range check on the port, and unknown keys are errors.
 * One load finds all problems of the file; the application reads a declared key without a string path or a cast.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SchemaScenario {

    // @formatter:off
    // @start region="scenarioSchemaTypes"
    /**
     * The port the server listens on, between 1 and 65535, 8080 when absent.
     */
    public static final XiniKey<Integer> PORT = XiniKey.ofInt("server.port")
            .withDefault(8080)
            .check(port -> port >= 1 && port <= 65_535, "be between 1 and 65535");

    /**
     * The address the server binds, {@code 0.0.0.0} when absent.
     */
    public static final XiniKey<String> HOST = XiniKey.ofString("server.host").withDefault("0.0.0.0");

    /**
     * The level of the log, {@link Level#INFO} when absent.
     */
    public static final XiniKey<Level> LOG_LEVEL = XiniKey.ofEnum("log.level", Level.class)
            .withDefault(Level.INFO);

    /**
     * Every key the application declares.
     */
    public static final XiniSchema SCHEMA = XiniSchema.of(PORT, HOST, LOG_LEVEL);

    /**
     * How much the application logs.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Level {
        /**
         * Everything, for diagnosis.
         */
        DEBUG,
        /**
         * The ordinary course of events.
         */
        INFO,
        /**
         * Only what needs attention.
         */
        WARN
    }
    // @end
    // @formatter:on

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private SchemaScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads {@code app.xini} against {@link #SCHEMA} and returns its problems, or reads its port, sets it to 9090
     * and reads it back.
     *
     * @param file the application file to load
     * @return one entry per diagnostic, its code followed by line and column such as {@code XINI5062 4:8}, or the
     *     port read before the change and the port read back after it when the file has no error
     * @throws de.splatgames.aether.xini.exception.XiniException if the loader is misconfigured
     */
    @NotNull
    public static List<String> schema(@NotNull final Path file) {
        // @formatter:off
        // @start region="scenarioSchema"
        final XiniLoadResult result = Xini.loader()
                .schema(SCHEMA)
                .unknownKeys(UnknownKeys.ERROR)
                .tryLoad(file);
        if (result.hasErrors()) {
            final List<String> report = new ArrayList<>();
            for (final XiniDiagnostic problem : result.diagnostics()) {   // all three problems, one run
                report.add(problem.code() + " " + problem.line() + ":" + problem.column());
            }
            return report;
        }
        // @end
        final XiniConfig config = result.config();
        final int port = config.get(PORT);                   // an int; no string, no cast at the call site
        config.set(PORT, 9090);                              // checked like the file: 70000 is refused
        return List.of(Integer.toString(port), Integer.toString(config.get(PORT)));   // 8080, then 9090
        // @formatter:on
    }
}
