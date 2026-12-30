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
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import de.splatgames.aether.xini.lsp.navigation.IncludingFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the request {@code xini/keyOverrides} through the protocol.
 *
 * <p>Answers are compared as lines: {@code complete} or {@code cut}, then
 * {@code name line:column-column | overrides | overriddenBy} with zero-based positions and each place as
 * {@code file line:column-column}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class KeyOverridesRequestTest {

    /**
     * The method under test.
     */
    private static final String METHOD = "xini/keyOverrides";

    /**
     * The first line of a file.
     */
    private static final String HEAD = "#xini 1\n";

    /**
     * A word that no answer may hold.
     */
    private static final String MARKER = "MARKERq7";

    /**
     * Longest wait for one event, in seconds.
     */
    private static final int WAIT = 20;

    /**
     * The workspace folder.
     */
    @TempDir
    private Path folder;

    /**
     * Counts down when a held request has reached the search.
     */
    @NotNull
    private final CountDownLatch reached = new CountDownLatch(1);

    /**
     * Lets a held request go on.
     */
    @NotNull
    private final CountDownLatch released = new CountDownLatch(1);

    /**
     * Lets a request go on that a failed test still holds.
     */
    @AfterEach
    void release() {
        this.released.countDown();
    }

    @Test
    @DisplayName("the request ends when a closed file changed on the disk, and the next one reads it again")
    void changedOnDisk() throws IOException {
        this.write("top.xini", HEAD + "#include 'base.xini'\na = 2\n");
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            client.open(this.uri("base.xini"), "xini", HEAD + "a = 1\n");
            assertThat(this.ask(client, "base.xini")).containsExactly("complete", "a 1:0-1 |  | top.xini 2:0-1");

            this.write("top.xini", HEAD + "#include 'base.xini'\n; one more line\na = 2\n");
            assertThat(code(client.requestRaw(METHOD, this.params("base.xini")))).isEqualTo(-32801);
            assertThat(this.ask(client, "base.xini")).containsExactly("complete", "a 1:0-1 |  | top.xini 3:0-1");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the request ends when a closed file without a place in the answer changed, and the next one has it")
    void newPlaceOnDisk() throws IOException {
        this.write("top.xini", HEAD + "#include 'base.xini'\nb = 1\n");
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            client.open(this.uri("base.xini"), "xini", HEAD + "a = 1\n");
            assertThat(this.ask(client, "base.xini")).containsExactly("complete");

            this.write("top.xini", HEAD + "#include 'base.xini'\nb = 1\na = 33\n");
            assertThat(code(client.requestRaw(METHOD, this.params("base.xini")))).isEqualTo(-32801);
            assertThat(this.ask(client, "base.xini")).containsExactly("complete", "a 1:0-1 |  | top.xini 3:0-1");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest
    @EnumSource
    @DisplayName("the second request has an answer when a closed file cannot be read any more")
    void damagedFile(@NotNull final Damage damage) throws IOException {
        for (final String closed : List.of("top.xini", "low.xini")) {
            final String folder = damage + "-" + closed + "/";
            this.write(folder + "low.xini", HEAD + "a = 1\n");
            this.write(folder + "top.xini", HEAD + "#include 'base.xini'\na = 3\n");
            try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
                final String open = folder + "base.xini";
                client.open(this.uri(open), "xini", HEAD + "#include 'low.xini'\na = 2\n");
                assertThat(this.ask(client, open).toString()).contains("low.xini", "top.xini");

                damage.apply(this.folder.resolve(folder + closed));
                client.requestRaw(METHOD, this.params(open));
                assertThat(client.requestRaw(METHOD, this.params(open)).error())
                        .as("a damaged " + closed).isNull();
                assertThat(client.shutdownAndExit()).isZero();
            }
        }
    }

    @Test
    @DisplayName("the answer has the documented form")
    void wireForm() throws IOException {
        this.write("top.xini", HEAD + "#include 'base.xini'\n[world]\nrespawn = 2\n");
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            client.open(this.uri("base.xini"), "xini", HEAD + "world.respawn = 1\nalone = 1\n");

            assertThat(DriveLetters.upper(Json.write(client.request(METHOD, this.params("base.xini"))))
                    .replace(DriveLetters.upper(this.uri("")), "W/"))
                    .isEqualTo("{\"complete\":true,\"keys\":[{\"name\":\"world.respawn\",\"range\":{\"start\":"
                            + "{\"line\":1,\"character\":6},\"end\":{\"line\":1,\"character\":13}},\"overrides\":[],"
                            + "\"overriddenBy\":[{\"uri\":\"W/top.xini\",\"range\":{\"start\":{\"line\":3,"
                            + "\"character\":0},\"end\":{\"line\":3,\"character\":7}}}]}]}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("both directions reach closed files, through a middle file and outside the document's folder")
    void closedFiles() throws IOException {
        this.write("base.xini", HEAD + "x = 1\n");
        this.write("conf/mid.xini", HEAD + "#include '../base.xini'\nx = 2\n");
        this.write("top one.xini", HEAD + "#include 'conf/mid.xini'\nx = 3\n");
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            client.open(this.uri("conf/mid.xini"), "xini", HEAD + "#include '../base.xini'\nx = 2\n");

            assertThat(this.ask(client, "conf/mid.xini")).containsExactly("complete",
                    "x 2:0-1 | base.xini 1:0-1 | top%20one.xini 2:0-1");
        }
    }

    @Test
    @DisplayName("many folders with files of the same names each answer for their own")
    void sameNames() throws IOException {
        for (int index = 100; index < 180; index++) {
            this.write("m" + index + "/base.xini", HEAD + "x = 1\n");
            this.write("m" + index + "/app.xini", HEAD + "#include 'base.xini'\nx = 2\n");
        }
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            client.open(this.uri("m165/base.xini"), "xini", HEAD + "x = 1\n");

            assertThat(this.ask(client, "m165/base.xini")).containsExactly("complete",
                    "x 1:0-1 |  | m165/app.xini 2:0-1");
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @DisplayName("an include through a link reaches the file behind it, answered in the address of the editor")
    void linkedFiles(@NotNull @TempDir final Path outside) throws IOException {
        this.write("prod.xini", HEAD + "x = 1\n");
        this.write("app.xini", HEAD + "#include 'cur.xini'\nx = 2\n");
        Files.createSymbolicLink(this.folder.resolve("cur.xini"), this.folder.resolve("prod.xini"));
        Files.createSymbolicLink(outside.resolve("ws"), this.folder);
        final String linked = outside.resolve("ws/prod.xini").toUri().toString();
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            client.open(this.uri("prod.xini"), "xini", HEAD + "x = 1\n");
            assertThat(this.ask(client, "prod.xini")).containsExactly("complete", "x 1:0-1 |  | app.xini 2:0-1");
            client.open(this.uri("app.xini"), "xini", HEAD + "#include 'cur.xini'\nx = 2\n");
            assertThat(this.ask(client, "app.xini")).containsExactly("complete", "x 2:0-1 | cur.xini 1:0-1 | ");

            client.open(linked, "xini", HEAD + "x = 1\n");
            final KeyOverridesCodec.Answer answer = KeyOverridesCodec.ANSWER.decode(
                    client.request(METHOD, params(new LspTextDocumentIdentifier(linked))));
            assertThat(answer.keys()).singleElement().satisfies(key -> {
                assertThat(key.overrides()).isEmpty();
                assertThat(key.overriddenBy()).singleElement()
                        .satisfies(place -> assertThat(place.uri()).isEqualTo(this.uri("app.xini")));
            });
        }
    }

    @Test
    @DisplayName("an open file is answered in the address of the client, as it was spelled")
    void clientSpelling() throws IOException {
        this.write("base.xini", HEAD + "x = 1\n");
        this.write("top.xini", HEAD + "#include 'base.xini'\nx = 2\n");
        // %74 is the letter t, which the canonical address writes as it is
        final String spelled = this.uri("%74op.xini");
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            client.open(this.uri("base.xini"), "xini", HEAD + "x = 1\n");
            client.open(spelled, "xini", HEAD + "#include 'base.xini'\nx = 2\n");

            final KeyOverridesCodec.Answer answer = KeyOverridesCodec.ANSWER.decode(
                    client.request(METHOD, this.params("base.xini")));

            assertThat(answer.keys()).singleElement().satisfies(key -> assertThat(key.overriddenBy())
                    .singleElement().satisfies(place -> assertThat(place.uri()).isEqualTo(spelled)));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an unsaved text wins over the file on disk, in the document and in an including file")
    void unsaved() throws IOException {
        this.write("base.xini", HEAD + "old = 1\n");
        this.write("top.xini", HEAD + "old = 2\n");
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            client.open(this.uri("base.xini"), "xini", HEAD + "x = 1\n");
            assertThat(this.ask(client, "base.xini")).containsExactly("complete");

            client.open(this.uri("top.xini"), "xini", HEAD + "#include 'base.xini'\nx = 2\n");
            assertThat(this.ask(client, "base.xini")).containsExactly("complete", "x 1:0-1 |  | top.xini 2:0-1");

            client.change(this.uri("top.xini"), List.of(new LspContentChange(null, HEAD)));
            assertThat(this.ask(client, "base.xini")).containsExactly("complete");
        }
    }

    @Test
    @DisplayName("a secret key answers like any other key, open or closed, in a broken file too")
    void secrets() throws IOException {
        final String base = HEAD + "secret pw = \"" + MARKER + "\"\nx = 1\n";
        this.write("base.xini", base);
        this.write("top.xini", HEAD + "#include 'base.xini'\noverride secret pw = \"" + MARKER + "2\"\n");
        this.write("broken.xini", HEAD + "#include 'base.xini'\nx = 2\nsecret pw = \"\n" + MARKER + " = 1\n");
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            client.open(this.uri("base.xini"), "xini", base);
            final String closed = Json.write(client.request(METHOD, this.params("base.xini")));
            assertThat(this.ask(client, "base.xini")).containsExactly("complete",
                    "pw 1:7-9 |  | top.xini 2:16-18", "x 2:0-1 |  | broken.xini 2:0-1");

            client.open(this.uri("top.xini"), "xini", Files.readString(this.folder.resolve("top.xini")));
            client.open(this.uri("broken.xini"), "xini", Files.readString(this.folder.resolve("broken.xini")));
            final String open = Json.write(client.request(METHOD, this.params("base.xini")));
            // a closed file is named in the canonical address, an open one in the address of the client
            assertThat(DriveLetters.upper(open)).isEqualTo(DriveLetters.upper(closed));
            assertThat(this.ask(client, "broken.xini")).containsExactly("complete",
                    "x 2:0-1 | base.xini 2:0-1 | ");
        }
    }

    @Test
    @DisplayName("a document that is unknown or part of the library has no relations")
    void unknownDocuments() {
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            for (final String address : List.of(this.uri("never-seen.xini"), "xini:clock/time", "xini:nothing",
                    "untitled:Untitled-1")) {
                assertThat(Json.write(client.request(METHOD, params(new LspTextDocumentIdentifier(address)))))
                        .as(address).isEqualTo("{\"complete\":true,\"keys\":[]}");
            }
        }
    }

    @Test
    @DisplayName("a malformed address is an invalid parameter, as in every other request")
    void malformedDocuments() {
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            for (final String address : List.of("", "%", "no uri", "file://[")) {
                assertThat(Objects.requireNonNull(client.requestRaw(METHOD,
                        params(new LspTextDocumentIdentifier(address))).error(), "error").code())
                        .as(address).isEqualTo(-32602);
            }
        }
    }

    @Test
    @DisplayName("the search for including files is the one that the other requests use, so each file is read once")
    void sharesTheSearch() {
        assertThat(new KeyOverridesRequest(() -> () -> false).files()).isSameAs(IncludingFiles.shared());
    }

    @Test
    @DisplayName("workspace folders that name no local folder are ignored")
    void strangeFolders() throws IOException {
        this.write("top.xini", HEAD + "#include 'base.xini'\nx = 2\n");
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(WAIT))) {
            initialize(client, List.of("vscode-vfs://github/a/b", this.uri("missing"), "memory:x", this.uri("")));
            client.open(this.uri("base.xini"), "xini", HEAD + "x = 1\n");

            assertThat(this.ask(client, "base.xini")).containsExactly("complete", "x 1:0-1 |  | top.xini 2:0-1");
        }
    }

    @Test
    @DisplayName("without a workspace folder the open documents are searched")
    void noFolder() throws IOException {
        this.write("closed.xini", HEAD + "#include 'base.xini'\nx = 2\n");
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(WAIT))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(this.uri("base.xini"), "xini", HEAD + "x = 1\n");
            client.open(this.uri("open.xini"), "xini", HEAD + "#include 'base.xini'\nx = 3\n");

            assertThat(this.ask(client, "base.xini")).containsExactly("complete", "x 1:0-1 |  | open.xini 2:0-1");
        }
    }

    @Test
    @DisplayName("a request without a document is an error of its parameters")
    void missingDocument() {
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            assertThat(code(client.requestRaw(METHOD, JsonObject.empty()))).isEqualTo(-32602);
            assertThat(code(client.requestRaw(METHOD, JsonObject.builder().put("textDocument", 5).build())))
                    .isEqualTo(-32602);
        }
    }

    @Test
    @DisplayName("when the time is over, the document's own includes are answered and the rest is said to be missing")
    void spentTime() throws IOException {
        this.write("base.xini", HEAD + "x = 1\n");
        this.write("top.xini", HEAD + "#include 'mid.xini'\nx = 3\n");
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> true))) {
            client.open(this.uri("mid.xini"), "xini", HEAD + "#include 'base.xini'\nx = 2\n");

            assertThat(this.ask(client, "mid.xini")).containsExactly("cut", "x 2:0-1 | base.xini 1:0-1 | ");
        }
    }

    @Test
    @DisplayName("other requests are answered while one searches, and a cancelled one ends with the protocol's error")
    void cancelled() throws Exception {
        this.write("top.xini", HEAD);
        try (LspTestClient client = this.start(new KeyOverridesRequest(this.held()))) {
            client.open(this.uri("base.xini"), "xini", HEAD + "[s]\nx = 1\n");
            final OutgoingRequest request = client.send(METHOD, this.params("base.xini"));
            assertThat(this.reached.await(WAIT, TimeUnit.SECONDS)).isTrue();

            assertThat(client.request("textDocument/foldingRange", LspFoldingRangeParams.CODEC.encode(
                    new LspFoldingRangeParams(new LspTextDocumentIdentifier(this.uri("base.xini"))))).toString())
                    .isEqualTo("[{\"startLine\":1,\"endLine\":2}]");
            request.cancel();
            client.request("textDocument/foldingRange", LspFoldingRangeParams.CODEC.encode(
                    new LspFoldingRangeParams(new LspTextDocumentIdentifier(this.uri("base.xini")))));
            this.released.countDown();
            assertThat(code(request.finalResponse().get(WAIT, TimeUnit.SECONDS))).isEqualTo(-32800);
        }
    }

    @Test
    @DisplayName("a change of the document during the search ends the request, and the next one sees the change")
    void changedMeanwhile() throws Exception {
        this.write("top.xini", HEAD + "#include 'base.xini'\nx = 2\ny = 2\n");
        for (int index = 0; index < 400; index++) {
            this.write("other" + index + ".xini", HEAD);
        }
        final AtomicBoolean slow = new AtomicBoolean(true);
        final KeyOverridesRequest overrides = new KeyOverridesRequest(() -> () -> {
            this.reached.countDown();
            if (slow.get()) {
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(25));
            }
            return false;
        });
        try (LspTestClient client = this.start(overrides)) {
            client.open(this.uri("base.xini"), "xini", HEAD + "x = 1\n");
            final OutgoingRequest request = client.send(METHOD, this.params("base.xini"));
            assertThat(this.reached.await(WAIT, TimeUnit.SECONDS)).isTrue();
            client.change(this.uri("base.xini"), List.of(new LspContentChange(null, HEAD + "y = 1\n")));

            assertThat(code(request.finalResponse().get(WAIT, TimeUnit.SECONDS))).isEqualTo(-32801);
            slow.set(false);
            assertThat(this.ask(client, "base.xini")).containsExactly("complete", "y 1:0-1 |  | top.xini 3:0-1");
        }
    }

    @Test
    @DisplayName("requests at the same time give the same answer")
    void concurrent() throws Exception {
        for (int index = 0; index < 20; index++) {
            this.write("top" + index + ".xini", HEAD + "#include 'base.xini'\nx = 2\n");
        }
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            client.open(this.uri("base.xini"), "xini", HEAD + "x = 1\n");
            final List<OutgoingRequest> requests = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                requests.add(client.send(METHOD, this.params("base.xini")));
            }
            for (final OutgoingRequest request : requests) {
                final KeyOverridesCodec.Answer answer = KeyOverridesCodec.ANSWER.decode(
                        request.result().get(WAIT, TimeUnit.SECONDS));
                assertThat(answer.complete()).isTrue();
                assertThat(answer.keys()).singleElement().satisfies(
                        key -> assertThat(key.overriddenBy()).hasSize(20).doesNotHaveDuplicates());
            }
        }
    }

    @Test
    @DisplayName("ten thousand places are complete, the keys beyond them are cut and reported")
    void placeBound() throws IOException {
        final String keys = IntStream.range(0, 1_000).mapToObj(index -> "k" + index + " = 1\n")
                .collect(Collectors.joining());
        for (int index = 0; index < 10; index++) {
            this.write("top" + index + ".xini", HEAD + "#include 'base.xini'\n" + keys);
        }
        try (LspTestClient client = this.start(new KeyOverridesRequest(() -> () -> false))) {
            client.open(this.uri("base.xini"), "xini", HEAD + keys);
            final KeyOverridesCodec.Answer whole = KeyOverridesCodec.ANSWER.decode(
                    client.request(METHOD, this.params("base.xini")));
            assertThat(whole.complete()).isTrue();
            assertThat(whole.keys()).hasSize(1_000);

            client.open(this.uri("one.xini"), "xini", HEAD + "#include 'base.xini'\nk0 = 1\n");
            final KeyOverridesCodec.Answer cut = KeyOverridesCodec.ANSWER.decode(
                    client.request(METHOD, this.params("base.xini")));
            assertThat(cut.complete()).isFalse();
            assertThat(cut.keys()).hasSize(999);
        }
    }

    @Test
    @DisplayName("the announcement keeps the other capabilities and an experimental object")
    void announcement() {
        assertThat(XiniServer.announce(JsonObject.builder().put("hoverProvider", true)
                .put("experimental", JsonObject.builder().put("other", 1).build()).build()).toString())
                .isEqualTo("{\"hoverProvider\":true,\"experimental\":{\"other\":1,\"xiniKeyOverrides\":true,"
                        + "\"xiniDocumentation\":true}}");
    }

    /**
     * Makes budgets that hold a request at its first question until the test releases it.
     *
     * @return the budgets; the time is never over
     */
    @NotNull
    private Supplier<BooleanSupplier> held() {
        return () -> () -> {
            this.reached.countDown();
            try {
                assertThat(this.released.await(WAIT, TimeUnit.SECONDS)).isTrue();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return false;
        };
    }

    /**
     * Starts a server whose workspace is the test's folder.
     *
     * @param request the request that the server uses
     * @return the initialized client
     */
    @NotNull
    private LspTestClient start(@NotNull final KeyOverridesRequest request) {
        final LspTestClient client = LspTestClient.start(
                XiniServer.builder(XiniLanguageFeatures.create(), request), Duration.ofSeconds(WAIT));
        initialize(client, List.of(this.uri("")));
        return client;
    }

    /**
     * Initializes a server with workspace folders.
     *
     * @param client the client
     * @param folders the addresses of the folders
     */
    private static void initialize(@NotNull final LspTestClient client, @NotNull final List<String> folders) {
        client.initialize(new LspInitializeParams(null, null, null, null, ClientCapabilityPresets.vscodeLike(), null,
                null, folders.stream().map(uri -> new LspWorkspaceFolder(uri, "folder")).toList()));
    }

    /**
     * Asks for the relations of a document.
     *
     * @param client the client
     * @param document the document, relative to the workspace
     * @return the lines of the answer
     */
    @NotNull
    private List<String> ask(@NotNull final LspTestClient client, @NotNull final String document) {
        final KeyOverridesCodec.Answer answer = KeyOverridesCodec.ANSWER.decode(
                client.request(METHOD, this.params(document)));
        final List<String> lines = new ArrayList<>();
        lines.add(answer.complete() ? "complete" : "cut");
        answer.keys().forEach(key -> lines.add(key.name() + ' ' + text(key.range()) + " | "
                + this.text(key.overrides()) + " | " + this.text(key.overriddenBy())));
        return lines;
    }

    /**
     * Renders places.
     *
     * @param places the places
     * @return the places, separated by spaces
     */
    @NotNull
    private String text(@NotNull final List<LspLocation> places) {
        return places.stream().map(place -> DriveLetters.upper(place.uri())
                        .replace(DriveLetters.upper(this.uri("")), "") + ' ' + text(place.range()))
                .collect(Collectors.joining(" "));
    }

    /**
     * Renders a range within one line.
     *
     * @param range the range
     * @return {@code line:column-column}
     */
    @NotNull
    private static String text(@NotNull final LspRange range) {
        assertThat(range.end().line()).isEqualTo(range.start().line());
        return range.start().line() + ":" + range.start().character() + '-' + range.end().character();
    }

    /**
     * Returns the error code of a response.
     *
     * @param response a response that failed
     * @return its code
     */
    private static int code(@NotNull final RpcResponse response) {
        final RpcError error = Objects.requireNonNull(response.error(), "error");
        return error.code();
    }

    /**
     * Makes the parameters for a document of the workspace.
     *
     * @param document the document, relative to the workspace
     * @return the parameters
     */
    @NotNull
    private JsonValue params(@NotNull final String document) {
        return params(new LspTextDocumentIdentifier(this.uri(document)));
    }

    /**
     * Makes the parameters for an address.
     *
     * @param document the document
     * @return the parameters
     */
    @NotNull
    private static JsonValue params(@NotNull final LspTextDocumentIdentifier document) {
        return JsonObject.builder().put("textDocument", document, LspTextDocumentIdentifier.CODEC).build();
    }

    /**
     * Returns the address of a file.
     *
     * @param name the file, relative to the workspace; empty for the folder with a slash at the end
     * @return its address
     */
    @NotNull
    private String uri(@NotNull final String name) {
        final String base = this.folder.toUri().toString();
        return (base.endsWith("/") ? base : base + '/') + name;
    }

    /**
     * Writes a file and its folders.
     *
     * @param name the file, relative to the workspace
     * @param text its text
     * @throws IOException if it cannot be written
     */
    private void write(@NotNull final String name, @NotNull final String text) throws IOException {
        final Path file = this.folder.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }
}
