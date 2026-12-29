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
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
                    + "\"place\":{\"text\":\"[prices]\",\"target\":{\"uri\":\"" + URI + "\","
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
    @DisplayName("a function of a script lies in its script block, and a key outside of sections only in its file")
    void places() {
        try (LspTestClient client = start("""
                #xini 1.1
                #scripts allow
                total: int = 2

                // About the script.
                script {
                    /// Adds one.
                    fn more(a: int) -> int { a + 1 }
                }
                """)) {
            assertThat(ask(client, URI, 7, 8)).contains("\"place\":{\"text\":\"script\",\"target\":{\"uri\":\""
                    + URI + "\",\"range\":{\"start\":{\"line\":5,\"character\":0},"
                    + "\"end\":{\"line\":5,\"character\":6}}}}", "\"foot\":{\"text\":\"shop.xini, line 8\"");
            assertThat(ask(client, URI, 2, 1)).doesNotContain("\"place\"")
                    .contains("\"foot\":{\"text\":\"shop.xini, line 3\"");
        }
    }

    @Test
    @DisplayName("the name of a built-in type has the colour of a built-in type where it is declared too")
    void ownNameOfType() {
        try (LspTestClient client = start("#xini 1\nport: u16 = 80\n")) {
            assertThat(ask(client, URI, 1, 7)).containsPattern("\"text\":\"[^\"]*type u16[^\"]*\",\"tokens\":\\[.*"
                    + "\"type\":\"type\",\"modifiers\":\\[\"defaultLibrary\"]");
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
    @DisplayName("beside an include, a library type and a documented section answer at once")
    void libraryTypeAndSection(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("base.xini"), "#xini 1.1\n[server]\nport: int = 80\n");
        final String shop = """
                #xini 1.1
                #include 'base.xini'

                /// Prices and what is added to them.
                [prices]
                limit: int = 250
                """;
        final Path file = Files.writeString(directory.resolve("shop.xini"), shop);
        final String uri = file.toUri().toString();
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(uri, "xini", shop);

            assertThat(ask(client, uri, 5, 8)).contains("\"place\":{\"text\":\"xini:prelude › ", "\"since\":");
            assertThat(ask(client, uri, 4, 2)).contains("\"kind\":\"section\"",
                    "\"text\":\"Prices and what is added to them.\"");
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
    @DisplayName("a plain value is described without a link to its declaration, so that nothing leads away from it")
    void valueHasNoTarget() {
        try (LspTestClient client = start("#xini 1.1\nnumber = 1717\ntext: string = \"hi\"\n")) {
            assertThat(ask(client, URI, 1, 10)).contains("\"foot\":{\"text\":\"shop.xini, line 2\"}");
            assertThat(ask(client, URI, 2, 17)).contains("\"foot\":{\"text\":\"shop.xini, line 3\"}");
            assertThat(ask(client, URI, 1, 1)).contains("\"foot\":{\"text\":\"shop.xini, line 2\",\"target\":");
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
