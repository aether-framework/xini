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

import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.LspLauncher;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.convert.DiskFileLoader;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.protocol.rename.LspRenameParams;
import de.splatgames.aether.xini.lsp.analysis.XiniDiagnostics;
import de.splatgames.aether.xini.lsp.completion.XiniCompletion;
import de.splatgames.aether.xini.lsp.internal.DocPageJson;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Configures and launches the XINI Language Server Protocol process.
 *
 * <p>The server exposes the syntax features from {@link XiniLanguageFeatures} under a stable identity. Request
 * deadlines, diagnostics debounce, transport limits and all other host settings retain their framework defaults. No
 * tracing is enabled, so the server does not log configuration text.
 *
 * <h2>Entry point</h2>
 * The server is started as a process, {@code java -jar xini-lsp-<version>-all.jar [--stdio|--socket=PORT]};
 * {@code XiniServer} is the main class of that jar, and {@link #main(String[])} documents its options. The start
 * command and the standard Language Server Protocol are stable, the custom {@code xini/...} methods are experimental
 * until XINI 1.0, and every other member of {@code XiniServer} is internal to the server and may change in any
 * release.
 *
 * <p>Each builder is fresh and thread-confined. A built server can run only once; create another builder for another
 * session.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.lsp.LanguageServer
 * @see de.splatgames.aether.nodes.lsp.LspLauncher
 */
public final class XiniServer {

    /**
     * Identity advertised to Language Server Protocol clients.
     */
    @ApiStatus.Internal
    public static final String SERVER_NAME = "xini-lsp";

    /**
     * Version advertised to Language Server Protocol clients.
     */
    @ApiStatus.Internal
    public static final String SERVER_VERSION = "0.2.0";

    /**
     * Name of the object in the server capabilities that holds what the protocol does not define.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String EXPERIMENTAL = "experimental";

    /**
     * Name of the initialization option of a client that asks for marks in the messages.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String MARK_INNER_BACKQUOTES = "markInnerBackquotes";

    /**
     * Prevents construction of the server namespace.
     *
     * @throws AssertionError always
     */
    private XiniServer() {
        throw new AssertionError("no instances");
    }

    /**
     * Starts a fresh server builder with the default XINI syntax registration.
     *
     * <p>A client that styles names and values in messages can send the initialization option
     * {@code {"markInnerBackquotes": true}}. A message has them between backquotes, and one that is part of a name or a
     * value then has the invisible character U+2060 behind it, so that it is not taken for the end. Such a client
     * removes the character before it shows or copies the text. No other client receives it.
     *
     * @return a new server builder
     */
    @NotNull
    @ApiStatus.Internal
    @Contract("-> new")
    public static LanguageServer.Builder builder() {
        final ClientFrames frames = new ClientFrames();
        final AtomicBoolean marks = new AtomicBoolean();
        return builder(XiniLanguageFeatures.builder(XiniParseOptions.defaults(), XiniDiagnostics.marking(marks::get))
                .completion(frames, XiniCompletion.TRIGGERS)
                .build())
                .onInitialize(initialize -> {
                    frames.learn(initialize);
                    marks.set(asksForMarks(initialize.initializationOptions()));
                });
    }

    /**
     * Starts a fresh server builder with a caller-supplied feature registration.
     *
     * <p>The supplied registration is retained by the built server. The server identity is always
     * {@value #SERVER_NAME} version {@value #SERVER_VERSION}.
     *
     * <p>The builder reads files from disk and the texts of the XINI library from {@code xini:} addresses, and it
     * answers the request {@code xini/libraryText} with the text of such an address, or with {@code null} when the
     * address names none. A caller that sets another file loader has to answer {@code xini:} addresses itself;
     * otherwise a declaration of the library has no place an editor can open.
     *
     * <p>The request {@code xini/keyOverrides} with the parameters {@code {"textDocument": {"uri": string}}} answers
     * which keys of a document override another occurrence and which are overridden, with the place of each occurrence
     * in all files of the workspace. The capability {@code experimental.xiniKeyOverrides} announces it; a caller that
     * sets another capability customizer has to announce it itself. A client asks when a document is opened or saved
     * and after a pause in typing, never for each key typed: after a change the server loads every file again that
     * includes the document. It stops after about three seconds and then answers what it has, with {@code complete}
     * set to {@code false}. Other requests are answered meanwhile, and a change of a document or a cancellation ends
     * the request.
     *
     * <p>The request {@code xini/documentation} with the parameters {@code {"textDocument": {"uri": string},
     * "position": Position}} answers with what a hover shows, but in parts: what holds the declaration, the
     * declaration with the semantic token type of each of its words, the text as Markdown, the facts by their labels
     * and the file. {@code null} says that no name is at the position. The capability
     * {@code experimental.xiniDocumentation} announces it.
     *
     * <p>Two requests serve the plugin of an editor that cannot use the standard ones itself. {@code xini/uses} takes
     * {@code {"textDocument": {"uri": string}, "position": Position}} and answers
     * {@code {"places": [{"uri": string, "range": Range, "inactive": boolean}], "complete": boolean,
     * "reason": string | null}}: the places of the name there, its declaration among them, and for each whether it
     * stands in a branch of the preprocessor that is not active. When a limit or a file that cannot be read left
     * something out, {@code complete} is {@code false} and {@code reason} tells the user why; that is never an error.
     * The answer is {@code null} for a document that is unknown. {@code xini/renameFiles} takes a
     * {@code newName} as well and answers the addresses of the files that the rename would change, or {@code null}
     * when it is refused. It changes nothing.
     *
     * <p>{@code xini/publishAgain} with {@code {"textDocument": {"uri": string}}} is for an editor that counts a new
     * version of a document without a change of its text, and answers {@code null}. The server sends the diagnostics of
     * the document again. They and all later ones name no version until the editor changes, closes or opens it, and
     * neither do the edits of quick fixes and renames. An editor waits for the answer before it asks for an edit. It
     * comes at once, because no file is compared with the disk for it.
     *
     * <p>{@code xini/readAgain} takes the same parameters and answers {@code null} as well. The server compares the
     * closed files that the document includes with the disk. It reads one again that changed without a notice and sends
     * the new diagnostics. No editor has to wait for the answer.
     *
     * <p>{@code xini/keyOverrides}, {@code xini/uses} and {@code xini/renameFiles} end with the error
     * {@code ContentModified} when a closed file has another text on the disk than the server read, which an editor
     * that watches no files does not report. That holds for every closed file that the server has read, also for one
     * without a place in the answer, because it can have one by now. The same request succeeds when it is sent again.
     *
     * @param features immutable language registration
     * @return a new server builder
     * @throws NullPointerException if {@code features} is {@code null}
     */
    @NotNull
    @ApiStatus.Internal
    @Contract("_ -> new")
    public static LanguageServer.Builder builder(@NotNull final LanguageFeatures features) {
        return builder(features, new KeyOverridesRequest());
    }

    /**
     * Starts a fresh server builder with a caller-supplied feature registration and overrides request.
     *
     * @param features immutable language registration
     * @param overrides the request for the overrides of a document, which no other server uses
     * @return a new server builder
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract("_, _ -> new")
    static LanguageServer.Builder builder(@NotNull final LanguageFeatures features,
                                          @NotNull final KeyOverridesRequest overrides) {
        Objects.requireNonNull(overrides, "overrides");
        final ReadFiles read = new ReadFiles(LibraryDocuments.over(DiskFileLoader.strict()));
        return LanguageServer.builder(Objects.requireNonNull(features, "features"))
                .serverInfo(SERVER_NAME, SERVER_VERSION)
                .fileLoader(read)
                .request(LibraryDocuments.REQUEST, LspTextDocumentIdentifier.CODEC, LspTextDocumentItem.CODEC,
                        (@NotNull final LspTextDocumentIdentifier document,
                         @NotNull final LspRequestContext context) -> libraryText(document.uri()))
                .request(KeyOverridesRequest.METHOD, KeyOverridesCodec.PARAMS, KeyOverridesCodec.ANSWER,
                        (@NotNull final LspTextDocumentIdentifier document,
                         @NotNull final LspRequestContext context) -> overrides.answer(document, context, read))
                .request(DocumentationRequest.METHOD, LspTextDocumentPositionParams.CODEC, DocPageJson.CODEC,
                        DocumentationRequest::answer)
                .request(NameRequests.USES, LspTextDocumentPositionParams.CODEC,
                        NameUsesCodec.ANSWER, (@NotNull final LspTextDocumentPositionParams params,
                         @NotNull final LspRequestContext context) -> NameRequests.uses(params, context, read))
                .request(NameRequests.RENAME_FILES, LspRenameParams.CODEC, JsonCodecs.listOf(JsonCodecs.STRING),
                        (@NotNull final LspRenameParams params, @NotNull final LspRequestContext context) ->
                                NameRequests.renameFiles(params, context, read))
                .request(FormatRequest.METHOD, FormatRequest.PARAMS, FormatRequest.ANSWER, FormatRequest::format)
                .request(PublishAgainRequest.METHOD, KeyOverridesCodec.PARAMS, JsonCodecs.RAW,
                        PublishAgainRequest::answer)
                .request(PublishAgainRequest.READ, KeyOverridesCodec.PARAMS, JsonCodecs.RAW,
                        PublishAgainRequest::readAgain)
                .capabilities(XiniServer::announce);
    }

    /**
     * Reports whether a client asks for marks in the messages.
     *
     * @param options its initialization options, or {@code null} when it sent none
     * @return {@code true} only when the option is there and {@code true}
     * @since 0.2.0
     */
    private static boolean asksForMarks(@Nullable final JsonValue options) {
        return options instanceof final JsonObject object
                && JsonBoolean.TRUE.equals(object.find(MARK_INNER_BACKQUOTES));
    }

    /**
     * Adds the announcement of the own requests to the server capabilities.
     *
     * @param capabilities the capabilities so far
     * @return the capabilities with the announcement; every other member is kept
     * @since 0.2.0
     */
    @NotNull
    static JsonObject announce(@NotNull final JsonObject capabilities) {
        final JsonObject.Builder experimental = JsonObject.builder();
        if (capabilities.find(EXPERIMENTAL) instanceof final JsonObject present) {
            present.members().forEach(experimental::put);
        }
        final JsonObject.Builder result = JsonObject.builder();
        capabilities.members().forEach((name, value) -> {
            if (!name.equals(EXPERIMENTAL)) {
                result.put(name, value);
            }
        });
        return result.put(EXPERIMENTAL, experimental
                .put(KeyOverridesRequest.CAPABILITY, true)
                .put(DocumentationRequest.CAPABILITY, true)
                .build()).build();
    }

    /**
     * Answers one request for a text of the XINI library.
     *
     * <p>An address that is malformed, that has another scheme or that names no text of the library has no answer. No
     * such request fails, because an editor may ask for an address it has kept from another version of the server.
     *
     * @param uri requested address
     * @return the text as an unedited document, or {@code null} when the library has none for the address
     * @since 0.2.0
     */
    @Nullable
    private static LspTextDocumentItem libraryText(@NotNull final String uri) {
        final VfsPath path;
        try {
            path = DocumentUris.toPath(uri);
        } catch (final IllegalArgumentException malformed) {
            return null;
        }
        final LibraryPart part = LibraryDocuments.isLibrary(path) ? LibraryTexts.find(path.resource()) : null;
        return part == null ? null : new LspTextDocumentItem(
                path.value(), XiniLanguageFeatures.LANGUAGE_ID, 0, part.text());
    }

    /**
     * Launches one XINI language-server process.
     *
     * <p>With no arguments or with {@code --stdio}, the server uses standard input and protocol-only standard output.
     * {@code --socket=PORT} connects to an editor listening on the optional {@code --host=HOST};
     * {@code --clientProcessId=PID} watches an owning client. Each option may occur at most once. The process exits
     * with status {@code 0} after orderly shutdown and exit, {@code 1} after another session or connection failure, or
     * {@code 2} for invalid arguments.
     *
     * @param args launcher arguments
     * @throws NullPointerException if {@code args} or an element is {@code null}
     * @throws IllegalStateException if the standard streams are already claimed or the server has already run
     */
    @Blocking
    public static void main(@NotNull final String @NotNull [] args) {
        Objects.requireNonNull(args, "args");
        System.exit(LspLauncher.launch(args, builder().build()));
    }
}
