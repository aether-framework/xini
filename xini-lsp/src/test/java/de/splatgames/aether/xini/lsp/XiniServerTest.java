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
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspDocumentSymbolParams;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeResult;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspServerInfo;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies server identity, lifecycle, synchronization and syntax protocol responses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class XiniServerTest {

    /**
     * XINI document URI used by the protocol fixture.
     */
    private static final String URI = "file:///workspace/app.xini";

    /**
     * Exercises initialization, diagnostics, incremental replacement and every syntax request.
     */
    @Test
    @DisplayName("server advertises and serves all syntax features")
    void serverAdvertisesAndServesAllSyntaxFeatures() {
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            final LspInitializeResult initialization = LspInitializeResult.CODEC.decode(
                    client.initialize(ClientCapabilityPresets.vscodeLike()));
            final LspServerInfo serverInfo = Objects.requireNonNull(initialization.serverInfo(), "serverInfo");
            for (final String provider : List.of("foldingRangeProvider", "documentSymbolProvider",
                    "selectionRangeProvider", "hoverProvider", "definitionProvider", "referencesProvider",
                    "documentHighlightProvider")) {
                assertThat(String.valueOf(initialization.capabilities().find(provider))).as(provider).isEqualTo("true");
            }
            assertThat(initialization.capabilities().has("semanticTokensProvider")).isTrue();
            assertThat(initialization.capabilities().has("documentLinkProvider")).isTrue();
            assertThat(initialization.capabilities().has("documentFormattingProvider")).isTrue();
            assertThat(String.valueOf(initialization.capabilities().find("completionProvider")))
                    .contains("\"resolveProvider\":true").contains("\"[\"", "\":\"", "\"/\"")
                    .doesNotContain("\"#\"");
            assertThat(String.valueOf(initialization.capabilities().find("codeActionProvider")))
                    .contains("\"quickfix\"", "\"source.fixAll\"");
            assertThat(String.valueOf(initialization.capabilities().find("experimental")))
                    .isEqualTo("{\"xiniKeyOverrides\":true,\"xiniDocumentation\":true}");
            assertThat(serverInfo.name()).isEqualTo("xini-lsp");
            assertThat(serverInfo.version()).isEqualTo("0.2.0");

            client.open(URI, "xini", "#xini 1\n[s]\nk = \"open");
            final LspPublishDiagnosticsParams opened = client.awaitDiagnostics(URI);
            assertThat(opened.version()).isEqualTo(1);
            assertThat(opened.diagnostics()).extracting(diagnostic -> diagnostic.code())
                    .contains("XINI1000");

            final String repaired = "#xini 1\n[s]\nk = \"closed\"\n";
            client.change(URI, List.of(new LspContentChange(null, repaired)));
            final LspPublishDiagnosticsParams changed = client.awaitDiagnostics(URI);
            assertThat(changed.version()).isEqualTo(2);
            assertThat(changed.diagnostics()).isEmpty();

            assertThat(folding(client, URI)).isEqualTo("[{\"startLine\":1,\"endLine\":2}]");

            final String shortUri = "file:///workspace/short.xini";
            client.open(shortUri, "xini", "x = 1");
            assertThat(symbols(client, shortUri)).isEqualTo("[{\"name\":\"x\",\"kind\":7,\"range\":{"
                    + "\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":5}},"
                    + "\"selectionRange\":{\"start\":{\"line\":0,\"character\":0},\"end\":{"
                    + "\"line\":0,\"character\":1}}}]");
            assertThat(semanticTokens(client, shortUri)).isEqualTo(
                    "{\"data\":[0,0,1,9,0,0,2,1,21,0,0,2,1,18,0]}");
            assertThat(selection(client, shortUri)).isEqualTo("[{\"range\":{\"start\":{\"line\":0,"
                    + "\"character\":0},\"end\":{\"line\":0,\"character\":1}},\"parent\":{\"range\":{"
                    + "\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":5}}}}]");

            final String iniUri = "file:///workspace/plain.ini";
            client.open(iniUri, "ini", "[plain]\nkey = value\n");
            assertThat(folding(client, iniUri)).isEqualTo("[{\"startLine\":0,\"endLine\":1}]");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Shows a value with a backquote to clients with different initialization options.
     *
     * @param options initialization options as JSON, or {@code null} for none
     * @param message expected start of the message
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "none", value = {
            "none                           | `a`b` is a string",
            "{\"markInnerBackquotes\":false}  | `a`b` is a string",
            "{\"markInnerBackquotes\":\"yes\"} | `a`b` is a string",
            "[true]                         | `a`b` is a string",
            "{\"markInnerBackquotes\":true}   | `a`\u2060b` is a string"})
    @DisplayName("server marks a backquote inside a value only for a client that asks for it")
    void serverMarksBackquotesOnRequest(@Nullable final String options, @NotNull final String message) {
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            client.initialize(new LspInitializeParams(null, null, null, null, ClientCapabilityPresets.vscodeLike(),
                    options == null ? null : Json.parse(options), null, null));
            client.open(URI, "xini", "#xini 1\nport: int = \"a`b\"\n");

            assertThat(client.awaitDiagnostics(URI).diagnostics()).singleElement()
                    .satisfies(diagnostic -> assertThat(diagnostic.message()).startsWith(message));
        }
    }

    /**
     * Completes in an unsaved file that includes another open file.
     */
    @Test
    @DisplayName("server completes keys, sections and units with the names of an included file")
    void serverCompletesWithTheNamesOfAnIncludedFile() {
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open("file:///workspace/base.xini", "xini",
                    "#xini 1\n[server.log]\nlevel = 'info'\nwait: duration = 5s\n");
            client.open(URI, "xini",
                    "#xini 1\n#include 'base.xini'\n[server.log]\nread-only le\nwait = 5m\n[server.]\n");

            assertThat(completion(client, new LspPosition(3, 12))).contains("{\"label\":\"level\",\"kind\":10,"
                    + "\"detail\":\"string in base.xini\",\"sortText\":\"00000\",\"textEdit\":{\"range\":{"
                    + "\"start\":{\"line\":3,\"character\":10},\"end\":{\"line\":3,\"character\":12}},"
                    + "\"newText\":\"level\"}").doesNotContain("\"label\":\"wait\"");
            assertThat(completion(client, new LspPosition(4, 9)))
                    .contains("{\"label\":\"min\",\"kind\":11,\"detail\":\"60 s\"");
            assertThat(completion(client, new LspPosition(5, 8))).contains("\"label\":\"log\"");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Requests library texts by address, with addresses that name nothing among them.
     */
    @Test
    @DisplayName("server answers a library address with its text and any other address with null")
    void serverAnswersLibraryAddresses() {
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());

            final LspTextDocumentItem item = LspTextDocumentItem.CODEC.decode(client.request("xini/libraryText",
                    LspTextDocumentIdentifier.CODEC.encode(new LspTextDocumentIdentifier("xini:clock/time"))));
            assertThat(item.uri()).isEqualTo("xini:clock/time");
            assertThat(item.languageId()).isEqualTo("xini");
            assertThat(item.version()).isZero();
            assertThat(item.text()).startsWith("#xini 1.1\n#module xini.clock\n").contains("pub fn now()");
            assertThat(libraryText(client, "XINI:clock/module")).contains("#module xini.clock");

            for (final String address : List.of("xini:nothing", "xini:", "xini:clock", "xini:prelude/../clock/time",
                    URI, "", "no uri", "%", "file://[", "untitled:Untitled-1")) {
                assertThat(libraryText(client, address)).as(address).isEqualTo("null");
            }
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Verifies a null feature registration is rejected by parameter name.
     */
    @Test
    @DisplayName("server builder rejects null features")
    void serverBuilderRejectsNullFeatures() {
        assertThatNullPointerException()
                .isThrownBy(() -> XiniServer.builder(null))
                .withMessage("features");
    }

    /**
     * Pins the advertised literal version to the module parent version.
     *
     * @throws IOException if the module POM cannot be read
     */
    @Test
    @DisplayName("advertised server version matches the module POM")
    void advertisedServerVersionMatchesTheModulePom() throws IOException {
        final String pom = Files.readString(Path.of("pom.xml"));
        final String parent = pom.substring(pom.indexOf("<parent>"), pom.indexOf("</parent>"));
        final int versionStart = parent.indexOf("<version>") + "<version>".length();
        final String version = parent.substring(versionStart, parent.indexOf("</version>", versionStart));

        assertThat(XiniServer.SERVER_VERSION).isEqualTo(version.strip().replace("-SNAPSHOT", ""));
    }

    /**
     * Sends a library-text request and renders its canonical protocol value.
     *
     * @param client initialized test client
     * @param uri requested address
     * @return canonical JSON text
     */
    @NotNull
    private static String libraryText(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("xini/libraryText",
                LspTextDocumentIdentifier.CODEC.encode(new LspTextDocumentIdentifier(uri))).toString();
    }

    /**
     * Sends a completion request for the main document and renders its canonical protocol value.
     *
     * @param client initialized test client
     * @param position the caret
     * @return canonical JSON text
     */
    @NotNull
    private static String completion(@NotNull final LspTestClient client, @NotNull final LspPosition position) {
        return client.request("textDocument/completion", LspCompletionParams.CODEC.encode(
                new LspCompletionParams(new LspTextDocumentIdentifier(URI), position, null, null))).toString();
    }

    /**
     * Sends a folding-range request and renders its canonical protocol value.
     *
     * @param client initialized test client
     * @param uri open document URI
     * @return canonical JSON text
     */
    @NotNull
    private static String folding(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/foldingRange", LspFoldingRangeParams.CODEC.encode(
                new LspFoldingRangeParams(new LspTextDocumentIdentifier(uri)))).toString();
    }

    /**
     * Sends a document-symbol request and renders its canonical protocol value.
     *
     * @param client initialized test client
     * @param uri open document URI
     * @return canonical JSON text
     */
    @NotNull
    private static String symbols(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/documentSymbol", LspDocumentSymbolParams.CODEC.encode(
                new LspDocumentSymbolParams(new LspTextDocumentIdentifier(uri)))).toString();
    }

    /**
     * Sends a full semantic-token request and renders its canonical protocol value.
     *
     * @param client initialized test client
     * @param uri open document URI
     * @return canonical JSON text
     */
    @NotNull
    private static String semanticTokens(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/semanticTokens/full", LspSemanticTokensParams.CODEC.encode(
                new LspSemanticTokensParams(new LspTextDocumentIdentifier(uri)))).toString();
    }

    /**
     * Sends a selection-range request at the fixture key and renders its canonical protocol value.
     *
     * @param client initialized test client
     * @param uri open document URI
     * @return canonical JSON text
     */
    @NotNull
    private static String selection(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/selectionRange", LspSelectionRangeParams.CODEC.encode(
                new LspSelectionRangeParams(
                        new LspTextDocumentIdentifier(uri), List.of(new LspPosition(0, 0))))).toString();
    }
}
