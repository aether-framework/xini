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

/**
 * Binds configuration sections to Java records, mappers and codecs.
 *
 * <p>Record binding offers convention-based application models. Mappers and codecs provide an explicit path with no
 * reflective record discovery and support application-specific value types.
 *
 * <p>The component {@code maxPlayers} binds the key {@code max_players}, a record component binds the sub-section of
 * its name, and an absent {@code Optional} component becomes empty. The same records can be filled without reflection
 * by a {@link de.splatgames.aether.xini.bind.XiniMapper}:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scenarioBinding :
 * final XiniConfig config = Xini.load(file);
 *
 * // maxPlayers binds the key max_players; tls binds the sub-section; motd is absent and therefore empty
 * final Server server = config.bind("server", Server.class);
 *
 * // the same without reflection: a mapper is a lambda over a section
 * final XiniMapper<Tls> tlsMapper = section -> new Tls(section.getBoolean("enabled", false),
 *         section.getString("cert"));
 * final Tls tls = config.section("server.tls").map(tlsMapper);
 * return List.of(server, tls);
 * }
 * <!-- @formatter:on -->
 */
package de.splatgames.aether.xini.bind;
