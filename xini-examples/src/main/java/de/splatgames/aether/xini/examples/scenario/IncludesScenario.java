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
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.model.XiniFile;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads a root file that includes two files below its directory and an optional local file.
 *
 * <p>The loader's root is the jail: a relative include resolves against the including file, an absolute include is
 * admitted only when its target lies below the root or a directory granted with {@code allowRoot} and warns with
 * {@code XINI1415} because its spelling is not portable, and a request that leaves every granted directory fails with
 * {@code XINI1404} whether its target exists or not. A relative include is looked up only where the including file
 * lives, so a file on disk never takes a missing include from the class path. A change of a key is saved into the
 * file that defines it, while a key of a class-path resource is read and never written.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IncludesScenario {

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private IncludesScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads {@code app.xini} from a root directory, changes a key of an included file and tries one of a resource.
     *
     * @param root the directory that holds {@code app.xini}, {@code defaults.xini} and {@code conf.d/database.xini};
     *     it becomes the jail
     * @return the port and host, the modules of the loaded files, the written files relative to the root, the
     *     writability of the host key of the packaged defaults, and the code of its refused change
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if a file cannot be loaded or an include is denied
     * @throws de.splatgames.aether.xini.exception.XiniTypeException if a value does not fit the type a getter asks for
     */
    @NotNull
    public static List<Object> includes(@NotNull final Path root) {
        // @formatter:off
        // @start region="scenarioIncludes"
        final XiniConfig config = Xini.loader()
                .root(root)                                     // includes may not leave this directory
                .limits(XiniLimits.defaults().withMaxIncludeDepth(4))
                .load(root.resolve("app.xini"));
        final List<Object> output = new ArrayList<>();

        output.add(config.getInt("server.port"));               // 9000: the includer overrides the include
        output.add(config.getString("server.host"));            // 0.0.0.0, from defaults.xini
        final List<String> modules = config.snapshot().files().stream().map(XiniFile::module).toList();
        output.add(modules);                                    // [app.main, app.database, app.defaults]

        config.set("database.pool", 16);                        // defined in conf.d/database.xini
        final XiniSaveResult saved = config.trySave();          // writes conf.d/database.xini, nothing else
        output.add(saved.writtenFiles().stream().map(root::relativize).toList());    // [conf.d/database.xini]

        final XiniConfig packaged = Xini.loader()               // the same defaults, packaged on the class path
                .load(XiniSource.resource(IncludesScenario.class, "includes/defaults.xini"));
        output.add(packaged.writability("server.host"));        // SOURCE_IS_RESOURCE
        try {
            packaged.set("server.host", "127.0.0.1");
        } catch (final XiniWriteException exception) {
            output.add(exception.code());                       // XINI4003: a resource is never written
        }
        return output;
        // @end
        // @formatter:on
    }
}
