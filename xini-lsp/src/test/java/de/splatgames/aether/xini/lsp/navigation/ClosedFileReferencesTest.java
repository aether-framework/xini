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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies through the protocol that references are found in files that no editor has open, and that a search that
 * could not read every file still answers with what it found.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class ClosedFileReferencesTest {

    /**
     * The file that declares the function.
     */
    private static final String STEPS = "#xini 1\n#module steps\n#scripts allow\n"
            + "script { pub fn stride() -> int = 1; }\n";

    /**
     * A file that uses the function in its lines 4 and 5.
     */
    private static final String WALKER = "#xini 1\n#include 'steps.xini'\n#scripts allow\n"
            + "script { use steps::stride; }\na = ${ stride() }\n";

    /**
     * The workspace.
     */
    @TempDir
    private Path folder;

    @Test
    @DisplayName("uses in files that were never open are found, also behind a second include")
    void findsUsesInClosedFiles() throws IOException {
        this.write("steps.xini", STEPS);
        this.write("walker.xini", WALKER);
        this.write("conf/top.xini", "#xini 1\n#include '../walker.xini'\n#scripts allow\nb = ${ steps::stride() }\n");
        this.write("other.xini", "#xini 1\n#scripts allow\nscript { fn stride() -> int = 2; }\nc = ${ stride() }\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("steps.xini"), "xini", STEPS);

            assertThat(this.found(this.ask(client)))
                    .containsExactlyInAnyOrder("walker.xini 4", "walker.xini 5", "conf/top.xini 4");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a file keeps its uses when it is closed, and a change on disk counts")
    void keepsUsesAfterClosing() throws IOException {
        this.write("steps.xini", STEPS);
        this.write("walker.xini", WALKER);
        try (LspTestClient client = this.start()) {
            client.open(this.uri("steps.xini"), "xini", STEPS);
            client.open(this.uri("walker.xini"), "xini", WALKER);
            assertThat(this.found(this.ask(client))).containsExactlyInAnyOrder("walker.xini 4", "walker.xini 5");

            client.close(this.uri("walker.xini"));
            assertThat(this.found(this.ask(client))).containsExactlyInAnyOrder("walker.xini 4", "walker.xini 5");

            this.write("later.xini", WALKER.replace("a = ", "\nlater = "));
            assertThat(this.found(this.ask(client))).containsExactlyInAnyOrder("walker.xini 4", "walker.xini 5",
                    "later.xini 4", "later.xini 6");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a search that cannot read every file answers with what it found, and only then tells the user why")
    void answersWithoutAWholeSearch() throws IOException {
        this.write("steps.xini", STEPS);
        try (LspTestClient client = this.start()) {
            client.open(this.uri("steps.xini"), "xini", STEPS);
            assertThat(this.found(this.ask(client))).isEmpty();

            for (int index = 0; index <= XiniReferences.MAX_ROOTS; index++) {
                this.write("r" + index + ".xini", "#xini 1\n#include 'steps.xini'\n");
            }
            assertThat(this.found(this.ask(client))).isEmpty();
            assertThat(client.awaitNotification("window/showMessage").params().toString())
                    .startsWith("{\"type\":3,\"message\":\"At least ")
                    .contains(" files can use this name, and one search reads at most 256. `")
                    .endsWith("` is one that was not read, so uses may be missing.\"}");
            // The search of all files above sent none.
            assertThat(client.notifications()).filteredOn(told -> told.method().equals("window/showMessage"))
                    .hasSize(1);

            client.open(this.uri("steps.xini"), "xini", STEPS + "own = ${ stride() }\n");
            assertThat(this.found(this.ask(client))).containsExactly("steps.xini 5");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Asks for the uses of the function, with the caret in its declaration.
     *
     * @param client the client
     * @return the answer
     */
    @NotNull
    private RpcResponse ask(@NotNull final LspTestClient client) {
        return client.requestRaw("textDocument/references", JsonObject.builder()
                .put("textDocument", JsonObject.builder().put("uri", this.uri("steps.xini")).build())
                .put("position", JsonObject.builder().put("line", 3).put("character", 17).build())
                .put("context", JsonObject.builder().put("includeDeclaration", false).build()).build());
    }

    /**
     * Lists the places of an answer.
     *
     * @param answer the answer
     * @return the file and the line of each, counted from one
     */
    @NotNull
    private List<String> found(@NotNull final RpcResponse answer) {
        assertThat(answer.error()).isNull();
        final List<String> places = new ArrayList<>();
        for (final JsonValue place : JsonCodecs.listOf(JsonCodecs.RAW).decode(answer.result())) {
            final JsonObject location = JsonFields.requireObject(place);
            final JsonObject start = JsonFields.requireObject(JsonFields.require(JsonFields.requireObject(
                    JsonFields.require(location, "range", JsonCodecs.RAW)), "start", JsonCodecs.RAW));
            places.add(JsonFields.require(location, "uri", JsonCodecs.STRING).substring(this.uri("").length()) + ' '
                    + (JsonFields.require(start, "line", JsonCodecs.INT) + 1));
        }
        return places;
    }

    /**
     * Starts a server on the workspace.
     *
     * @return the client
     */
    @NotNull
    private LspTestClient start() {
        final LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20));
        client.initialize(new LspInitializeParams(null, null, null, null, ClientCapabilityPresets.vscodeLike(), null,
                null, List.of(new LspWorkspaceFolder(ResourceId.file(this.folder).canonical(), "w"))));
        return client;
    }

    /**
     * Writes a file of the workspace.
     *
     * @param name its path
     * @param text its text
     * @throws IOException if it cannot be written
     */
    private void write(@NotNull final String name, @NotNull final String text) throws IOException {
        final Path file = this.folder.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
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
