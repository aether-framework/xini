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
import de.splatgames.aether.xini.bind.XiniMapper;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Binds a section to records, once by convention and once through a mapper.
 *
 * <p>The component {@code maxPlayers} binds the key {@code max_players}, {@code tls} binds the sub-section, and the
 * absent {@code motd} becomes {@link Optional#empty()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BindingScenario {

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private BindingScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Binds {@code server} of {@code server.xini} to {@link Server} and maps {@code server.tls} to {@link Tls}.
     *
     * @param file the server file to load
     * @return the bound server and the mapped TLS settings
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     * @throws de.splatgames.aether.xini.exception.XiniBindException if the section does not fit the record
     */
    @NotNull
    public static List<Object> binding(@NotNull final Path file) {
        // @formatter:off
        // @start region="scenarioBinding"
        final XiniConfig config = Xini.load(file);

        // maxPlayers binds the key max_players; tls binds the sub-section; motd is absent and therefore empty
        final Server server = config.bind("server", Server.class);

        // the same without reflection: a mapper is a lambda over a section
        final XiniMapper<Tls> tlsMapper = section -> new Tls(section.getBoolean("enabled", false),
                section.getString("cert"));
        final Tls tls = config.section("server.tls").map(tlsMapper);
        return List.of(server, tls);
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="scenarioBindingTypes"
    /**
     * TLS settings of the server.
     *
     * @param enabled whether TLS is enabled
     * @param cert certificate file, relative to the working directory
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Tls(boolean enabled, @NotNull String cert) {
    }

    /**
     * Settings of the server.
     *
     * @param host address to listen on
     * @param port port to listen on
     * @param maxPlayers player limit, from the key {@code max_players}
     * @param tls TLS settings, from the sub-section {@code tls}
     * @param motd message of the day, empty when the key is absent
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Server(@NotNull String host,
                         int port,
                         int maxPlayers,
                         @NotNull Tls tls,
                         @NotNull Optional<String> motd) {
    }
    // @end
    // @formatter:on
}
