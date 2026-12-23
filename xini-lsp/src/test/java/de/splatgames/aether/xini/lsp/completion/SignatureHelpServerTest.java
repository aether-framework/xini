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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.xini.lsp.XiniServer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies through the protocol that the server shows the signature around the caret while a line is typed.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class SignatureHelpServerTest {

    /**
     * Address of the document.
     */
    private static final String URI = "file:///workspace/app.xini";

    /**
     * The document, whose carets the test counts in lines and columns.
     */
    private static final String TEXT = """
            #xini 1.1
            #scripts allow
            script {
                /// Adds two numbers.
                /// @param a the first number
                fn add(a: int, b: int) -> int { a + b }
            }
            [tax]
            fn fee(amount: int) -> int { amount }
            [main]
            a = ${ add( }
            b = ${ add(1, }
            c = ${ add(1, 2, 3) }
            d = ${ add(max(1, 2), 3) }
            e = ${ root.tax.fee(1) }
            f = ${ [1].contains(1) }
            g = ${ add("a, b", 1) }
            """;

    @Test
    @DisplayName("the server advertises signature help and answers at nine carets")
    void answers() {
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20))) {
            assertThat(Json.write(client.initialize(ClientCapabilityPresets.vscodeLike())))
                    .contains("\"signatureHelpProvider\":{\"triggerCharacters\":[\"(\",\",\"],"
                            + "\"retriggerCharacters\":[\")\"]}");
            client.open(URI, "xini", TEXT);

            assertThat(ask(client, 10, 11)).contains("\"label\":\"fn add(a: int, b: int) -> int\"",
                    "\"activeParameter\":0", "Adds two numbers.", "the first number");
            assertThat(ask(client, 11, 13)).contains("\"label\":\"fn add(a: int, b: int) -> int\"",
                    "\"activeParameter\":1");
            assertThat(ask(client, 12, 18)).contains("\"label\":\"fn add(a: int, b: int) -> int\"")
                    .doesNotContain("\"activeParameter\":0", "\"activeParameter\":1");
            assertThat(ask(client, 13, 18)).contains("\"label\":\"fn max(a: int, b: int) -> int\"",
                    "\"activeParameter\":1");
            assertThat(ask(client, 13, 22)).contains("\"label\":\"fn add(a: int, b: int) -> int\"",
                    "\"activeParameter\":1");
            assertThat(ask(client, 13, 25)).isEqualTo("null");
            assertThat(ask(client, 14, 20)).contains("\"label\":\"fn fee(amount: int) -> int\"",
                    "\"activeParameter\":0");
            assertThat(ask(client, 15, 20)).contains("\"label\":\"fn contains(self, x: int) -> boolean\"",
                    "\"activeParameter\":0");
            assertThat(ask(client, 16, 15)).contains("\"label\":\"fn add(a: int, b: int) -> int\"",
                    "\"activeParameter\":0");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Asks for the signature at a caret.
     *
     * @param client the client
     * @param line zero-based line
     * @param character zero-based column
     * @return the answer as JSON
     */
    @NotNull
    private static String ask(@NotNull final LspTestClient client, final int line, final int character) {
        return Json.write(client.request("textDocument/signatureHelp", JsonObject.builder()
                .put("textDocument", JsonObject.builder().put("uri", URI).build())
                .put("position", JsonObject.builder().put("line", line).put("character", character).build())
                .build()));
    }
}
