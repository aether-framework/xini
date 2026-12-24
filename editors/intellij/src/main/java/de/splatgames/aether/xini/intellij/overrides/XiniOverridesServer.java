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

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClient;
import org.eclipse.lsp4j.TextDocumentIdentifier;
import org.eclipse.lsp4j.jsonrpc.services.JsonRequest;
import org.eclipse.lsp4j.services.LanguageServer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The language server with the requests that only XINI has.
 *
 * <p>The platform speaks to a language server through LSP4J and creates the connection from this interface. It is the
 * only type of the plugin that names LSP4J, which the platform may replace one day:
 * the static methods take and return nothing of it, and the answers have types of their own.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public interface XiniOverridesServer extends LanguageServer {

    /**
     * Longest time to wait for an answer in milliseconds. The server ends a long search by itself before that.
     */
    int TIMEOUT_MILLIS = 5_000;

    /**
     * Longest time to wait for a search in the whole workspace in milliseconds.
     */
    int SEARCH_MILLIS = 15_000;

    /**
     * Asks which keys of a document override another one and which are overridden.
     *
     * @param params the document
     * @return the answer of the server
     */
    @JsonRequest("xini/keyOverrides")
    @NotNull
    CompletableFuture<Answer> keyOverrides(@NotNull Params params);

    /**
     * Asks for the declaration and the uses of a name.
     *
     * @param params the place of the name
     * @return the places, {@code null} for a document that the server does not know
     */
    @JsonRequest("xini/uses")
    @NotNull
    CompletableFuture<@Nullable List<@Nullable Location>> usesOfName(@NotNull NameParams params);

    /**
     * Asks which files a rename would change. Nothing is changed.
     *
     * @param params the place of the name and the new name
     * @return the addresses of the files, {@code null} when the rename is refused
     */
    @JsonRequest("xini/renameFiles")
    @NotNull
    CompletableFuture<@Nullable List<String>> filesOfRename(@NotNull NameParams params);

    /**
     * Asks a running server once and waits for its answer. Needs a background thread without read access.
     *
     * @param client client of the server
     * @param file the document
     * @return the answer, or {@code null} when the server does not run, needs too long or answers with an error
     * @throws com.intellij.openapi.progress.ProcessCanceledException if the caller is cancelled while it waits
     */
    @Nullable
    static KeyOverrides ask(@NotNull final LspClient client, @NotNull final VirtualFile file) {
        final Params params = new Params(client.getDocumentIdentifier(file));
        final Answer answer = client.sendRequestSync(TIMEOUT_MILLIS,
                server -> ((XiniOverridesServer) server).keyOverrides(params));
        return answer == null ? null : answer.read();
    }

    /**
     * Asks for the declaration and the uses of a name and waits for the answer. Needs a background thread without read
     * access.
     *
     * @param client client of the server
     * @param file the document
     * @param line line of the name, counted from 0
     * @param character character in the line, counted from 0
     * @return the places, or {@code null} when the server needs too long or answers with an error
     * @throws com.intellij.openapi.progress.ProcessCanceledException if the caller is cancelled while it waits
     */
    @Nullable
    static List<Use> uses(@NotNull final LspClient client, @NotNull final VirtualFile file, final int line,
                          final int character) {
        final NameParams params = new NameParams(client.getDocumentIdentifier(file), line, character, null);
        final List<@Nullable Location> places = client.sendRequestSync(SEARCH_MILLIS,
                server -> ((XiniOverridesServer) server).usesOfName(params));
        if (places == null) {
            return null;
        }
        final List<Use> uses = new ArrayList<>();
        for (final Location place : places) {
            if (place != null && place.uri != null && Answer.isRange(place.range)) {
                final Position start = place.range.start;
                final Position end = place.range.end;
                uses.add(new Use(place.uri, start.line, start.character, end.line, end.character));
            }
        }
        return uses;
    }

    /**
     * Asks which files a rename would change and waits for the answer. Nothing is changed. Needs a background thread
     * without read access.
     *
     * @param client client of the server
     * @param file the document
     * @param line line of the name, counted from 0
     * @param character character in the line, counted from 0
     * @param name the new name
     * @return the addresses of the files, or {@code null} when the server needs too long or refuses
     * @throws com.intellij.openapi.progress.ProcessCanceledException if the caller is cancelled while it waits
     */
    @Nullable
    static List<String> renamed(@NotNull final LspClient client, @NotNull final VirtualFile file, final int line,
                                final int character, @NotNull final String name) {
        final NameParams params = new NameParams(client.getDocumentIdentifier(file), line, character, name);
        final List<String> addresses = client.sendRequestSync(SEARCH_MILLIS,
                server -> ((XiniOverridesServer) server).filesOfRename(params));
        return addresses == null ? null : List.copyOf(addresses);
    }

    /**
     * A place with a name.
     *
     * @param address address of the file
     * @param line line of the start, counted from 0
     * @param character character of the start in its line, counted from 0
     * @param endLine line of the end, counted from 0
     * @param endCharacter character of the end in its line, which does not belong to the name
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Use(@NotNull String address, int line, int character, int endLine, int endCharacter) {
    }

    /**
     * Parameters of the request. The field is written as JSON under its name.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Params {

        /**
         * The document.
         */
        @NotNull
        final TextDocumentIdentifier textDocument;

        /**
         * Creates the parameters.
         *
         * @param textDocument the document
         */
        Params(@NotNull final TextDocumentIdentifier textDocument) {
            this.textDocument = textDocument;
        }
    }

    /**
     * Parameters of the requests about a name. The fields are written as JSON under their names.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class NameParams {

        /**
         * The document.
         */
        @NotNull
        final TextDocumentIdentifier textDocument;

        /**
         * The place of the name.
         */
        @NotNull
        final Position position;

        /**
         * The new name, or {@code null} when the request takes none.
         */
        @Nullable
        final String newName;

        /**
         * Creates the parameters.
         *
         * @param textDocument the document
         * @param line line of the name, counted from 0
         * @param character character in the line, counted from 0
         * @param newName the new name, or {@code null} when the request takes none
         */
        NameParams(@NotNull final TextDocumentIdentifier textDocument, final int line, final int character,
                   @Nullable final String newName) {
            this.textDocument = textDocument;
            this.position = new Position();
            this.position.line = line;
            this.position.character = character;
            this.newName = newName;
        }
    }

    /**
     * Answer of the server. The fields are filled from JSON, so each of them may be missing.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Answer {

        /**
         * Whether the server has read every file that matters.
         */
        boolean complete;

        /**
         * The keys in the order of the document.
         */
        @Nullable
        List<@Nullable Key> keys;

        /**
         * Creates an empty answer, which is then filled.
         */
        Answer() {
        }

        /**
         * Returns the answer in the types of the plugin, without the entries that do not have the documented form.
         *
         * @return the usable part of the answer
         */
        @NotNull
        KeyOverrides read() {
            final List<KeyOverrides.Key> read = new ArrayList<>();
            for (final Key key : this.keys == null ? List.<Key>of() : this.keys) {
                if (key != null && key.name != null && isRange(key.range)) {
                    final Position start = key.range.start;
                    final Position end = key.range.end;
                    read.add(new KeyOverrides.Key(key.name, new KeyOverrides.Place(start.line,
                            start.character, end.line, end.character), targets(key.overrides),
                            targets(key.overriddenBy)));
                }
            }
            return new KeyOverrides(this.complete, read);
        }

        /**
         * Returns the places of a list, without those that lead nowhere.
         *
         * @param locations places of the answer, or {@code null} when the list is missing
         * @return the usable places in the same order
         */
        @NotNull
        private static List<KeyOverrides.Target> targets(@Nullable final List<@Nullable Location> locations) {
            final List<KeyOverrides.Target> targets = new ArrayList<>();
            for (final Location location : locations == null ? List.<Location>of() : locations) {
                if (location != null && location.uri != null && isRange(location.range)) {
                    final Position start = location.range.start;
                    targets.add(new KeyOverrides.Target(location.uri, start.line, start.character));
                }
            }
            return targets;
        }

        /**
         * Tells whether a range has both ends and no negative number.
         *
         * @param range range of the answer
         * @return whether it can be used
         */
        private static boolean isRange(@Nullable final Range range) {
            return range != null && isPosition(range.start) && isPosition(range.end);
        }

        /**
         * Tells whether a position is there and has no negative number.
         *
         * @param position position of the answer
         * @return whether it can be used
         */
        private static boolean isPosition(@Nullable final Position position) {
            return position != null && position.line >= 0 && position.character >= 0;
        }
    }

    /**
     * One key of the answer.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Key {

        /**
         * Full name of the key.
         */
        @Nullable
        String name;

        /**
         * Last part of the name in the document.
         */
        @Nullable
        Range range;

        /**
         * Places that the key overrides, the nearest first.
         */
        @Nullable
        List<@Nullable Location> overrides;

        /**
         * Places that override the key, the nearest first.
         */
        @Nullable
        List<@Nullable Location> overriddenBy;

        /**
         * Creates an empty key, which is then filled.
         */
        Key() {
        }
    }

    /**
     * A place in a file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Location {

        /**
         * Address of the file.
         */
        @Nullable
        String uri;

        /**
         * The part of the file.
         */
        @Nullable
        Range range;

        /**
         * Creates an empty place, which is then filled.
         */
        Location() {
        }
    }

    /**
     * A part of a file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Range {

        /**
         * Its start.
         */
        @Nullable
        Position start;

        /**
         * Its end, which does not belong to it.
         */
        @Nullable
        Position end;

        /**
         * Creates an empty range, which is then filled.
         */
        Range() {
        }
    }

    /**
     * A position in a file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Position {

        /**
         * Line, counted from 0.
         */
        int line;

        /**
         * Character in the line, counted from 0.
         */
        int character;

        /**
         * Creates the start of a file, which is then filled.
         */
        Position() {
        }
    }
}
