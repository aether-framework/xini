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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Tests the corpus walk shared by the unchanged-save and format-meaning properties.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CorpusInputsTest {

    @Test
    @DisplayName("corpus cases, directory cases and group files each become inputs with their profile and level")
    void walksEveryKindOfInput(@NotNull @TempDir final Path root) throws IOException {
        write(root.resolve("profile-windows/plain/a.ini"), "[a]\nx = 1\n");
        write(root.resolve("profile-windows/plain/b.ini"), "[b]\ny = 2\n");
        write(root.resolve("profile-windows/plain/notes.txt"), "not an input\n");
        write(root.resolve("group/two.tree.corpus"),
                "===\nfirst\n:ok\n===\n#xini 1\n[a]\n---\nexpected\n===\nsecond\n:error\n===\n[b\n---\nexpected\n");
        write(root.resolve("level/run-case/case.json"),
                "{\"level\":\"xini\",\"expect\":\"ok\",\"root\":\"run\",\"profile\":\"configparser\","
                        + "\"snapshots\":[\"tree\"]}");
        write(root.resolve("level/run-case/run"), "#!/bin/sh\n#xini 1\n");
        write(root.resolve("level/run-case/other.xini"), "[o]\n");
        Files.createDirectories(root.resolve("bytes"));
        Files.write(root.resolve("bytes/utf16.ini"), new byte[] {(byte) 0xFF, (byte) 0xFE, 0x5B, 0x00, (byte) 0xD8});

        final List<CorpusInputs.Input> inputs = CorpusInputs.every(root);

        assertThat(inputs).extracting(CorpusInputs.Input::label).containsExactly(
                "bytes/utf16.ini",
                "group/two.tree.corpus/first",
                "group/two.tree.corpus/second",
                "level/run-case/other.xini",
                "level/run-case/run",
                "profile-windows/plain/a.ini",
                "profile-windows/plain/b.ini");
        assertThat(inputs.get(0).text()).isFalse();
        assertThat(inputs.get(1).rootName()).isEqualTo("input.xini");
        assertThat(inputs.get(1).fromCorpus()).isTrue();
        assertThat(inputs.get(2).rootName()).isEqualTo("input.ini");
        assertThat(new String(inputs.get(2).root(), StandardCharsets.UTF_8)).isEqualTo("[b");
        assertThat(inputs.get(3).level()).isNull();
        assertThat(inputs.get(4).rootName()).isEqualTo("run");
        assertThat(inputs.get(4).level()).isEqualTo(XiniLevel.XINI);
        assertThat(inputs.get(4).profile()).isEqualTo(XiniProfile.CONFIGPARSER);
        assertThat(inputs.get(4).files()).containsOnlyKeys("case.json", "other.xini", "run");
        assertThat(inputs.get(4).fromCorpus()).isFalse();
        assertThat(inputs.get(5).profile()).isEqualTo(XiniProfile.WINDOWS);
        assertThat(inputs.get(5).files()).containsOnlyKeys("a.ini", "b.ini");
        assertThat(inputs.get(5).text()).isTrue();
    }

    @Test
    @DisplayName("a migration golden takes the profile its directory names, another migrate file the reference one")
    void migrationGoldensTakeTheirDirectoryProfile(@NotNull @TempDir final Path root) throws IOException {
        write(root.resolve("migrate/text/configparser/git.ini"), "[a]\nx = 1\n");
        write(root.resolve("migrate/text/configparser/git.xini"), "#xini 1\n[a]\nx = 1\n");
        write(root.resolve("migrate/text/ini-1/app.ini"), "[a]\n");
        write(root.resolve("migrate/text/windows/desktop.ini"), "[a]\n");
        write(root.resolve("migrate/windows.ini"), "[a]\n");

        final List<CorpusInputs.Input> inputs = CorpusInputs.every(root);

        assertThat(inputs).extracting(CorpusInputs.Input::label, CorpusInputs.Input::profile).containsExactly(
                tuple("migrate/text/configparser/git.ini", XiniProfile.CONFIGPARSER),
                tuple("migrate/text/configparser/git.xini", XiniProfile.CONFIGPARSER),
                tuple("migrate/text/ini-1/app.ini", XiniProfile.INI_1),
                tuple("migrate/text/windows/desktop.ini", XiniProfile.WINDOWS),
                tuple("migrate/windows.ini", XiniProfile.INI_1));
    }

    /**
     * Writes a UTF-8 file, creating its directories.
     *
     * @param file file to write
     * @param text content
     * @throws IOException if writing fails
     */
    private static void write(@NotNull final Path file, @NotNull final String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }
}
