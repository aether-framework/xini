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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import de.splatgames.aether.xini.lsp.XiniServer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs the XINI language server on one workspace folder and speaks its protocol, as an editor does.
 *
 * <p>Every request has a bound of its own, so a server that does not answer fails the case.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class EditorServer implements AutoCloseable {

    /**
     * Longest wait for one answer, in seconds.
     */
    private static final int ANSWER_SECONDS = 30;

    /**
     * Address of the workspace folder, with a slash at the end.
     */
    @NotNull
    private final String folder;

    /**
     * The client's side of the connection.
     */
    @NotNull
    private final JsonRpcEndpoint client;

    /**
     * Starts and initializes a server.
     *
     * @param folder the workspace folder
     */
    private EditorServer(@NotNull final Path folder) {
        final String address = folder.toUri().toString();
        this.folder = address.endsWith("/") ? address : address + '/';
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        this.client = JsonRpcEndpoint.builder(pair.right())
                .fallbackNotification(_ -> {
                })
                .fallbackRequest(_ -> RpcWork.result(JsonNull.INSTANCE))
                .build();
        this.client.start();
        Thread.ofPlatform().daemon(true).name("conformance-language-server")
                .start(() -> XiniServer.builder().build().run(pair.left()));
        this.request("initialize", JsonObject.builder()
                .put("processId", JsonNull.INSTANCE)
                .put("rootUri", this.folder)
                .put("capabilities", JsonObject.empty())
                .build());
        this.client.notify("initialized", JsonObject.empty());
    }

    /**
     * Starts and initializes a server.
     *
     * @param folder the workspace folder
     * @return the running server, to be closed by the caller
     * @throws NullPointerException if {@code folder} is {@code null}
     */
    @NotNull
    static EditorServer open(@NotNull final Path folder) {
        return new EditorServer(Objects.requireNonNull(folder, "folder"));
    }

    /**
     * Opens a document with the text of the editor.
     *
     * @param file the file, relative to the folder with slashes
     * @param text the text
     * @throws NullPointerException if an argument is {@code null}
     */
    void show(@NotNull final String file, @NotNull final String text) {
        this.client.notify("textDocument/didOpen", JsonObject.builder().put("textDocument", JsonObject.builder()
                .put("uri", this.folder + file)
                .put("languageId", "xini")
                .put("version", 1)
                .put("text", text)
                .build()).build());
    }

    /**
     * Closes a document, so that its text on disk counts again.
     *
     * @param file the file, relative to the folder with slashes
     * @throws NullPointerException if {@code file} is {@code null}
     */
    void hide(@NotNull final String file) {
        this.client.notify("textDocument/didClose", this.document(file));
    }

    /**
     * Renders which keys of an open document override another occurrence and which are overridden.
     *
     * @param file the file, relative to the folder with slashes
     * @return a line with the file, then one per key and one per relation, with one-based lines and UTF-16 columns
     * @throws AssertionError if the server does not answer
     */
    @NotNull
    String overrides(@NotNull final String file) {
        final JsonObject answer = JsonFields.requireObject(this.request("xini/keyOverrides", this.document(file)));
        final StringBuilder text = new StringBuilder().append('[').append(file).append(']')
                .append(JsonFields.require(answer, "complete", JsonCodecs.BOOLEAN) ? "" : " not complete").append('\n');
        for (final JsonObject key : objects(answer, "keys")) {
            text.append(JsonFields.require(key, "name", JsonCodecs.STRING)).append(' ').append(range(key)).append('\n');
            this.places(text, "  overrides ", objects(key, "overrides"));
            this.places(text, "  overridden by ", objects(key, "overriddenBy"));
        }
        return text.toString();
    }

    /**
     * Appends one line per place.
     *
     * @param text receives the lines
     * @param relation the start of each line
     * @param places the places
     */
    private void places(@NotNull final StringBuilder text, @NotNull final String relation,
                        @NotNull final List<JsonObject> places) {
        for (final JsonObject place : places) {
            text.append(relation).append(JsonFields.require(place, "uri", JsonCodecs.STRING).replace(this.folder, ""))
                    .append(' ').append(range(place)).append('\n');
        }
    }

    /**
     * Reads a member that is an array of objects.
     *
     * @param object the object
     * @param name the name of the member
     * @return the elements
     */
    @NotNull
    @Unmodifiable
    private static List<JsonObject> objects(@NotNull final JsonObject object, @NotNull final String name) {
        return JsonFields.require(object, name, JsonCodecs.listOf(JsonCodecs.RAW)).stream()
                .map(JsonFields::requireObject)
                .toList();
    }

    /**
     * Renders the member {@code range} of an object.
     *
     * @param object the object
     * @return {@code L:C-L:C}, one-based
     */
    @NotNull
    private static String range(@NotNull final JsonObject object) {
        final JsonObject range = JsonFields.requireObject(JsonFields.require(object, "range", JsonCodecs.RAW));
        return position(range, "start") + '-' + position(range, "end");
    }

    /**
     * Renders one end of a range.
     *
     * @param range the range
     * @param end the name of the member
     * @return {@code L:C}, one-based
     */
    @NotNull
    private static String position(@NotNull final JsonObject range, @NotNull final String end) {
        final JsonObject position = JsonFields.requireObject(JsonFields.require(range, end, JsonCodecs.RAW));
        return (JsonFields.require(position, "line", JsonCodecs.INT) + 1) + ":"
                + (JsonFields.require(position, "character", JsonCodecs.INT) + 1);
    }

    /**
     * Makes the parameters that name one document.
     *
     * @param file the file, relative to the folder with slashes
     * @return the parameters
     */
    @NotNull
    private JsonObject document(@NotNull final String file) {
        return JsonObject.builder()
                .put("textDocument", JsonObject.builder().put("uri", this.folder + file).build())
                .build();
    }

    /**
     * Sends a request and waits for its result.
     *
     * @param method the method
     * @param parameters the parameters
     * @return the result
     * @throws AssertionError if it fails or takes too long
     */
    @NotNull
    private JsonValue request(@NotNull final String method, @NotNull final JsonObject parameters) {
        try {
            return this.client.request(method, parameters).result().get(ANSWER_SECONDS, TimeUnit.SECONDS);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(method + " was interrupted", interrupted);
        } catch (final ExecutionException | TimeoutException failure) {
            throw new AssertionError(method + " failed", failure);
        }
    }

    /**
     * Shuts the server down and ends the connection.
     */
    @Override
    public void close() {
        try (this.client) {
            this.client.request("shutdown", null).result().get(ANSWER_SECONDS, TimeUnit.SECONDS);
            this.client.notify("exit", null);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (final ExecutionException | TimeoutException failure) {
            throw new AssertionError("shutdown failed", failure);
        }
    }
}
