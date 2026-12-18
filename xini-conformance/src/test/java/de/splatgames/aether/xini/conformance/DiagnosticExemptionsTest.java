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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the parser of the diagnostics exemption ledger.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiagnosticExemptionsTest {

    /**
     * Module reference of the test source that {@link #project(Path)} writes.
     */
    private static final String REFERENCE = "xini-bind/src/test/java/de/example/BindTest.java#raisesTheCode";

    @Test
    @DisplayName("module and none rows are read in order and comments are skipped")
    void readsRows(@NotNull @TempDir final Path root) throws IOException {
        final Path project = project(root);
        final List<DiagnosticExemptions.Exemption> rows = DiagnosticExemptions.parse(
                "# code\tkind\ttext\nXINI4100\tmodule\t" + REFERENCE + "\nXINI0030\tnone\tdeclared, never raised\n",
                project);
        assertThat(rows).containsExactly(new DiagnosticExemptions.Exemption("XINI4100", true, REFERENCE),
                new DiagnosticExemptions.Exemption("XINI0030", false, "declared, never raised"));
    }

    @Test
    @DisplayName("a ledger is read from its file")
    void readsAFile(@NotNull @TempDir final Path root) throws IOException {
        final Path file = Files.writeString(root.resolve("exempt.tsv"), "XINI0030\tnone\tdeclared, never raised\n",
                StandardCharsets.UTF_8);
        assertThat(DiagnosticExemptions.read(file, root))
                .containsExactly(new DiagnosticExemptions.Exemption("XINI0030", false, "declared, never raised"));
    }

    @Test
    @DisplayName("an empty body and a body of comments only are rejected")
    void rejectsAnEmptyBody(@NotNull @TempDir final Path root) {
        assertInvalid("", root, "exempt.tsv holds no row");
        assertInvalid("# only a comment\n", root, "exempt.tsv holds no row");
    }

    @Test
    @DisplayName("malformed rows are rejected with their line")
    void rejectsMalformedRows(@NotNull @TempDir final Path root) throws IOException {
        final Path project = project(root);
        assertInvalid("XINI0030\tnone\n", project, "exempt.tsv:1: a row has three tab-separated fields");
        assertInvalid("\n", project, "exempt.tsv:1: a row has three tab-separated fields");
        assertInvalid("XINI030\tnone\tdeclared, never raised\n", project, "exempt.tsv:1: 'XINI030' is no XINI code");
        assertInvalid("XINI0030\tskip\tdeclared, never raised\n", project,
                "exempt.tsv:1: the kind is 'module' or 'none', not 'skip'");
        assertInvalid("XINI0030\tnone\tdeclared, never raised\nXINI0030\tnone\tdeclared, never raised\n", project,
                "exempt.tsv:2: XINI0030 is exempted twice");
        assertInvalid("XINI0030\tnone\tunreachable\n", project,
                "exempt.tsv:1: a 'none' row gives a reason of at least 20 characters");
    }

    @Test
    @DisplayName("a module row must name an existing test method")
    void rejectsBrokenReferences(@NotNull @TempDir final Path root) throws IOException {
        final Path project = project(root);
        assertInvalid("XINI4100\tmodule\tBindTest#raisesTheCode\n", project,
                "exempt.tsv:1: a 'module' row names <module>/src/test/java/<path>.java#<method>, "
                        + "not 'BindTest#raisesTheCode'");
        assertInvalid("XINI4100\tmodule\txini-bind/src/test/java/de/example/Other.java#raisesTheCode\n", project,
                "exempt.tsv:1: no test source xini-bind/src/test/java/de/example/Other.java");
        assertInvalid("XINI4100\tmodule\txini-bind/src/test/java/de/example/BindTest.java#missing\n", project,
                "exempt.tsv:1: xini-bind/src/test/java/de/example/BindTest.java declares no method missing");
    }

    @Test
    @DisplayName("a see reference in a none row must name an existing class that mentions the member")
    void checksSeeReferences(@NotNull @TempDir final Path root) throws IOException {
        final Path project = project(root);
        assertThat(DiagnosticExemptions.parse("XINI4003\tnone\tneeds a host file, see BindTest#raisesTheCode\n",
                project)).hasSize(1);
        assertInvalid("XINI4003\tnone\tneeds a host file, see GoneTest#raisesTheCode\n", project,
                "exempt.tsv:1: no source of the class GoneTest below the project");
        assertInvalid("XINI4003\tnone\tneeds a host file, see BindTest#vanished\n", project,
                "exempt.tsv:1: xini-bind/src/test/java/de/example/BindTest.java declares no member vanished");
    }

    /**
     * Writes a project with one test source that declares {@code raisesTheCode}.
     *
     * @param root temporary directory
     * @return project directory
     * @throws IOException if writing fails
     */
    @NotNull
    private static Path project(@NotNull final Path root) throws IOException {
        final Path source = root.resolve("xini-bind/src/test/java/de/example/BindTest.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "final class BindTest {\n    void raisesTheCode() {\n    }\n}\n",
                StandardCharsets.UTF_8);
        return root;
    }

    /**
     * Asserts that ledger text is rejected with a message.
     *
     * @param text ledger text
     * @param project project directory
     * @param message expected message
     */
    private static void assertInvalid(@NotNull final String text,
                                      @NotNull final Path project,
                                      @NotNull final String message) {
        assertThatThrownBy(() -> DiagnosticExemptions.parse(text, project))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }
}
