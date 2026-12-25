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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Removes each bracket, quote and separator of files with {@code secret} keys and looks for their values in every view.
 *
 * <p>The keys stand before, inside and behind the region that the missing character damages. {@code @} stands for the
 * value to hide.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("one missing character beside a secret")
final class MissingBracketSecretTest {

    /**
     * Name of the file in every load.
     */
    private static final String ROOT = "input.xini";

    /**
     * Characters that are removed one at a time.
     */
    private static final String REMOVED = "{}[]();,\"'";

    /**
     * Files that load without an error.
     */
    private static final List<String> FILES = List.of(
            """
            secret first = "@"
            ports = [
              1, 2,
              3
            ]
            secret second = "@"
            [db]
            secret password = "@"
            port = 1
            """,
            """
            limits = {
              low = [1],
              high = [2, 3]
            }
            secret keys = ["@", "@"]
            [db]
            secret login = { user = "@", word = "x@" }
            port = 1
            """,
            """
            ports = [1, 2]
            secret [db]
            password = "@"
            words = ["@",
              "@"]
            [web]
            port = { a = 1, b = 2 }
            """,
            """
            #scripts allow
            secret first = "@"
            script {
                const LIMIT: int = 3;
                fn half(x: int) -> int {
                    if x > LIMIT { x / 2 } else { x }
                }
            }
            secret joined = ${ "\\{self.first}@" }
            size = ${ half([1, 2].len()) }
            [db]
            secret password = "@"
            port = ${ half(8) }
            """,
            """
            #scripts allow
            [db]
            secret password = '@'
            secret length = ${
                let word = "@";
                word.len()
            }
            fn twice(x: int) -> int {
                x * 2
            }
            port = ${ self.twice(4) }
            secret last = \"""
            @
            \"""
            """,
            """
            #scripts allow
            secret first = "@"
            script {
              fn one() -> int {
                1
              }
              fn two() -> int {
                if true {
                  2
                } else {
                  3
                }
              }
            }
              [db]
              secret password = "@"
              secret login = {
                user = "@"
            }
              port = ${ two() }
            """);

    /**
     * Loads every damaged file and reads all views of the library.
     */
    @Test
    @Timeout(100)
    @DisplayName("no view of the library shows the value")
    void libraryHidesTheValue() {
        final List<String> leaks = new ArrayList<>();
        int failed = 0;
        for (final String text : damaged()) {
            final XiniSource source = XiniSource.memory(XiniMemoryFiles.create().put(ROOT, text), ROOT);
            final XiniLoadResult result = Xini.loader().scripts(ScriptPolicy.allow().build()).build().tryLoad(source);
            failed += result.hasErrors() ? 1 : 0;
            SecretViews.leaks(SecretViews.MARKER, result).forEach(view -> leaks.add(view + " of " + text));
            SecretViews.leaksOfLoad(SecretViews.MARKER, source).forEach(view -> leaks.add(view + " of " + text));
        }
        assertThat(failed).as("failed loads").isGreaterThan(200);
        assertThat(leaks).isEmpty();
    }

    /**
     * Checks every damaged file on the command line.
     *
     * @param directory directory for the files
     * @throws IOException if a file cannot be written
     */
    @Test
    @Timeout(100)
    @DisplayName("the command line shows the value neither as text nor as JSON")
    void commandLineHidesTheValue(@TempDir @NotNull final Path directory) throws IOException {
        final List<String> leaks = new ArrayList<>();
        for (final String text : damaged()) {
            Files.writeString(directory.resolve(ROOT), text);
            for (final String form : List.of("human", "json")) {
                if (SecretViews.containsWindow(ToolViews.commandLine(directory, ROOT, form), SecretViews.MARKER)) {
                    leaks.add(form + " of " + text);
                }
            }
        }
        assertThat(leaks).isEmpty();
    }

    /**
     * Removes each character in turn, from the files with either line terminator.
     *
     * @return damaged files
     */
    @NotNull
    private static List<String> damaged() {
        final List<String> damaged = new ArrayList<>();
        for (final String file : FILES) {
            final String text = "#xini 1\n" + file.replace("@", SecretViews.MARKER);
            assertThat(Xini.loader().scripts(ScriptPolicy.allow().build()).build().tryLoad(XiniSource.memory(
                    XiniMemoryFiles.create().put(ROOT, text), ROOT)).diagnostics()).as(text).isEmpty();
            for (int index = 0; index < text.length(); index++) {
                if (REMOVED.indexOf(text.charAt(index)) >= 0) {
                    final String without = text.substring(0, index) + text.substring(index + 1);
                    damaged.add(without);
                    damaged.add(without.replace("\n", "\r\n"));
                }
            }
        }
        return damaged;
    }
}
