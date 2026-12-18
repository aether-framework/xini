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
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;

/**
 * Passes preprocessor symbols from the host into a file.
 *
 * <p>The file chooses its log level and its pool by conditions over symbols, and uses one symbol as a value. Only
 * symbols the host defines exist; a host takes them from its own settings, for example {@code debug} from
 * {@code Boolean.getBoolean("app.debug")} and {@code workers} from {@code Runtime.getRuntime().availableProcessors()}.
 * An environment variable is read only when the host names it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SymbolsScenario {

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private SymbolsScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads {@code app.xini} with the symbols {@code DEBUG}, {@code ENV}, {@code WORKERS} and {@code REGION}.
     *
     * @param file the application file to load
     * @param debug the value of the symbol {@code DEBUG}
     * @param workers the value of the symbol {@code WORKERS}
     * @return the log level, the pool size, the environment and whether the environment is computed
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded or reads an undefined
     * symbol
     * @throws de.splatgames.aether.xini.exception.XiniTypeException if a value has the wrong type
     */
    @NotNull
    public static List<Object> symbols(@NotNull final Path file, final boolean debug, final int workers) {
        // @formatter:off
        // @start region="scenarioSymbols"
        final XiniConfig config = Xini.loader()
                .define("DEBUG", debug)
                .define("ENV", "production")
                .define("WORKERS", workers)
                .defineFromEnvironment("REGION")                  // only this variable, only when it is set
                .load(file);

        return List.of(
                config.getString("log.level"),                    // info, unless DEBUG is true
                config.getInt("pool.size", 16),                   // 64 in production with at least 8 workers
                config.getString("app.environment"),              // production: ${ENV} is data, not a script
                config.entry("app.environment").isComputed());    // false
        // @end
        // @formatter:on
    }
}
