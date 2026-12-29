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
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies how the frames of constructs are written for clients of different abilities.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class ClientFramesTest {

    /**
     * Address of the document.
     */
    private static final String URI = "file:///w/a.xini";

    /**
     * A document with the caret at the end of its fourth line.
     */
    private static final String TEXT = "#xini 1\n#scripts allow\nscript {\n    fn f() {\n        \n    }\n}\n";

    /**
     * A client that completes snippets and keeps white space as the server sends it.
     */
    @Test
    void keepsWhitespace() {
        assertThat(completion(ClientCapabilityPresets.vscodeLike()))
                .contains("if ${0} {\\n            \\n        \\\\}");
    }

    /**
     * A client that keeps white space in every insertion, as IntelliJ IDEA does since 2026.3.
     */
    @Test
    void keepsWhitespaceAlways() {
        assertThat(completion(capabilities("""
                {"textDocument":{"completion":{"insertTextMode":1,"completionItem":{"snippetSupport":true}}}}""")))
                .contains("if ${0} {\\n            \\n        \\\\}");
    }

    /**
     * A client that adjusts the further lines of every insertion itself, and says so.
     */
    @Test
    void adjustsIndentationAlways() {
        assertThat(completion(capabilities("""
                {"textDocument":{"completion":{"insertTextMode":2,"completionItem":{"snippetSupport":true}}}}""")))
                .contains("if ${0} {\\n    \\n\\\\}");
    }

    /**
     * A client that completes snippets and indents further lines itself.
     */
    @Test
    void indentsItself() {
        assertThat(completion(capabilities("""
                {"textDocument":{"completion":{"completionItem":{"snippetSupport":true}}}}""")))
                .contains("if ${0} {\\n    \\n\\\\}");
    }

    /**
     * A file whose lines end with a carriage return alone is indented like any other.
     */
    @Test
    void readsBareCarriageReturns() {
        assertThat(completion(capabilities("""
                {"textDocument":{"completion":{"completionItem":{"snippetSupport":true}}}}"""),
                TEXT.replace('\n', '\r')))
                .contains("if ${0} {\\r    \\r\\\\}");
        assertThat(completion(ClientCapabilityPresets.vscodeLike(), TEXT.replace('\n', '\r')))
                .contains("if ${0} {\\r            \\r        \\\\}");
    }

    /**
     * A client without snippets cannot place the caret, so it gets the words only.
     */
    @Test
    void noSnippets() {
        assertThat(completion(ClientCapabilityPresets.minimal())).contains("\"if\"").doesNotContain("if … { }");
    }

    /**
     * Reads the capabilities of a client.
     *
     * @param json the capabilities
     * @return the object
     */
    @NotNull
    private static JsonObject capabilities(@NotNull final String json) {
        return (JsonObject) Json.parse(json);
    }

    /**
     * Completes at the caret of the usual document.
     *
     * @param client the abilities of the client
     * @return the answer as JSON
     */
    @NotNull
    private static String completion(@NotNull final JsonObject client) {
        return completion(client, TEXT);
    }

    /**
     * Completes at the caret of a document.
     *
     * @param client the abilities of the client
     * @param text the text of the document
     * @return the answer as JSON
     */
    @NotNull
    private static String completion(@NotNull final JsonObject client, @NotNull final String text) {
        try (LspTestClient server = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20))) {
            server.initialize(client);
            server.open(URI, "xini", text);
            final JsonValue answer = server.request("textDocument/completion", Json.parse(
                    "{\"textDocument\":{\"uri\":\"" + URI + "\"},\"position\":{\"line\":4,\"character\":8}}"));
            return Json.write(answer);
        }
    }
}
