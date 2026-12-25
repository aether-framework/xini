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

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compares the names in the request for overridden keys with those of the bundled server.
 *
 * <p>The platform writes and reads each field as JSON under the name it has in Java.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The request for overridden keys")
class OverridesRequestTest {

    @Test
    @DisplayName("has the method and the parameters the server reads")
    void asksAsTheServerReads() throws NoSuchMethodException {
        final String request = List.of(XiniOverridesServer.class
                .getMethod("keyOverrides", XiniOverridesServer.Params.class).getAnnotations()).toString();

        assertTrue(request.contains("\"xini/keyOverrides\""), request);
        assertEquals(Set.of("textDocument"), fields(XiniOverridesServer.Params.class));
    }

    @Test
    @DisplayName("and those for the uses and the files of a rename have the methods and parameters the server reads")
    void asksForNamesAsTheServerReads() throws NoSuchMethodException {
        final String uses = List.of(XiniOverridesServer.class
                .getMethod("usesOfName", XiniOverridesServer.NameParams.class).getAnnotations()).toString();
        final String files = List.of(XiniOverridesServer.class
                .getMethod("filesOfRename", XiniOverridesServer.NameParams.class).getAnnotations()).toString();

        assertTrue(uses.contains("\"xini/uses\""), uses);
        assertTrue(files.contains("\"xini/renameFiles\""), files);
        assertEquals(Set.of("textDocument", "position", "newName"), fields(XiniOverridesServer.NameParams.class));
    }

    @Test
    @DisplayName("and the one for the messages of a document has the method and the parameters the server reads")
    void asksForMessagesAsTheServerReads() throws NoSuchMethodException {
        final String again = List.of(XiniOverridesServer.class
                .getMethod("messagesAgain", XiniOverridesServer.Params.class).getAnnotations()).toString();

        final String files = List.of(XiniOverridesServer.class
                .getMethod("filesAgain", XiniOverridesServer.Params.class).getAnnotations()).toString();

        assertTrue(again.contains("\"xini/publishAgain\""), again);
        assertTrue(files.contains("\"xini/readAgain\""), files);
    }

    @Test
    @DisplayName("has a field for each name in the server's answer and no other")
    void readsWhatTheServerWrites(@NotNull @TempDir final Path folder) throws IOException {
        Files.writeString(folder.resolve("base.xini"), "#xini 1\na = 1\n");
        try (ServerProcess server = new ServerProcess()) {
            final String answer = server.ask(folder.resolve("top.xini").toUri().toString(),
                    "#xini 1\n#include 'base.xini'\na = 2\n", "xini/keyOverrides");
            final String result = answer.substring(answer.indexOf("\"result\"") + "\"result\"".length());
            final Set<String> names = Pattern.compile("\"(\\w+)\"\\s*:").matcher(result).results()
                    .map(name -> name.group(1)).collect(Collectors.toCollection(TreeSet::new));

            assertEquals(fields(XiniOverridesServer.Answer.class, XiniOverridesServer.Key.class,
                    XiniOverridesServer.Location.class, XiniOverridesServer.Range.class,
                    XiniOverridesServer.Position.class), names, answer);
        }
    }

    @Test
    @DisplayName("and one for each name in its answer about the uses")
    void readsTheUsesThatTheServerWrites(@NotNull @TempDir final Path folder) throws IOException {
        try (ServerProcess server = new ServerProcess()) {
            final String answer = server.ask(folder.resolve("uses.xini").toUri().toString(),
                    "#xini 1\nport = 1\n", "xini/uses", ",\"position\":{\"line\":1,\"character\":1}");
            final String result = answer.substring(answer.indexOf("\"result\"") + "\"result\"".length());
            final Set<String> names = Pattern.compile("\"(\\w+)\"\\s*:").matcher(result).results()
                    .map(name -> name.group(1)).collect(Collectors.toCollection(TreeSet::new));

            assertEquals(fields(XiniOverridesServer.UsesAnswer.class, XiniOverridesServer.NamePlace.class,
                    XiniOverridesServer.Range.class, XiniOverridesServer.Position.class), names, answer);
        }
    }

    /**
     * Returns the names of the fields of some types.
     *
     * @param types the types
     * @return the names in alphabetical order
     */
    @NotNull
    private static Set<String> fields(@NotNull final Class<?>... types) {
        return Stream.of(types).flatMap(type -> Stream.of(type.getDeclaredFields())).map(Field::getName)
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
