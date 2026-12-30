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

package de.splatgames.aether.xini.architecture.support;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.library.LibraryPart;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the reading and the rendering of library texts on synthetic input.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibrarySourcesTest {

    /**
     * Test-owned repository directory.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("every folder is one module, its module file first and then its parts by path")
    void readsModules() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .file(LibrarySources.DIRECTORY + "/zoo/b/a.xini", part("zoo"))
                .file(LibrarySources.DIRECTORY + "/zoo/module.xini", part("zoo"))
                .file(LibrarySources.DIRECTORY + "/zoo/a/log_level.xini", part("zoo"))
                .file(LibrarySources.DIRECTORY + "/clock/hours.xini", part("clock"))
                .file(LibrarySources.DIRECTORY + "/clock/module.xini", part("clock"))
                .build();

        assertThat(LibrarySources.read(repository))
                .extracting(part -> part.module() + " " + part.resource().canonical())
                .containsExactly("clock xini:clock/module", "clock xini:clock/hours", "zoo xini:zoo/module",
                        "zoo xini:zoo/a/log_level", "zoo xini:zoo/b/a");
        assertThat(LibrarySources.violations(repository)).isEmpty();
        assertThat(LibrarySources.render(LibrarySources.read(repository)).keySet())
                .containsExactly("ClockTexts.java", "ZooTexts.java", "ZooATexts.java", "ZooBTexts.java",
                        "LibraryPartIndex.java", "LibraryPartHashes.java");
    }

    @Test
    @DisplayName("every rule of the layout and of the form is reported")
    void reportsViolations() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .file(LibrarySources.DIRECTORY + "/zoo/module.xini", part("zoo") + "#scripts allow\n")
                .file(LibrarySources.DIRECTORY + "/zoo/flat.xini", part("zoo") + "#include 'a/head.xini'\n")
                .file(LibrarySources.DIRECTORY + "/zoo/a/Upper.xini", part("zoo"))
                .file(LibrarySources.DIRECTORY + "/zoo/a/b/c/deep.xini", part("zoo"))
                .file(LibrarySources.DIRECTORY + "/zoo/a/head.xini", part("other"))
                .file(LibrarySources.DIRECTORY + "/zoo/a/scripts.xini", part("zoo") + "#scripts allow\n")
                .file(LibrarySources.DIRECTORY + "/zoo/a/silent.xini", "#xini 1.1\n#module xini.zoo\n")
                .file(LibrarySources.DIRECTORY + "/zoo/a/windows.xini", part("zoo") + "\r\n")
                .file(LibrarySources.DIRECTORY + "/zoo/a/full.xini", part("zoo") + "x".repeat(65_495) + "\n")
                .file(LibrarySources.DIRECTORY + "/zoo/a/large.xini", part("zoo") + "x".repeat(65_493) + "\u00E4\n")
                .file(LibrarySources.DIRECTORY + "/zoo/a/larger.xini", part("zoo") + "x".repeat(65_496) + "\n")
                .file(LibrarySources.DIRECTORY + "/clock/time.xini", part("clock"))
                .file(LibrarySources.DIRECTORY + "/lone.xini", part("lone"))
                .build();

        assertThat(LibrarySources.violations(repository)).containsExactly(
                "clock/time.xini has no clock/module.xini, which describes the module",
                "lone.xini has no lone/module.xini, which describes the module",
                "lone.xini needs a folder of its module, lower-case names and at most two folders below it",
                "zoo/a/Upper.xini needs a folder of its module, lower-case names and at most two folders below it",
                "zoo/a/b/c/deep.xini needs a folder of its module, lower-case names and at most two folders below it",
                "zoo/a/head.xini must begin with `#xini 1.1` and `#module xini.zoo`",
                "zoo/a/larger.xini has 65536 bytes, a class file holds at most 65535; split it",
                "zoo/a/scripts.xini has a `#scripts` or `#include` line, which only module.xini may have",
                "zoo/a/silent.xini has no file doc; describe it in `//!` lines in the header",
                "zoo/a/windows.xini must end in a line feed and hold no other control character",
                "zoo/flat.xini has a `#scripts` or `#include` line, which only module.xini may have");
    }

    @Test
    @DisplayName("backslashes, text block delimiters and blanks at a line end are escaped")
    void escapesTheText() {
        assertThat(LibrarySources.textBlock("a\\n \"\"\n\"\"\"\"\"\"\"\nb  \n\n"))
                .isEqualTo("a\\\\n \"\"\n\"\"\\\"\"\"\\\"\"\nb \\s\n\n");
    }

    @Test
    @DisplayName("a line of 120 columns stays whole, and a longer one continues after its last space")
    void breaksLongLines() {
        final String words = "a".repeat(60) + " " + "b".repeat(59);

        assertThat(LibrarySources.textBlock(words + "\n")).isEqualTo(words + "\n");
        assertThat(LibrarySources.textBlock(words + "b\n"))
                .isEqualTo("a".repeat(60) + " \\\n" + "b".repeat(60) + "\n");
    }

    @Test
    @DisplayName("a long line without a space never breaks inside an escape or a surrogate pair")
    void breaksBetweenCharacters() {
        assertThat(LibrarySources.textBlock("a".repeat(118) + "\\\\\n"))
                .isEqualTo("a".repeat(118) + "\\\n\\\\\\\\\n");
        assertThat(LibrarySources.textBlock("a".repeat(118) + "\uD83D\uDC4Db\n"))
                .isEqualTo("a".repeat(118) + "\\\n\uD83D\uDC4Db\n");
    }

    @Test
    @DisplayName("a rendered class holds one documented method per part")
    void rendersAClass() {
        final LibraryPart part = new LibraryPart(ResourceId.parse("xini:zoo/a/log_level"), "zoo", "x = \"\\\"\n");

        assertThat(LibrarySources.render(List.of(part)).get("ZooATexts.java")).endsWith("""
                final class ZooATexts {

                    /**
                     * Rejects instantiation.
                     *
                     * @throws AssertionError always
                     */
                    private ZooATexts() {
                        throw new AssertionError("no instances");
                    }

                    // @formatter:off

                    /**
                     * Returns the text of {@code xini:zoo/a/log_level}.
                     *
                     * @return the text, with lines that end in U+000A
                     */
                    @NotNull
                    static String logLevelText() {
                        return \"""
                x = "\\\\"
                \""";
                    }

                    // @formatter:on
                }
                """);
    }

    /**
     * Writes the shortest valid part, which has 39 bytes for a module name of three letters.
     *
     * @param module id of its module
     * @return the text
     */
    @NotNull
    private static String part(@NotNull final String module) {
        return "#xini 1.1\n#module xini." + module + "\n//! A text.\n";
    }
}
