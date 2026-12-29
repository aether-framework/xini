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

import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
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

    @ParameterizedTest
    @EnumSource
    @DisplayName("the second request has an answer when a closed file cannot be read any more")
    void damagedFile(@NotNull final Damage damage) throws IOException {
        for (final String closed : List.of("walker.xini", "steps.xini")) {
            for (final String name : Arrays.asList(null, "pace")) {
                final String method = name == null ? "xini/uses" : "xini/renameFiles";
                final Path file = this.folder.resolve(closed);
                Files.deleteIfExists(this.folder.resolve("walker.xini"));
                Files.deleteIfExists(this.folder.resolve("steps.xini"));
                try (LspTestClient client = this.start()) {
                    final String open = closed.equals("walker.xini") ? "steps.xini" : "walker.xini";
                    if (open.equals("walker.xini")) {
                        client.open(this.uri(open), "xini", WALKER);
                        client.close(this.uri(closed));
                    }
                    final int character = open.equals("walker.xini") ? 15 : 17;
                    assertThat(this.ask(client, method, open, character, name)).contains(closed);

                    damage.apply(file);
                    client.requestRaw(method, this.params(open, character, name));
                    final RpcResponse second = client.requestRaw(method, this.params(open, character, name));
                    assertThat(second.error()).as(method + " with a damaged " + closed).isNull();
                    if (damage != Damage.UNREADABLE || !Files.isReadable(file)) {
                        // the address of a place or of a file of the rename, not the reason for a missing one
                        assertThat(String.valueOf(second.result())).doesNotContain(closed + '"');
                    }
                    assertThat(client.shutdownAndExit()).isZero();
                }
            }
        }
    }

    @Test
    @DisplayName("the files of a rename are looked for again when a closed file without a use has one by now")
    void newUseOnDisk() throws IOException {
        final Path other = this.folder.resolve("other.xini");
        Files.writeString(other, "#xini 1\n#include 'steps.xini'\n#scripts allow\na = 1\n");
        try (LspTestClient client = this.start()) {
            assertThat(this.ask(client, "xini/renameFiles", "steps.xini", 17, "pace"))
                    .contains("W/walker.xini").doesNotContain("other.xini");

            Files.writeString(other, WALKER);
            assertThat(this.failure(client, "xini/renameFiles", "pace")).isEqualTo(-32801);
            assertThat(this.ask(client, "xini/renameFiles", "steps.xini", 17, "pace"))
                    .contains("W/walker.xini", "W/other.xini");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the uses are looked for again when a closed file without one has one by now, also at another name")
    void newPlaceOnDisk() throws IOException {
        final Path other = this.folder.resolve("other.xini");
        final String without = "#xini 1\n#include 'steps.xini'\n#scripts allow\na = 1\n";
        Files.writeString(other, without);
        try (LspTestClient client = this.start()) {
            assertThat(this.ask(client, "xini/uses", "steps.xini", 17, null))
                    .contains("W/walker.xini", "\"complete\":true").doesNotContain("other.xini");

            Files.writeString(other, WALKER);
            assertThat(this.failure(client, "xini/uses", null)).isEqualTo(-32801);
            assertThat(this.ask(client, "xini/uses", "steps.xini", 17, null))
                    .contains("W/walker.xini", "W/other.xini", "\"complete\":true");

            Files.writeString(other, without);
            assertThat(client.requestRaw("xini/uses", this.params("steps.xini", 0, null)).error()).isNotNull();
            assertThat(this.ask(client, "xini/uses", "steps.xini", 17, null))
                    .contains("W/walker.xini", "\"complete\":true").doesNotContain("other.xini");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a rename is refused only for what the files have on the disk")
    void refusedForAnOldText() throws IOException {
        final Path walker = this.folder.resolve("walker.xini");
        try (LspTestClient client = this.start()) {
            assertThat(this.ask(client, "xini/renameFiles", "steps.xini", 17, "pace")).contains("W/walker.xini");
            Files.writeString(walker, WALKER + "b = 1\n");
            assertThat(this.failure(client, "xini/renameFiles", "not a name")).isEqualTo(-32801);
            assertThat(this.ask(client, "xini/renameFiles", "steps.xini", 17, "not a name")).isEqualTo("null");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a change of a read file that has nothing to do with the request leaves both answers")
    void unrelatedChange() throws IOException {
        final Path base = this.folder.resolve("base.xini");
        Files.writeString(base, "#xini 1\nb = 1\n");
        final String top = "#xini 1\n#include 'base.xini'\n#scripts allow\na = 1\n";
        Files.writeString(this.folder.resolve("top.xini"), top);
        try (LspTestClient client = this.start()) {
            client.open(this.uri("top.xini"), "xini", top);
            this.ask(client, "xini/uses", "top.xini", 0, null);
            client.close(this.uri("top.xini"));

            Files.writeString(base, "#xini 1\nb = 2\n");
            assertThat(this.ask(client, "xini/uses", "steps.xini", 17, null)).contains("W/walker.xini");
            assertThat(this.ask(client, "xini/renameFiles", "steps.xini", 17, "pace")).contains("W/walker.xini");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a read file that includes the declaring one only by now still ends the request")
    void unrelatedFileBecomesRelated() throws IOException {
        final Path other = this.folder.resolve("other.xini");
        Files.writeString(other, "#xini 1\nb = 1\n");
        final String top = "#xini 1\n#include 'other.xini'\n#scripts allow\na = 1\n";
        Files.writeString(this.folder.resolve("top.xini"), top);
        try (LspTestClient client = this.start()) {
            client.open(this.uri("top.xini"), "xini", top);
            this.ask(client, "xini/uses", "top.xini", 0, null);
            client.close(this.uri("top.xini"));

            Files.writeString(other, WALKER);
            assertThat(this.failure(client, "xini/uses", null)).isEqualTo(-32801);
            assertThat(this.ask(client, "xini/uses", "steps.xini", 17, null)).contains("W/other.xini");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a file that reaches the document through a chain of includes is compared")
    void chainOfIncludes() throws IOException {
        Files.writeString(this.folder.resolve("mid.xini"), "#xini 1\n#include 'steps.xini'\n");
        final Path far = this.folder.resolve("far.xini");
        Files.writeString(far, "#xini 1\n#include 'mid.xini'\nb = 1\n");
        try (LspTestClient client = this.start()) {
            this.ask(client, "xini/uses", "steps.xini", 17, null);

            Files.writeString(far, "#xini 1\n#include 'mid.xini'\n#scripts allow\na = ${ steps::stride() }\n");
            assertThat(this.failure(client, "xini/uses", null)).isEqualTo(-32801);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a file that only the text of an open document links to the document is compared")
    void linkInAnUnsavedDocument() throws IOException {
        final Path leaf = this.folder.resolve("leaf.xini");
        Files.writeString(leaf, "#xini 1\nb = 1\n");
        Files.writeString(this.folder.resolve("mid.xini"), "#xini 1\nc = 1\n");
        try (LspTestClient client = this.start()) {
            client.open(this.uri("mid.xini"), "xini", "#xini 1\n#include 'steps.xini'\n#include 'leaf.xini'\n");
            this.ask(client, "xini/uses", "steps.xini", 17, null);

            Files.writeString(leaf, "#xini 1\nb = 22\n");
            assertThat(this.failure(client, "xini/uses", null)).isEqualTo(-32801);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a text that cannot be loaded is remembered as unreadable and does not fail the search for links")
    void unreadableText() {
        final VfsPath file = VfsPath.of(ResourceId.file(this.folder.resolve("gone.xini")));
        final Set<VfsPath> unreadable = new LinkedHashSet<>();
        final QueryFailedException failure = QueryFailedException.of(
                List.of(new QueryFrame(XiniScriptQueries.SCRIPT_ITEMS, "k", "read gone.xini")),
                new IOException("refused"));

        assertThat(NameRequests.held(path -> {
            throw failure;
        }, unreadable).apply(file)).isNull();
        assertThat(unreadable).containsExactly(file);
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
