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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import de.splatgames.aether.xini.lsp.XiniServer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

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
     * An editor that takes changes with an action.
     */
    @NotNull
    private static final JsonObject CLIENT = JsonFields.requireObject(Json.parse("""
            {"workspace": {"workspaceEdit": {"documentChanges": true}}, "textDocument": {"codeAction": {
             "isPreferredSupport": true, "codeActionLiteralSupport": {"codeActionKind": {
             "valueSet": ["quickfix", "refactor.rewrite", "refactor.inline"]}}}}}
            """));

    /**
     * The address of the workspace folder, with a slash at the end.
     */
    @NotNull
    private final String folder;

    /**
     * The client's side of the connection.
     */
    @NotNull
    private final JsonRpcEndpoint client;

    /**
     * A file address up to and including its drive letter.
     */
    @NotNull
    private static final Pattern DRIVE = Pattern.compile("file:///([A-Za-z]):");

    /**
     * The latest messages of every address, as the server sent them.
     */
    @NotNull
    private final Map<String, JsonArray> messages = new ConcurrentHashMap<>();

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
                .fallbackNotification(sent -> {
                    if (sent.method().equals("textDocument/publishDiagnostics")) {
                        this.publish(JsonFields.requireObject(sent.params()));
                    }
                })
                .fallbackRequest(_ -> RpcWork.result(JsonNull.INSTANCE))
                .build();
        this.client.start();
        Thread.ofPlatform().daemon(true).name("conformance-language-server")
                .start(() -> XiniServer.builder(EditorHost.features()).build().run(pair.left()));
        this.request("initialize", JsonObject.builder()
                .put("processId", JsonNull.INSTANCE)
                .put("rootUri", this.folder)
                .put("capabilities", CLIENT)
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
     * Renames the name at an offset of an open document.
     *
     * @param file the file, relative to the folder with slashes
     * @param text the text of the file
     * @param offset the offset of the caret
     * @param newName the new name
     * @return the answer
     * @throws AssertionError if the server does not answer
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    Renaming rename(@NotNull final String file, @NotNull final String text, final int offset,
                    @NotNull final String newName) {
        final String before = text.substring(0, offset);
        final int line = (int) before.chars().filter(character -> character == '\n').count();
        final JsonObject parameters = JsonObject.builder()
                .put("textDocument", JsonObject.builder().put("uri", this.folder + file).build())
                .put("position", Json.parse("{\"line\": " + line + ", \"character\": "
                        + (offset - before.lastIndexOf('\n') - 1) + "}"))
                .put("newName", newName)
                .build();
        final JsonValue answer;
        try {
            answer = this.client.request("textDocument/rename", parameters).result()
                    .get(ANSWER_SECONDS, TimeUnit.SECONDS);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("the rename was interrupted", interrupted);
        } catch (final ExecutionException failure) {
            if (failure.getCause() instanceof final RpcException refused) {
                return new Renaming(relative(this.folder, refused.error().message()), Map.of());
            }
            throw new AssertionError("the rename failed", failure);
        } catch (final TimeoutException late) {
            throw new AssertionError("the rename took too long", late);
        }
        final Map<String, List<JsonObject>> edits = new TreeMap<>();
        if (answer instanceof final JsonObject changes) {
            for (final JsonObject document : objects(changes, "documentChanges")) {
                final JsonObject named = JsonFields.requireObject(
                        JsonFields.require(document, "textDocument", JsonCodecs.RAW));
                edits.put(relative(this.folder, JsonFields.require(named, "uri", JsonCodecs.STRING)),
                        objects(document, "edits"));
            }
        }
        return new Renaming(null, edits);
    }

    /**
     * Takes the folder out of the addresses in a text. As Windows does, this ignores the case of a drive letter: the
     * server writes a file that the client has not opened with a lower-case one, and the folder was built from a path,
     * which writes it in upper case.
     *
     * @param folder the address of the folder, ending in a slash
     * @param text an address or a text with addresses
     * @return the text with every file of the folder named relative to it
     */
    @NotNull
    static String relative(@NotNull final String folder, @NotNull final String text) {
        return upperDrive(text).replace(upperDrive(folder), "");
    }

    /**
     * Writes the drive letter of every file address in a text in upper case.
     *
     * <p>{@code DriveLetters.upper} of the tests of {@code xini-lsp} does the same, and {@code UsesSearch.upperDrive}
     * of its main sources for a path in a message. A change of one of the three is checked against the other two.
     *
     * @param text the text
     * @return the text with upper-case drive letters
     */
    @NotNull
    private static String upperDrive(@NotNull final String text) {
        return DRIVE.matcher(text)
                .replaceAll(found -> "file:///" + found.group(1).toUpperCase(Locale.ROOT) + ':');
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
            text.append(relation).append(relative(this.folder, JsonFields.require(place, "uri", JsonCodecs.STRING)))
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
     * Keeps the messages of one address.
     *
     * @param sent the address and its messages
     */
    private void publish(@NotNull final JsonObject sent) {
        synchronized (this.messages) {
            this.messages.put(JsonFields.require(sent, "uri", JsonCodecs.STRING),
                    (JsonArray) JsonFields.require(sent, "diagnostics", JsonCodecs.RAW));
            this.messages.notifyAll();
        }
    }

    /**
     * Waits for the messages of a file that was shown.
     *
     * <p>A file that includes this one reports messages of it as well, and the server sends them on their own when they
     * are ready first. The wait therefore ends with a message that only the check of the file itself reports.
     *
     * @param file file name inside the workspace
     * @param own code that only the check of the file itself reports
     * @return the messages
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<Message> messages(@NotNull final String file, @NotNull final String own) {
        Objects.requireNonNull(own, "own");
        final String address = this.folder + Objects.requireNonNull(file, "file");
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(ANSWER_SECONDS);
        synchronized (this.messages) {
            while (true) {
                final JsonArray latest = this.messages.get(address);
                final List<Message> sent = latest == null ? List.of() : Message.list(latest);
                if (sent.stream().anyMatch(message -> message.code().equals(own))) {
                    return sent;
                }
                final long left = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime());
                assertThat(left).as("time left for the messages of %s", file).isPositive();
                try {
                    this.messages.wait(left);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("the wait was interrupted", interrupted);
                }
            }
        }
    }

    /**
     * Counts the messages of a file with one code, also those that {@link Message} leaves out.
     *
     * @param file file name inside the workspace
     * @param code the code
     * @return how many the server sent last
     * @throws NullPointerException if an argument is {@code null}
     */
    long count(@NotNull final String file, @NotNull final String code) {
        Objects.requireNonNull(code, "code");
        synchronized (this.messages) {
            return Objects.requireNonNull(this.messages.get(this.folder + Objects.requireNonNull(file, "file")),
                    "the messages of the file").elements().stream().map(JsonFields::requireObject)
                    .filter(one -> JsonFields.require(one, "code", JsonCodecs.STRING).equals(code)).count();
        }
    }

    /**
     * Asks for the quick fixes of a whole file.
     *
     * @param file file name inside the workspace
     * @param text the text of the file
     * @return the quick fixes
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<Action> quickFixes(@NotNull final String file, @NotNull final String text) {
        final String address = this.folder + Objects.requireNonNull(file, "file");
        final String lines = "{\"start\": {\"line\": 0, \"character\": 0}, \"end\": {\"line\": "
                + Objects.requireNonNull(text, "text").lines().count() + ", \"character\": 0}}";
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(ANSWER_SECONDS);
        while (true) {
            final JsonArray shown;
            synchronized (this.messages) {
                shown = Objects.requireNonNull(this.messages.get(address), "the messages of the file");
            }
            final JsonValue answer = this.request("textDocument/codeAction", JsonObject.builder()
                    .put("textDocument", JsonObject.builder().put("uri", address).build())
                    .put("range", Json.parse(lines))
                    .put("context", JsonObject.builder().put("diagnostics", shown)
                            .put("only", Json.parse("[\"quickfix\"]")).build())
                    .build());
            final List<JsonObject> actions = answer instanceof final JsonArray sent
                    ? sent.elements().stream().map(JsonFields::requireObject).toList() : List.of();
            // the server names no message that it has replaced since, so ask again with the new ones
            if (actions.stream().allMatch(action -> JsonFields.find(action, "diagnostics", JsonCodecs.RAW) != null)) {
                return actions.stream().map(action -> Action.of(action, address, text)).toList();
            }
            assertThat(System.nanoTime()).as("end of the wait for the fixes of %s", file).isLessThan(end);
        }
    }

    /**
     * Asks for the changes of a selection that repair nothing.
     *
     * @param file the file, relative to the folder with slashes
     * @param text the text of the file
     * @param start where the selection begins
     * @param end where it ends
     * @return the changes
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<Action> rewrites(@NotNull final String file, @NotNull final String text, final int start, final int end) {
        final JsonValue answer = this.request("textDocument/codeAction", JsonObject.builder()
                .put("textDocument", JsonObject.builder()
                        .put("uri", this.folder + Objects.requireNonNull(file, "file")).build())
                .put("range", JsonObject.builder().put("start", position(text, start)).put("end", position(text, end))
                        .build())
                .put("context", Json.parse(
                        "{\"diagnostics\": [], \"only\": [\"refactor.rewrite\", \"refactor.inline\"]}"))
                .build());
        return answer instanceof final JsonArray sent ? sent.elements().stream().map(JsonFields::requireObject)
                .map(action -> Action.of(action, this.folder + file, text)).toList() : List.of();
    }

    /**
     * Asks where the name at a place is declared.
     *
     * @param file the file, relative to the folder with slashes
     * @param text the text of the file
     * @param offset the place
     * @return the places of the declarations, each as the name of the file and the position; empty for no name
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<String> declarations(@NotNull final String file, @NotNull final String text, final int offset) {
        final JsonValue answer = this.request("textDocument/definition", JsonObject.builder()
                .put("textDocument", JsonObject.builder()
                        .put("uri", this.folder + Objects.requireNonNull(file, "file")).build())
                .put("position", position(text, offset))
                .build());
        final List<JsonValue> places = switch (answer) {
            case final JsonArray sent -> sent.elements();
            case final JsonObject sent -> List.of(sent);
            default -> List.of();
        };
        return places.stream().map(JsonFields::requireObject).map(place -> {
            final String address = JsonFields.require(place, "uri", JsonCodecs.STRING);
            return address.substring(address.lastIndexOf('/') + 1) + ' ' + position(JsonFields.requireObject(
                    JsonFields.require(place, "range", JsonCodecs.RAW)), "start");
        }).toList();
    }

    /**
     * Writes a place as the protocol does.
     *
     * @param text the text of the file
     * @param offset the place
     * @return the position
     */
    @NotNull
    private static JsonValue position(@NotNull final String text, final int offset) {
        final String before = text.substring(0, offset);
        return Json.parse("{\"line\": " + before.chars().filter(character -> character == '\n').count()
                + ", \"character\": " + (offset - before.lastIndexOf('\n') - 1) + "}");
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

    /**
     * One message of the server.
     *
     * @param code its code
     * @param text its text
     * @param error whether it is an error
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Message(@NotNull String code, @NotNull String text, boolean error) {

        /**
         * Reads messages, without those that repeat a message as an including file sees it, and without the hints at
         * names that nothing uses, that the library has too or that are redundant. Either file may be checked first,
         * and only its own check knows them. The folder of a file that a message names is left out, so that the
         * messages of two folders can be compared.
         *
         * @param sent the messages as the server sent them
         * @return the messages
         */
        @NotNull
        @Unmodifiable
        private static List<Message> list(@NotNull final JsonArray sent) {
            return sent.elements().stream().map(JsonFields::requireObject)
                    .filter(one -> !JsonFields.require(one, "message", JsonCodecs.STRING)
                            .contains(" is included from here")
                            && !Set.of("XINI7202", "XINI7205", "XINI7206")
                            .contains(JsonFields.require(one, "code", JsonCodecs.STRING)))
                    .map(one -> new Message(JsonFields.require(one, "code", JsonCodecs.STRING),
                            JsonFields.require(one, "message", JsonCodecs.STRING).lines().findFirst().orElse("")
                                    .replaceAll("file:\\S*/", ""),
                            JsonFields.require(one, "severity", JsonCodecs.INT) == 1)).toList();
        }
    }

    /**
     * One replaced part of a text.
     *
     * @param start where it begins
     * @param end where it ends
     * @param length the length of the new text
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Replaced(int start, int end, int length) {
    }

    /**
     * One quick fix.
     *
     * @param title its title
     * @param preferred whether the server recommends it
     * @param repairs the messages that it is offered for
     * @param changed the text behind the change
     * @param edits where the change is made, ascending
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Action(@NotNull String title, boolean preferred, @NotNull @Unmodifiable List<Message> repairs,
                  @NotNull String changed, @NotNull @Unmodifiable List<Replaced> edits) {

        /**
         * Finds a place of the text in the changed text.
         *
         * @param offset the place
         * @return the place in the changed text, or -1 when the text there is replaced
         */
        int moved(final int offset) {
            int shift = 0;
            for (final Replaced edit : this.edits) {
                if (edit.end() <= offset) {
                    shift += edit.length() - (edit.end() - edit.start());
                } else if (edit.start() <= offset) {
                    return -1;
                }
            }
            return offset + shift;
        }

        /**
         * Tells whether the change wrote what stands at a place.
         *
         * @param offset the place in the changed text
         * @return whether it is part of a new text
         */
        boolean isNew(final int offset) {
            int shift = 0;
            for (final Replaced edit : this.edits) {
                final int start = edit.start() + shift;
                if (start <= offset && offset < start + edit.length()) {
                    return true;
                }
                shift += edit.length() - (edit.end() - edit.start());
            }
            return false;
        }

        /**
         * Reads a quick fix and applies its change, character by character as it is sent.
         *
         * <p>A quick fix that changes another file, such as one that declares a missing function in a module, keeps
         * the text of the asked file as it is.
         *
         * @param sent the quick fix as the server sent it
         * @param address the address of the asked file
         * @param text the text of the file
         * @return the quick fix
         */
        @NotNull
        private static Action of(@NotNull final JsonObject sent, @NotNull final String address,
                                 @NotNull final String text) {
            final List<JsonObject> documents = objects(JsonFields.requireObject(
                    JsonFields.require(sent, "edit", JsonCodecs.RAW)), "documentChanges");
            assertThat(documents).hasSize(1);
            final JsonObject document = documents.getFirst();
            final boolean here = address.equals(JsonFields.require(JsonFields.requireObject(
                    JsonFields.require(document, "textDocument", JsonCodecs.RAW)), "uri", JsonCodecs.STRING));
            final List<JsonObject> edits = here ? objects(document, "edits") : List.of();
            final JsonValue repairs = JsonFields.find(sent, "diagnostics", JsonCodecs.RAW);
            return new Action(JsonFields.require(sent, "title", JsonCodecs.STRING),
                    Boolean.TRUE.equals(JsonFields.find(sent, "isPreferred", JsonCodecs.BOOLEAN)),
                    repairs == null ? List.of() : Message.list((JsonArray) repairs), apply(text, edits),
                    edits.stream().map(edit -> new Replaced(offset(text, edit, "start"), offset(text, edit, "end"),
                            JsonFields.require(edit, "newText", JsonCodecs.STRING).length()))
                            .sorted(Comparator.comparingInt(Replaced::start)).toList());
        }

        /**
         * Applies edits, character by character as they are sent.
         *
         * @param text the text of the file
         * @param sent the edits
         * @return the changed text
         */
        @NotNull
        private static String apply(@NotNull final String text, @NotNull final List<JsonObject> sent) {
            final List<JsonObject> edits = new ArrayList<>(sent);
            edits.sort(Comparator.comparingInt((JsonObject edit) -> offset(text, edit, "start")).reversed());
            final StringBuilder changed = new StringBuilder(text);
            for (final JsonObject edit : edits) {
                changed.replace(offset(text, edit, "start"), offset(text, edit, "end"),
                        JsonFields.require(edit, "newText", JsonCodecs.STRING));
            }
            return changed.toString();
        }

        /**
         * Finds one end of an edit in the text.
         *
         * @param text the text
         * @param edit the edit
         * @param end {@code start} or {@code end}
         * @return the offset
         */
        private static int offset(@NotNull final String text, @NotNull final JsonObject edit,
                                  @NotNull final String end) {
            final JsonObject position = JsonFields.requireObject(JsonFields.require(JsonFields.requireObject(
                    JsonFields.require(edit, "range", JsonCodecs.RAW)), end, JsonCodecs.RAW));
            int start = 0;
            for (int line = JsonFields.require(position, "line", JsonCodecs.INT); line > 0; line--) {
                start = text.indexOf('\n', start) + 1;
            }
            return start + JsonFields.require(position, "character", JsonCodecs.INT);
        }
    }

    /**
     * The answer to a rename.
     *
     * @param refusal the message of a refusal, or {@code null} when the server sent changes
     * @param edits the changes by file, relative to the folder with slashes
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Renaming(@Nullable String refusal, @NotNull Map<String, List<JsonObject>> edits) {

        /**
         * Applies the changes.
         *
         * @param texts the texts by file
         * @return every text by file, the changed ones changed
         * @throws NullPointerException if {@code texts} is {@code null} or lacks a changed file
         */
        @NotNull
        Map<String, String> applied(@NotNull final Map<String, String> texts) {
            final Map<String, String> changed = new TreeMap<>(texts);
            this.edits.forEach((file, sent) -> changed.put(file, Action.apply(
                    Objects.requireNonNull(texts.get(file), file), sent)));
            return changed;
        }

        /**
         * Renders the answer.
         *
         * @return {@code refused: } and the message, or a line per file and one per change below it, one-based
         */
        @NotNull
        String render() {
            if (this.refusal != null) {
                return "refused: " + this.refusal + '\n';
            }
            final StringBuilder text = new StringBuilder();
            this.edits.forEach((file, sent) -> {
                text.append('[').append(file).append("]\n");
                sent.stream().sorted(Comparator.comparingInt((JsonObject edit) -> start(edit, "line"))
                        .thenComparingInt(edit -> start(edit, "character"))).forEach(edit ->
                        text.append("  ").append(range(edit)).append(" \"")
                                .append(JsonFields.require(edit, "newText", JsonCodecs.STRING)).append("\"\n"));
            });
            return text.toString();
        }

        /**
         * Reads a number of the start of a change.
         *
         * @param edit the change
         * @param member {@code line} or {@code character}
         * @return the number
         */
        private static int start(@NotNull final JsonObject edit, @NotNull final String member) {
            return JsonFields.require(JsonFields.requireObject(JsonFields.require(JsonFields.requireObject(
                    JsonFields.require(edit, "range", JsonCodecs.RAW)), "start", JsonCodecs.RAW)), member,
                    JsonCodecs.INT);
        }
    }
}
