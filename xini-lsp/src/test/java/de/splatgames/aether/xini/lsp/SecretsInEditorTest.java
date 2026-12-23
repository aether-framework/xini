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
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests through the protocol that the server answers beside a {@code secret} key like beside any other key, and that
 * its log holds no value.
 *
 * <p>Answers are compared in their JSON form, whose lines and columns count from zero.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class SecretsInEditorTest {

    /**
     * The value of the secret key.
     */
    private static final String VALUE = "hunter2abc";

    /**
     * The address of the document.
     */
    private static final String URI = "file:///w/a.xini";

    /**
     * A file with a key that reads a symbol; the modifiers of the key stand in place of {@code %s}.
     */
    private static final String FILE = """
            #xini 1
            #define TOKEN "%s"
            [db]
            %%s password = ${TOKEN}
            port: int = 5432
            """.formatted(VALUE);

    @ParameterizedTest
    @DisplayName("hover shows the value beside secret, a misspelled secret and a syntax error")
    @ValueSource(strings = {"secret", "secrte", "secret password " + VALUE + "\nsecret"})
    void hover(@NotNull final String modifier) {
        final String text = FILE.formatted(modifier);
        try (LspTestClient client = start(text)) {
            assertThat(ask(client, "hover", text, "TOKEN}")).contains("symbol TOKEN", VALUE, "a.xini, line 2");
            assertThat(ask(client, "hover", text, "port")).contains("key db.port: int", "5432");
        }
    }

    @Test
    @DisplayName("hover on a secret key shows its value and its type")
    void hoverOfTheKey() {
        final String text = "#xini 1\nsecret password = \"" + VALUE + "\"\n";
        try (LspTestClient client = start(text)) {
            assertThat(ask(client, "hover", text, "password")).contains("key password", VALUE, "modifiers: secret");
        }
    }

    @ParameterizedTest
    @DisplayName("definition, references and highlights answer beside secret, a misspelled secret and a syntax error")
    @ValueSource(strings = {"secret", "secrte", "secret password " + VALUE + "\nsecret"})
    void navigation(@NotNull final String modifier) {
        final String text = "#xini 1\n#scripts allow\n[db]\nport: int = 5432\nnext = ${ self.port + 1 }\n" + modifier
                + " password = \"" + VALUE + "\"\n";
        final String definition = "\"start\":{\"line\":3,\"character\":0}";
        try (LspTestClient client = start(text)) {
            assertThat(ask(client, "definition", text, "port +")).contains(definition);
            assertThat(ask(client, "references", text, "port +")).contains(definition,
                    "\"start\":{\"line\":4,\"character\":10}");
            assertThat(ask(client, "documentHighlight", text, "port +")).contains(definition,
                    "\"start\":{\"line\":4,\"character\":15}");
        }
    }

    @ParameterizedTest
    @DisplayName("the outline and the overrides answer in a file with a secret, a misspelled secret and a syntax error")
    @ValueSource(strings = {"secret", "secrte", "secret broken " + VALUE + "\nsecret"})
    void structure(@NotNull final String modifier) {
        final String text = "#xini 1\n#include 'base.xini'\n" + modifier + " override password = 2\n"
                + "override port = 2\n";
        try (LspTestClient client = start(text)) {
            client.open("file:///w/base.xini", "xini", "#xini 1\nsecret password = 1\nport = 1\n");
            assertThat(ask(client, "documentSymbol", text, "port")).contains("\"name\":\"port\"");
            assertThat(Json.write(client.request("xini/keyOverrides",
                    Json.parse("{\"textDocument\":{\"uri\":\"" + URI + "\"}}"))))
                    .contains("\"name\":\"port\"", "file:///w/base.xini");
        }
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("diagnostics carry the same messages and helps with and without secret")
    @ValueSource(strings = {
            "[db]\n§slots = 4\nv = ${ slots * 4 }\n",
            "[db]\n§slots: int = 4\nmut fn set(x: int) { slots = x; }\n",
            "[db]\n§fn twice(n: int) -> int = n * 2\nv = ${ twice(4) }\n",
            "§top = 4\n[db]\nv = ${ top * 4 }\n",
            "§[db]\nslots = 4\n[s]\nv = ${ db.slots + nope }\n",
            "[db]\n§slots = 4\nv = ${ self.slost }\n",
            "[db]\n§v: int = ${ null }\n",
            "[db]\n§size: int = \"many\"\n",
            "[db]\n§sizes: List<int> = [1, \"two\"]\n",
            "[db]\n§wait: duration = 5parsec\n",
            "[db]\n§small: u8 = 300\n",
            "[db]\n§letter: char = \"ab\"\n",
            "enum Color { red, green }\n[db]\n§c: Color = rde\n",
            "[db]\n§slots = 4\nslots = 5\n",
            "[db]\n§slots = 4\nsize: int = ${ slots }\n",
            "#define TOKEN \"many\"\n[db]\n§a = ${TOKEN}\nb: int = ${TOKEN}\n",
            "[db]\n§name = \"x\"\nlist: List<int> = [${ self.name }]\n"})
    void diagnostics(@NotNull final String file) {
        final String text = "#xini 1\n#scripts allow\n" + file;

        assertThat(messages(text.replace("§", "secret "))).isNotEmpty().containsExactlyInAnyOrderElementsOf(
                messages(text.replace("§", "")));
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("quick fixes are the same with and without secret")
    @ValueSource(strings = {
            "§a = ${ let n = 1; n = 2; n }\n",
            "§a = ${ let n = 1; 2 }\n",
            "slots = 1\n§a = ${ self.slost }\n",
            "script { fn text(s: string) -> string = s; }\nn = 1\n§a = ${ text(self.n) }\n",
            "§dir = \"C:\\data\"\n"})
    void fixes(@NotNull final String file) {
        final String text = "#xini 1\n#scripts allow\n" + file;
        final List<String> open = titles(text.replace("§", ""));

        assertThat(open).isNotEmpty();
        assertThat(titles(text.replace("§", "secret "))).isEqualTo(open);
    }

    @Test
    @DisplayName("each unknown modifier is asked about and has its change, beside a secret and another syntax error")
    void unknownModifiers() {
        final String text = "#xini 1\nsecret a = 1\nsecrte b = 2\nread-olny c = 3\nd: [int] = [1\n";

        assertThat(messages(text))
                .anySatisfy(message -> assertThat(message).contains("secrte", "did you mean `secret`?"))
                .anySatisfy(message -> assertThat(message).contains("read-olny", "did you mean `read-only`?"));
        try (LspTestClient client = start(text)) {
            assertThat(Json.write(actions(client, text))).contains("\"newText\":\"secret\"",
                    "\"newText\":\"read-only\"");
        }
    }

    /**
     * Opens a document and returns the titles of its quick fixes.
     *
     * @param text the text of the document
     * @return the titles
     */
    @NotNull
    private static List<String> titles(@NotNull final String text) {
        try (LspTestClient client = start(text)) {
            return actions(client, text) instanceof final JsonArray array ? array.elements().stream()
                    .map(LspCodeAction.CODEC::decode).map(LspCodeAction::title).toList() : List.of();
        }
    }

    /**
     * Asks for the code actions of the whole document.
     *
     * @param client the client
     * @param text the text of the document
     * @return the answer as JSON
     */
    @NotNull
    private static JsonValue actions(@NotNull final LspTestClient client, @NotNull final String text) {
        return client.request("textDocument/codeAction", Json.parse("{\"textDocument\":{\"uri\":\"" + URI
                + "\"},\"range\":{\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":"
                + text.lines().count() + ",\"character\":0}},\"context\":{\"diagnostics\":[]}}"));
    }

    /**
     * Opens a document and returns the messages of its diagnostics.
     *
     * @param text the text of the document
     * @return the published messages with their helps, one for each diagnostic
     */
    @NotNull
    private static List<String> messages(@NotNull final String text) {
        try (LspTestClient client = start(text)) {
            return client.awaitDiagnostics(URI).diagnostics().stream().map(LspDiagnostic::message).toList();
        }
    }

    @Test
    @DisplayName("the log of the server holds no value of a secret")
    void log() {
        final PrintStream before = System.err;
        final ByteArrayOutputStream errors = new ByteArrayOutputStream();
        System.setErr(new PrintStream(errors, true, StandardCharsets.UTF_8));
        try {
            for (final String modifier : List.of("secret", "secrte", "secret password " + VALUE + "\nsecret")) {
                final String text = FILE.formatted(modifier);
                try (LspTestClient client = start(text)) {
                    for (final String feature : List.of("hover", "definition", "references", "documentHighlight",
                            "documentSymbol", "foldingRange")) {
                        ask(client, feature, text, "TOKEN}");
                    }
                    actions(client, text);
                    client.requestRaw("textDocument/hover", Json.parse("{\"textDocument\":\"" + VALUE + "\"}"));
                    client.notify("textDocument/didClose", Json.parse("{\"textDocument\":3}"));
                    ask(client, "hover", text, "port");
                    final List<String> log = client.notifications().stream()
                            .filter(sent -> !sent.method().equals("textDocument/publishDiagnostics"))
                            .map(Object::toString).toList();
                    assertThat(log).anyMatch(line -> line.contains("didClose"));
                    assertThat(log).noneMatch(line -> line.contains(VALUE));
                }
            }
        } finally {
            System.setErr(before);
        }
        assertThat(errors.toString(StandardCharsets.UTF_8)).doesNotContain(VALUE);
    }

    /**
     * Starts a server with one open document.
     *
     * @param text the text of the document
     * @return the client of the server
     */
    @NotNull
    private static LspTestClient start(@NotNull final String text) {
        final LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20));
        client.initialize(ClientCapabilityPresets.vscodeLike());
        client.open(URI, "xini", text);
        return client;
    }

    /**
     * Asks for one feature at a place of the document.
     *
     * @param client the client
     * @param feature the name of the request behind {@code textDocument/}
     * @param text the text of the document
     * @param place the text at whose first occurrence the request points
     * @return the answer as JSON
     */
    @NotNull
    private static String ask(@NotNull final LspTestClient client, @NotNull final String feature,
                              @NotNull final String text, @NotNull final String place) {
        final int offset = text.indexOf(place);
        final int start = text.lastIndexOf('\n', offset) + 1;
        final long line = text.substring(0, start).lines().count();
        return Json.write(client.request("textDocument/" + feature, Json.parse("{\"textDocument\":{\"uri\":\"" + URI
                + "\"},\"position\":{\"line\":" + line + ",\"character\":" + (offset - start)
                + "},\"context\":{\"includeDeclaration\":true}}")));
    }
}
