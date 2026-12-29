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

package de.splatgames.aether.xini.examples.quickstart;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the quick start of the project's {@code README.md} against the file that the same page shows.
 *
 * <p>The page is the first thing a reader copies. The test takes the configuration file out of the page itself, so
 * a step of the quick start that stops working with the file beside it fails here.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class ReadmeQuickStartTest {

    /**
     * The fence that opens the configuration file in the page.
     */
    private static final String FENCE = "```ini\n";

    /**
     * Directory the file of the page is written into.
     */
    @TempDir
    private Path tempDir;

    /**
     * The admin section as the page binds it.
     *
     * @param port the computed port
     * @param token the secret token
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Admin(int port, @NotNull String token) {
    }

    /**
     * The server section as the page binds it.
     *
     * @param host the address to listen on
     * @param port the port to listen on
     * @param idle the idle time
     * @param admin the admin section
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Server(@NotNull String host, int port, @NotNull Duration idle, @NotNull Admin admin) {
    }

    @Test
    @DisplayName("the records of the page bind the server section of the file of the page")
    void bindsTheServerSection() throws IOException {
        final String readme = readme();
        assertTrue(readme.contains("public record Admin(int port, String token) { }"), "the page declares Admin");
        assertTrue(readme.contains("public record Server(String host, int port, Duration idle, Admin admin) { }"),
                "the page declares Server");
        final XiniConfig config = this.load(readme);

        assertEquals(8081, config.getInt("server.admin.port"));
        final Server server = config.bind("server", Server.class);
        assertEquals("0.0.0.0", server.host());
        assertEquals(8080, server.port());
        assertEquals(Duration.ofMinutes(5), server.idle());
        assertEquals(8081, server.admin().port());
        assertEquals("not-in-any-log", server.admin().token());
    }

    /**
     * The server section without its admin section, as the page of version 0.1 bound it.
     *
     * @param host the address to listen on
     * @param port the port to listen on
     * @param idle the idle time
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record ServerWithoutAdmin(@NotNull String host, int port, @NotNull Duration idle) {
    }

    @Test
    @DisplayName("a record without a component for the admin section is refused with XINI5053")
    void refusesTheRecordWithoutAdmin() throws IOException {
        final XiniConfig config = this.load(readme());

        final XiniException refused = assertThrows(XiniException.class,
                () -> config.bind("server", ServerWithoutAdmin.class));
        assertEquals("XINI5053", refused.code());
    }

    @Test
    @DisplayName("changing the port of the page saves one changed line and computes the admin port again")
    void changesOneLine() throws IOException {
        final String readme = readme();
        final XiniConfig config = this.load(readme);
        final Path file = this.tempDir.resolve("server.xini");
        final String before = Files.readString(file, StandardCharsets.UTF_8);

        config.set("server.port", 9090);
        config.save();

        assertEquals(9091, config.getInt("server.admin.port"));
        assertEquals(before.replace("port: int = 8080\n", "port: int = 9090\n"),
                Files.readString(file, StandardCharsets.UTF_8));
    }

    /**
     * Writes the configuration file of the page to the temporary directory and loads it as the page does.
     *
     * @param readme the text of the page
     * @return the loaded configuration
     * @throws IOException when the file cannot be written
     */
    @NotNull
    private XiniConfig load(@NotNull final String readme) throws IOException {
        final int start = readme.indexOf(FENCE);
        assertTrue(start >= 0, "the page shows a configuration file");
        final int end = readme.indexOf("```", start + FENCE.length());
        final Path file = this.tempDir.resolve("server.xini");
        Files.writeString(file, readme.substring(start + FENCE.length(), end), StandardCharsets.UTF_8);
        return Xini.loader()
                .scripts(ScriptPolicy.allow().build())
                .load(file);
    }

    /**
     * Reads the page from the project directory, which is the parent of the module the test runs in.
     *
     * @return the text of the page with {@code \n} line ends
     * @throws IOException when the page cannot be read
     */
    @NotNull
    private static String readme() throws IOException {
        Path directory = Path.of("").toAbsolutePath();
        while (directory != null && !Files.isRegularFile(directory.resolve("CHANGELOG.md"))) {
            directory = directory.getParent();
        }
        assertNotNull(directory, "the project directory holds CHANGELOG.md");
        return Files.readString(directory.resolve("README.md"), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
