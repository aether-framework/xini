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

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Reads the two hand-written library texts and their indexes from the test resources.
 *
 * <p>The texts {@code box} and {@code lid} link to each other. An emoji before the first name shows that offsets count
 * UTF-16 units.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibraryFixture {

    /**
     * Prevents construction of the stateless reader.
     */
    private LibraryFixture() {
    }

    /**
     * Returns the text of one library file.
     *
     * @param name name without its extension
     * @return the complete text
     */
    @NotNull
    static String text(@NotNull final String name) {
        return read("xini-library/" + name + ".xini");
    }

    /**
     * Returns the index of one library file.
     *
     * @param name name without its extension
     * @return the complete index
     */
    @NotNull
    static String index(@NotNull final String name) {
        return read("xini-library-index/" + name + ".txt");
    }

    /**
     * Reads a file of the fixture.
     *
     * @param path path below the fixture
     * @return the complete text
     */
    @NotNull
    static String read(@NotNull final String path) {
        try (InputStream stream = LibraryFixture.class.getResourceAsStream("/library/" + path)) {
            assertNotNull(stream, path);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException unreadable) {
            throw new AssertionError(path, unreadable);
        }
    }
}
