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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that the sample files of the scenarios show no machine path and no secret.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScenarioHygieneTest {

    /**
     * The scenario folder below {@code src/main/resources}.
     */
    private static final String SOURCE_FOLDER = "de/splatgames/aether/xini/examples/scenario";

    /**
     * Every sample file of the scenarios, relative to {@link ScenarioFiles#BASE}.
     */
    private static final List<String> FILES = List.of(
            "hello/app.ini",
            "typed/server.xini",
            "sections/server.xini",
            "binding/server.xini",
            "schema/app.xini",
            "schema/fixed/app.xini",
            "mutation/server.xini",
            "symbols/app.xini",
            "includes/app.xini",
            "includes/conf.d/database.xini",
            "includes/defaults.xini",
            "gameplay/game.xini",
            "modes/config/pool.xini",
            "plugins/server.xini",
            "plugins/chat/plugin.xini",
            "plugins/metrics/plugin.xini",
            "functions/retry.xini",
            "writes/config/retry.xini");

    /**
     * An absolute path after a separator or at the start of a line: a Unix root followed by a name or a hidden name,
     * a home directory, a {@code file:} URI, a drive letter or a UNC prefix.
     */
    private static final Pattern ABSOLUTE_PATH = Pattern.compile(
            "(?im)(^|[\\s'\"=(])(/[A-Za-z._]|~[\\\\/]|file:/|[A-Za-z]:[\\\\/]|\\\\\\\\)");

    /**
     * The {@code secret} modifier in front of a key.
     */
    private static final Pattern SECRET_MODIFIER = Pattern.compile("(?m)^\\s*(?:[a-z-]+\\s+)*secret\\s+[^\\s=:]");

    /**
     * A key whose name suggests a credential.
     */
    private static final Pattern CREDENTIAL_KEY =
            Pattern.compile("(?im)^\\s*(?:[a-z-]+\\s+)*(?:password|passwd|token|secret|apikey)\\s*(?::[^=]*)?=");

    @Test
    @DisplayName("every sample file is UTF-8 without carriage returns")
    void filesAreUtf8WithoutCarriageReturns() throws IOException {
        for (final String file : FILES) {
            assertNoCarriageReturn(read(file), file);
        }
    }

    @Test
    @DisplayName("the list of sample files names every file of the scenario source folder")
    void fileListIsComplete() throws IOException {
        assertEquals(FILES.stream().sorted().toList(), listFiles(sourceDirectory()));
    }

    @Test
    @DisplayName("a file listed but missing from the source folder, or present but not listed, is found")
    void completenessControl() throws IOException {
        final Path directory = Files.createTempDirectory("hygiene");
        try {
            Files.writeString(directory.resolve("a.xini"), "a = 1\n");
            assertEquals(List.of("a.xini"), listFiles(directory));
            assertNotEquals(List.of("a.xini", "b.xini"), listFiles(directory));
            assertThrows(AssertionError.class, () -> sourceDirectory(directory.resolve("missing")));
        } finally {
            Files.deleteIfExists(directory.resolve("a.xini"));
            Files.deleteIfExists(directory);
        }
    }

    @Test
    @DisplayName("no sample file shows an absolute path")
    void filesShowNoAbsolutePath() throws IOException {
        for (final String file : FILES) {
            assertFalse(ABSOLUTE_PATH.matcher(read(file)).find(), file + " shows an absolute path");
        }
    }

    @Test
    @DisplayName("no sample file declares a secret or a credential key")
    void filesHoldNoSecret() throws IOException {
        for (final String file : FILES) {
            final String text = read(file);
            assertFalse(SECRET_MODIFIER.matcher(text).find(), file + " declares a secret key");
            assertFalse(CREDENTIAL_KEY.matcher(text).find(), file + " has a credential key");
        }
    }

    @Test
    @DisplayName("the path pattern finds Unix and Windows paths and leaves URLs alone")
    void pathPatternControl() {
        assertTrue(ABSOLUTE_PATH.matcher("#include '/etc/app/app.xini'").find());
        assertTrue(ABSOLUTE_PATH.matcher("dir = 'C:\\x'").find());
        assertTrue(ABSOLUTE_PATH.matcher("share = \"\\\\server\\share\"").find());
        assertFalse(ABSOLUTE_PATH.matcher("url = \"jdbc:postgresql://db/app\"").find());
        assertFalse(ABSOLUTE_PATH.matcher("cert = 'certs/server.pem'").find());
    }

    @Test
    @DisplayName("the secret patterns find a secret modifier and credential keys")
    void secretPatternControl() {
        assertTrue(SECRET_MODIFIER.matcher("[db]\nsecret pass = \"x\"\n").find());
        assertTrue(SECRET_MODIFIER.matcher("read-only secret pass = \"x\"\n").find());
        assertTrue(CREDENTIAL_KEY.matcher("password = x\n").find());
        assertTrue(CREDENTIAL_KEY.matcher("ApiKey: string = x\n").find());
        assertFalse(CREDENTIAL_KEY.matcher("token_count = 3\n").find());
        assertFalse(SECRET_MODIFIER.matcher("name = secret\n").find());
    }

    @Test
    @DisplayName("the text checks find a carriage return and bytes that are not UTF-8")
    void textCheckControl() {
        assertThrows(AssertionError.class, () -> assertNoCarriageReturn("a = 1\r\nb = 2\n", "crlf.xini"));
        assertThrows(AssertionError.class, () -> assertNoCarriageReturn("a = 1\rb = 2\n", "cr.xini"));
        assertNoCarriageReturn("a = 1\nb = 2\n", "lf.xini");
        assertThrows(IOException.class, () -> decode(new byte[] {'a', ' ', '=', ' ', (byte) 0xC3, '(' }, "bad.xini"));
        assertThrows(IOException.class, () -> decode(new byte[] {(byte) 0xE9, '\n' }, "latin1.xini"));
        assertDoesNotThrow(() -> decode("a = \u00e9\n".getBytes(StandardCharsets.UTF_8), "good.xini"));
    }

    /**
     * Asserts that a text holds no carriage return.
     *
     * @param text the decoded text of a sample file
     * @param file the name of the file, for the message
     */
    private static void assertNoCarriageReturn(@NotNull final String text, @NotNull final String file) {
        assertFalse(text.contains("\r"), file + " contains a carriage return");
    }

    /**
     * Reads one sample file from the source folder and decodes it strictly as UTF-8.
     *
     * @param file file name relative to {@link ScenarioFiles#BASE}
     * @return the decoded text
     * @throws IOException if the file is missing or is not UTF-8
     */
    @NotNull
    private static String read(@NotNull final String file) throws IOException {
        final Path path = sourceDirectory().resolve(file);
        assertTrue(Files.isRegularFile(path), file + " does not exist in the source folder");
        return decode(Files.readAllBytes(path), file);
    }

    /**
     * Finds the folder of the sample files in the sources of the module, not in the compiled output.
     *
     * @return the source folder of the scenario resources
     */
    @NotNull
    private static Path sourceDirectory() {
        return sourceDirectory(Path.of("src", "main", "resources").resolve(SOURCE_FOLDER));
    }

    /**
     * Checks that a source folder exists.
     *
     * @param directory the folder to check
     * @return the same folder
     */
    @NotNull
    private static Path sourceDirectory(@NotNull final Path directory) {
        assertTrue(Files.isDirectory(directory), "the scenario source folder " + directory.toAbsolutePath()
                + " is not found; the tests run in the module folder");
        return directory;
    }

    /**
     * Lists the regular files below a folder, relative and sorted.
     *
     * @param directory the folder to walk
     * @return the relative names with forward slashes
     * @throws IOException if the walk fails
     */
    @NotNull
    private static List<String> listFiles(@NotNull final Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(Files::isRegularFile)
                    .map(file -> directory.relativize(file).toString().replace('\\', '/'))
                    .sorted()
                    .toList();
        }
    }

    /**
     * Decodes the bytes of a sample file strictly as UTF-8.
     *
     * @param bytes the bytes of the file
     * @param file the name of the file, for the message
     * @return the decoded text
     * @throws IOException if the bytes are not UTF-8
     */
    @NotNull
    private static String decode(@NotNull final byte @NotNull [] bytes, @NotNull final String file) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (final CharacterCodingException exception) {
            throw new IOException(file + " is not UTF-8", exception);
        }
    }
}
