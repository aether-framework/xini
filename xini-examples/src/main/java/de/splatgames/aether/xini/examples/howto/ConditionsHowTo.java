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

package de.splatgames.aether.xini.examples.howto;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import org.jetbrains.annotations.NotNull;

import java.io.PrintStream;
import java.nio.file.Path;

/**
 * Loads the game server file with the application naming its environment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConditionsHowTo {

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private ConditionsHowTo() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads a file with the symbol {@code ENV} defined as {@code production} and prints the player limit.
     *
     * @param file the file to load, such as {@code config/server.xini}
     * @param out the stream that receives the line {@code max_players <value>}
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     */
    public static void printLimit(@NotNull final Path file, @NotNull final PrintStream out) {
        // @formatter:off
        // @start region="howtoConditions"
        final XiniConfig config = Xini.loader()
                .define("ENV", "production")
                .load(file);
        out.println("max_players " + config.getInt("server.max_players"));
        // @end
        // @formatter:on
    }
}
