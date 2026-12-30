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
import de.splatgames.aether.xini.XiniTypeToken;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodec;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Optional;

/**
 * Provides compiled examples of record binding, mappers and explicit codecs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BindingExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private BindingExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Binds a nested public record with relaxed component names.
     *
     * @return bound server settings
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static Server bindRecord() {
        // @formatter:off
        // @start region="bindRecord"
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = localhost\nport = 25565\n"
                + "max_players = 100\n[server.tls]\nenabled = true\ncert = server.pem\n");
        final Server server = config.bind("server", Server.class);
        return server;
        // @end
        // @formatter:on
    }

    /**
     * Maps a section without reflective discovery.
     *
     * @return mapped TLS settings
     */
    @NotNull
    public static Tls bindMapper() {
        // @formatter:off
        // @start region="bindMapper"
        final XiniConfig config = Xini.parse("#xini 1\n[server.tls]\nenabled = true\ncert = server.pem\n");
        return config.section("server.tls").map(section ->
                new Tls(section.getBoolean("enabled"), section.getString("cert")));
        // @end
        // @formatter:on
    }

    /**
     * Registers a section codec for an application carrier type.
     *
     * @return decoded port range
     */
    @NotNull
    public static PortRange bindCodec() {
        // @formatter:off
        // @start region="bindCodec"
        final XiniCodec<PortRange> rangeCodec = XiniCodec.of(
                section -> new PortRange(section.getInt("first"), section.getInt("last")),
                (range, out) -> out.set("first", range.first()).set("last", range.last()));
        final BindOptions options = BindOptions.defaults().withCodec(PortRange.class, rangeCodec);
        final XiniConfig config = Xini.parse("#xini 1\n[server.range]\nfirst = 9000\nlast = 9002\n");
        final RangeServer server = config.section("server").bind(RangeServer.class, options);
        return server.range();
        // @end
        // @formatter:on
    }

    /**
     * Inspects a failed non-throwing bind through stable diagnostic codes.
     *
     * @return binding diagnostic identifiers
     */
    @NotNull
    public static List<String> bindTry() {
        // @formatter:off
        // @start region="bindTry"
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = localhost\n");
        final XiniResult<Server> result = config.section("server").tryBind(Server.class);
        return result.codes();
        // @end
        // @formatter:on
    }

    /**
     * Binds a server section that lacks the TLS sub-section and returns the refusal as data.
     *
     * @return the codes and the message of the first diagnostic
     */
    @NotNull
    public static List<Object> bindMissingKey() {
        // @formatter:off
        // @start region="bindMissingKey"
        final XiniConfig config = Xini.parse("""
                #xini 1
                [server]
                host = "localhost"
                port = 25565
                max_players = 100
                """);
        final XiniResult<Server> result = config.section("server").tryBind(Server.class);
        return List.of(result.codes(), result.diagnostics().getFirst().message(), result.render());
        // @end
        // @formatter:on
    }

    /**
     * Supplies a caller lookup for a package-private record.
     *
     * @return bound local port
     */
    public static int bindLookup() {
        // @formatter:off
        // @start region="bindLookup"
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\n");
        final LocalServer server = config.section("server")
                .bind(LocalServer.class, MethodHandles.lookup());
        return server.port();
        // @end
        // @formatter:on
    }

    /**
     * Reads a list of lists through a type token.
     *
     * @return the rows of the matrix
     * @since 0.2.0
     */
    @NotNull
    public static List<List<Integer>> readTypeToken() {
        // @formatter:off
        // @start region="readTypeToken"
        final XiniConfig config = Xini.parse("#xini 1\n[s]\nmatrix: List<List<int>> = [[1], [2, 3]]\n");
        final List<List<Integer>> matrix = config.get("s.matrix",
                new XiniTypeToken<List<List<Integer>>>() { });
        return matrix;
        // @end
        // @formatter:on
    }

    /**
     * Binds an enum spelled in kebab case with relaxed enum matching.
     *
     * @return the bound mode
     * @since 0.2.0
     */
    @NotNull
    public static Speed bindRelaxedEnums() {
        // @formatter:off
        // @start region="bindRelaxedEnums"
        final XiniConfig config = Xini.parse("#xini 1\n[game]\nmode = very-fast\n");
        final Game game = config.section("game")
                .bind(Game.class, BindOptions.defaults().relaxedEnums());
        return game.mode();
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="bindRelaxedEnumTypes"
    /**
     * Speed of a game, spelled in kebab case in the file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public enum Speed {
        /**
         * The fast speed, written {@code very-fast}.
         */
        VERY_FAST,
        /**
         * The slow speed.
         */
        SLOW
    }

    /**
     * Game settings with an enum component.
     *
     * @param mode the speed
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Game(@NotNull Speed mode) {
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="bindRecordTypes"
    /**
     * Nested TLS settings.
     *
     * @param enabled whether TLS is enabled
     * @param cert certificate path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Tls(boolean enabled, @NotNull String cert) {
    }

    /**
     * Public server settings.
     *
     * @param host host name
     * @param port listener port
     * @param maxPlayers player limit
     * @param tls TLS settings
     * @param motd optional message of the day
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Server(@NotNull String host, int port, int maxPlayers, @NotNull Tls tls,
                         @NotNull Optional<String> motd) {
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="bindCodecTypes"
    /**
     * Application port range decoded by a codec.
     *
     * @param first first port
     * @param last last port
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record PortRange(int first, int last) {
    }

    /**
     * Server shape whose range needs the codec.
     *
     * @param range decoded range
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RangeServer(@NotNull PortRange range) {
    }
    // @end
    // @formatter:on

    /**
     * Package-private lookup example record.
     *
     * @param port listener port
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record LocalServer(int port) {
    }
}
