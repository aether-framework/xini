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
import de.splatgames.aether.xini.exception.XiniReadOnlyException;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Changes values of a running configuration and saves them into the file they came from.
 *
 * <p>The file declares a typed key, a {@code read-only} key and a {@code volatile} key. A change of the typed key is
 * checked against its type and saved as one changed token; the read-only key refuses a change; the volatile key takes
 * a change at once and never saves it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MutationScenario {

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private MutationScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Changes port and message of the day of {@code server.xini}, tries the read-only key, saves and reloads.
     *
     * @param file the server file to change
     * @return the code of the refused change, the changed message, whether it is modified, whether a change is
     *     unsaved, the names of the written files, and the message and port after the reload
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     * @throws de.splatgames.aether.xini.exception.XiniTypeException if a value does not fit the declared type of its
     * key
     */
    @NotNull
    public static List<Object> mutation(@NotNull final Path file) {
        // @formatter:off
        // @start region="scenarioMutation"
        final XiniConfig config = Xini.load(file);
        final List<Object> output = new ArrayList<>();

        config.set("server.port", 9090);                        // checked against the declared type int
        config.set("server.motd", "Maintenance at 22:00");      // volatile: visible now, never saved
        try {
            config.set("server.max_players", 500);
        } catch (final XiniReadOnlyException exception) {
            output.add(exception.code());                       // XINI4000: the key is read-only
        }

        output.add(config.getString("server.motd"));            // Maintenance at 22:00
        output.add(config.isModified("server.motd"));           // true
        output.add(config.hasUnsavedChanges());                 // true: the port; the motd does not count

        final XiniSaveResult saved = config.trySave();
        output.add(saved.writtenFiles().stream().map(Path::getFileName).toList());   // [server.xini]

        config.reload();
        output.add(config.getString("server.motd"));            // Welcome
        output.add(config.getInt("server.port"));               // 9090
        return output;
        // @end
        // @formatter:on
    }
}
