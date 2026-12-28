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

package de.splatgames.aether.xini.examples.tutorial;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniSection;
// @formatter:off
// @start region="tutorialPart6Import"
import de.splatgames.aether.xini.bind.BindOptions;
// @end
// @formatter:on
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * The game server {@code harbor} as it stands after the seven parts of the tutorial.
 *
 * <p>{@link #main} prints what each part shows. Each part also has a method that reads the {@code config/}
 * directory of that part and returns what it found, so that the tests check every value with a literal. Part 1
 * lives in {@link de.splatgames.aether.xini.examples.tutorial.start.HarborTutorial}, the program as the first page
 * builds it; the later parts grow the program shown here.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HarborTutorial {

    // @formatter:off
    // @start region="tutorialTicks"
    /**
     * A number of server ticks; the server runs 20 ticks a second.
     *
     * @param count the number of ticks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ticks(long count) {
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="tutorialTls"
    /**
     * The TLS settings of the server, bound from {@code [server.tls]}.
     *
     * @param enabled whether the server accepts TLS connections
     * @param cert the certificate file, relative to the server's directory
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Tls(boolean enabled, @NotNull String cert) {
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="tutorialServer"
    /**
     * The settings of the server, bound from {@code [server]}.
     *
     * @param host the address the server listens on
     * @param port the port the server listens on
     * @param maxPlayers the number of players at the same time, bound from {@code max_players}
     * @param tls the TLS settings, bound from the sub-section {@code tls}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Server(@NotNull String host, int port, int maxPlayers,
                         @NotNull Tls tls) {
    }
    // @end
    // @formatter:on

    /**
     * Prevents construction of the tutorial container.
     *
     * @throws AssertionError always
     */
    private HarborTutorial() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs every part against the configuration directory and prints the result of each.
     *
     * @param args the optional directory of the configuration, {@code config} when absent
     */
    public static void main(@NotNull final String[] args) {
        final Path config = Path.of(args.length > 0 ? args[0] : "config");
        System.out.println(part1(config));
        System.out.println("diagnostics " + diagnostics(config.resolve("server.ini")));
        // @formatter:off
        // @start region="tutorialRun2Check"
        System.out.println("diagnostics " + diagnostics(config.resolve("server.xini")));
        // @end
        // @start region="tutorialRun2"
        System.out.println(part2(config));
        // @end
        // @start region="tutorialRunTimeout"
        System.out.println(timeout(config));
        // @end
        // @start region="tutorialRunUpload"
        System.out.println(maxUpload(config));
        // @end
        // @start region="tutorialRun3"
        System.out.println(part3(config));
        // @end
        // @start region="tutorialRun4"
        System.out.println(part4(config));
        // @end
        // @start region="tutorialRun5"
        System.out.println(part5(config));
        // @end
        // @start region="tutorialRun6"
        System.out.println(part6(config));
        // @end
        // @start region="tutorialRun7"
        System.out.println(part7(config));
        // @end
        // @formatter:on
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
        return de.splatgames.aether.xini.examples.tutorial.start.HarborTutorial.part1(configDir);
    }

    /**
     * Loads a file and lists the codes of everything the load reported.
     *
     * @param file the file to check
     * @return the diagnostic codes, empty when the file is clean
     */
    @NotNull
    public static List<String> diagnostics(@NotNull final Path file) {
        return de.splatgames.aether.xini.examples.tutorial.start.HarborTutorial.diagnostics(file);
    }

    // @formatter:off
    // @start region="tutorialPart2"
    /**
     * Part 2: reads the two numbers whose type the file declares.
     *
     * @param configDir the {@code config/} directory
     * @return the port and the player limit
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     */
    @NotNull
    public static List<Object> part2(@NotNull final Path configDir) {
        final XiniConfig config = Xini.load(configDir.resolve("server.xini"));
        return List.of(config.getInt("server.port"), config.getInt("server.max_players"));
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="tutorialTimeout"
    /**
     * Part 2: reads the timeout, a duration the file writes as {@code 30s}.
     *
     * @param configDir the {@code config/} directory
     * @return the timeout
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     */
    @NotNull
    public static Duration timeout(@NotNull final Path configDir) {
        final XiniConfig config = Xini.load(configDir.resolve("server.xini"));
        return config.getDuration("server.timeout");
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="tutorialMaxUpload"
    /**
     * Part 2: reads the upload limit, a size the file writes as {@code 10MiB}.
     *
     * @param configDir the {@code config/} directory
     * @return the limit in bytes
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     */
    public static long maxUpload(@NotNull final Path configDir) {
        final XiniConfig config = Xini.load(configDir.resolve("server.xini"));
        return config.getSize("server.max_upload");
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="tutorialPart3"
    /**
     * Part 3: reads the sub-sections {@code [server.tls]} and {@code [server.limits]} through section views.
     *
     * @param configDir the {@code config/} directory
     * @return the TLS switch, the certificate, and the chat limit and idle time of the limits
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     */
    @NotNull
    public static List<Object> part3(@NotNull final Path configDir) {
        final XiniConfig config = Xini.load(configDir.resolve("server.xini"));
        final XiniSection server = config.section("server");

        final boolean tls = server.getBoolean("tls.enabled");
        final String cert = server.getString("tls.cert");
        return List.of(tls, cert, limits(server.section("limits")));
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="tutorialLimits"
    /**
     * Part 3: reads the settings of one view, whatever section it is a view of.
     *
     * @param limits the view of {@code [server.limits]}
     * @return the chat limit and the idle time
     */
    @NotNull
    private static List<Object> limits(@NotNull final XiniSection limits) {
        final int chat = limits.getInt("chat_per_minute");
        final Duration idle = limits.getDuration("idle_kick");
        return List.of(chat, idle);
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="tutorialPart4"
    /**
     * Part 4: reads durations of the game in the server's own unit, {@code Ticks}.
     *
     * @param configDir the {@code config/} directory
     * @return the respawn time and the payday
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     */
    @NotNull
    public static List<Object> part4(@NotNull final Path configDir) {
        final XiniConfig config = Xini.loader()
                .quantity("Ticks", Ticks.class)
                .load(configDir.resolve("server.xini"));

        final Ticks respawn = config.get("gameplay.respawn", Ticks.class);
        final Ticks payday = config.get("gameplay.payday", Ticks.class);
        return List.of(respawn, payday);
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="tutorialPart5"
    /**
     * Part 5: reads the server file, which includes the database and the gameplay files.
     *
     * @param configDir the {@code config/} directory
     * @return the database URL, the overridden pool size, the respawn time and the port
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if a file cannot be loaded
     */
    @NotNull
    public static List<Object> part5(@NotNull final Path configDir) {
        final XiniConfig config = Xini.loader()
                .root(configDir)
                .quantity("Ticks", Ticks.class)
                .load(configDir.resolve("server.xini"));

        final String url = config.getString("database.url");
        final int pool = config.getInt("database.pool");
        final Ticks respawn = config.get("gameplay.respawn", Ticks.class);
        final int port = config.getInt("server.port");
        return List.of(url, pool, respawn, port);
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="tutorialPart6"
    /**
     * Part 6: binds the section {@code [server]} and its sub-section {@code [server.tls]} to records.
     *
     * <p>The record leaves out {@code motd}, {@code timeout}, {@code max_upload} and {@code [server.limits]}, so the
     * call passes over them on purpose; without that option they fail the bind with {@code XINI5053}.
     *
     * @param configDir the {@code config/} directory
     * @return the bound settings
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if a file cannot be loaded
     * @throws de.splatgames.aether.xini.exception.XiniBindException if the section does not fit the record
     */
    @NotNull
    public static Server part6(@NotNull final Path configDir) {
        final XiniConfig config = Xini.loader()
                .root(configDir)
                .quantity("Ticks", Ticks.class)
                .load(configDir.resolve("server.xini"));

        return config.bind("server", Server.class, BindOptions.defaults().ignoreUnknownKeys());
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="tutorialPart7"
    /**
     * Part 7: an admin command raises the player limit and saves it into the file.
     *
     * @param configDir the {@code config/} directory; its {@code server.xini} is written
     * @return the new limit and the names of the written files
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if a file cannot be loaded
     * @throws de.splatgames.aether.xini.exception.XiniSaveException if the file cannot be written
     */
    @NotNull
    public static List<Object> part7(@NotNull final Path configDir) {
        final XiniConfig config = Xini.loader()
                .root(configDir)
                .quantity("Ticks", Ticks.class)
                .load(configDir.resolve("server.xini"));

        config.set("server.max_players", 128);
        final List<Path> written = config.trySave().writtenFiles().stream()
                .map(Path::getFileName).toList();
        return List.of(config.getInt("server.max_players"), written);
    }
    // @end
    // @formatter:on
}
