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

package de.splatgames.aether.xini.intellij;

import de.splatgames.aether.xini.intellij.overrides.XiniOverridesServer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the reading of a documentation, also against the bundled server.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The parts of a documentation")
class XiniPageTest {

    @Test
    @DisplayName("has the method and the parameters the server reads")
    void asksAsTheServerReads() throws NoSuchMethodException {
        final String request = List.of(XiniOverridesServer.class
                .getMethod("documentation", XiniOverridesServer.PlaceParams.class).getAnnotations()).toString();

        assertTrue(request.contains("\"xini/documentation\""), request);
        assertEquals(List.of("position", "textDocument"),
                Arrays.stream(XiniOverridesServer.PlaceParams.class.getDeclaredFields()).map(Field::getName).sorted()
                        .toList());
        assertEquals(List.of("character", "line"),
                Arrays.stream(XiniOverridesServer.Position.class.getDeclaredFields()).map(Field::getName).sorted()
                        .toList());
    }

    @Test
    @DisplayName("are those that the server writes")
    void readsWhatTheServerWrites(@NotNull @TempDir final Path folder) throws IOException {
        final String uri = folder.resolve("shop.xini").toUri().toString();
        try (ServerProcess server = new ServerProcess()) {
            final Object answer = XiniJson.parse(server.ask(uri, """
                    #xini 1.1
                    #scripts allow
                    [prices]
                    /// Adds the costs.
                    /// @param total the sum
                    fn shipping(total: int) -> int = total + 5
                    """, "xini/documentation", 5, 4));
            final XiniPage page = XiniPage.read(((Map<?, ?>) answer).get("result"));

            assertEquals("function", page.kind());
            assertEquals(new XiniPage.Place("shop.xini › [prices]", new XiniPage.Target(uri, 2, 1)), page.place());
            assertEquals("fn shipping(total: int) -> int", page.signature());
            assertEquals(new XiniPage.Token(3, 11, "function", List.of("declaration"), null), page.tokens().get(1));
            assertEquals("Adds the costs.", page.text());
            assertEquals(List.of(new XiniPage.Row("Params", List.of(
                    new XiniPage.Entry("total", "the sum", null, false)))), page.rows());
            assertEquals(new XiniPage.Place("shop.xini, line 6", new XiniPage.Target(uri, 5, 3)), page.foot());
            assertNull(page.since());
        }
    }

    @Test
    @DisplayName("skips words that overlap or end outside the declaration, and rows without a fact")
    void skipsWhatDoesNotFit() {
        final XiniPage page = XiniPage.read(XiniJson.parse("""
                {"signature": {"text": "a = 1", "tokens": [{"start": 0, "end": 1, "type": "property"},
                    {"start": 0, "end": 3, "type": "x"}, {"start": 4, "end": 9, "type": "number"}, 7]},
                 "rows": [{"label": "Value", "entries": []}], "place": 3}
                """));

        assertEquals(new XiniPage("", null, "a = 1", List.of(new XiniPage.Token(0, 1, "property", List.of(), null)),
                null, "", List.of(), null, null), page);
    }

    @Test
    @DisplayName("are nothing without a declaration")
    void nothing() {
        assertNull(XiniPage.read(null));
        assertNull(XiniPage.read("text"));
        assertNull(XiniPage.read(Map.of("kind", "key")));
    }

    @Test
    @DisplayName("come from JSON with every kind of value")
    void json() {
        assertEquals(Map.of("a", List.of(1.0, -2.5, true, false, "x\n\"\\/\u00fc"), "b", Map.of()),
                XiniJson.parse(" { \"a\" : [1, -2.5, true, false, \"x\\n\\\"\\\\\\/\\u00fc\"], \"b\": {} } "));
        assertNull(XiniJson.parse("null"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{", "[1,", "[1 2]", "{\"a\"}", "{\"a\":1,}", "\"a", "\"\\x\"", "\"\\u12\"", "1 2",
            "tru", "-", "{a:1}"})
    @DisplayName("do not come from a damaged text")
    void damaged(final String text) {
        assertThrows(IllegalArgumentException.class, () -> XiniJson.parse(text));
        assertThrows(IllegalArgumentException.class, () -> XiniJson.parse("[".repeat(100) + "]".repeat(100)));
    }
}
