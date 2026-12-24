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
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the request that sends the diagnostics of a document again.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The request xini/publishAgain")
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class PublishAgainRequestTest {

    /**
     * Document that reads a key of {@link #INCLUDED}.
     */
    private static final String MAIN = "file:///w/main.xini";

    /**
     * Included document.
     */
    private static final String INCLUDED = "file:///w/part.xini";

    /**
     * Text of {@link #MAIN}.
     */
    private static final String TEXT = "#xini 1.1\n#scripts allow\n#include 'part.xini'\na = ${ self.port }\n";

    /**
     * Client of the server.
     */
    private LspTestClient client;

    /**
     * Opens both documents; the key that the first one reads is missing.
     */
    @BeforeEach
    void start() {
        this.client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30));
        this.client.initialize(ClientCapabilityPresets.vscodeLike());
        this.client.open(INCLUDED, "xini", "#xini 1.1\nother = 80\n");
        this.client.open(MAIN, "xini", TEXT);
        final LspPublishDiagnosticsParams first = this.client.awaitDiagnostics(MAIN);
        assertThat(first.version()).isEqualTo(1);
        assertThat(messages(first)).hasSize(1);
    }

    /**
     * Ends the server.
     */
    @AfterEach
    void stop() {
        this.client.close();
    }

    @Test
    @DisplayName("sends the list without a version, also after a change of an included file")
    void sendsWithoutAVersion() {
        assertThat(this.ask(MAIN)).isEqualTo("null");

        final LspPublishDiagnosticsParams again = this.client.awaitDiagnostics(MAIN);
        assertThat(again.version()).isNull();
        assertThat(messages(again)).hasSize(1);

        this.client.change(INCLUDED, List.of(new LspContentChange(null, "#xini 1.1\nport = 80\n")));
        final LspPublishDiagnosticsParams repaired = this.client.awaitDiagnostics(MAIN);
        assertThat(repaired.version()).isNull();
        assertThat(messages(repaired)).isEmpty();
    }

    @Test
    @DisplayName("names the version again after the next change of the document")
    void namesTheVersionAfterAChange() {
        this.ask(MAIN);
        assertThat(this.client.awaitDiagnostics(MAIN).version()).isNull();

        this.client.change(MAIN, List.of(new LspContentChange(null, TEXT + "b = ${ self.host }\n")));
        final LspPublishDiagnosticsParams changed = this.client.awaitDiagnostics(MAIN);
        assertThat(changed.version()).isEqualTo(2);
        assertThat(messages(changed)).hasSize(2);
    }

    @Test
    @DisplayName("lets a quick fix name no version, until the document changes")
    void fixesWithoutAVersion() {
        final String mistake = "#xini 1.1\n#scripts allow\nslots = 1\na = ${ self.slost }\n";
        this.client.change(MAIN, List.of(new LspContentChange(null, mistake)));
        assertThat(this.fix()).contains("\"version\":2");

        this.ask(MAIN);
        assertThat(this.fix()).contains("\"newText\":\"slots\"").contains("\"version\":null");

        this.client.change(MAIN, List.of(new LspContentChange(null, mistake + "b = 1\n")));
        assertThat(this.fix()).contains("\"version\":3");
    }

    @Test
    @DisplayName("answers null for a document that is not open and for the library")
    void answersUnknownDocuments() {
        assertThat(this.ask("file:///w/other.xini")).isEqualTo("null");
        assertThat(this.ask("xini:prelude/collections/list")).isEqualTo("null");
    }

    /**
     * Sends the request.
     *
     * @param uri address of the document
     * @return the answer as JSON
     */
    @NotNull
    private String ask(@NotNull final String uri) {
        final JsonValue params = Json.parse("{\"textDocument\": {\"uri\": \"" + uri + "\"}}");
        return Json.write(this.client.request("xini/publishAgain", params));
    }

    /**
     * Asks for the quick fixes of the misspelled key in the fourth line of {@link #MAIN}.
     *
     * @return the answer as JSON
     */
    @NotNull
    private String fix() {
        final String place = "{\"line\": 3, \"character\": 13}";
        final JsonValue params = Json.parse("{\"textDocument\": {\"uri\": \"" + MAIN + "\"}, \"range\": {\"start\": "
                + place + ", \"end\": " + place + "}, \"context\": {\"diagnostics\": [], \"only\": [\"quickfix\"]}}");
        return Json.write(this.client.request("textDocument/codeAction", params));
    }

    /**
     * Returns the messages of a list.
     *
     * @param list the list
     * @return the messages
     */
    @NotNull
    private static List<String> messages(@NotNull final LspPublishDiagnosticsParams list) {
        return list.diagnostics().stream().map(LspDiagnostic::message).toList();
    }
}
