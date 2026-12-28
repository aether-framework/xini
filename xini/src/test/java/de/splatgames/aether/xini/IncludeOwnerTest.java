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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that a relative include is resolved only where the including file lives, and never by another member of the
 * loader.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class IncludeOwnerTest {

    /**
     * Temporary configuration directory.
     */
    @TempDir
    @NotNull
    private Path temporary;

    @Test
    @DisplayName("a file on disk does not take a missing include from a memory set")
    void diskFileDoesNotReachMemorySet() throws IOException {
        final Path main = Files.writeString(this.temporary.resolve("main.xini"),
                "#xini 1\n#include 'db.xini'\nown = 1\n");

        final XiniLoadResult result = loader().tryLoad(main);

        assertAll(
                () -> assertThat(result.diagnostics()).extracting(XiniDiagnostic::code).containsExactly("XINI1403"),
                () -> assertThat(result.diagnostics().getFirst().message()).contains("db.xini"));
    }

    @Test
    @DisplayName("an optional include missing on disk is skipped even when a memory set has the name")
    void optionalIncludeMissingOnDiskIsSkipped() throws IOException {
        final Path main = Files.writeString(this.temporary.resolve("main.xini"),
                "#xini 1\n#include? 'db.xini'\nown = 1\n");

        final XiniConfig config = loader().load(main);

        assertAll(
                () -> assertThat(config.getInt("own")).isEqualTo(1),
                () -> assertThat(config.has("pool")).isFalse());
    }

    @Test
    @DisplayName("text, which has no place of its own, takes its includes from the members of the loader")
    void textTakesItsIncludesFromTheMembers() {
        final XiniConfig config = loader().load(XiniSource.text("main.xini", "#xini 1\n#include 'db.xini'\n"));

        assertThat(config.getInt("pool")).isEqualTo(8);
    }

    @Test
    @DisplayName("a file of one memory set does not take a missing include from another set")
    void memorySetFileStaysInItsSet() {
        final XiniLoadResult result = Xini.loader()
                .files(XiniMemoryFiles.of(Map.of("db.xini", "#xini 1\npool = 8\n")))
                .build()
                .tryLoad(XiniSource.memory(XiniMemoryFiles.of(Map.of("app.xini", "#xini 1\n#include 'db.xini'\n")),
                        "app.xini"));

        assertThat(result.diagnostics()).extracting(XiniDiagnostic::code).containsExactly("XINI1403");
    }

    /**
     * Builds a loader rooted at the temporary directory with one memory set that has {@code db.xini}.
     *
     * @return the loader
     */
    @NotNull
    private XiniLoader loader() {
        return Xini.loader()
                .root(this.temporary)
                .files(XiniMemoryFiles.of(Map.of("db.xini", "#xini 1\npool = 8\n")))
                .build();
    }
}
