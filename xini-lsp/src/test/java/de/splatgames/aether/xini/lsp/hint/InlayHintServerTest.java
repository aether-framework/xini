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
package de.splatgames.aether.xini.lsp.hint;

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
 * Verifies through the protocol that the server answers with hints for the visible lines and follows the settings of
 * the client.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class InlayHintServerTest {

    /**
     * Address of the document.
     */
    private static final String URI = "file:///workspace/app.xini";

    /**
     * The document, whose places the test counts in lines and columns.
     */
    private static final String TEXT = """
            #xini 1
            #scripts allow
            script {
                fn spawn(count: int, loud: bool) -> int { count }
                fn run() -> int { let n = spawn(3, true); n }
            }
            a = ${ spawn(4, false) }
            """;

    @Test
    @DisplayName("the server advertises hints, answers for the asked lines and follows a change of the settings")
    void answers() {
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20))) {
            assertThat(Json.write(client.initialize(ClientCapabilityPresets.vscodeLike())))
                    .contains("\"inlayHintProvider\":");
            client.open(URI, "xini", TEXT);

            assertThat(ask(client, 0, 7)).contains(
                    "{\"position\":{\"line\":4,\"character\":27},\"label\":\": int\",\"kind\":1}",
                    "{\"position\":{\"line\":4,\"character\":36},\"label\":\"count:\",\"kind\":2,"
                            + "\"paddingRight\":true}",
                    "{\"position\":{\"line\":6,\"character\":13},\"label\":\"count:\"");
            assertThat(ask(client, 6, 7)).contains("\"line\":6").doesNotContain("\"line\":4");

            client.notify("workspace/didChangeConfiguration", JsonObject.builder()
                    .put("settings", JsonObject.builder().put("xini", JsonObject.builder()
                            .put("inlayHints", JsonObject.builder().put("types", false).build()).build()).build())
                    .build());
            assertThat(ask(client, 0, 7)).contains("\"count:\"").doesNotContain("\": int\"");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Asks for the hints of some lines.
     *
     * @param client the client
     * @param from the first line, counted from zero
     * @param to the line behind the last one
     * @return the answer as JSON
     */
    @NotNull
    private static String ask(@NotNull final LspTestClient client, final int from, final int to) {
        return Json.write(client.request("textDocument/inlayHint", JsonObject.builder()
                .put("textDocument", JsonObject.builder().put("uri", URI).build())
                .put("range", JsonObject.builder()
                        .put("start", JsonObject.builder().put("line", from).put("character", 0).build())
                        .put("end", JsonObject.builder().put("line", to).put("character", 0).build()).build())
                .build()));
    }
}
