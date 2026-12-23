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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Tests rules that hold for all sources of the plugin.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The sources of the plugin")
class PluginSourcesTest {

    @Test
    @DisplayName("name LSP4J in one class only")
    void oneClassNamesLsp4j() throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            final List<String> named = files.filter(Files::isRegularFile).filter(PluginSourcesTest::namesLsp4j)
                    .map(file -> file.getFileName().toString()).toList();
            assertEquals(List.of("XiniOverridesServer.java"), named);
        }
    }

    @Test
    @DisplayName("ask the server without a type of LSP4J")
    void askingNamesNoLsp4j() {
        final List<Method> asking = Stream.of(XiniOverridesServer.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("ask")).toList();
        assertEquals(1, asking.size());
        assertFalse(asking.getFirst().toGenericString().contains("lsp4j"), asking.getFirst().toGenericString());
    }

    /**
     * Tells whether a source names LSP4J.
     *
     * @param file the source
     * @return whether it does
     */
    private static boolean namesLsp4j(final Path file) {
        try {
            return Files.readString(file).contains("org.eclipse.lsp4j");
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
