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

package de.splatgames.aether.xini.store.export;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the JSON library is imported by the JSON sink and its tree alone, and by no public signature.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonConfinementTest {

    private static final String JSON_PACKAGE = "de.splatgames.aether.nodes.json";

    private static final Path MAIN = Path.of("src/main/java");

    @NotNull
    private static List<Path> sources() {
        try (Stream<Path> files = Files.walk(MAIN)) {
            return files.filter(path -> path.toString().endsWith(".java")).toList();
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    @NotNull
    private static String read(@NotNull final Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    @Test
    @DisplayName("only the JSON sink imports the JSON library")
    void onlyTheSinkImportsJson() {
        final List<String> importing = sources().stream().filter(path -> read(path).contains(JSON_PACKAGE))
                .map(path -> MAIN.relativize(path).toString().replace('\\', '/')).sorted().toList();
        assertThat(importing).containsExactly("de/splatgames/aether/xini/store/export/JsonSink.java");
    }

    @Test
    @DisplayName("no public or protected member of a public type of the package names a JSON type")
    void noPublicSignatureNamesJson() {
        final List<Class<?>> types = List.of(XiniExport.class, XiniExport.Format.class, XiniExporter.class,
                ExportValues.class, ExportSink.class, ExportDocument.class, ExportEntry.class, ExportContent.class,
                ExportContent.Value.class, ExportContent.Redacted.class, ExportContent.Source.class,
                ExportResult.class);
        for (final Class<?> type : types) {
            final List<String> declarations = new ArrayList<>();
            for (final Method method : type.getDeclaredMethods()) {
                declarations.add(method.toGenericString());
            }
            for (final Constructor<?> constructor : type.getDeclaredConstructors()) {
                declarations.add(constructor.toGenericString());
            }
            for (final Field field : type.getDeclaredFields()) {
                declarations.add(field.toGenericString());
            }
            assertThat(declarations).as(type.getName()).noneMatch(text -> text.contains(".nodes.json."));
        }
    }
}
