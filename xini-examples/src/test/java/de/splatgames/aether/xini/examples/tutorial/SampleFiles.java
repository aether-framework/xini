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

package de.splatgames.aether.xini.examples.tutorial;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Copies the sample files of the tutorial, the quickstart and the how-to pages out of the class path and checks
 * results for machine paths.
 *
 * <p>The scenario tests have a helper of the same kind, {@code scenario.ScenarioFiles}, bound to their own resource
 * folder; this one takes the full class-path folder, so that one helper serves the main and the test resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SampleFiles {

    /**
     * Prevents construction of the helper.
     *
     * @throws AssertionError always
     */
    private SampleFiles() {
        throw new AssertionError("no instances");
    }

    /**
     * Copies named sample files of one class-path folder into a directory, keeping their sub-directories.
     *
     * @param directory destination directory
     * @param folder absolute class-path folder that holds the files, ending in a slash
     * @param names file names relative to {@code folder}
     * @return the real path of {@code directory}, so that no link spelling reaches a result
     * @throws UncheckedIOException if a file is missing or cannot be copied
     */
    @NotNull
    public static Path copy(@NotNull final Path directory, @NotNull final String folder,
                            @NotNull final String... names) {
        try {
            for (final String name : names) {
                final Path target = directory.resolve(name);
                Files.createDirectories(Objects.requireNonNull(target.getParent(), "parent"));
                try (InputStream in = SampleFiles.class.getResourceAsStream(folder + name)) {
                    if (in == null) {
                        throw new IOException("no sample file " + folder + name);
                    }
                    Files.copy(in, target);
                }
            }
            return directory.toRealPath();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reads a sample file from the class path as UTF-8 text.
     *
     * @param resource absolute class-path name of the file
     * @return the text of the file
     * @throws UncheckedIOException if the file is missing or cannot be read
     */
    @NotNull
    public static String read(@NotNull final String resource) {
        try (InputStream in = SampleFiles.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("no sample file " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Asserts that the text of a result names neither the sample directory nor the home directory.
     *
     * @param result what an example returned
     * @param root the directory the example read from
     */
    public static void assertNoMachinePath(@NotNull final Object result, @NotNull final Path root) {
        final String text = String.valueOf(result);
        assertFalse(text.contains(root.toString()), () -> "result shows the sample directory: " + text);
        final String home = System.getProperty("user.home");
        if (home != null && !home.isEmpty()) {
            assertFalse(text.contains(home), () -> "result shows the home directory: " + text);
        }
    }
}
