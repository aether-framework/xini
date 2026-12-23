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

import org.eclipse.lsp4j.jsonrpc.json.MessageJsonHandler;
import org.eclipse.lsp4j.jsonrpc.messages.RequestMessage;
import org.eclipse.lsp4j.jsonrpc.messages.ResponseMessage;
import org.eclipse.lsp4j.jsonrpc.services.ServiceEndpoints;
import org.eclipse.lsp4j.TextDocumentIdentifier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests the request as text, through the library the platform reads it with.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The request for overridden keys")
class XiniOverridesServerTest {

    /**
     * Name of the request.
     */
    @NotNull
    private static final String METHOD = "xini/keyOverrides";

    /**
     * Reads and writes messages as the connection of the platform does.
     */
    @NotNull
    private final MessageJsonHandler json =
            new MessageJsonHandler(ServiceEndpoints.getSupportedMethods(XiniOverridesServer.class));

    @Test
    @DisplayName("names the document")
    void namesTheDocument() {
        final RequestMessage request = new RequestMessage();
        request.setId("1");
        request.setMethod(METHOD);
        request.setParams(new XiniOverridesServer.Params(new TextDocumentIdentifier("file:///app.xini")));

        assertEquals("{\"jsonrpc\":\"2.0\",\"id\":\"1\",\"method\":\"xini/keyOverrides\","
                + "\"params\":{\"textDocument\":{\"uri\":\"file:///app.xini\"}}}", this.json.serialize(request));
    }

    @Test
    @DisplayName("reads keys and places in the order of the server")
    void readsAnAnswer() {
        assertEquals(new KeyOverrides(true, List.of(new KeyOverrides.Key("db.port", new KeyOverrides.Place(3, 9, 3, 13),
                        List.of(new KeyOverrides.Target("file:///z.xini", 2, 0),
                                new KeyOverrides.Target("file:///a.xini", 5, 1)),
                        List.of(new KeyOverrides.Target("file:///app.xini", 7, 2))))),
                this.read("""
                        {"complete": true, "keys": [{"name": "db.port",
                         "range": {"start": {"line": 3, "character": 9}, "end": {"line": 3, "character": 13}},
                         "overrides": [
                          {"uri": "file:///z.xini",
                           "range": {"start": {"line": 2, "character": 0}, "end": {"line": 2, "character": 4}}},
                          {"uri": "file:///a.xini",
                           "range": {"start": {"line": 5, "character": 1}, "end": {"line": 5, "character": 5}}}],
                         "overriddenBy": [
                          {"uri": "file:///app.xini",
                           "range": {"start": {"line": 7, "character": 2}, "end": {"line": 7, "character": 6}}}]}]}
                        """));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"keys\": null}", "{\"complete\": false, \"keys\": []}", "{\"keys\": [null, {}]}",
            "{\"keys\": [{\"name\": \"a\"}]}", "{\"keys\": [{\"name\": \"a\", \"range\": {}}]}",
            "{\"keys\": [{\"range\": {\"start\": {\"line\": 0, \"character\": 0}, "
                    + "\"end\": {\"line\": 0, \"character\": 1}}}]}",
            "{\"keys\": [{\"name\": \"a\", \"range\": {\"start\": {\"line\": -1, \"character\": 0}, "
                    + "\"end\": {\"line\": 0, \"character\": 1}}}]}"})
    @DisplayName("takes an answer without a usable key as empty and not complete")
    void takesUnusableAnswersAsEmpty(final String text) {
        assertEquals(new KeyOverrides(false, List.of()), this.read(text));
    }

    @Test
    @DisplayName("skips places that lead nowhere and keeps the others")
    void skipsUnusablePlaces() {
        assertEquals(new KeyOverrides(true, List.of(new KeyOverrides.Key("a", new KeyOverrides.Place(0, 0, 0, 1),
                        List.of(new KeyOverrides.Target("file:///b.xini", 1, 2)), List.of()))),
                this.read("""
                        {"complete": true, "keys": [{"name": "a",
                         "range": {"start": {"line": 0, "character": 0}, "end": {"line": 0, "character": 1}},
                         "overrides": [null, {"uri": "file:///x.xini"},
                          {"range": {"start": {"line": 1, "character": 2}, "end": {"line": 1, "character": 3}}},
                          {"uri": "file:///b.xini",
                           "range": {"start": {"line": 1, "character": 2}, "end": {"line": 1, "character": 3}}}],
                         "overriddenBy": null}]}
                        """));
    }

    /**
     * Reads an answer as the platform does.
     *
     * @param result answer as JSON
     * @return the answer in the types of the plugin
     */
    @NotNull
    private KeyOverrides read(@NotNull final String result) {
        this.json.setMethodProvider(id -> METHOD);
        final ResponseMessage message = (ResponseMessage) this.json.parseMessage(
                "{\"jsonrpc\": \"2.0\", \"id\": \"1\", \"result\": " + result + "}");
        return ((XiniOverridesServer.Answer) message.getResult()).read();
    }
}
