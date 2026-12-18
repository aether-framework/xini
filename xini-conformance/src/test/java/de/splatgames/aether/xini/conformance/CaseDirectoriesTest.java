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
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies lazy directory-case discovery, structure checks and execution order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CaseDirectoriesTest {

    /**
     * Literal tree expectation for {@code a=1} followed by one line feed.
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
     * Literal tree expectation for an unclosed section header.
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

    @Test
    @DisplayName("a nested directory case runs through its group path")
    void runsACase(@NotNull @TempDir final Path root) throws IOException {
        final Path directory = Files.createDirectories(root.resolve("g/one"));
        writeCase(directory, "ini", "ok", "tree", "a=1\n", ENTRY_TREE);

        final Map<String, Throwable> results = TestNodes.run(
                CaseDirectories.of(root, IniSyntaxSubject.INSTANCE));
        assertThat(results.keySet()).containsExactly("g/one");
        assertThat(results.get("g/one")).isNull();
    }

    @Test
    @DisplayName("a non-neutral host is rejected by a subject that does not consume host settings")
    void rejectsHostForUnsupportedSubject(@NotNull @TempDir final Path root) throws IOException {
        writeCase(root, "ini", "ok", "tree", "a=1\n", ENTRY_TREE);
        write(root.resolve("case.json"), """
                {"level":"ini","expect":"ok","snapshots":["tree"],
                 "host":{"ceiling":"allow"}}
                """);

        final Throwable failure = TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE))
                .get(root.getFileName().toString());
        assertThat(failure).isInstanceOf(AssertionError.class)
                .hasMessage(root.getFileName() + ": manifest member 'host' is not supported by this group");
    }

    @Test
    @DisplayName("an explicitly empty host remains acceptable to every subject")
    void acceptsEmptyHostForUnsupportedSubject(@NotNull @TempDir final Path root) throws IOException {
        writeCase(root, "ini", "ok", "tree", "a=1\n", ENTRY_TREE);
        write(root.resolve("case.json"),
                "{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":[\"tree\"],\"host\":{}}\n");

        assertThat(TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE)).values()).containsOnlyNulls();
    }

    @Test
    @DisplayName("an error case passes only when its subject has an error")
    void errorCase(@NotNull @TempDir final Path root) throws IOException {
        final Path good = Files.createDirectories(root.resolve("good"));
        writeCase(good, "ini", "error", "tree", "[a\n", ERROR_TREE);
        final Path bad = Files.createDirectories(root.resolve("bad"));
        writeCase(bad, "ini", "error", "tree", "a=1\n", ENTRY_TREE);

        final Map<String, Throwable> results = TestNodes.run(
                CaseDirectories.of(root, IniSyntaxSubject.INSTANCE));
        assertThat(results.get("good")).isNull();
        assertThat(results.get("bad"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("expected at least one error");
    }

    @Test
    @DisplayName("a declared snapshot without an expectation fails outside update mode")
    void missingExpectationFailsOutsideUpdateMode(@NotNull @TempDir final Path root) throws IOException {
        Assumptions.assumeTrue(ExpectMode.current() != ExpectMode.UPDATE,
                "update mode creates missing expectations by contract");
        writeManifest(root, "ini", "ok", "tree");
        write(root.resolve("input.ini"), "a=1\n");

        final Throwable failure = TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE))
                .get(root.getFileName().toString());
        assertThat(failure).isInstanceOf(SnapshotMismatchError.class);
    }

    @Test
    @DisplayName("a directory case runs the primary-code invariant")
    void directoryCaseRunsPrimaryCodeCheck(@NotNull @TempDir final Path root) throws IOException {
        final XiniParseOptions options = XiniParseOptions.defaults().withProfile(XiniProfile.INI_1);
        final String input = "a = 1\nb = 2\n";
        writeCase(root, "ini", "ok", "tree", input, IniSyntax.tree(options, input));

        final Throwable failure = TestNodes.run(CaseDirectories.of(
                        root, IniSyntaxSubject.withOptions(options, SyntaxChecks::withFrameworkTokenLimit)))
                .get(root.getFileName().toString());
        assertThat(failure).isInstanceOf(AssertionError.class).hasMessageContaining("AN0106");
    }

    @Test
    @DisplayName("a directory case accepts a rewritten token limit")
    void directoryCaseAcceptsARewrittenTokenLimit(@NotNull @TempDir final Path root) throws IOException {
        final XiniParseOptions options = limitedOptions();
        final String input = "a = 1\nb = 2\n";
        writeCase(root, "ini", "error", "tree", input, IniSyntax.tree(options, input));

        final Throwable failure = TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.withOptions(options)))
                .get(root.getFileName().toString());
        assertThat(failure).isNull();
        assertThat(IniSyntax.parse(options, input).diagnostics())
                .extracting(diagnostic -> diagnostic.code().id()).contains("XINI0040");
    }

    @Test
    @DisplayName("an undeclared expectation is rejected before snapshots run")
    void orphanedExpectationFails(@NotNull @TempDir final Path root) throws IOException {
        writeCase(root, "ini", "ok", "tree", "a=1\n", ENTRY_TREE);
        write(root.resolve("expected.model"), "model\n");

        final Throwable failure = TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE))
                .get(root.getFileName().toString());
        assertThat(failure).isInstanceOf(AssertionError.class)
                .hasMessageContaining("orphaned expectation expected.model");
    }

    @Test
    @DisplayName("a case-folded undeclared expectation is rejected on every file system")
    void caseFoldedOrphanedExpectationFails(@NotNull @TempDir final Path root) throws IOException {
        writeCase(root, "ini", "ok", "tree", "a=1\n", ENTRY_TREE);
        write(root.resolve("Expected.model"), "model\n");

        final Throwable failure = TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE))
                .get(root.getFileName().toString());
        assertThat(failure).isInstanceOf(AssertionError.class)
                .hasMessageContaining("orphaned expectation Expected.model");
    }

    @Test
    @DisplayName("a missing root file is rejected explicitly")
    void missingRootFileFails(@NotNull @TempDir final Path root) throws IOException {
        writeManifest(root, "ini", "ok", "tree");
        write(root.resolve("expected.tree"), ENTRY_TREE);

        final Throwable failure = TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE))
                .get(root.getFileName().toString());
        assertThat(failure).isInstanceOf(AssertionError.class)
                .hasMessageContaining("root file 'input.ini' is missing");
    }

    @Test
    @DisplayName("multiple snapshots run in their manifest order before checks")
    void snapshotsRunInManifestOrder(@NotNull @TempDir final Path root) throws IOException {
        write(root.resolve("case.json"), "{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":[\"tree\",\"model\"]}\n");
        write(root.resolve("input.ini"), "a=1\n");
        write(root.resolve("expected.tree"), "tree\n");
        write(root.resolve("expected.model"), "model\n");
        final RecordingSubject subject = new RecordingSubject();

        assertThat(TestNodes.run(CaseDirectories.of(root, subject)).values()).containsOnlyNulls();
        assertThat(subject.calls).containsExactly("snapshot:tree", "snapshot:model", "check", "errors");
    }

    @Test
    @DisplayName("an unsupported snapshot kind reaches the subject tripwire")
    void unknownKindFails(@NotNull @TempDir final Path root) throws IOException {
        writeManifest(root, "ini", "ok", "model");
        write(root.resolve("input.ini"), "a=1\n");
        write(root.resolve("expected.model"), "model\n");

        final Throwable failure = TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE))
                .get(root.getFileName().toString());
        assertThat(failure).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unknown snapshot kind 'model'");
    }

    @Test
    @DisplayName("XINI level trips the absent-subject wire")
    void xiniLevelTripsTheWire(@NotNull @TempDir final Path root) throws IOException {
        writeManifest(root, "xini", "ok", "tree");
        write(root.resolve("input.xini"), "a=1\n");

        final Throwable failure = TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE))
                .get(root.getFileName().toString());
        assertThat(failure).isInstanceOf(AssertionError.class)
                .hasMessageContaining("level xini has no subject in this harness yet");
    }

    @Test
    @DisplayName("discovery does not descend into a manifest-bearing case")
    void doesNotDescendIntoACase(@NotNull @TempDir final Path root) throws IOException {
        final Path outer = Files.createDirectories(root.resolve("one"));
        writeCase(outer, "ini", "ok", "tree", "a=1\n", ENTRY_TREE);
        final Path nested = Files.createDirectories(outer.resolve("sub"));
        writeCase(nested, "ini", "ok", "tree", "a=1\n", ENTRY_TREE);

        assertThat(TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE)).keySet())
                .containsExactly("one");
    }

    @Test
    @DisplayName("case directory nodes are ordered by name")
    void casesRunInNameOrder(@NotNull @TempDir final Path root) throws IOException {
        writeCase(Files.createDirectory(root.resolve("z")), "ini", "ok", "tree", "a=1\n", ENTRY_TREE);
        writeCase(Files.createDirectory(root.resolve("a")), "ini", "ok", "tree", "a=1\n", ENTRY_TREE);

        final TestGroup group = CaseDirectories.of(root, IniSyntaxSubject.INSTANCE);
        assertThat(group.children()).extracting(node -> node.name()).containsExactly("a", "z");
    }

    @Test
    @DisplayName("nested groups and cases freeze in lexical full-path order")
    void nestedGroupsAndCasesFreezeInFullPathOrder(@NotNull @TempDir final Path root) throws IOException {
        writeCase(Files.createDirectories(root.resolve("a")), "ini", "ok", "tree", "a=1\n", ENTRY_TREE);
        writeCase(Files.createDirectories(root.resolve("B/z")), "ini", "ok", "tree", "a=1\n", ENTRY_TREE);
        writeCase(Files.createDirectories(root.resolve("c/a")), "ini", "ok", "tree", "a=1\n", ENTRY_TREE);
        writeCase(Files.createDirectories(root.resolve("c/x/deep")), "ini", "ok", "tree", "a=1\n", ENTRY_TREE);
        writeCase(Files.createDirectories(root.resolve("d")), "ini", "ok", "tree", "a=1\n", ENTRY_TREE);

        assertThat(TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE)).keySet())
                .containsExactly("B/z", "a", "c/a", "c/x/deep", "d");
    }

    @Test
    @DisplayName("case discovery accepts the directory limit and rejects one directory over")
    void directoriesEnforceTheInclusiveLimit(@NotNull @TempDir final Path root) throws IOException {
        assertThat(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE, 1).children()).isEmpty();

        Files.createDirectory(root.resolve("child"));
        assertThatThrownBy(() -> CaseDirectories.of(root, IniSyntaxSubject.INSTANCE, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("more than 1 directories");
    }

    @Test
    @DisplayName("a missing directory root produces an empty group")
    void missingRootIsEmpty(@NotNull @TempDir final Path root) {
        assertThat(CaseDirectories.of(root.resolve("missing"), IniSyntaxSubject.INSTANCE).children()).isEmpty();
    }

    @Test
    @DisplayName("a manifest with malformed UTF-8 is rejected with its case name")
    void readManifestRejectsMalformedUtf8(@NotNull @TempDir final Path root) throws IOException {
        final Path manifest = root.resolve("case.json");
        Files.write(manifest, new byte[] {(byte) 0xFF});

        assertThatThrownBy(() -> CaseDirectories.readManifest(manifest, "fixture"))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessage("fixture/case.json is not valid UTF-8");
    }

    @Test
    @DisplayName("a manifest accepts its size limit and rejects one byte over")
    void readManifestEnforcesTheInclusiveLimit(@NotNull @TempDir final Path root) throws IOException {
        final Path manifest = root.resolve("case.json");
        write(manifest, "{}");

        assertThat(CaseDirectories.readManifest(manifest, "fixture", 2L)).isEqualTo("{}");
        assertThatThrownBy(() -> CaseDirectories.readManifest(manifest, "fixture", 1L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("fixture/case.json has 2 bytes, more than the limit of 1");
    }

    @Test
    @DisplayName("a manifest parse error is the executable case failure")
    void manifestErrorIsTheCaseFailure(@NotNull @TempDir final Path root) throws IOException {
        write(root.resolve("case.json"), "{");

        final Throwable failure = TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE))
                .get(root.getFileName().toString());
        assertThat(failure).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith(root.getFileName() + ": ");
    }

    @Test
    @DisplayName("a byte kind passes when the expected file holds exactly the actual bytes")
    void byteKindMatchesExactBytes(@NotNull @TempDir final Path root) throws IOException {
        writeByteCase(root, bytes("a=1\r\n"), bytes("a=1\r\n"));

        assertThat(TestNodes.run(CaseDirectories.of(root, RawSubject.INSTANCE)).values()).containsOnlyNulls();
    }

    @Test
    @DisplayName("a byte kind fails on a missing final line feed, CRLF against LF and a trailing U+001A")
    void byteKindFailsOnNormalizableDifferences(@NotNull @TempDir final Path root) throws IOException {
        Assumptions.assumeTrue(ExpectMode.current() != ExpectMode.UPDATE,
                "update mode rewrites mismatching expectations by contract");
        final Path final1 = Files.createDirectories(root.resolve("final"));
        writeByteCase(final1, bytes("a=1\n"), bytes("a=1"));
        final Path crlf = Files.createDirectories(root.resolve("crlf"));
        writeByteCase(crlf, bytes("a=1\r\n"), bytes("a=1\n"));
        final Path eof = Files.createDirectories(root.resolve("eof"));
        writeByteCase(eof, bytes("a=1\n\u001a"), bytes("a=1\n"));

        final Map<String, Throwable> results = TestNodes.run(CaseDirectories.of(root, RawSubject.INSTANCE));
        assertThat(results.get("final")).isInstanceOf(AssertionError.class)
                .hasMessage("final: expected.saved differs at byte 3 (expected 3 bytes, actual 4)");
        assertThat(results.get("crlf")).isInstanceOf(AssertionError.class)
                .hasMessage("crlf: expected.saved differs at byte 3 (expected 4 bytes, actual 5)");
        assertThat(results.get("eof")).isInstanceOf(AssertionError.class)
                .hasMessage("eof: expected.saved differs at byte 4 (expected 4 bytes, actual 5)");
    }

    @Test
    @DisplayName("a byte comparison in strict mode never writes, neither a mismatch nor a missing file")
    void strictByteComparisonNeverWrites(@NotNull @TempDir final Path root) throws IOException {
        final Path existing = root.resolve("expected.saved");
        Files.write(existing, bytes("a=1\n"));
        final Path missing = root.resolve("expected.saved-other");

        assertThatThrownBy(() -> CaseDirectories.assertBytes(
                "case", existing, bytes("a=1\r\n"), ExpectMode.STRICT))
                .isInstanceOf(AssertionError.class)
                .hasMessage("case: expected.saved differs at byte 3 (expected 4 bytes, actual 5)");
        assertThatThrownBy(() -> CaseDirectories.assertBytes("case", missing, bytes("a"), ExpectMode.STRICT))
                .isInstanceOf(AssertionError.class)
                .hasMessage("case: expected.saved-other is missing");
        assertThat(Files.readAllBytes(existing)).isEqualTo(bytes("a=1\n"));
        assertThat(missing).doesNotExist();
    }

    @Test
    @DisplayName("a missing byte expectation is written raw and fails in verify mode")
    void verifyByteComparisonWritesMissingAndFails(@NotNull @TempDir final Path root) {
        final Path missing = root.resolve("expected.saved");

        assertThatThrownBy(() -> CaseDirectories.assertBytes("case", missing, bytes("a=1\r"), ExpectMode.VERIFY))
                .isInstanceOf(AssertionError.class)
                .hasMessage("case: expected.saved was missing and has been written");
        assertThat(missing).exists();
        assertThat(readBytes(missing)).isEqualTo(bytes("a=1\r"));
    }

    @Test
    @DisplayName("update mode writes a missing or mismatching byte expectation raw, without a final line feed")
    void updateByteComparisonWritesRawBytes(@NotNull @TempDir final Path root) throws IOException {
        final Path missing = root.resolve("expected.saved");
        final Path stale = root.resolve("expected.saved-base");
        Files.write(stale, bytes("a=1\n"));

        CaseDirectories.assertBytes("case", missing, bytes("a=1\r\n\u001a"), ExpectMode.UPDATE);
        CaseDirectories.assertBytes("case", stale, bytes("a=2"), ExpectMode.UPDATE);

        assertThat(Files.readAllBytes(missing)).containsExactly('a', '=', '1', '\r', '\n', 0x1A);
        assertThat(Files.readAllBytes(stale)).containsExactly('a', '=', '2');
    }

    @Test
    @DisplayName("a declared byte kind without its expectation fails outside update mode")
    void missingByteExpectationFailsOutsideUpdateMode(@NotNull @TempDir final Path root) throws IOException {
        Assumptions.assumeTrue(ExpectMode.current() != ExpectMode.UPDATE,
                "update mode creates missing expectations by contract");
        writeManifest(root, "ini", "ok", "saved");
        Files.write(root.resolve("input.ini"), bytes("a=1\n"));

        final Throwable failure = TestNodes.run(CaseDirectories.of(root, RawSubject.INSTANCE))
                .get(root.getFileName().toString());
        assertThat(failure).isInstanceOf(AssertionError.class)
                .hasMessageEndingWith(": expected.saved is missing");
    }

    @Test
    @DisplayName("a byte kind that the subject does not produce fails naming the kind")
    void unsupportedByteKindFailsNamingTheKind(@NotNull @TempDir final Path root) throws IOException {
        writeByteCase(root, bytes("a=1\n"), bytes("a=1\n"));

        final Throwable failure = TestNodes.run(CaseDirectories.of(root, IniSyntaxSubject.INSTANCE))
                .get(root.getFileName().toString());
        assertThat(failure).isInstanceOf(AssertionError.class)
                .hasMessage(root.getFileName() + ": byte kind 'saved' is not produced by this group");
    }

    @Test
    @DisplayName("a byte expectation listed in the manifest is not an orphan, an unlisted one is")
    void byteExpectationOrphans(@NotNull @TempDir final Path root) throws IOException {
        writeByteCase(root, bytes("a=1\n"), bytes("a=1\n"));
        Files.write(root.resolve("expected.saved-base"), bytes("b=2\n"));

        final Throwable failure = TestNodes.run(CaseDirectories.of(root, RawSubject.INSTANCE))
                .get(root.getFileName().toString());
        assertThat(failure).isInstanceOf(AssertionError.class)
                .hasMessageContaining("orphaned expectation expected.saved-base");
    }

    /**
     * Records the lifecycle calls of a two-snapshot directory case.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingSubject implements CaseSubject {

        /**
         * Calls observed in subject execution order.
         */
        @NotNull
        private final List<String> calls = new ArrayList<>();

        /**
         * Records one requested snapshot and returns its literal expectation text.
         *
         * @param subject active case
         * @param kind requested snapshot kind
         * @return one-line snapshot text
         */
        @NotNull
        @Override
        public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
            Objects.requireNonNull(subject, "subject");
            Objects.requireNonNull(kind, "kind");
            this.calls.add("snapshot:" + kind);
            return kind + "\n";
        }

        /**
         * Records the error-mark query after checks complete.
         *
         * @param subject active case
         * @return {@code false} because the synthetic case is successful
         */
        @Override
        public boolean hasErrors(@NotNull final ConformanceCase subject) {
            Objects.requireNonNull(subject, "subject");
            this.calls.add("errors");
            return false;
        }

        /**
         * Records the invariant stage after all snapshots have matched.
         *
         * @param subject active case
         */
        @Override
        public void check(@NotNull final ConformanceCase subject) {
            Objects.requireNonNull(subject, "subject");
            this.calls.add("check");
        }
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
     * Writes a complete one-snapshot case.
     *
     * @param directory case directory
     * @param level manifest level
     * @param expectation manifest error expectation
     * @param kind snapshot kind
     * @param input exact root input
     * @param snapshot literal expected snapshot
     * @throws IOException if a fixture cannot be written
     */
    private static void writeCase(@NotNull final Path directory,
                                  @NotNull final String level,
                                  @NotNull final String expectation,
                                  @NotNull final String kind,
                                  @NotNull final String input,
                                  @NotNull final String snapshot) throws IOException {
        writeManifest(directory, level, expectation, kind);
        final String root = level.equals("ini") ? "input.ini" : "input.xini";
        write(directory.resolve(root), input);
        write(directory.resolve("expected." + kind), snapshot);
    }

    /**
     * Writes one minimal case manifest.
     *
     * @param directory case directory
     * @param level manifest level
     * @param expectation manifest error expectation
     * @param kind sole snapshot kind
     * @throws IOException if the manifest cannot be written
     */
    private static void writeManifest(@NotNull final Path directory,
                                      @NotNull final String level,
                                      @NotNull final String expectation,
                                      @NotNull final String kind) throws IOException {
        write(directory.resolve("case.json"), "{\"level\":\"" + level + "\",\"expect\":\"" + expectation
                + "\",\"snapshots\":[\"" + kind + "\"]}\n");
    }

    /**
     * Writes one UTF-8 fixture.
     *
     * @param path fixture path
     * @param text exact text
     * @throws IOException if writing fails
     */
    private static void write(@NotNull final Path path, @NotNull final String text) throws IOException {
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }

    /**
     * Writes a one-kind case whose {@code saved} expectation is compared as raw bytes.
     *
     * @param directory case directory
     * @param input exact root bytes, returned unchanged by {@link RawSubject}
     * @param expected exact expected bytes
     * @throws IOException if a fixture cannot be written
     */
    private static void writeByteCase(@NotNull final Path directory,
                                      @NotNull final byte[] input,
                                      @NotNull final byte[] expected) throws IOException {
        writeManifest(directory, "ini", "ok", "saved");
        Files.write(directory.resolve("input.ini"), input);
        Files.write(directory.resolve("expected.saved"), expected);
    }

    /**
     * Encodes literal fixture text as UTF-8.
     *
     * @param text exact text
     * @return UTF-8 bytes
     */
    private static byte @NotNull [] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Reads one fixture back as raw bytes.
     *
     * @param path fixture path
     * @return exact file bytes
     * @throws UncheckedIOException if reading fails
     */
    private static byte @NotNull [] readBytes(@NotNull final Path path) {
        try {
            return Files.readAllBytes(path);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Produces the root file's bytes unchanged as its only byte kind {@code saved}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum RawSubject implements CaseSubject {

        /**
         * Shared stateless subject.
         */
        INSTANCE;

        /**
         * Rejects every text kind; the subject produces bytes only.
         *
         * @param subject active case
         * @param kind requested kind
         * @return never
         * @throws IllegalArgumentException always
         */
        @NotNull
        @Override
        public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
            throw new IllegalArgumentException("unsupported snapshot kind: " + kind);
        }

        /**
         * Returns the root file's bytes for {@code saved}.
         *
         * @param subject active case
         * @param kind requested byte kind
         * @return exact root bytes, or {@code null} for another kind
         * @throws IOException if the root cannot be read
         */
        @Override
        public byte @Nullable [] bytes(@NotNull final ConformanceCase subject, @NotNull final String kind)
                throws IOException {
            return kind.equals("saved")
                    ? Files.readAllBytes(subject.directory().resolve(subject.manifest().root())) : null;
        }

        /**
         * Reports that the raw subject never has errors.
         *
         * @param subject active case
         * @return {@code false}
         */
        @Override
        public boolean hasErrors(@NotNull final ConformanceCase subject) {
            return false;
        }

        /**
         * Checks nothing beyond the byte comparison.
         *
         * @param subject active case
         */
        @Override
        public void check(@NotNull final ConformanceCase subject) {
            Objects.requireNonNull(subject, "subject");
        }
    }
}
