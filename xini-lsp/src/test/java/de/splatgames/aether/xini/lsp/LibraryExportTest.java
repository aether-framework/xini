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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the files that an editor packs to show the standard library.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class LibraryExportTest {

    @Test
    @DisplayName("a run removes the files of an earlier export in its two folders and leaves everything else")
    void staleFilesAreRemoved(@NotNull @TempDir final Path temp) throws IOException {
        LibraryExport.main(new String[] {temp.toString()});
        final Map<String, String> files = files(temp);
        Files.writeString(temp.resolve("xini-library/prelude/gone.xini"), "old");
        Files.writeString(temp.resolve("xini-library-index/old.txt"), "old");
        Files.createDirectories(temp.resolve("xini-library/empty/deeper"));
        Files.writeString(temp.resolve("other.txt"), "mine");
        LibraryExport.main(new String[] {temp.toString()});
        assertThat(files(temp)).containsAllEntriesOf(files).containsEntry("other.txt", "mine")
                .hasSize(files.size() + 1);
        assertThat(temp.resolve("xini-library/empty")).doesNotExist();
    }

    @Test
    @DisplayName("two runs write the same files, one text and one index for each address, and the modules")
    void filesAreCompleteAndEqual(@NotNull @TempDir final Path temp) throws IOException {
        LibraryExport.main(new String[] {temp.resolve("a").toString()});
        LibraryExport.main(new String[] {temp.resolve("b").toString()});
        final Map<String, String> files = files(temp.resolve("a"));
        assertThat(files(temp.resolve("b"))).isEqualTo(files);
        assertThat(files).hasSize(2 * LibraryTexts.parts().size() + 1);
        for (final LibraryPart part : LibraryTexts.parts()) {
            final String path = part.resource().canonical().substring("xini:".length());
            assertThat(files.get("xini-library/" + path + ".xini")).isEqualTo(part.text());
            assertThat(files).containsKey("xini-library-index/" + path + ".txt");
        }
        final String version = XiniServer.SERVER_VERSION;
        assertThat(files.get("xini-library/modules.txt")).isEqualTo("xini:prelude\t" + version + "\tprelude\n"
                + "xini:checks\t" + version + "\tchecks\n"
                + "xini:clock\t" + version + "\tclock\nxini:env\t" + version + "\tenv\n"
                + "xini:random\t" + version + "\trandom\nxini:units\t" + version + "\tunits\n");
    }

    @Test
    @DisplayName("every record of every index keeps to the format")
    void recordsKeepToTheFormat(@NotNull @TempDir final Path temp) throws IOException {
        LibraryExport.main(new String[] {temp.toString()});
        final Map<String, String> files = files(temp);
        int links = 0;
        for (final LibraryPart part : LibraryTexts.parts()) {
            final String path = part.resource().canonical().substring("xini:".length());
            links += check(path, part.text(), files);
        }
        assertThat(links).isGreaterThan(200);
    }

    @Test
    @DisplayName("the index of the clock names its functions, links and descriptions")
    void clockRecords(@NotNull @TempDir final Path temp) throws IOException {
        LibraryExport.main(new String[] {temp.toString()});
        final String text = Files.readString(temp.resolve("xini-library/clock/time.xini"));
        final List<String> lines = Files.readAllLines(temp.resolve("xini-library-index/clock/time.txt"));
        final int now = text.indexOf("fn now(") + 3;
        final int see = text.indexOf("@see now") + 5;
        assertThat(lines).contains("t\t" + now + '\t' + (now + 3) + "\tfunction\tdeclaration,defaultLibrary",
                "l\t" + see + '\t' + (see + 3) + "\txini:clock/time\t" + now + '\t' + (now + 3));
        assertThat(lines).contains("h\t" + now + '\t' + (now + 3) + "\t1").anyMatch(line -> line.startsWith(
                "d\t1\t{\"kind\":\"function\",\"place\":{\"text\":\"xini:clock › time\",")
                && line.contains("\"signature\":{\"text\":\"pub fn now() -> offsetdatetime\",")
                && line.contains("\"text\":\"Returns the current date"));
    }

    @Test
    @DisplayName("the index of a module text links the functions in the other files of the module")
    void moduleRecords(@NotNull @TempDir final Path temp) throws IOException {
        LibraryExport.main(new String[] {temp.toString()});
        final String module = Files.readString(temp.resolve("xini-library/clock/module.xini"));
        final String time = Files.readString(temp.resolve("xini-library/clock/time.xini"));
        final int now = module.indexOf("[now]") + 1;
        final int millis = module.indexOf("[unix_millis]") + 1;
        final int toNow = time.indexOf("fn now(") + 3;
        final int toMillis = time.indexOf("fn unix_millis(") + 3;
        assertThat(Files.readAllLines(temp.resolve("xini-library-index/clock/module.txt"))).contains(
                "l\t" + now + '\t' + (now + 3) + "\txini:clock/time\t" + toNow + '\t' + (toNow + 3),
                "l\t" + millis + '\t' + (millis + 11) + "\txini:clock/time\t" + toMillis + '\t' + (toMillis + 11));
    }

    @Test
    @DisplayName("a text with a carriage return is refused")
    void carriageReturnIsRefused(@NotNull @TempDir final Path temp) {
        final LibraryPart part = LibraryTexts.parts().getFirst();
        final LibraryPart changed = new LibraryPart(part.resource(), part.module(), "#xini 1.1\r\n");
        assertThatThrownBy(() -> LibraryExport.write(temp, List.of(changed)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("carriage return");
    }

    @Test
    @DisplayName("anything but one argument is refused")
    void argumentsAreChecked() {
        assertThatThrownBy(() -> LibraryExport.main(new String[0])).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LibraryExport.main(new String[] {"a", "b"}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Checks one index.
     *
     * @param path path of the text
     * @param text the text
     * @param files every exported file
     * @return the number of links
     */
    private static int check(@NotNull final String path, @NotNull final String text,
                             @NotNull final Map<String, String> files) {
        final List<String> kinds = HighlightKind.standard().stream().map(HighlightKind::name).toList();
        final List<String> modifiers = HighlightModifier.standard().stream().map(HighlightModifier::name).toList();
        final String index = files.get("xini-library-index/" + path + ".txt");
        assertThat(index).as(path).endsWith("\n").doesNotContain("\r");
        final String[] lines = index.split("\n");
        assertThat(lines[0]).isEqualTo("xini-library-index\t2\t" + text.length() + '\t' + text.hashCode());
        final Map<String, Integer> ends = new TreeMap<>(Map.of("t", 0, "l", 0, "h", 0));
        int descriptions = 0;
        int links = 0;
        for (final String line : Arrays.asList(lines).subList(1, lines.length)) {
            final String[] fields = line.split("\t", -1);
            final String at = path + ": " + line;
            if (fields[0].equals("d")) {
                assertThat(fields).as(at).hasSize(3);
                assertThat(Integer.parseInt(fields[1])).as(at).isEqualTo(descriptions++);
                assertThat(Json.parse(fields[2])).as(at).isInstanceOf(JsonObject.class);
                assertThat(fields[2]).as(at).startsWith("{\"kind\":\"").contains("\"place\":{\"text\":\"xini:");
                continue;
            }
            final int start = Integer.parseInt(fields[1]);
            final int end = Integer.parseInt(fields[2]);
            assertThat(start).as(at).isLessThan(end);
            assertThat(end).as(at).isLessThanOrEqualTo(text.length());
            if (!fields[0].equals("f")) {
                assertThat(start).as(at).isGreaterThanOrEqualTo(ends.get(fields[0]));
                ends.put(fields[0], end);
            }
            switch (fields[0]) {
                case "t" -> {
                    assertThat(fields).as(at).hasSize(5);
                    assertThat(kinds).as(at).contains(fields[3]);
                    if (!fields[4].equals("-")) {
                        assertThat(modifiers).as(at).contains(fields[4].split(","));
                    }
                }
                case "l" -> {
                    links++;
                    assertThat(fields).as(at).hasSize(6);
                    final String target = files.get("xini-library/" + fields[3].substring(5) + ".xini");
                    assertThat(target).as(at).isNotNull();
                    final String name = target.substring(Integer.parseInt(fields[4]), Integer.parseInt(fields[5]));
                    assertThat(name).as(at).matches("[A-Za-z_][A-Za-z0-9_]*");
                    if (!text.substring(start, end).equals("Self")) {
                        assertThat(name).as(at).isEqualTo(text.substring(start, end));
                    }
                }
                case "h" -> {
                    assertThat(fields).as(at).hasSize(4);
                    assertThat(Integer.parseInt(fields[3])).as(at).isBetween(0, descriptions - 1);
                }
                case "f" -> assertThat(fields).as(at).hasSize(3);
                default -> throw new AssertionError(at);
            }
        }
        return links;
    }

    /**
     * Reads a directory.
     *
     * @param directory the directory
     * @return the content of every file by its relative path with slashes
     * @throws IOException if a file cannot be read
     */
    @NotNull
    private static Map<String, String> files(@NotNull final Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            final List<Path> files = paths.filter(Files::isRegularFile).toList();
            final Map<String, String> result = new TreeMap<>();
            for (final Path file : files) {
                result.put(directory.relativize(file).toString().replace('\\', '/'), Files.readString(file));
            }
            return result;
        }
    }
}
