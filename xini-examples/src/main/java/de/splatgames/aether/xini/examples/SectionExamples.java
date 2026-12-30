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
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Provides compiled examples of relative section views and listing projections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SectionExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private SectionExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads relative values and compares deep and direct listings.
     *
     * @return values, listings, child count and missing-section defaults
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static List<Object> facadeSections() {
        // @formatter:off
        // @start region="facadeSections"
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = \"0.0.0.0\"\nport = 8080\n"
                + "[server.tls]\nenabled = true\n[server.limits.upload]\nmax_bytes = 10485760L\n");
        final XiniSection server = config.section("server");
        final XiniSection database = config.section("database");
        return List.of(server.getInt("port"), server.getBoolean("tls.enabled"), server.ownKeys(), server.keys(),
                server.sections().size(), database.exists(), database.getInt("pool", 4));
        // @end
        // @formatter:on
    }

    /**
     * Compares flat, tree and opaque-INI listing shapes.
     *
     * @return flat map, tree map, opaque key list and relative INI value
     */
    @NotNull
    public static List<Object> facadeSectionMaps() {
        // @formatter:off
        // @start region="facadeSectionMaps"
        final XiniConfig xini = Xini.parse("#xini 1\nlog = true\nlog.level = \"info\"\n");
        final XiniConfig ini = Xini.load(XiniSource.text("app.ini", "[server.tls]\ncert = a.pem\n"));
        return List.of(xini.toMap(), xini.toTree(), ini.keys(),
                ini.section(XiniPath.of("server.tls")).getString("cert"));
        // @end
        // @formatter:on
    }

    /**
     * Shows that a section and an inline-table value give different trees.
     *
     * @return the tree of a section {@code [s.limits]} and the tree of a map value {@code limits = {a = 1}}
     * @since 0.2.0
     */
    @NotNull
    public static List<Map<String, Object>> facadeTreeMapWrapper() {
        // @formatter:off
        // @start region="facadeTreeMapWrapper"
        final XiniConfig section = Xini.parse("#xini 1\n[s.limits]\na = 1\n");
        final XiniConfig value = Xini.parse("#xini 1\n[s]\nlimits = {a = 1}\n");
        return List.of(section.toTree(), value.toTree());
        // @end
        // @formatter:on
    }

    /**
     * Lists a file with a computed key without running its script.
     *
     * @return the listing without the computed key and the listing with its script source
     * @since 0.2.0
     */
    @NotNull
    public static List<Map<String, Object>> facadeComputedListings() {
        // @formatter:off
        // @start region="facadeComputedListings"
        final XiniConfig config = Xini.loader().scripts(ScriptMode.TEXT).load(XiniSource.text("app.xini",
                "#xini 1\n#scripts text\nbase: int = 2\nd: int = ${ self.base * 2 }\n"));
        return List.of(config.toMap(XiniExport.Computed.OMIT), config.toMap(XiniExport.Computed.SOURCE));
        // @end
        // @formatter:on
    }

    /**
     * Shows the source of a computed key without running it.
     *
     * @param config a configuration whose key {@code limit} may be computed
     * @return the position and source of the script, or the value of a plain key
     * @throws de.splatgames.aether.xini.exception.XiniScriptDeniedException if the file of {@code limit} keeps no
     * script text
     */
    @NotNull
    public static String facadeScriptText(@NotNull final XiniConfig config) {
        // @formatter:off
        // @start region="facadeScriptText"
        if (config.isComputed("limit")) {
            final ScriptText text = config.getScriptText("limit");
            return text.line() + ":" + text.column() + " " + text.source();
        }
        return config.getString("limit");
        // @end
        // @formatter:on
    }

    /**
     * Reads a computed key and reports the trap of its script.
     *
     * @param config a configuration whose file runs its scripts and whose key {@code limit} is computed
     * @return the value as text, or the trap code and the path that was read
     */
    @NotNull
    public static List<String> facadeScriptFailed(@NotNull final XiniConfig config) {
        // @formatter:off
        // @start region="facadeScriptFailed"
        try {
            return List.of(String.valueOf(config.getInt("limit")));
        } catch (final XiniScriptFailedException exception) {
            return List.of(exception.code(), exception.path().toString());
        }
        // @end
        // @formatter:on
    }

    /**
     * Reads the keys of a game world through the view of its section.
     *
     * @return the world name, and the spawn coordinates read through the world view and the spawn view
     */
    @NotNull
    public static List<Object> sectionWorld() {
        // @formatter:off
        // @start region="sectionWorld"
        final XiniConfig config = Xini.parse("""
                #xini 1
                [world]
                name = "Avalon"
                [world.spawn]
                x = 120
                z = -40
                """);
        final XiniSection world = config.section("world");
        final String name = world.getString("name");
        final int x = world.getInt("spawn.x");
        // @end
        // @start region="sectionSubView"
        final int z = world.section("spawn").getInt("z");
        // @end
        return List.of(name, x, z);
        // @formatter:on
    }

    /**
     * Walks the sub-sections of a world section and reads one key of each.
     *
     * @return the border of every dimension, keyed by section name in file order, null for an empty section
     */
    @NotNull
    public static Map<String, Integer> sectionChildren() {
        // @formatter:off
        // @start region="sectionChildren"
        final XiniConfig config = Xini.parse("""
                #xini 1
                [world.overworld]
                border = 6000
                [world.nether]
                border = 750
                [world.lobby]
                """);
        final Map<String, Integer> borders = new LinkedHashMap<>();
        for (final XiniSection dimension : config.section("world").sections()) {
            borders.put(dimension.name(), dimension.isEmpty() ? null : dimension.getInt("border"));
        }
        return borders;
        // @end
        // @formatter:on
    }

    /**
     * Lists what a world section holds: its own keys, all keys below it, and all values as a map.
     *
     * @return direct keys, deep keys and the flat map
     */
    @NotNull
    public static List<Object> sectionListing() {
        // @formatter:off
        // @start region="sectionListing"
        final XiniConfig config = Xini.parse("""
                #xini 1
                [world]
                name = "Avalon"
                [world.spawn]
                x = 120
                """);
        final XiniSection world = config.section("world");
        return List.of(world.ownKeys(), world.keys(), world.toMap());
        // @end
        // @formatter:on
    }

    /**
     * Asks for a section the file does not have, first as a view and then as a required section.
     *
     * @return whether the view exists, and the code and message of the refused required section
     */
    @NotNull
    public static List<Object> sectionMissing() {
        // @formatter:off
        // @start region="sectionMissing"
        final XiniConfig config = Xini.parse("""
                #xini 1
                [world]
                name = "Avalon"
                """);
        final boolean exists = config.section("lobby").exists();
        try {
            config.requireSection("lobby");
            return List.of(exists, "unexpected");
        } catch (final XiniMissingKeyException exception) {
            return List.of(exists, exception.code(), exception.getMessage());
        }
        // @end
        // @formatter:on
    }
}
