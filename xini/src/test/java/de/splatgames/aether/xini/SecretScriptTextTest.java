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

import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.value.ScriptText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that the script text of a secret is masked wherever the secret comes from.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretScriptTextTest {

    /**
     * Header of a file that keeps its script text.
     */
    private static final String HEADER = "#xini 1\n#scripts allow\n";

    /**
     * Loads one file under the text ceiling.
     *
     * @param body the file text after the header
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final String body) {
        return Xini.loader().scripts(ScriptMode.TEXT).load(XiniSource.text("app.xini", HEADER + body));
    }

    /**
     * Asserts that the source of a path is the mask and holds no clear text.
     *
     * @param config the configuration
     * @param path the path of a script
     */
    private static void assertMasked(@NotNull final XiniConfig config, @NotNull final String path) {
        final ScriptText text = config.getScriptText(path);
        assertAll(
                () -> assertThat(text.source()).isEqualTo("***"),
                () -> assertThat(config.findScriptText(path)).isEqualTo(text),
                () -> assertThat(text.toString()).doesNotContain("hunter2"));
    }

    @Test
    @DisplayName("a computed key in a secret section gives the mask")
    void keyInSecretSection() {
        assertMasked(load("secret [s]\nk = ${ \"hunter2\" }\n"), "s.k");
    }

    @Test
    @DisplayName("a computed key in a sub-section of a secret section gives the mask")
    void keyInSubSection() {
        assertMasked(load("secret [s]\n[s.t]\nk = ${ \"hunter2\" }\n"), "s.t.k");
    }

    @Test
    @DisplayName("a computed key of an included file below a secret section of the including file gives the mask")
    void keyInIncludedFile() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "app.xini", HEADER + "#include 'b.xini'\nsecret [s]\n",
                "b.xini", HEADER + "[s]\nk = ${ \"hunter2\" }\n"));
        final XiniConfig config = Xini.loader().scripts(ScriptMode.TEXT).load(XiniSource.memory(files, "app.xini"));

        assertMasked(config, "s.k");
    }

    @ParameterizedTest
    @EnumSource(value = ScriptMode.class, names = {"TEXT", "ALLOW"})
    @DisplayName("a check that reads a secret gives the mask")
    void checkReadingSecret(@NotNull final ScriptMode mode) {
        final XiniConfig config = Xini.loader().scripts(mode).load(XiniSource.text("app.xini",
                HEADER + "[s]\nsecret pw = \"hunter2\"\ncheck c = self.pw != \"hunter2-not\"\n"));

        assertMasked(config, "s.c");
    }

    @Test
    @DisplayName("a secret mutating function gives the mask")
    void secretMutatingFunction() {
        final XiniConfig config = load("[s]\nv: string = \"a\"\nsecret mut fn m() { self.v = \"hunter2\"; }\n");

        assertMasked(config, "s.m");
    }

    @Test
    @DisplayName("a function that reads no secret keeps its source")
    void openSourceStaysVisible() {
        final XiniConfig config = load("[s]\nsecret pw = \"hunter2\"\nfn f() -> int = 1\n");

        assertThat(config.getScriptText("s.f").source()).isEqualTo("fn f() -> int = 1");
    }
}
