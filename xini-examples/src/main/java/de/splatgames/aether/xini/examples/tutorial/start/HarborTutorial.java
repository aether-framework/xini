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

package de.splatgames.aether.xini.examples.tutorial.start;

// @formatter:off
// @start region="tutorialPart1"
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;

/**
 * The game server {@code harbor} as it stands after part 1 of the tutorial: a program that reads its plain INI
 * file and prints what it found.
 *
 * <p>The tutorial pages show this program. The class of the same name one package up is the same program after all
 * seven parts, and it delegates to this one for the first part.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HarborTutorial {

    /**
     * Not instantiated: the program runs from {@link #main}.
     */
    private HarborTutorial() {
    }

    /**
     * Prints the settings of part 1 and the diagnostics of the file.
     *
     * @param args the optional directory of the configuration, {@code config} when absent
     */
    public static void main(@NotNull final String[] args) {
        final Path config = Path.of(args.length > 0 ? args[0] : "config");
        System.out.println(part1(config));
        System.out.println("diagnostics " + diagnostics(config.resolve("server.ini")));
    }

    /**
     * Part 1: reads the plain INI file {@code server.ini}.
     *
     * @param configDir the {@code config/} directory
     * @return the host, the port, the player limit, the message of the day, the database URL and its pool size
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     */
    @NotNull
    public static List<Object> part1(@NotNull final Path configDir) {
        final XiniConfig config = Xini.load(configDir.resolve("server.ini"));

        final String host = config.getString("server.host");
        final int port = config.getInt("server.port");
        final int maxPlayers = config.getInt("server.max_players");
        final String motd = config.getString("server.motd");
        final String url = config.getString("database.url");
        final int pool = config.getInt("database.pool");
        return List.of(host, port, maxPlayers, motd, url, pool);
    }

    /**
     * Loads a file and lists the codes of everything the load reported.
     *
     * @param file the file to check
     * @return the diagnostic codes, empty when the file is clean
     */
    @NotNull
    public static List<String> diagnostics(@NotNull final Path file) {
        return Xini.tryLoad(file).codes();
    }
}
// @end
// @formatter:on
