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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves what {@code xini check} reports about documentation and how the lint options set its levels.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("xini check, documentation")
class CheckDocumentationTest {

    /**
     * Proves that the options of the command line reach the lints of the documentation check.
     *
     * @param directory working directory
     * @throws IOException if the file cannot be written
     */
    @Test
    @DisplayName("-W, -A, -D and -F set the levels of the documentation lints")
    void lintOptions(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("app.xini"), "#xini 1.1\n/// See [a.b].\nport = 1\n");
        assertThat(check(directory).err()).contains("warning[XINI0120]");
        assertThat(check(directory, "-A", "XINI0120").err()).doesNotContain("XINI0120");
        assertThat(check(directory, "-W", "broken-doc-link", "-A", "broken-doc-link").err())
                .doesNotContain("XINI0120");
        assertThat(check(directory, "-A", "broken-doc-link", "-W", "XINI0120").err()).contains("warning[XINI0120]");
        assertThat(check(directory, "-D", "broken-doc-link").status()).isNotZero();
        final CliRun forbidden = check(directory, "-F", "broken-doc-link", "-A", "broken-doc-link");
        assertThat(forbidden.err()).contains("AN0894");
        assertThat(check(directory, "-F", "broken-doc-link").err()).contains("error[XINI0120]");
        assertThat(check(directory, "-A", "broken-doc-link", "-F", "XINI0120").err()).contains("error[XINI0120]");
        assertThat(forbidden.status()).isNotZero();
        assertThat(check(directory, "--warn=missing-docs").err()).doesNotContain("XINI0128");
        assertThat(check(directory, "-W", "no-such-lint").err()).contains("AN0893");

        Files.writeString(directory.resolve("app.xini"), "#xini 1.1\n#module app.lib\nport = 1\n");
        assertThat(check(directory).err()).doesNotContain("XINI0128");
        for (final String[] option : new String[][]{{"-W", "missing-docs"}, {"-Wmissing-docs"},
                {"--warn=missing-docs"}, {"-W", "XINI0128"}}) {
            assertThat(check(directory, option).err()).as(Arrays.toString(option)).contains("warning[XINI0128]");
        }
    }

    /**
     * Proves that the reason an example fails is part of the report.
     *
     * @param directory working directory
     * @throws IOException if the file cannot be written
     */
    @Test
    @DisplayName("a failed example says why")
    void exampleReason(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("app.xini"),
                "#xini 1.1\n/// ```xini\n/// #xini 1.1\n/// port = 1\n/// port = 2\n/// ```\nport = 1\n");
        assertThat(check(directory).err()).contains("= help: error[XINI");
    }

    /**
     * Runs {@code xini check app.xini} with options.
     *
     * @param directory working directory
     * @param options options before the file
     * @return the outcome
     */
    @NotNull
    private static CliRun check(@NotNull final Path directory, @NotNull final String... options) {
        return CliRun.run(directory, Stream.concat(Stream.concat(Stream.of("check"), Arrays.stream(options)),
                Stream.of("app.xini")).toArray(String[]::new));
    }
}
