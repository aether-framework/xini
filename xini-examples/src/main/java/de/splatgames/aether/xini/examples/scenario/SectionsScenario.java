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
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.XiniSection;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads through section views: relative paths, sub-sections, keys and entries.
 *
 * <p>A section view is never {@code null}; a section that is not in the file reports {@code exists() == false} and
 * answers every getter with its fallback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SectionsScenario {

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private SectionsScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Walks the {@code server} section of {@code server.xini} and looks at a section that is not there.
     *
     * @param file the server file to load
     * @return port, TLS flag, upload limit, own keys, all keys, number of sub-sections, one line per entry, whether
     *     {@code database} exists and its pool size with fallback
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     * @throws de.splatgames.aether.xini.exception.XiniMissingKeyException if a required key is absent
     * @throws de.splatgames.aether.xini.exception.XiniTypeException if a value has the wrong type
     */
    @NotNull
    public static List<Object> sections(@NotNull final Path file) {
        // @formatter:off
        // @start region="scenarioSections"
        final XiniConfig config = Xini.load(file);
        final XiniSection server = config.section("server");

        final int port = server.getInt("port");                       // paths are relative to the view
        final boolean tls = server.getBoolean("tls.enabled");         // ... and reach into sub-sections
        final XiniSection upload = server.section("limits.upload");
        final long maxBytes = upload.getLong("max_bytes");

        final List<String> lines = new ArrayList<>();
        for (final XiniEntry entry : server.entries()) {              // the pairs of the section and below
            lines.add(entry.path() + " = " + entry.value().text() + " (line " + entry.origin().line() + ")");
        }

        final XiniSection missing = config.section("database");       // never null
        return List.of(port, tls, maxBytes, server.ownKeys(), server.keys(), server.sections().size(), lines,
                missing.exists(), missing.getInt("pool", 4));
        // @end
        // @formatter:on
    }
}
