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

package de.splatgames.aether.xini.examples;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Executes the compiled examples of the documentation check on their faulty and their corrected sample file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class DocumentationExamplesTest {

    /**
     * The class-path directory that holds the sample files of the examples.
     */
    private static final String BASE = "/de/splatgames/aether/xini/examples/docs/";

    /**
     * Directory the sample files are copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("the check reports the broken link of the faulty file as a warning")
    void reportsTheBrokenLink() throws IOException {
        assertEquals(List.of("WARNING XINI0120 5:30"),
                DocumentationExamples.checkDocumentation(this.copy("app.xini")));
    }

    @Test
    @DisplayName("the check reports nothing for the corrected file")
    void acceptsTheCorrectedFile() throws IOException {
        assertEquals(List.of(), DocumentationExamples.checkDocumentation(this.copy("fixed/app.xini")));
    }

    @Test
    @DisplayName("a broken link raised to deny fails the load, and the corrected file still loads")
    void deniesTheBrokenLink() throws IOException {
        assertTrue(DocumentationExamples.denyBrokenLinks(this.copy("app.xini")));
        assertFalse(DocumentationExamples.denyBrokenLinks(this.copy("fixed/app.xini")));
    }

    /**
     * Copies one sample file out of the class path into the temporary directory.
     *
     * @param name file name relative to {@link #BASE}
     * @return the path of the copy
     * @throws IOException if the file is missing or cannot be copied
     */
    @NotNull
    private Path copy(@NotNull final String name) throws IOException {
        final Path target = this.tempDir.resolve(name);
        Files.createDirectories(Objects.requireNonNull(target.getParent(), "parent"));
        try (InputStream in = DocumentationExamplesTest.class.getResourceAsStream(BASE + name)) {
            if (in == null) {
                throw new IOException("no sample file " + name);
            }
            Files.copy(in, target);
        }
        return target;
    }
}
