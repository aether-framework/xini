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
import de.splatgames.aether.xini.exception.XiniAccessException;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.List;

/**
 * Loads the configuration of a third-party plugin without trusting it.
 *
 * <p>Each plugin brings a {@code plugin.xini} in a directory of its own. The host loads it inside that directory as a
 * root, with strict limits and without scripts. A plugin file cannot grant itself scripts, cannot reach a file outside
 * its directory by a relative, an absolute or a backslash spelling, cannot exhaust memory, and cannot make the host
 * print another file's lines. The host returns the diagnostic codes of a plugin that failed to load or to bind to its
 * settings, or its settings and the computed keys it ignored. Warnings and notes do not fail a plugin.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PluginScenario {

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private PluginScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads {@code plugin.xini} from one plugin directory.
     *
     * @param pluginDirectory the directory of the plugin, which is also the only directory it may read
     * @return the diagnostic codes when the file has errors, the one code of the failed read when a setting is missing
     *         ({@code XINI5000}) or has the wrong type ({@code XINI5001}), else the plugin settings and the computed
     *         keys that were not run
     */
    @NotNull
    public static List<Object> plugin(@NotNull final Path pluginDirectory) {
        // @formatter:off
        // @start region="scenarioPlugin"
        final XiniLoader loader = Xini.loader()
                .root(pluginDirectory)                    // includes cannot leave the plugin's own directory
                .limits(XiniLimits.strict())              // small files, shallow includes, no symbolic links
                .scripts(ScriptMode.DENY)                 // explicit here, and also the default
                .build();

        final XiniLoadResult result = loader.tryLoad(pluginDirectory.resolve("plugin.xini"));
        if (result.hasErrors()) {                         // the include of the chat plugin leaves the jail
            return List.copyOf(result.codes());           // codes are API; result.render() is for people
        }

        final XiniSnapshot snapshot = result.config().snapshot();   // immutable: nobody can change it
        final List<String> computed = snapshot.keys().stream().filter(snapshot::isComputed).toList();
        try {
            final XiniSection plugin = snapshot.section("plugin");
            final PluginSettings settings = new PluginSettings(     // no reflection on plugin classes
                    plugin.getString("name"),
                    plugin.isComputed("priority") ? 0 : plugin.getInt("priority", 0),
                    plugin.getList("depends", String.class, List.of()));
            return List.of(settings, computed);                     // computed keys are ignored, not run
        } catch (final XiniAccessException exception) {
            return List.of(exception.code());                       // a missing key is XINI5000, a wrong type XINI5001
        }
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="scenarioPluginTypes"
    /**
     * Settings a plugin declares about itself.
     *
     * @param name name of the plugin
     * @param priority load order, 0 when the file computes it
     * @param depends names of the plugins this one needs, in file order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record PluginSettings(@NotNull String name, int priority, @NotNull @Unmodifiable List<String> depends) {
    }
    // @end
    // @formatter:on
}
