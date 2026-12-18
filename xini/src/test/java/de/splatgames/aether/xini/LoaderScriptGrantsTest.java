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

import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests fallback, directory and module script-ceiling grants through loaded file metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoaderScriptGrantsTest {

    /**
     * Isolated file tree.
     */
    @TempDir
    private Path tempDir;

    @Test
    void silenceAndModuleGrantsCanOnlyLowerTheFallback() {
        final XiniSource named = XiniSource.text("app.xini",
                "#xini 1\n#module app.main\n#scripts allow\nvalue = yes\n");
        final XiniFile silent = Xini.loader().load(named).snapshot().files().getFirst();
        final XiniFile cannotRaise = Xini.loader().scripts(ScriptMode.DENY)
                .scriptsForModule("app.main", ScriptMode.ALLOW).load(named).snapshot().files().getFirst();
        final XiniFile lowered = Xini.loader().scripts(ScriptMode.ALLOW)
                .scriptsForModule("app.main", ScriptMode.TEXT).load(named).snapshot().files().getFirst();
        assertAll(
                () -> assertThat(silent.requestedScriptMode()).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(silent.scriptMode()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(cannotRaise.scriptMode()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(lowered.scriptMode()).isEqualTo(ScriptMode.TEXT));
    }

    @Test
    void moduleGrantLeavesAnUnnamedIncludedFileAtTheFallback() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("other.xini",
                "#xini 1\n#scripts allow\nother = yes\n");
        final XiniConfig config = Xini.loader().files(files).scripts(ScriptMode.ALLOW)
                .scriptsForModule("app.main", ScriptMode.TEXT)
                .load(XiniSource.text("root.xini", """
                        #xini 1
                        #module app.main
                        #scripts allow
                        #include 'other.xini'
                        root = yes
                        """));
        assertThat(config.snapshot().files()).extracting(XiniFile::scriptMode)
                .containsExactly(ScriptMode.TEXT, ScriptMode.ALLOW);
        assertThat(config.snapshot().warnings()).extracting(XiniDiagnostic::code).contains("XINI0241");
    }

    @Test
    void directoryGrantMatchesSegmentsAndSpecialDirectoryNames() throws IOException {
        final Path granted = Files.createDirectories(this.tempDir.resolve("plain # %20 ä"));
        final Path sibling = Files.createDirectories(this.tempDir.resolve("plain # %20 är"));
        final Path inside = writeScript(granted.resolve("app.xini"));
        final Path outside = writeScript(sibling.resolve("app.xini"));
        final XiniLoader loader = Xini.loader().scripts(ScriptMode.ALLOW)
                .scriptsBelow(granted, ScriptMode.DENY).build();
        assertThat(loader.load(inside).snapshot().files().getFirst().scriptMode()).isEqualTo(ScriptMode.DENY);
        assertThat(loader.load(outside).snapshot().files().getFirst().scriptMode()).isEqualTo(ScriptMode.ALLOW);
    }

    @Test
    @Tag("symlink")
    void symbolicLinkDirectoryGrantIsResolvedSeparatelyForEveryLoad() throws IOException {
        final Path first = Files.createDirectory(this.tempDir.resolve("first"));
        final Path second = Files.createDirectory(this.tempDir.resolve("second"));
        final Path firstFile = writeScript(first.resolve("app.xini"));
        final Path secondFile = writeScript(second.resolve("app.xini"));
        final Path link = this.tempDir.resolve("current");
        try {
            Files.createSymbolicLink(link, first.getFileName());
        } catch (final IOException | UnsupportedOperationException | SecurityException exception) {
            Assumptions.assumeTrue(false, "symbolic links are unavailable: " + exception.getClass().getSimpleName());
        }
        final XiniLoader loader = Xini.loader().scripts(ScriptMode.ALLOW)
                .scriptsBelow(link, ScriptMode.DENY).build();
        assertThat(loader.load(firstFile).snapshot().files().getFirst().scriptMode()).isEqualTo(ScriptMode.DENY);
        Files.delete(link);
        Files.createSymbolicLink(link, second.getFileName());
        assertAll(
                () -> assertThat(loader.load(firstFile).snapshot().files().getFirst().scriptMode())
                        .isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(loader.load(secondFile).snapshot().files().getFirst().scriptMode())
                        .isEqualTo(ScriptMode.DENY));
    }

    @Test
    void invalidModuleGrantLeavesTheBuilderUnchanged() {
        final XiniLoader.Builder builder = Xini.loader().scripts(ScriptMode.ALLOW);
        final String before = builder.build().toString();
        for (final String name : new String[]{"App Main", "", "a.".repeat(16) + "a", "a".repeat(256)}) {
            assertThatThrownBy(() -> builder.scriptsForModule(name, ScriptMode.TEXT))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(builder.build().toString()).isEqualTo(before);
        }
    }

    /**
     * Writes one XINI file requesting the broadest script mode.
     *
     * @param file destination path
     * @return the same path
     * @throws IOException if the fixture cannot be written
     */
    @NotNull
    private static Path writeScript(@NotNull final Path file) throws IOException {
        return Files.writeString(file, "#xini 1\n#scripts allow\nvalue = yes\n", StandardCharsets.UTF_8);
    }
}
