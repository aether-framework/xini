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
import de.splatgames.aether.xini.examples.tutorial.SampleFiles;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the quickstart against its working and its broken file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuickstartTest {

    /**
     * The class-path folder of the quickstart's files.
     */
    private static final String BASE = "/de/splatgames/aether/xini/examples/quickstart/";

    /**
     * Directory the sample files are copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("the quickstart reads where the server listens")
    void reads() {
        final Path config = SampleFiles.copy(this.tempDir, BASE + "config/", "server.xini");
        assertEquals("harbor listens on 0.0.0.0:8080", Quickstart.read(config));
        // the page shows the printed line from output.txt
        assertEquals(SampleFiles.read("/examples/quickstart/output.txt"), Quickstart.read(config) + "\n");
        assertEquals("", Quickstart.check(config));
        // the page runs the class with the directory as its argument
        assertEquals(SampleFiles.read("/examples/quickstart/output.txt"),
                printed(Quickstart::main, config.toString()));
        assertEquals("", printed(Quickstart::main, config.toString(), "check"));
    }

    @Test
    @DisplayName("the broken file renders exactly the committed diagnostic, without a machine path")
    void rendersTheMistake() {
        final Path config = SampleFiles.copy(this.tempDir.resolve("config"), BASE + "broken/config/", "server.xini");
        final String rendered = Quickstart.check(config);
        assertTrue(rendered.contains(" --> server.xini:5:13\n"), "the render names the loaded file");

        assertEquals(SampleFiles.read("/examples/quickstart/broken/server-error.txt"), rendered);
        assertEquals(rendered, printed(Quickstart::main, config.toString(), "check"));
        SampleFiles.assertNoMachinePath(rendered, config);
        SampleFiles.assertNoMachinePath(rendered, this.tempDir);
        assertEquals(1, Xini.tryLoad(config.resolve("server.xini")).diagnostics().size());
    }

    @Test
    @DisplayName("the working file holds at most ten lines and the broken file differs in one character")
    void filesStaySmall() {
        final String working = SampleFiles.read(BASE + "config/server.xini");
        final String broken = SampleFiles.read(BASE + "broken/config/server.xini");
        assertTrue(working.lines().count() <= 10);
        assertEquals(working.length(), broken.length());
        int differences = 0;
        for (int index = 0; index < working.length(); index++) {
            if (working.charAt(index) != broken.charAt(index)) {
                differences++;
            }
        }
        assertEquals(1, differences);
        assertFalse(working.contains("@start"));
    }

    @Test
    @DisplayName("the install program prints the version line the page shows")
    void version() {
        final String line = printed(InstallCheck::main);
        assertEquals("XINI " + Xini.version() + "\n", line);
        // the page shows the line with the placeholder <version>
        assertEquals(SampleFiles.read("/examples/quickstart/install-output.txt").replace("<version>", Xini.version()),
                line);
        assertFalse(Xini.version().isBlank());
    }

    /**
     * Runs a {@code main} method and returns what it printed to the standard output.
     *
     * @param program the {@code main} method
     * @param args its arguments
     * @return the text written to {@code System.out}, with the platform line separator as {@code \n}
     */
    @NotNull
    private static String printed(@NotNull final Consumer<String[]> program, @NotNull final String... args) {
        final PrintStream original = System.out;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        System.setOut(new PrintStream(bytes, true, StandardCharsets.UTF_8));
        try {
            program.accept(args);
        } finally {
            System.setOut(original);
        }
        return bytes.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
    }
}
