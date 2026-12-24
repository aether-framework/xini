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
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the request {@code xini/format} through the protocol, with texts that are no documents of the server.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class FormatRequestTest {

    /**
     * A script with wrong indents in every line.
     */
    private static final String SCRIPT = "#xini 1.1\n#scripts allow\nscript {\nfn a() -> int {\n1\n}\n"
            + "          fn b() -> int {\n   2\n }\n}\n";

    @Test
    @DisplayName("a text is formatted with the indentation of the editor and without a reason")
    void whole() {
        try (LspTestClient client = start()) {
            assertThat(format(client, SCRIPT, 4, true)).isEqualTo(answer("#xini 1.1\n#scripts allow\nscript {\n"
                    + "    fn a() -> int {\n        1\n    }\n    fn b() -> int {\n        2\n    }\n}\n"));
            assertThat(format(client, SCRIPT, 2, true)).isEqualTo(answer("#xini 1.1\n#scripts allow\nscript {\n"
                    + "  fn a() -> int {\n    1\n  }\n  fn b() -> int {\n    2\n  }\n}\n"));
            assertThat(format(client, SCRIPT, 4, false)).isEqualTo(answer("#xini 1.1\n#scripts allow\nscript {\n"
                    + "\tfn a() -> int {\n\t\t1\n\t}\n\tfn b() -> int {\n\t\t2\n\t}\n}\n"));
            assertThat(format(client, "#xini 1\nk = 1\n", 4, true)).isEqualTo("{}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("only the selected lines are formatted, and a line that becomes several is taken over whole")
    void selection() {
        try (LspTestClient client = start()) {
            assertThat(format(client, SCRIPT, 4, true, 4, 4)).isEqualTo(answer("#xini 1.1\n#scripts allow\n"
                    + "script {\nfn a() -> int {\n        1\n}\n          fn b() -> int {\n   2\n }\n}\n"));
            assertThat(format(client, SCRIPT, 4, true, 3, 3, 7, 8)).isEqualTo(answer("#xini 1.1\n#scripts allow\n"
                    + "script {\n    fn a() -> int {\n1\n}\n          fn b() -> int {\n        2\n    }\n}\n"));
            assertThat(format(client, SCRIPT, 4, true, 0, 2)).isEqualTo("{}");
            assertThat(format(client, SCRIPT + "port   =   1\n", 4, true, 6, 7)).isEqualTo(answer("#xini 1.1\n"
                    + "#scripts allow\nscript {\nfn a() -> int {\n1\n}\n    fn b() -> int {\n        2\n }\n}\n"
                    + "port   =   1\n"));
            assertThat(format(client, "#xini 1\na   =   1\n\n\n\n\nb   =   2\nc   =   3\n", 4, true, 6, 6))
                    .isEqualTo(answer("#xini 1\na   =   1\n\n\n\n\nb = 2\nc   =   3\n"));
            assertThat(format(client, "#xini 1\na   =   1\nk=[1,\n2]\n", 4, true, 3, 3))
                    .isEqualTo(answer("#xini 1\na   =   1\nk=[1,\n    2\n]\n"));
            assertThat(format(client, "#xini 1\na   =   1\nk=[1,\n2]\n", 4, true, 2, 2))
                    .isEqualTo(answer("#xini 1\na   =   1\nk = [\n    1,\n2]\n"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a syntax error is named with its line, and only when it keeps a selected line as it is")
    void syntaxError() {
        final String text = "#xini 1\n[a]\nx   =   1\n[b]\ny   =   [1\n[c]\nz   =   3\n";
        try (LspTestClient client = start()) {
            assertThat(format(client, "#xini 1\nk   =   [1 2\nz   =   3\n", 4, true))
                    .isEqualTo("{\"reason\":\"line 2 has a syntax error\"}");
            assertThat(format(client, text, 4, true, 2, 2))
                    .startsWith("{\"text\":\"#xini 1\\n[a]\\nx = 1\\n[b]\\ny   =   [1\\n")
                    .doesNotContain("reason");
            assertThat(format(client, text, 4, true))
                    .startsWith("{\"text\":\"#xini 1\\n[a]\\nx = 1\\n")
                    .contains("\"reason\":\"line ");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a plain INI file and a text of the library say why they keep their layout")
    void kept() {
        try (LspTestClient client = start()) {
            assertThat(Json.write(client.request("xini/format", params("file:///elsewhere/closed.ini",
                    "a   =   1\n", 4, true).build()))).isEqualTo(
                    "{\"reason\":\"a file without a '#xini' line is plain INI and keeps its layout\"}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Starts a server without open documents.
     *
     * @return the client
     */
    @NotNull
    private static LspTestClient start() {
        final LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20));
        client.initialize(ClientCapabilityPresets.vscodeLike());
        return client;
    }

    /**
     * Returns the answer with a new text.
     *
     * @param text the new text
     * @return the answer as JSON
     */
    @NotNull
    private static String answer(@NotNull final String text) {
        return "{\"text\":\"" + text.replace("\n", "\\n").replace("\t", "\\t") + "\"}";
    }

    /**
     * Formats a text.
     *
     * @param client the client
     * @param text the text
     * @param tabSize width of a level
     * @param spaces whether blanks indent
     * @param lines first and last line of each selected part, counted from 0; none for the whole text
     * @return the answer as JSON
     */
    @NotNull
    private static String format(@NotNull final LspTestClient client, @NotNull final String text, final int tabSize,
                                 final boolean spaces, final int... lines) {
        final JsonObject.Builder params = params("file:///elsewhere/closed.xini", text, tabSize, spaces);
        if (lines.length > 0) {
            final List<JsonObject> ranges = new ArrayList<>();
            for (int index = 0; index < lines.length; index += 2) {
                ranges.add(JsonObject.builder().put("start", position(lines[index], 0))
                        .put("end", position(lines[index + 1], 1)).build());
            }
            params.put("ranges", JsonArray.of(ranges));
        }
        return Json.write(client.request("xini/format", params.build()));
    }

    /**
     * Returns the parameters for a whole text.
     *
     * @param uri place of the text
     * @param text the text
     * @param tabSize width of a level
     * @param spaces whether blanks indent
     * @return the parameters, to be completed
     */
    @NotNull
    private static JsonObject.Builder params(@NotNull final String uri, @NotNull final String text,
                                             final int tabSize, final boolean spaces) {
        return JsonObject.builder()
                .put("textDocument", JsonObject.builder().put("uri", uri).build())
                .put("text", text)
                .put("options", JsonObject.builder().put("tabSize", tabSize).put("insertSpaces", spaces).build());
    }

    /**
     * Returns a position.
     *
     * @param line line, counted from 0
     * @param character character, counted from 0
     * @return the position as JSON
     */
    @NotNull
    private static JsonObject position(final int line, final int character) {
        return JsonObject.builder().put("line", line).put("character", character).build();
    }
}
