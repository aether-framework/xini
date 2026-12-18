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

package de.splatgames.aether.xini.examples.scenario;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Copies the sample files of a scenario out of the class path and checks results for machine paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScenarioFiles {

    /**
     * The class-path directory that holds one sub-directory of sample files per scenario.
     */
    static final String BASE = "/de/splatgames/aether/xini/examples/scenario/";

    /**
     * Prevents construction of the helper.
     *
     * @throws AssertionError always
     */
    private ScenarioFiles() {
        throw new AssertionError("no instances");
    }

    /**
     * Copies named sample files of one scenario into a directory, keeping their sub-directories.
     *
     * @param directory destination directory
     * @param scenario scenario directory below {@link #BASE}
     * @param names file names relative to the scenario directory
     * @return the real path of {@code directory}, so that no link spelling reaches a grant or a result
     * @throws UncheckedIOException if a file is missing or cannot be copied
     */
    @NotNull
    static Path copy(@NotNull final Path directory, @NotNull final String scenario, @NotNull final String... names) {
        try {
            for (final String name : names) {
                final Path target = directory.resolve(name);
                Files.createDirectories(Objects.requireNonNull(target.getParent(), "parent"));
                try (InputStream in = ScenarioFiles.class.getResourceAsStream(BASE + scenario + "/" + name)) {
                    if (in == null) {
                        throw new IOException("no sample file " + scenario + "/" + name);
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
     * Asserts that the text of a result names neither the scenario directory nor the home directory.
     *
     * @param result what a scenario returned
     * @param root the directory the scenario read from
     */
    static void assertNoMachinePath(@NotNull final Object result, @NotNull final Path root) {
        final String text = String.valueOf(result);
        assertFalse(text.contains(root.toString()), () -> "result shows the scenario directory: " + text);
        final String home = System.getProperty("user.home");
        if (home != null && !home.isEmpty()) {
            assertFalse(text.contains(home), () -> "result shows the home directory: " + text);
        }
    }
}
