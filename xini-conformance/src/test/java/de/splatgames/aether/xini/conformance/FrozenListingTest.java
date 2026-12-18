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
 * Keeps the corpus of the Windows profile frozen and proves that its two lists are checked.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FrozenListingTest {

    /**
     * SHA-256 digest of the text {@code abc}.
     */
    private static final String ABC = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    /**
     * SHA-256 digest of no bytes.
     */
    private static final String EMPTY = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    /**
     * Frozen cases that have to stay, named apart from the digests so that no case vanishes together with its lines.
     *
     * <p>A new case needs no entry here; until it has one, its removal together with its digest lines goes unnoticed.
     */
    private static final List<String> FROZEN_CASES = List.of(
            "profile-matrix/blanks/no-break-space",
            "profile-matrix/blanks/vertical-tab",
            "profile-matrix/comments/hash",
            "profile-matrix/continuation/indented",
            "profile-matrix/default-section/default",
            "profile-matrix/delimiter/colon",
            "profile-matrix/duplicate-key/same",
            "profile-matrix/duplicate-section/same",
            "profile-matrix/end-of-file-character/after-value",
            "profile-matrix/keyless/flag",
            "profile-matrix/names/key-case",
            "profile-matrix/names/section-case",
            "profile-matrix/quoting/double",
            "profile-matrix/root-entry/entry",
            "profile-windows/bytes/ok/byte-order-mark/utf16be-mark",
            "profile-windows/err/empty-key/empty",
            "profile-windows/err/section-header/null-after",
            "profile-windows/err/section-header/unclosed",
            "profile-windows/ok/blanks/around-key-and-value",
            "profile-windows/ok/blanks/around-section-name",
            "profile-windows/ok/blanks/control",
            "profile-windows/ok/blanks/delete-character",
            "profile-windows/ok/blanks/null-character",
            "profile-windows/ok/blanks/remaining-controls",
            "profile-windows/ok/byte-order-mark/utf8-mark",
            "profile-windows/ok/comments/hash-key",
            "profile-windows/ok/comments/semicolon-only",
            "profile-windows/ok/continuation/none",
            "profile-windows/ok/duplicates/key-first-wins",
            "profile-windows/ok/duplicates/names",
            "profile-windows/ok/duplicates/section-repeated",
            "profile-windows/ok/end-of-file-character/after-value",
            "profile-windows/ok/keyless/flag",
            "profile-windows/ok/keyless/with-value-later",
            "profile-windows/ok/names/composed-and-decomposed",
            "profile-windows/ok/names/georgian-and-cherokee",
            "profile-windows/ok/names/key-case",
            "profile-windows/ok/names/non-ascii",
            "profile-windows/ok/names/section-case",
            "profile-windows/ok/names/singleton-letters",
            "profile-windows/ok/names/split-section",
            "profile-windows/ok/names/unequal-case-pairs",
            "profile-windows/ok/quoting/pairs",
            "profile-windows/ok/section-header/empty-name",
            "profile-windows/ok/section-header/equals-after",
            "profile-windows/ok/section-header/first-bracket",
            "profile-windows/ok/section-header/repeated-empty-name",
            "profile-windows/ok/section-header/text-after");

    @Test
    @DisplayName("no frozen file of the Windows profile is changed, removed or unlisted")
    void theCorpusIsFrozen() {
        assertThat(FrozenListing.violations(ConformanceLayout.resolved())).isEmpty();
    }

    @Test
    @DisplayName("no frozen case of the Windows profile is removed together with its digests")
    void everyFrozenCaseExists() {
        assertThat(FrozenListing.missingCases(ConformanceLayout.resolved(), FROZEN_CASES)).isEmpty();
    }

    @Test
    @DisplayName("the list of provisional cases and the README of the group name the same cases")
    void provisionalCasesAreExplained() {
        assertThat(FrozenListing.provisionalViolations(ConformanceLayout.resolved())).isEmpty();
    }

    @Test
    @DisplayName("a changed file is named")
    void reportsAChangedFile(@NotNull @TempDir final Path root) throws IOException {
        corpus(root);
        assertThat(FrozenListing.violations(root)).isEmpty();

        write(root, "profile-windows/ok/names/a.model", "abd");
        write(root, "profile-matrix/names/b.model-windows", "abd");

        assertThat(FrozenListing.violations(root)).containsExactly(
                "profile-matrix/names/b.model-windows: frozen file is changed",
                "profile-windows/ok/names/a.model: frozen file is changed");
    }

    @Test
    @DisplayName("every file of a removed case is named")
    void reportsARemovedCase(@NotNull @TempDir final Path root) throws IOException {
        corpus(root);
        Files.delete(root.resolve("profile-windows/ok/names/a.ini"));
        Files.delete(root.resolve("profile-windows/ok/names/a.model"));

        assertThat(FrozenListing.violations(root)).containsExactly(
                "profile-windows/ok/names/a.ini: frozen file is missing",
                "profile-windows/ok/names/a.model: frozen file is missing");
    }

    @Test
    @DisplayName("a case that is removed together with its digests is named")
    void reportsACaseRemovedWithItsDigests(@NotNull @TempDir final Path root) throws IOException {
        corpus(root);
        write(root, "profile-windows/bytes/ok/mark/c/input.ini", "");
        final List<String> cases = List.of(
                "profile-matrix/names/b", "profile-windows/bytes/ok/mark/c", "profile-windows/ok/names/a");
        assertThat(FrozenListing.missingCases(root, cases)).isEmpty();

        Files.delete(root.resolve("profile-windows/bytes/ok/mark/c/input.ini"));
        Files.delete(root.resolve("profile-windows/ok/names/a.ini"));
        Files.delete(root.resolve("profile-windows/ok/names/a.model"));
        write(root, "profile-windows/frozen.sha256",
                EMPTY + "  profile-matrix/names/b.ini\n" + ABC + "  profile-matrix/names/b.model-windows\n");

        assertThat(FrozenListing.violations(root)).isEmpty();
        assertThat(FrozenListing.missingCases(root, cases)).containsExactly(
                "profile-windows/bytes/ok/mark/c: frozen case is missing",
                "profile-windows/ok/names/a: frozen case is missing");
    }

    @Test
    @DisplayName("a new case is accepted once its lines are appended")
    void acceptsANewCase(@NotNull @TempDir final Path root) throws IOException {
        corpus(root);
        write(root, "profile-windows/ok/names/new.ini", "abc");

        assertThat(FrozenListing.violations(root)).containsExactly("profile-windows/ok/names/new.ini: not frozen yet; "
                + "append this line to frozen.sha256: " + ABC + "  profile-windows/ok/names/new.ini");

        final Path list = root.resolve("profile-windows/frozen.sha256");
        Files.writeString(list, Files.readString(list, StandardCharsets.UTF_8)
                + ABC + "  profile-windows/ok/names/new.ini\n", StandardCharsets.UTF_8);
        assertThat(FrozenListing.violations(root)).isEmpty();
    }

    @Test
    @DisplayName("trees, descriptions and the files of other profiles are not frozen")
    void ignoresOtherFiles(@NotNull @TempDir final Path root) throws IOException {
        corpus(root);
        write(root, "profile-windows/ok/names/a.tree", "x");
        write(root, "profile-windows/README.md", "x");
        write(root, "profile-matrix/names/b.model-ini1", "x");

        assertThat(FrozenListing.violations(root)).isEmpty();
    }

    @Test
    @DisplayName("malformed and repeated lines of the frozen list are reported")
    void reportsMalformedLines(@NotNull @TempDir final Path root) throws IOException {
        corpus(root);
        final Path list = root.resolve("profile-windows/frozen.sha256");
        Files.writeString(list, "abc  x\n" + ABC + "  profile-windows/ok/names/a.ini\n"
                + Files.readString(list, StandardCharsets.UTF_8), StandardCharsets.UTF_8);

        assertThat(FrozenListing.violations(root)).containsExactly(
                "frozen.sha256: malformed line: abc  x",
                "profile-windows/ok/names/a.ini: listed twice in frozen.sha256");
    }

    @Test
    @DisplayName("a provisional row needs its form, an input and a place in the README")
    void reportsProvisionalRows(@NotNull @TempDir final Path root) throws IOException {
        corpus(root);
        write(root, "profile-windows/README.md", "`profile-windows/ok/names/a` and `profile-windows/ok/names/gone`\n");
        write(root, "profile-windows/provisional.tsv", "# case\n"
                + "profile-windows/ok/names/a\tkey\tU+0002..U+0008 U+10400\n"
                + "profile-windows/ok/names/gone\tkey\tU+0002\n"
                + "profile-matrix/names/b\tkey\tU+0002\n"
                + "profile-windows/ok/names/a\tkey\n");

        assertThat(FrozenListing.provisionalViolations(root)).containsExactly(
                "profile-windows/ok/names/gone: provisional case has no input",
                "profile-matrix/names/b: provisional case is not named in the README",
                "provisional.tsv: malformed row: profile-windows/ok/names/a\tkey");
    }

    @Test
    @DisplayName("a case that the README calls provisional needs a row")
    void reportsAProvisionalCaseWithoutARow(@NotNull @TempDir final Path root) throws IOException {
        corpus(root);
        write(root, "profile-windows/README.md", "`profile-windows/ok/names/a`, `profile-matrix/names/b`, "
                + "`profile-windows/ok/names/a`, `names/c` and `profile-windows/frozen.sha256`\n");
        write(root, "profile-windows/provisional.tsv", "# case\n");

        assertThat(FrozenListing.provisionalViolations(root)).containsExactly(
                "profile-matrix/names/b: named in the README but not listed in provisional.tsv",
                "profile-windows/ok/names/a: named in the README but not listed in provisional.tsv");
    }

    @Test
    @DisplayName("an exact-byte case can be provisional")
    void acceptsAProvisionalByteCase(@NotNull @TempDir final Path root) throws IOException {
        corpus(root);
        write(root, "profile-windows/bytes/ok/mark/c/input.ini", "");
        write(root, "profile-windows/README.md", "`profile-windows/bytes/ok/mark/c`\n");
        write(root, "profile-windows/provisional.tsv", "profile-windows/bytes/ok/mark/c\tkey\tU+0002\n");

        assertThat(FrozenListing.provisionalViolations(root)).isEmpty();
    }

    @Test
    @DisplayName("null arguments are rejected")
    void rejectsNull() {
        assertThatThrownBy(() -> FrozenListing.violations(null)).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("root");
        assertThatThrownBy(() -> FrozenListing.missingCases(null, List.of())).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("root");
        assertThatThrownBy(() -> FrozenListing.missingCases(Path.of("x"), null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("cases");
        assertThatThrownBy(() -> FrozenListing.provisionalViolations(null)).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("root");
    }

    /**
     * Writes two small groups and the list that freezes them.
     *
     * @param root temporary resource root
     * @throws IOException if a file cannot be written
     */
    private static void corpus(@NotNull final Path root) throws IOException {
        write(root, "profile-windows/ok/names/a.ini", "");
        write(root, "profile-windows/ok/names/a.model", "abc");
        write(root, "profile-matrix/names/b.ini", "");
        write(root, "profile-matrix/names/b.model-windows", "abc");
        write(root, "profile-windows/frozen.sha256",
                EMPTY + "  profile-windows/ok/names/a.ini\n"
                        + ABC + "  profile-windows/ok/names/a.model\n"
                        + EMPTY + "  profile-matrix/names/b.ini\n"
                        + ABC + "  profile-matrix/names/b.model-windows\n");
    }

    /**
     * Writes one file and the directories above it.
     *
     * @param root temporary resource root
     * @param file relative path
     * @param text exact content
     * @throws IOException if the file cannot be written
     */
    private static void write(@NotNull final Path root,
                              @NotNull final String file,
                              @NotNull final String text) throws IOException {
        final Path path = root.resolve(file);
        Files.createDirectories(path.getParent());
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }
}
