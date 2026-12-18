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
 * Loads a plain INI file and greets the name it holds.
 *
 * <p>The file has no {@code #xini} line: an INI file is a XINI file, and its values are read as text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HelloScenario {

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private HelloScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads {@code app.ini} and builds the greeting from {@code general.name}.
     *
     * @param file the INI file to load
     * @return the greeting, as the only element
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     * @throws de.splatgames.aether.xini.exception.XiniMissingKeyException if the file has no {@code general.name}
     */
    @NotNull
    public static List<Object> hello(@NotNull final Path file) {
        // @formatter:off
        // @start region="scenarioHello"
        final XiniConfig config = Xini.load(file);
        return List.of("Hello, " + config.getString("general.name"));
        // @end
        // @formatter:on
    }
}
