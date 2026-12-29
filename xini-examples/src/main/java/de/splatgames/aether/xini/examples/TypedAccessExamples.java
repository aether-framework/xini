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
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.read.XiniLenient;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.exception.XiniTypeException;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Provides compiled examples of strict, lenient and metadata access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TypedAccessExamples {

    /**
     * Enum used by the enum-access example.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Mode {
        /**
         * Fast mode.
         */
        FAST,
        /**
         * Read-only mode.
         */
        READ_ONLY
    }

    /**
     * How hard the monsters of a game world are.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Difficulty {
        /**
         * No monsters attack.
         */
        PEACEFUL,
        /**
         * Monsters deal little damage.
         */
        EASY,
        /**
         * Monsters deal ordinary damage.
         */
        NORMAL,
        /**
         * Monsters deal much damage.
         */
        HARD
    }

    /**
     * Prevents construction of the example container.
     * @throws AssertionError always
     */
    private TypedAccessExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Uses all three typed lookup forms.
     * @return present, fallback and nullable values
     */
    @NotNull
    public static List<Object> facadeTypedTriad() {
        // @formatter:off
        // @start region="facadeTypedTriad"
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\ntimeout = 30s\n");
        return List.of(config.getInt("server.port"), config.getInt("server.backlog", 50),
                config.findDuration("server.timeout"));
        // @end
        // @formatter:on
    }

    /**
     * Contrasts INI strict and lenient classification.
     * @return port and flag values
     */
    @NotNull
    public static List<Object> facadeIniTypedAccess() {
        // @formatter:off
        // @start region="facadeIniTypedAccess"
        final XiniConfig config = Xini.load(XiniSource.text("app.ini", "port = 8080\ndebug = yes\n"));
        final int port = config.getInt("port");
        final boolean debug = config.lenient().getBoolean("debug");
        return List.of(port, debug);
        // @end
        // @formatter:on
    }

    /**
     * Reads composite values with scalar element classes.
     * @return list and map values
     */
    @NotNull
    public static List<Object> facadeListAndMap() {
        // @formatter:off
        // @start region="facadeListAndMap"
        final XiniConfig config = Xini.parse("#xini 1\nhosts = [\"a\", \"b\"]\nweights = {a = 1, b = 2}\n");
        return List.of(config.getList("hosts", String.class), config.getMap("weights", Integer.class));
        // @end
        // @formatter:on
    }

    /**
     * Contrasts exact and folded enum access.
     * @return enum constants
     */
    @NotNull
    public static List<String> facadeEnum() {
        // @formatter:off
        // @start region="facadeEnum"
        final XiniConfig config = Xini.parse("#xini 1\nexact = FAST\nmode = read-only\n");
        return List.of(config.getEnum("exact", Mode.class).name(),
                config.lenient().getEnum("mode", Mode.class).name());
        // @end
        // @formatter:on
    }

    /**
     * Uses generic supported-class access.
     * @return narrowed number and instant
     */
    @NotNull
    public static List<Object> facadeGenericGet() {
        // @formatter:off
        // @start region="facadeGenericGet"
        final XiniConfig config = Xini.parse("#xini 1\nretry = 5\nstarted = 2026-01-02T03:04:05Z\n");
        return List.of(config.get("retry", Short.class), config.get("started", java.time.Instant.class));
        // @end
        // @formatter:on
    }

    /**
     * Uses the explicit lenient view.
     * @return leniently converted values
     */
    @NotNull
    public static List<Object> facadeLenient() {
        // @formatter:off
        // @start region="facadeLenient"
        final XiniLenient values = Xini.load(XiniSource.text("app.ini",
                "zip = 007\nport = \"8080\"\nflag = On\ntimeout = 30S\n")).lenient();
        return List.of(values.getInt("zip"), values.getInt("port"), values.getBoolean("flag"),
                values.getDuration("timeout"));
        // @end
        // @formatter:on
    }

    /**
     * Reads immutable entry metadata.
     * @return key, type and source line
     */
    @NotNull
    public static List<String> facadeEntry() {
        // @formatter:off
        // @start region="facadeEntry"
        final XiniEntry entry = Xini.parse("#xini 1\n[server]\nport = 8080\n").entry("server.port");
        return List.of(entry.key(), entry.type().name(), Integer.toString(entry.origin().line()));
        // @end
        // @formatter:on
    }

    /**
     * Handles a stable typed-access failure.
     * @return code and type names
     */
    @NotNull
    public static String facadeTypeError() {
        // @formatter:off
        // @start region="facadeTypeError"
        try {
            Xini.parse("#xini 1\nport = \"8080\"\n").getInt("port");
            return "unexpected";
        } catch (final XiniTypeException exception) {
            return exception.code() + ": " + exception.expected() + " from " + exception.found();
        }
        // @end
        // @formatter:on
    }

    /**
     * Reads the difficulty of two game worlds as enum constants, strictly, leniently and with a fallback.
     *
     * @return the strict, the lenient and the fallback constant
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static List<Difficulty> typedWorldEnum() {
        // @formatter:off
        // @start region="typedWorldEnum"
        final XiniConfig config = Xini.parse("#xini 1\n[world]\ndifficulty = HARD\n"
                + "[arena]\ndifficulty = \"easy\"\n");
        final Difficulty world = config.getEnum("world.difficulty", Difficulty.class);
        final Difficulty arena = config.lenient().getEnum("arena.difficulty", Difficulty.class);
        final Difficulty lobby = config.getEnum("lobby.difficulty", Difficulty.class, Difficulty.PEACEFUL);
        return List.of(world, arena, lobby);
        // @end
        // @formatter:on
    }

    /**
     * Reads the spawn worlds as a list and the spawn weights of monsters as a map.
     *
     * @return the list of world names and the map of weights, both in file order
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static List<Object> typedSpawnListAndMap() {
        // @formatter:off
        // @start region="typedSpawnListAndMap"
        final XiniConfig config = Xini.parse("#xini 1\n[spawn]\nworlds = [\"overworld\", \"nether\"]\n"
                + "weights = {zombie = 10, skeleton = 5}\n");
        final List<String> worlds = config.getList("spawn.worlds", String.class);
        final Map<String, Integer> weights = config.getMap("spawn.weights", Integer.class);
        return List.of(worlds, List.copyOf(weights.keySet()), weights);
        // @end
        // @formatter:on
    }

    /**
     * Refuses a declared int through {@code getString} when the loader reads strings strictly.
     *
     * @return the code of the refusal and the value that the matching getter reads
     * @since 0.2.0
     */
    @NotNull
    public static List<Object> typedStrictStrings() {
        // @formatter:off
        // @start region="typedStrictStrings"
        final XiniConfig config = Xini.loader().strictStrings()
                .load(XiniSource.text("server.xini", "#xini 1\n[server]\nport: int = 8080\n"));
        try {
            config.getString("server.port");
            return List.of("unexpected");
        } catch (final XiniTypeException exception) {
            return List.of(exception.code(), config.getInt("server.port"));
        }
        // @end
        // @formatter:on
    }
}
