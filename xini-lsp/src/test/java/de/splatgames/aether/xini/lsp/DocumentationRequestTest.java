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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the request {@code xini/documentation} through the protocol.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class DocumentationRequestTest {

    /**
     * The method under test.
     */
    private static final String METHOD = "xini/documentation";

    /**
     * Address of the open document.
     */
    private static final String URI = "file:///w/shop.xini";

    @Test
    @DisplayName("a function answers with its place, coloured declaration, text, labelled facts and line")
    void function() {
        try (LspTestClient client = start("""
                #xini 1.1
                #scripts allow
                [prices]
                /// Adds the costs of delivery.
                ///
                /// @param total the sum of the order
                /// @return the sum with delivery
                fn shipping(total: int) -> int = total + 5
                """)) {
            assertThat(ask(client, URI, 7, 4)).isEqualTo("{\"range\":{\"start\":{\"line\":7,\"character\":3},"
                    + "\"end\":{\"line\":7,\"character\":11}},\"kind\":\"function\","
                    + "\"place\":{\"text\":\"shop.xini › [prices]\",\"target\":{\"uri\":\"" + URI + "\","
                    + "\"range\":{\"start\":{\"line\":2,\"character\":1},\"end\":{\"line\":2,\"character\":7}}}},"
                    + "\"signature\":{\"text\":\"fn shipping(total: int) -> int\",\"tokens\":["
                    + "{\"start\":0,\"end\":2,\"type\":\"keyword\"},"
                    + "{\"start\":3,\"end\":11,\"type\":\"function\",\"modifiers\":[\"declaration\"]},"
                    + "{\"start\":11,\"end\":12,\"type\":\"operator\"},"
                    + "{\"start\":12,\"end\":17,\"type\":\"parameter\"},"
                    + "{\"start\":17,\"end\":18,\"type\":\"operator\"},"
                    + "{\"start\":19,\"end\":22,\"type\":\"type\",\"modifiers\":[\"defaultLibrary\"],TARGET},"
                    + "{\"start\":22,\"end\":23,\"type\":\"operator\"},"
                    + "{\"start\":24,\"end\":26,\"type\":\"operator\"},"
                    + "{\"start\":27,\"end\":30,\"type\":\"type\",\"modifiers\":[\"defaultLibrary\"],TARGET}]},"
                    + "\"text\":\"Adds the costs of delivery.\",\"rows\":["
                    + "{\"label\":\"Params\",\"entries\":[{\"code\":\"total\",\"text\":\"the sum of the order\"}]},"
                    + "{\"label\":\"Returns\",\"entries\":[{\"text\":\"the sum with delivery\"}]}],"
                    + "\"foot\":{\"text\":\"shop.xini, line 8\",\"target\":{\"uri\":\"" + URI + "\","
                    + "\"range\":{\"start\":{\"line\":7,\"character\":3},\"end\":{\"line\":7,\"character\":11}}}}}");
        }
    }

    @Test
    @DisplayName("a type of the library answers with its version and without a file")
    void library() {
        try (LspTestClient client = start("#xini 1\nport: u16 = 80\n")) {
            assertThat(ask(client, URI, 1, 7)).contains("\"kind\":\"type\"", "\"since\":\"1.0\"",
                    "\"place\":{\"text\":\"xini:prelude › ").doesNotContain("\"foot\"");
        }
    }

    @Test
    @DisplayName("a value beside secret is answered in full")
    void secret() {
        try (LspTestClient client = start("#xini 1\nsecret pw = \"MARKERq7\"\n")) {
            assertThat(ask(client, URI, 1, 8)).contains("{\"label\":\"Value\",\"entries\":"
                    + "[{\"code\":\"\\\"MARKERq7\\\"\"}]}");
        }
    }

    @Test
    @DisplayName("a position without a name and an unknown document answer null")
    void nothing() {
        try (LspTestClient client = start("#xini 1\n\na = 1\n")) {
            assertThat(ask(client, URI, 1, 0)).isEqualTo("null");
            assertThat(ask(client, URI, 90, 90)).isEqualTo("null");
            for (final String address : List.of("file:///w/never.xini", "untitled:one")) {
                assertThat(ask(client, address, 0, 0)).as(address).isEqualTo("null");
            }
        }
    }

    /**
     * Starts a server with one open document.
     *
     * @param text the document
     * @return the initialized client
     */
    @NotNull
    private static LspTestClient start(@NotNull final String text) {
        final LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20));
        client.initialize(ClientCapabilityPresets.vscodeLike());
        client.open(URI, "xini", text);
        return client;
    }

    /**
     * Asks for the documentation at a position.
     *
     * @param client the client
     * @param uri the document
     * @param line zero-based line
     * @param character zero-based column
     * @return the answer as JSON, with {@code TARGET} for each target in the library
     */
    @NotNull
    private static String ask(@NotNull final LspTestClient client, @NotNull final String uri, final int line,
                              final int character) {
        final JsonValue answer = client.request(METHOD, LspTextDocumentPositionParams.CODEC.encode(
                new LspTextDocumentPositionParams(new LspTextDocumentIdentifier(uri),
                        new LspPosition(line, character))));
        return Json.write(answer).replaceAll("\"target\":\\{\"uri\":\"xini:[^}]*}[^}]*}}}", "TARGET");
    }
}
