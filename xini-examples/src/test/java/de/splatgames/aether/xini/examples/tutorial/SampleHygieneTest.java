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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the sample files of the tutorial, the quickstart and the how-to pages as text.
 *
 * <p>The pages show these files whole, so none of them may carry a region marker, a carriage return or a path of the
 * machine. The scenario files have the same checks in {@code scenario.ScenarioHygieneTest}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SampleHygieneTest {

    /**
     * The folders, relative to the module, whose files the pages show.
     */
    private static final List<Path> FOLDERS = List.of(
            Path.of("src/main/resources/de/splatgames/aether/xini/examples/tutorial"),
            Path.of("src/main/resources/de/splatgames/aether/xini/examples/quickstart"),
            Path.of("src/test/resources/examples"));

    /**
     * An absolute Unix, home, URL or Windows path at the start of a value or a quoted string.
     */
    private static final Pattern ABSOLUTE_PATH = Pattern.compile(
            "(?im)(^|[\\s'\"=(])(/[A-Za-z._]|~[\\\\/]|file:/|[A-Za-z]:[\\\\/]|\\\\\\\\)");

    @Test
    @DisplayName("every sample file is UTF-8 without carriage returns, region markers or machine paths")
    void filesAreClean() throws IOException {
        final List<Path> files = files();
        assertTrue(files.size() >= 37, () -> "found only " + files.size() + " files");
        for (final Path file : files) {
            final String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(Files.readAllBytes(file)))
                    .toString();
            assertFalse(text.contains("\r"), file + " contains a carriage return");
            assertFalse(text.contains("@start") || text.contains("@end"), file + " contains a region marker");
            assertFalse(ABSOLUTE_PATH.matcher(text).find(), file + " shows an absolute path");
        }
    }

    @Test
    @DisplayName("only the secrets sample declares a secret, and its value is the placeholder")
    void onlyThePlaceholderSecret() throws IOException {
        final List<Path> secret = new ArrayList<>();
        for (final Path file : files()) {
            final String text = Files.readString(file, StandardCharsets.UTF_8);
            if (text.contains("secret ")) {
                secret.add(file);
                assertTrue(text.contains("secret password = \"change-me\"\n"), file + " holds another secret");
            }
        }
        assertEquals(List.of(Path.of("src/test/resources/examples/howto/secrets/config/database.xini")), secret);
    }

    @Test
    @DisplayName("the path pattern finds Unix and Windows paths and leaves URLs and relative paths alone")
    void pathPatternControl() {
        assertTrue(ABSOLUTE_PATH.matcher("#include '/etc/harbor/server.xini'").find());
        assertTrue(ABSOLUTE_PATH.matcher("cert = 'C:\\certs'").find());
        assertFalse(ABSOLUTE_PATH.matcher("url = \"jdbc:postgresql://db/harbor\"").find());
        assertFalse(ABSOLUTE_PATH.matcher(" --> config/server.xini:5:13").find());
    }

    /**
     * Lists the regular files below the sample folders in a stable order.
     *
     * @return the files, relative to the module
     * @throws IOException if a folder cannot be walked
     */
    @NotNull
    private static List<Path> files() throws IOException {
        final List<Path> files = new ArrayList<>();
        for (final Path folder : FOLDERS) {
            assertTrue(Files.isDirectory(folder), folder + " is missing");
            try (Stream<Path> walk = Files.walk(folder)) {
                walk.filter(Files::isRegularFile).sorted().forEach(files::add);
            }
        }
        return files;
    }
}
