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

package de.splatgames.aether.xini.examples;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;

/**
 * Provides compiled examples that grant scripts to configuration files and bound what a load may use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptGrantExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private ScriptGrantExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Grants scripts to every file of a load and reads a computed key.
     *
     * @param file server configuration whose header requests {@code allow}
     * @return the computed player limit
     */
    public static int grantScriptsAllow(@NotNull final Path file) {
        // @formatter:off
        // @start region="grantScriptsAllow"
        final XiniConfig config = Xini.loader()
                .scripts(ScriptMode.ALLOW)
                .load(file);
        return config.getInt("server.max_players");
        // @end
        // @formatter:on
    }

    /**
     * Reads a computed key of a file whose scripts the host does not grant.
     *
     * @param file server configuration whose header requests {@code allow}
     * @return the code of the refused read, the effective mode and the side that set it
     */
    @NotNull
    public static List<String> grantScriptsDenied(@NotNull final Path file) {
        // @formatter:off
        // @start region="grantScriptsDenied"
        final XiniConfig config = Xini.load(file);
        try {
            return List.of(String.valueOf(config.getInt("server.max_players")));
        } catch (final XiniScriptDeniedException exception) {
            return List.of(exception.code(), exception.effectiveMode().keyword(),
                    exception.reason().name());
        }
        // @end
        // @formatter:on
    }

    /**
     * Grants scripts only to the files below one trusted directory and shows a file outside it.
     *
     * @param trusted directory whose files may run scripts
     * @param other directory that is not an ancestor of {@code file}
     * @param file server configuration inside {@code trusted}
     * @return the computed player limit of the trusted file, then the reason a file outside the grant is refused
     */
    @NotNull
    public static List<String> grantScriptsBelow(@NotNull final Path trusted, @NotNull final Path other,
                                                 @NotNull final Path file) {
        // @formatter:off
        // @start region="grantScriptsBelow"
        final XiniConfig inside = Xini.loader()
                .scripts(ScriptMode.DENY)
                .scriptsBelow(trusted, ScriptMode.ALLOW)
                .load(file);
        final XiniConfig outside = Xini.loader()
                .scripts(ScriptMode.DENY)
                .scriptsBelow(other, ScriptMode.ALLOW)
                .load(file);
        try {
            outside.getInt("server.max_players");
            return List.of("computed");
        } catch (final XiniScriptDeniedException exception) {
            return List.of(String.valueOf(inside.getInt("server.max_players")),
                    exception.reason().name());
        }
        // @end
        // @formatter:on
    }

    /**
     * Loads text with fewer keys allowed than it holds.
     *
     * @return the codes of the failed load
     */
    @NotNull
    public static List<String> limitsKeysExceeded() {
        // @formatter:off
        // @start region="limitsKeysExceeded"
        final XiniLoadResult result = Xini.loader()
                .limits(XiniLimits.defaults().withMaxKeys(2))
                .tryLoad(XiniSource.text("#xini 1\na = 1\nb = 2\nc = 3\n"));
        return result.codes();
        // @end
        // @formatter:on
    }

    /**
     * Reads a computed key whose script never ends under a small step limit.
     *
     * @return the code of the failed script and the path that was read
     */
    @NotNull
    public static List<String> limitsScriptSteps() {
        // @formatter:off
        // @start region="limitsScriptSteps"
        final XiniConfig config = Xini.loader()
                .scripts(ScriptMode.ALLOW)
                .limits(XiniLimits.defaults().withMaxScriptSteps(10_000))
                .load(XiniSource.text("#xini 1\n#scripts allow\nspin: int = ${ loop { } }\n"));
        try {
            return List.of(String.valueOf(config.getInt("spin")));
        } catch (final XiniScriptFailedException exception) {
            return List.of(exception.code(), exception.path().toString());
        }
        // @end
        // @formatter:on
    }
}
