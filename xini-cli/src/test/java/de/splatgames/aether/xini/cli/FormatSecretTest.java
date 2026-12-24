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

package de.splatgames.aether.xini.cli;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that {@code xini format} never shows a secret value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatSecretTest {

    /**
     * Text that only a secret value carries.
     */
    @NotNull
    private static final String MARKER = "SecretMarker7f3a";

    @Test
    @DisplayName("a diagnostic anchored on a secret key's own line shows no secret value")
    void diagnosticOnSecretLine(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("s.xini"), "#xini 1\nsecret   k = \"" + MARKER + "\n[broken\n");
        final CliRun run = CliRun.run(directory, "format", "--check", ".");
        assertThat(run.out() + run.err()).doesNotContain(MARKER);
    }

    @Test
    @DisplayName("what format prints about a script does not depend on the length of a secret")
    void reportsDoNotDependOnLength(@TempDir @NotNull final Path directory) throws IOException {
        final String text = "#xini 1\n#scripts allow\n[a]\nsecret p: string = ${ let a = \"@\"\n a }\n";
        final Path file = directory.resolve("s.xini");
        Files.writeString(file, text.replace("@", MARKER));
        final CliRun shortOne = CliRun.run(directory, "format", "--check", "s.xini");
        Files.writeString(file, text.replace("@", MARKER + MARKER));
        final CliRun longOne = CliRun.run(directory, "format", "--check", "s.xini");

        assertThat(shortOne.err()).contains("XINI2100");
        assertThat(longOne.err()).isEqualTo(shortOne.err());
    }

    @Test
    @DisplayName("neither stdout nor stderr of format shows a secret value")
    void noOutputShowsSecret(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("broken.xini"),
                "#xini 1\nsecret   s = \"" + MARKER + "\"\n[broken\nx: int = " + MARKER + "\n");
        Files.writeString(directory.resolve("plain.xini"), "#xini 1\nsecret   s: int = " + MARKER + "\n");
        final byte[] head = ("#xini 1\nsecret s = \"" + MARKER + "\"\nk = ").getBytes(StandardCharsets.UTF_8);
        final byte[] malformed = new byte[head.length + 2];
        System.arraycopy(head, 0, malformed, 0, head.length);
        malformed[head.length] = (byte) 0xC3;
        malformed[head.length + 1] = '\n';
        Files.write(directory.resolve("malformed.xini"), malformed);
        final CliRun check = CliRun.run(directory, "format", "--check", ".");
        final CliRun format = CliRun.run(directory, "format", ".");
        assertAll(
                () -> assertThat(check.status()).isEqualTo(1),
                () -> assertThat(check.err()).contains("XINI7105").contains("XINI0010"),
                () -> assertThat(check.out() + check.err()).doesNotContain(MARKER),
                () -> assertThat(format.status()).isEqualTo(1),
                () -> assertThat(format.out() + format.err()).doesNotContain(MARKER),
                () -> assertThat(Files.readString(directory.resolve("plain.xini")))
                        .isEqualTo("#xini 1\nsecret s: int = " + MARKER + "\n"));
    }
}
