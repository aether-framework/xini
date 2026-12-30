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
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.lsp.XiniServer;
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
 * Verifies through the protocol that the server offers the files and folders of an include.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class IncludePathServerTest {

    /**
     * Holds the workspace {@code w} and a file beside it.
     */
    @TempDir
    private Path temp;

    @Test
    @DisplayName("the server lists the workspace, its folders and unsaved documents, and nothing beside it")
    void answers() throws IOException {
        Files.createDirectories(this.temp.resolve("w/conf/more"));
        Files.writeString(this.temp.resolve("w/a.xini"), "#xini 1\n");
        Files.writeString(this.temp.resolve("w/b.xini"), "#xini 1\n");
        Files.writeString(this.temp.resolve("w/conf/db.ini"), "x = 1\n");
        Files.writeString(this.temp.resolve("secret.xini"), "#xini 1\n");
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20))) {
            client.initialize(new LspInitializeParams(null, null, null, null, ClientCapabilityPresets.vscodeLike(),
                    null, null, List.of(new LspWorkspaceFolder(this.uri("w"), "w"))));
            client.open(this.uri("w/new.xini"), "xini", "#xini 1\n");
            client.open(this.uri("w/a.xini"), "xini", """
                    #xini 1
                    #include ''
                    #include 'conf/'
                    #include '../'
                    #include '/'
                    """);

            assertThat(this.ask(client, 1, 10)).contains("\"label\":\"conf/\"", "\"label\":\"b.xini\"",
                    "\"label\":\"new.xini\"").doesNotContain("a.xini", "secret");
            assertThat(this.ask(client, 2, 15)).contains("\"label\":\"more/\"", "\"label\":\"db.ini\"");
            assertThat(this.ask(client, 3, 13)).isEqualTo("{\"isIncomplete\":false,\"items\":[]}");
            assertThat(this.ask(client, 4, 11)).isEqualTo("{\"isIncomplete\":false,\"items\":[]}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Asks for the completion in {@code w/a.xini}.
     *
     * @param client the client
     * @param line zero-based line
     * @param character zero-based column
     * @return the answer as JSON
     */
    @NotNull
    private String ask(@NotNull final LspTestClient client, final int line, final int character) {
        return Json.write(client.request("textDocument/completion", JsonObject.builder()
                .put("textDocument", JsonObject.builder().put("uri", this.uri("w/a.xini")).build())
                .put("position", JsonObject.builder().put("line", line).put("character", character).build())
                .build()));
    }

    /**
     * Returns the address of a path below the temporary folder.
     *
     * @param name the path
     * @return its canonical address
     */
    @NotNull
    private String uri(@NotNull final String name) {
        return ResourceId.file(this.temp.resolve(name)).canonical();
    }
}
