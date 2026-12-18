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

import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies golden-directory wiring, byte-preserving decoding and explicit error marks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GoldenGroupsTest {

    /**
     * Literal tree snapshot of {@code a=1} followed by one line feed.
     */
    private static final String ENTRY_TREE = """
            FILE@0..4
              ROOT_SECTION@0..4
                ENTRY@0..4
                  KEY_TEXT@0..1 "a"
                  EQUALS@1..2 "="
                  PLAIN_VALUE@2..4
                    BARE_VALUE@2..3 "1"
                    NEWLINE@3..4 "\\n"
              EOF@4..4 ""
            """;

    /**
     * Literal tree snapshot of one unclosed section header.
     */
    private static final String ERROR_TREE = """
            FILE@0..3
              SECTION@0..3
                SECTION_HEADER@0..3
                  L_BRACKET@0..1 "["
                  SECTION_TEXT@1..2 "a"
                  NEWLINE@2..3 "\\n"
              EOF@3..3 ""
            error[XINI0020]@0..1: section header is not closed; missing `]`
            """;

    /**
     * Literal tree snapshot proving a CRLF reaches the snapshot function intact.
     */
    private static final String CRLF_TREE = """
            FILE@0..5
              ROOT_SECTION@0..5
                ENTRY@0..5
                  KEY_TEXT@0..1 "a"
                  EQUALS@1..2 "="
                  PLAIN_VALUE@2..5
                    BARE_VALUE@2..3 "1"
                    NEWLINE@3..5 "\\r\\n"
              EOF@5..5 ""
            """;

    @Test
    @DisplayName("a matching golden case passes every attached check")
    void matchingCasePasses(@NotNull @TempDir final Path root) throws IOException {
        write(inputs(root).resolve("x.ini"), "a=1\n");
        write(trees(root).resolve("x.tree"), ENTRY_TREE);

        final Map<String, Throwable> results = TestNodes.run(
                GoldenGroups.ini(inputs(root), trees(root), XiniProfile.INI_1, false).toTests());
        assertThat(results.keySet()).containsExactly("x.ini");
        assertThat(results.get("x.ini")).isNull();
    }

    @Test
    @DisplayName("a missing tree expectation fails with a snapshot mismatch outside update mode")
    void missingExpectationFailsOutsideUpdateMode(@NotNull @TempDir final Path root) throws IOException {
        Assumptions.assumeTrue(ExpectMode.current() != ExpectMode.UPDATE,
                "update mode creates missing expectations by contract");
        write(inputs(root).resolve("x.ini"), "a=1\n");

        final Map<String, Throwable> results = TestNodes.run(
                GoldenGroups.ini(inputs(root), trees(root), XiniProfile.INI_1, false).toTests());
        assertThat(results.get("x.ini")).isInstanceOf(SnapshotMismatchError.class);
    }

    @Test
    @DisplayName("a golden case runs the primary-code invariant")
    void goldenCaseRunsPrimaryCodeCheck(@NotNull @TempDir final Path root) throws IOException {
        final XiniParseOptions options = XiniParseOptions.defaults().withProfile(XiniProfile.INI_1);
        final String input = "a = 1\nb = 2\n";
        write(inputs(root).resolve("x.ini"), input);
        write(trees(root).resolve("x.tree"), IniSyntax.tree(options, input));

        assertThat(TestNodes.run(GoldenGroups.ini(
                inputs(root), trees(root), options, false, SyntaxChecks::withFrameworkTokenLimit).toTests())
                .get("x.ini"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("AN0106");
    }

    @Test
    @DisplayName("a golden case accepts a rewritten token limit")
    void goldenCaseAcceptsARewrittenTokenLimit(@NotNull @TempDir final Path root) throws IOException {
        final XiniParseOptions options = limitedOptions();
        final String input = "a = 1\nb = 2\n";
        write(inputs(root).resolve("x.ini"), input);
        write(trees(root).resolve("x.tree"), IniSyntax.tree(options, input));

        assertThat(TestNodes.run(GoldenGroups.ini(inputs(root), trees(root), options, true).toTests()).get("x.ini"))
                .isNull();
        assertThat(IniSyntax.parse(options, input).diagnostics())
                .extracting(diagnostic -> diagnostic.code().id()).contains("XINI0040");
    }

    @Test
    @DisplayName("an ok root rejects an input with an error")
    void okRootRejectsAnInputWithAnError(@NotNull @TempDir final Path root) throws IOException {
        write(inputs(root).resolve("x.ini"), "[a\n");
        write(trees(root).resolve("x.tree"), ERROR_TREE);

        final Map<String, Throwable> results = TestNodes.run(
                GoldenGroups.ini(inputs(root), trees(root), XiniProfile.INI_1, false).toTests());
        assertThat(results.get("x.ini"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("expected no errors");
    }

    @Test
    @DisplayName("an err root rejects an input without an error")
    void errRootRejectsAnInputWithoutAnError(@NotNull @TempDir final Path root) throws IOException {
        write(inputs(root).resolve("x.ini"), "a=1\n");
        write(trees(root).resolve("x.tree"), ENTRY_TREE);

        final Map<String, Throwable> results = TestNodes.run(
                GoldenGroups.ini(inputs(root), trees(root), XiniProfile.INI_1, true).toTests());
        assertThat(results.get("x.ini"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("expected at least one error");
    }

    @Test
    @DisplayName("an orphaned tree is reported by the separate layout checker")
    void orphanedTreeIsReported(@NotNull @TempDir final Path root) throws IOException {
        Files.createDirectories(inputs(root));
        write(trees(root).resolve("ok/comments/y.tree"), ENTRY_TREE);
        final Path rendered = Files.createDirectories(root.resolve("ini-1-human"));

        assertThat(Ini1Layout.violations(inputs(root), trees(root), rendered))
                .containsExactly("ok/comments/y.tree: orphaned tree expectation");
    }

    @Test
    @DisplayName("CRLF bytes reach the snapshot without line-ending normalization")
    void crlfReachesTheSnapshot(@NotNull @TempDir final Path root) throws IOException {
        Files.createDirectories(inputs(root));
        Files.write(inputs(root).resolve("x.ini"), new byte[] {'a', '=', '1', '\r', '\n'});
        write(trees(root).resolve("x.tree"), CRLF_TREE);

        final Map<String, Throwable> results = TestNodes.run(
                GoldenGroups.ini(inputs(root), trees(root), XiniProfile.INI_1, false).toTests());
        assertThat(results.get("x.ini")).isNull();
    }

    @Test
    @DisplayName("invalid UTF-8 fails the golden case before callbacks run")
    void invalidUtf8InputFailsTheCase(@NotNull @TempDir final Path root) throws IOException {
        Files.createDirectories(inputs(root));
        Files.write(inputs(root).resolve("x.ini"), new byte[] {(byte) 0xFF});
        write(trees(root).resolve("x.tree"), "unused\n");

        final Map<String, Throwable> results = TestNodes.run(
                GoldenGroups.ini(inputs(root), trees(root), XiniProfile.INI_1, false).toTests());
        assertThat(results.get("x.ini")).isInstanceOf(UncheckedIOException.class);
    }

    /**
     * Returns the synthetic input root for one golden-directory test.
     *
     * @param root synthetic fixture root
     * @return input root below {@code root}
     */
    @NotNull
    private static Path inputs(@NotNull final Path root) {
        return root.resolve("inputs");
    }

    /**
     * Returns the synthetic tree-expectation root for one golden-directory test.
     *
     * @param root synthetic fixture root
     * @return tree-expectation root below {@code root}
     */
    @NotNull
    private static Path trees(@NotNull final Path root) {
        return root.resolve("trees");
    }

    /**
     * Creates the deliberate token-limited parser control.
     *
     * @return INI-1 options that report the framework token-limit code
     */
    @NotNull
    private static XiniParseOptions limitedOptions() {
        return XiniParseOptions.defaults()
                .withProfile(XiniProfile.INI_1)
                .withLimits(SyntaxLimits.defaults().withMaxTokens(2));
    }

    /**
     * Writes one UTF-8 fixture without platform-default charset dependence.
     *
     * @param path fixture path
     * @param text exact text
     * @throws IOException if the fixture cannot be written
     */
    private static void write(@NotNull final Path path, @NotNull final String text) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }
}
