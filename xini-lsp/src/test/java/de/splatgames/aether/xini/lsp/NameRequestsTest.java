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
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the requests {@code xini/uses} and {@code xini/renameFiles} through the protocol.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class NameRequestsTest {

    /**
     * A file that declares a function in its line 4.
     */
    private static final String STEPS = "#xini 1\n#module steps\n#scripts allow\n"
            + "script { pub fn stride() -> int = 1; }\n";

    /**
     * A file that uses the function.
     */
    private static final String WALKER = "#xini 1\n#include 'steps.xini'\n#scripts allow\n"
            + "a = ${ steps::stride() }\n";

    /**
     * The workspace.
     */
    @TempDir
    private Path folder;

    @Test
    @DisplayName("the uses are places in open and closed files with the declaration, and the answer is complete")
    void uses() throws IOException {
        try (LspTestClient client = this.start()) {
            assertThat(this.ask(client, "xini/uses", "steps.xini", 17, null)).isEqualTo("{\"places\":["
                    + "{\"uri\":\"W/steps.xini\",\"range\":{\"start\":{\"line\":3,\"character\":16},"
                    + "\"end\":{\"line\":3,\"character\":22}},\"inactive\":false},"
                    + "{\"uri\":\"W/walker.xini\",\"range\":{\"start\":{\"line\":3,\"character\":14},"
                    + "\"end\":{\"line\":3,\"character\":20}},\"inactive\":false}],"
                    + "\"complete\":true,\"reason\":null}");
            assertThat(this.ask(client, "xini/uses", "steps.xini", 0, null))
                    .isEqualTo("{\"places\":[],\"complete\":true,\"reason\":null}");
            assertThat(this.ask(client, "xini/uses", "missing.xini", 17, null)).isEqualTo("null");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the files of a rename are the open and the closed ones, and a refused rename has none")
    void renameFiles() throws IOException {
        try (LspTestClient client = this.start()) {
            assertThat(this.ask(client, "xini/renameFiles", "steps.xini", 17, "pace"))
                    .contains("\"W/steps.xini\"", "\"W/walker.xini\"");
            assertThat(this.ask(client, "xini/renameFiles", "steps.xini", 17, "not a name")).isEqualTo("null");
            assertThat(this.ask(client, "xini/renameFiles", "steps.xini", 0, "pace")).isEqualTo("null");
            assertThat(this.ask(client, "xini/renameFiles", "missing.xini", 17, "pace")).isEqualTo("null");
            assertThat(Files.readString(this.folder.resolve("walker.xini"))).isEqualTo(WALKER);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("both requests end when a closed file changed on the disk, and the next ones read it again")
    void changedOnDisk() throws IOException {
        try (LspTestClient client = this.start()) {
            assertThat(this.ask(client, "xini/uses", "steps.xini", 17, null))
                    .contains("W/walker.xini\",\"range\":{\"start\":{\"line\":3,");
            Files.writeString(this.folder.resolve("walker.xini"), WALKER.replace("a = ", "; one more line\na = "));
            assertThat(this.failure(client, "xini/uses", null)).isEqualTo(-32801);
            assertThat(this.ask(client, "xini/uses", "steps.xini", 17, null))
                    .contains("W/walker.xini\",\"range\":{\"start\":{\"line\":4,");

            assertThat(this.ask(client, "xini/renameFiles", "steps.xini", 17, "pace")).contains("W/walker.xini");
            Files.writeString(this.folder.resolve("walker.xini"), WALKER);
            assertThat(this.failure(client, "xini/renameFiles", "pace")).isEqualTo(-32801);
            assertThat(this.ask(client, "xini/renameFiles", "steps.xini", 17, "pace")).contains("W/walker.xini");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Asks about the function and returns the error.
     *
     * @param client the client
     * @param method the request
     * @param name the new name, or {@code null} for none
     * @return the code of the error
     */
    private int failure(@NotNull final LspTestClient client, @NotNull final String method,
                        @Nullable final String name) {
        return Objects.requireNonNull(client.requestRaw(method, this.params("steps.xini", 17, name)).error(), "error")
                .code();
    }

    /**
     * Asks about a place in the line 4 of a file.
     *
     * @param client the client
     * @param method the request
     * @param file name of the file
     * @param character character in the line, counted from 0
     * @param name the new name, or {@code null} for none
     * @return the answer as JSON with {@code W} for the workspace
     */
    @NotNull
    private String ask(@NotNull final LspTestClient client, @NotNull final String method, @NotNull final String file,
                       final int character, @Nullable final String name) {
        return Json.write(client.request(method, this.params(file, character, name))).replace(this.uri(""), "W/");
    }

    /**
     * Makes the parameters for a place in the line 4 of a file.
     *
     * @param file name of the file
     * @param character character in the line, counted from 0
     * @param name the new name, or {@code null} for none
     * @return the parameters
     */
    @NotNull
    private JsonObject params(@NotNull final String file, final int character, @Nullable final String name) {
        final JsonObject.Builder params = JsonObject.builder()
                .put("textDocument", JsonObject.builder().put("uri", this.uri(file)).build())
                .put("position", JsonObject.builder().put("line", 3).put("character", character).build());
        if (name != null) {
            params.put("newName", name);
        }
        return params.build();
    }

    /**
     * Writes both files and starts a server in which only the declaring one is open.
     *
     * @return the client
     * @throws IOException if a file cannot be written
     */
    @NotNull
    private LspTestClient start() throws IOException {
        Files.writeString(this.folder.resolve("steps.xini"), STEPS);
        Files.writeString(this.folder.resolve("walker.xini"), WALKER);
        final LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20));
        client.initialize(new LspInitializeParams(null, null, null, null, ClientCapabilityPresets.vscodeLike(), null,
                null, List.of(new LspWorkspaceFolder(ResourceId.file(this.folder).canonical(), "w"))));
        client.open(this.uri("steps.xini"), "xini", STEPS);
        return client;
    }

    /**
     * Returns the address of a file.
     *
     * @param name its path, empty for the folder with a slash at its end
     * @return the address
     */
    @NotNull
    private String uri(@NotNull final String name) {
        return ResourceId.file(this.folder).canonical() + '/' + name;
    }
}
