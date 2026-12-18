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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.examples.tutorial.HarborTutorial.Server;
import de.splatgames.aether.xini.examples.tutorial.HarborTutorial.Ticks;
import de.splatgames.aether.xini.examples.tutorial.HarborTutorial.Tls;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs every part of the tutorial against the {@code config/} directory of that part and checks the output and the
 * file fragments the pages show.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HarborTutorialTest {

    /**
     * The class-path folder that holds one sub-folder per part.
     */
    private static final String BASE = "/de/splatgames/aether/xini/examples/tutorial/";

    /**
     * The files of {@code config/} from part 5 on; parts 6 and 7 leave them as they are.
     */
    private static final String[] SPLIT = {"server.xini", "database.xini", "gameplay.xini"};

    /**
     * Directory the sample files are copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("part 1: the program of the first page prints the settings and no diagnostic")
    void part1() {
        final Path config = copy(this.tempDir, 1, "server.ini");
        final List<Object> result = HarborTutorial.part1(config);
        assertEquals(List.of("0.0.0.0", 8080, 64, "Welcome aboard", "jdbc:postgresql://db/harbor", 8), result);
        SampleFiles.assertNoMachinePath(result, config);

        final String printed = capture(() -> de.splatgames.aether.xini.examples.tutorial.start.HarborTutorial
                .main(new String[] {config.toString()}));
        assertEquals(output(1), printed);
    }

    @Test
    @DisplayName("part 1 keeps the INI-1 promise: nothing is reported and an unchanged save writes the same bytes")
    void part1KeepsTheIniPromise() throws IOException {
        final Path config = copy(this.tempDir, 1, "server.ini");
        final Path file = config.resolve("server.ini");
        final byte[] before = Files.readAllBytes(file);
        assertFalse(new String(before, StandardCharsets.UTF_8).contains("#xini"));

        final XiniLoadResult result = Xini.tryLoad(file);
        assertEquals(List.of(), result.codes());
        final XiniConfig loaded = result.configOrThrow();
        loaded.save();
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test
    @DisplayName("part 2 reads typed numbers, a duration and a size, and the file loads cleanly")
    void part2() {
        final Path config = copy(this.tempDir, 2, "server.xini");
        assertEquals(List.of(), HarborTutorial.diagnostics(config.resolve("server.xini")));
        assertEquals(List.of(8080, 64), HarborTutorial.part2(config));
        assertEquals(Duration.ofSeconds(30), HarborTutorial.timeout(config));
        assertEquals(10_485_760L, HarborTutorial.maxUpload(config));
        final String printed = "diagnostics " + HarborTutorial.diagnostics(config.resolve("server.xini")) + "\n"
                + HarborTutorial.part2(config) + "\n" + HarborTutorial.timeout(config) + "\n"
                + HarborTutorial.maxUpload(config) + "\n";
        assertEquals(output(2), printed);
    }

    @Test
    @DisplayName("part 3 reads two sub-sections through section views")
    void part3() {
        final Path config = copy(this.tempDir, 3, "server.xini");
        final List<Object> result = HarborTutorial.part3(config);
        assertEquals(List.of(true, "certs/server.pem", List.of(30, Duration.ofMinutes(5))), result);
        assertEquals(output(3), result + "\n");
    }

    @Test
    @DisplayName("part 4 reads ticks in the server's own unit")
    void part4() {
        final Path config = copy(this.tempDir, 4, "server.xini");
        final List<Object> result = HarborTutorial.part4(config);
        assertEquals(List.of(new Ticks(60), new Ticks(12_000)), result);
        assertEquals(output(4), result + "\n");
    }

    @Test
    @DisplayName("part 5 reads the included files, and the including file overrides the pool")
    void part5() {
        final Path config = copy(this.tempDir, 5, SPLIT);
        final List<Object> result = HarborTutorial.part5(config);
        assertEquals(List.of("jdbc:postgresql://db/harbor", 16, new Ticks(60), 8080), result);
        assertEquals(output(5), result + "\n");
        SampleFiles.assertNoMachinePath(result, config);
    }

    @Test
    @DisplayName("part 5 before the override step: the included pool size of 8 shows")
    void part5BeforeTheOverride() throws IOException {
        final Path config = copy(this.tempDir, 5, SPLIT);
        final Path server = config.resolve("server.xini");
        final String text = Files.readString(server, StandardCharsets.UTF_8);
        final String override = fragment(5, "override.xini");
        assertTrue(text.endsWith("\n" + override), "the override ends the file");
        Files.writeString(server, text.substring(0, text.length() - override.length() - 1), StandardCharsets.UTF_8);

        assertEquals(List.of("jdbc:postgresql://db/harbor", 8, new Ticks(60), 8080), HarborTutorial.part5(config));
    }

    @Test
    @DisplayName("part 6 binds the server section and its TLS sub-section to records")
    void part6() {
        final Path config = copy(this.tempDir, 5, SPLIT);
        final Server result = HarborTutorial.part6(config);
        assertEquals(new Server("0.0.0.0", 8080, 64, new Tls(true, "certs/server.pem")), result);
        assertEquals(output(6), result + "\n");
    }

    @Test
    @DisplayName("part 7 saves the new limit and changes only that line of the file")
    void part7() throws IOException {
        final Path config = copy(this.tempDir.resolve("first"), 5, SPLIT);
        final String before = Files.readString(config.resolve("server.xini"), StandardCharsets.UTF_8);
        final String database = Files.readString(config.resolve("database.xini"), StandardCharsets.UTF_8);
        final String gameplay = Files.readString(config.resolve("gameplay.xini"), StandardCharsets.UTF_8);

        final List<Object> result = HarborTutorial.part7(config);
        assertEquals(List.of(128, List.of(Path.of("server.xini"))), result);
        SampleFiles.assertNoMachinePath(result, config);

        final String target = "max_players: int = 64\n";
        final int at = before.indexOf(target);
        assertTrue(at > 0, "the line is in the file");
        assertEquals(at, before.lastIndexOf(target), "the line occurs once");
        final String expected = before.substring(0, at) + "max_players: int = 128\n"
                + before.substring(at + target.length());
        assertEquals(expected, Files.readString(config.resolve("server.xini"), StandardCharsets.UTF_8));
        assertEquals(database, Files.readString(config.resolve("database.xini"), StandardCharsets.UTF_8));
        assertEquals(gameplay, Files.readString(config.resolve("gameplay.xini"), StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("part 7 works with a relative directory and gives the same result on a fresh copy")
    void part7WithARelativeDirectory() {
        final Path first = copy(this.tempDir.resolve("first"), 5, SPLIT);
        final Path second = copy(this.tempDir.resolve("second"), 5, SPLIT);
        final Path working = Path.of("").toAbsolutePath();
        Assumptions.assumeTrue(working.getRoot().equals(second.toAbsolutePath().getRoot()),
                "the working directory lies on another drive");
        final Path relative = working.relativize(second);
        assertFalse(relative.isAbsolute());
        final List<Object> expected = List.of(128, List.of(Path.of("server.xini")));
        assertEquals(expected, HarborTutorial.part7(first));
        assertEquals(expected, HarborTutorial.part7(relative));
        assertTrue(SampleFiles.read(BASE + "part5/config/server.xini").contains("max_players: int = 64\n"));
    }

    @Test
    @DisplayName("part 7: text for an int key fails with XINI4001, and a set without a save never reaches the file")
    void part7Traps() throws IOException {
        final Path config = copy(this.tempDir, 5, SPLIT);
        final Path server = config.resolve("server.xini");
        final String before = Files.readString(server, StandardCharsets.UTF_8);
        final XiniConfig loaded = Xini.loader().root(config).quantity("Ticks", Ticks.class).load(server);
        final XiniTypeException failure =
                assertThrows(XiniTypeException.class, () -> loaded.set("server.max_players", "lots"));
        assertEquals("XINI4001", failure.code());
        assertEquals(64, loaded.getInt("server.max_players"));
        loaded.set("server.max_players", 128);
        assertEquals(before, Files.readString(server, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("the finished program prints the output of all seven parts")
    void finishedProgram() {
        final Path config = copy(this.tempDir, 5, SPLIT);
        copy(this.tempDir, 1, "server.ini");
        final String printed = capture(() -> HarborTutorial.main(new String[] {config.toString()}));
        assertEquals(output(7), printed);
    }

    @Test
    @DisplayName("every part from 2 on loads without a diagnostic")
    void partsLoadCleanly() {
        for (int part = 2; part <= 4; part++) {
            final Path config = copy(this.tempDir.resolve("part" + part), part, "server.xini");
            assertEquals(List.of(), Xini.tryLoad(config.resolve("server.xini")).codes(), "part " + part);
        }
        final Path config = copy(this.tempDir.resolve("part5"), 5, SPLIT);
        final XiniLoadResult result = Xini.loader().root(config).build().tryLoad(config.resolve("server.xini"));
        assertEquals(List.of(), result.codes(), "part 5");
        assertEquals(List.of(), HarborTutorial.diagnostics(config.resolve("server.xini")), "part 5 without a root");
    }

    @Test
    @DisplayName("every file fragment a page shows is part of the file it belongs to, line by line and in order")
    void fragmentsBelongToTheirFiles() {
        assertFragment(2, "marker.xini", "server.xini");
        assertFragment(2, "comments.xini", "server.xini");
        assertFragment(2, "types.xini", "server.xini");
        assertFragment(2, "timeout.xini", "server.xini");
        assertFragment(2, "upload.xini", "server.xini");
        assertFragment(3, "tls.xini", "server.xini");
        assertFragment(3, "limits.xini", "server.xini");
        assertFragment(4, "unit.xini", "server.xini");
        assertFragment(4, "gameplay.xini", "server.xini");
        assertFragment(5, "includes.xini", "server.xini");
        assertFragment(5, "override.xini", "server.xini");
    }

    /**
     * Asserts that every line of a fragment occurs in a file of its part, in the same order.
     *
     * @param part the number of the part
     * @param fragment the name of the fragment in {@code steps/}
     * @param file the file of {@code config/} the fragment is taken from
     */
    private static void assertFragment(final int part, @NotNull final String fragment, @NotNull final String file) {
        final List<String> lines = SampleFiles.read(BASE + "part" + part + "/config/" + file).lines().toList();
        int from = 0;
        for (final String line : fragment(part, fragment).lines().toList()) {
            final int at = lines.subList(from, lines.size()).indexOf(line);
            assertTrue(at >= 0, () -> "part " + part + " " + fragment + ": line not in " + file + ": " + line);
            from += at + 1;
        }
    }

    /**
     * Reads a fragment of a part.
     *
     * @param part the number of the part
     * @param name the name of the fragment in {@code steps/}
     * @return the text of the fragment
     */
    @NotNull
    private static String fragment(final int part, @NotNull final String name) {
        return SampleFiles.read(BASE + "part" + part + "/steps/" + name);
    }

    /**
     * Reads the output a page shows for a part.
     *
     * @param part the number of the part
     * @return the text of {@code output.txt}
     */
    @NotNull
    private static String output(final int part) {
        return SampleFiles.read(BASE + "part" + part + "/output.txt");
    }

    /**
     * Runs a program and returns what it printed with {@code \n} line ends.
     *
     * @param program the program
     * @return the text printed to the standard output
     */
    @NotNull
    private static String capture(@NotNull final Runnable program) {
        final PrintStream original = System.out;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        System.setOut(new PrintStream(bytes, true, StandardCharsets.UTF_8));
        try {
            program.run();
        } finally {
            System.setOut(original);
        }
        return bytes.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
    }

    /**
     * Copies files of one part's {@code config/} into a directory.
     *
     * @param directory destination directory
     * @param part the number of the part
     * @param names the file names inside {@code config/}
     * @return the real path of the copied {@code config/}
     */
    @NotNull
    private static Path copy(@NotNull final Path directory, final int part, @NotNull final String... names) {
        return SampleFiles.copy(directory, BASE + "part" + part + "/config/", names);
    }
}
