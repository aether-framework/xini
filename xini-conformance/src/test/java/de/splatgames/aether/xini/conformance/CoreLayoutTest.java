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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies closed core-group ownership, mandatory marks and exact-byte case handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CoreLayoutTest {

    @Test
    @DisplayName("a corpus case without a mark is rejected")
    void rejectsAMissingMark(@NotNull @TempDir final Path root) throws IOException {
        final Path lexical = Files.createDirectories(root.resolve("lexical"));
        Files.writeString(lexical.resolve("missing.entries.corpus"),
                "===\ncase\n===\n#xini 1\nk = 1\n---\nk = int 1\n", StandardCharsets.UTF_8);

        assertThat(CoreLayout.violations(root))
                .containsExactly("lexical/missing.entries.corpus: case 'case' has no :ok or :error mark");
    }

    @Test
    @DisplayName("an unknown snapshot kind is rejected")
    void rejectsAnUnknownKind(@NotNull @TempDir final Path root) throws IOException {
        final Path lexical = Files.createDirectories(root.resolve("lexical"));
        Files.writeString(lexical.resolve("case.tree.corpus"), markedCorpus(), StandardCharsets.UTF_8);

        assertThat(CoreLayout.violations(root))
                .containsExactly("lexical/case.tree.corpus: unknown core snapshot kind 'tree'");
    }

    @Test
    @DisplayName("the shared kind belongs to the shared-literals group and that group holds no other kind")
    void confinesTheSharedKind(@NotNull @TempDir final Path root) throws IOException {
        final Path shared = Files.createDirectories(root.resolve("shared-literals"));
        final Path literals = Files.createDirectories(root.resolve("literals"));
        Files.writeString(shared.resolve("numbers.shared.corpus"), markedCorpus(), StandardCharsets.UTF_8);
        Files.writeString(shared.resolve("numbers.values.corpus"), markedCorpus(), StandardCharsets.UTF_8);
        Files.writeString(literals.resolve("numbers.shared.corpus"), markedCorpus(), StandardCharsets.UTF_8);

        assertThat(CoreLayout.violations(root)).containsExactly(
                "literals/numbers.shared.corpus: the kind 'shared' belongs to shared-literals",
                "shared-literals/numbers.values.corpus: shared-literals holds the kind 'shared' only");
    }

    @Test
    @DisplayName("a group outside the core groups is rejected when populated")
    void rejectsAnUnknownGroup(@NotNull @TempDir final Path root) throws IOException {
        final Path unknown = Files.createDirectories(root.resolve("modifiers/later"));
        Files.writeString(unknown.resolve("case.entries.corpus"), markedCorpus(), StandardCharsets.UTF_8);
        final Path runtime = Files.createDirectories(root.resolve("modifiers/runtime"));
        Files.writeString(runtime.resolve("case.entries.corpus"), markedCorpus(), StandardCharsets.UTF_8);

        assertThat(CoreLayout.violations(root)).containsExactly(
                "modifiers/later/case.entries.corpus: group 'modifiers' belongs to later coverage",
                "modifiers/runtime/case.entries.corpus: modifiers/runtime holds case directories only");
    }

    @Test
    @DisplayName("the quantity round-trip group holds case directories only")
    void quantityRoundTripHoldsCaseDirectoriesOnly(@NotNull @TempDir final Path root) throws IOException {
        final Path group = Files.createDirectories(root.resolve("quantity/roundtrip"));
        Files.writeString(group.resolve("case.entries.corpus"), markedCorpus(), StandardCharsets.UTF_8);

        assertThat(CoreLayout.violations(root))
                .containsExactly("quantity/roundtrip/case.entries.corpus: "
                        + "quantity/roundtrip holds case directories only");
    }

    @Test
    @DisplayName("an override condition is confined to its dedicated corpus")
    void confinesAnOverrideConditionToItsDedicatedCorpus(@NotNull @TempDir final Path root) throws IOException {
        final Path syntax = Files.createDirectories(root.resolve("modifiers/syntax"));
        Files.writeString(syntax.resolve("recognition.entries.corpus"),
                "===\noverride\n:ok\n===\n#xini 1\noverride k = 1\n---\nk {override} = int 1\n",
                StandardCharsets.UTF_8);

        final String finding = "modifiers/syntax/recognition.entries.corpus: "
                + "condition modifier belongs in a dedicated corpus";
        assertThat(CoreLayout.violations(root)).containsExactly(finding);
    }

    @Test
    @DisplayName("condition modifiers are confined outside modifier corpora")
    void confinesConditionModifiersOutsideModifierCorpora(@NotNull @TempDir final Path root) throws IOException {
        final Path matrix = Files.createDirectories(root.resolve("modifiers/matrix"));
        final Path declared = Files.createDirectories(root.resolve("declared"));
        Files.writeString(matrix.resolve("pairs.diagnostics.corpus"),
                "===\noverride\n:ok\n===\n#xini 1\nsecret override k = 1\n---\n", StandardCharsets.UTF_8);
        Files.writeString(declared.resolve("table.entries.corpus"),
                "===\nrequired\n:ok\n===\n#xini 1\nrequired port: int\n---\n", StandardCharsets.UTF_8);

        assertThat(CoreLayout.violations(root)).containsExactly(
                "declared/table.entries.corpus: condition modifier belongs in a dedicated corpus",
                "modifiers/matrix/pairs.diagnostics.corpus: condition modifier belongs in a dedicated corpus");
    }

    @Test
    @DisplayName("the corpus case count reads marks only from case headers")
    void corpusCaseCountReadsMarksOnlyFromCaseHeaders(@NotNull @TempDir final Path root) throws IOException {
        final Path lexical = Files.createDirectories(root.resolve("lexical"));
        Files.writeString(lexical.resolve("marks.diagnostics.corpus"),
                "===\ncase\n:ok\n===\n#xini 1\n:error\n---\n", StandardCharsets.UTF_8);

        assertThat(CoreConformanceTest.corpusCases(lexical)).isEqualTo(1L);
    }

    @Test
    @DisplayName("a file outside every core group is rejected")
    void rejectsAFileOutsideAGroup(@NotNull @TempDir final Path root) throws IOException {
        Files.writeString(root.resolve("case.entries.corpus"), markedCorpus(), StandardCharsets.UTF_8);

        assertThat(CoreLayout.violations(root))
                .containsExactly("case.entries.corpus: file is outside a core group");
    }

    @Test
    @DisplayName("an orphan file below a group is rejected")
    void rejectsAnOrphanFile(@NotNull @TempDir final Path root) throws IOException {
        final Path lexical = Files.createDirectories(root.resolve("lexical/orphan"));
        Files.writeString(lexical.resolve("expected.entries"), "orphan\n", StandardCharsets.UTF_8);

        assertThat(CoreLayout.violations(root))
                .containsExactly("lexical/orphan/expected.entries: file is not a corpus or part of a case directory");
    }

    @Test
    @DisplayName("modifiers across files reject corpus files")
    void rejectsCorpusInModifiersFiles(@NotNull @TempDir final Path root) throws IOException {
        final Path files = Files.createDirectories(root.resolve("modifiers/files"));
        Files.writeString(files.resolve("wrong.diagnostics.corpus"), markedCorpus(), StandardCharsets.UTF_8);

        assertThat(CoreLayout.violations(root)).containsExactly(
                "modifiers/files/wrong.diagnostics.corpus: modifiers/files holds case directories only");
    }

    @Test
    @DisplayName("quantities across files reject corpus files and name their group")
    void rejectsCorpusInQuantityFiles(@NotNull @TempDir final Path root) throws IOException {
        final Path files = Files.createDirectories(root.resolve("quantity/modes-and-files"));
        Files.writeString(files.resolve("wrong.diagnostics.corpus"), markedCorpus(), StandardCharsets.UTF_8);

        assertThat(CoreLayout.violations(root)).containsExactly(
                "quantity/modes-and-files/wrong.diagnostics.corpus: "
                        + "quantity/modes-and-files holds case directories only");
    }

    @Test
    @DisplayName("modifiers across files accept manifest-bearing case directories")
    void acceptsCaseDirectoryInModifiersFiles(@NotNull @TempDir final Path root) throws IOException {
        final Path subject = Files.createDirectories(root.resolve("modifiers/files/sticky"));
        Files.writeString(subject.resolve("case.json"), "{}\n", StandardCharsets.UTF_8);
        Files.writeString(subject.resolve("input.xini"), "#xini 1\n", StandardCharsets.UTF_8);
        Files.writeString(subject.resolve("expected.diagnostics"), "", StandardCharsets.UTF_8);

        assertThat(CoreLayout.violations(root)).isEmpty();
    }

    @Test
    @DisplayName("files of a manifest-bearing case directory are allowed")
    void allowsCaseDirectoryFiles(@NotNull @TempDir final Path root) throws IOException {
        final Path subject = Files.createDirectories(root.resolve("lexical/crlf"));
        Files.writeString(subject.resolve("case.json"), "{}\n", StandardCharsets.UTF_8);
        Files.writeString(subject.resolve("input.xini"), "#xini 1\n", StandardCharsets.UTF_8);
        Files.writeString(subject.resolve("expected.entries"), "", StandardCharsets.UTF_8);

        assertThat(CoreLayout.violations(root)).isEmpty();
    }

    @Test
    @DisplayName("a missing core root and null are rejected explicitly")
    void rejectsMissingAndNullRoots(@NotNull @TempDir final Path root) {
        final Path missing = root.resolve("missing");

        assertThat(CoreLayout.violations(missing)).containsExactly("core root is missing: " + missing);
        assertThatThrownBy(() -> CoreLayout.violations(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("coreRoot");
    }

    @Test
    @DisplayName("the byte subject preserves CRLF through loading")
    void byteSubjectPreservesCrLf(@NotNull @TempDir final Path root) throws IOException {
        Files.write(root.resolve("input.xini"), "#xini 1\r\nk = 1\r\n".getBytes(StandardCharsets.UTF_8));
        final CaseManifest manifest = new CaseManifest(
                XiniLevel.XINI, XiniProfile.INI_1, false, "input.xini", List.of(CoreSnapshots.ENTRIES));
        final ConformanceCase subject = new ConformanceCase("lexical/crlf", root, manifest);

        assertThat(CoreSubject.create().snapshot(subject, CoreSnapshots.ENTRIES))
                .isEqualTo("k = int 1\n");
        CoreSubject.create().check(subject);
    }

    @Test
    @DisplayName("the byte subject rejects an INI-level manifest")
    void byteSubjectRejectsIniLevel(@NotNull @TempDir final Path root) throws IOException {
        Files.writeString(root.resolve("input.ini"), "k = 1\n", StandardCharsets.UTF_8);
        final CaseManifest manifest = new CaseManifest(
                XiniLevel.INI, XiniProfile.INI_1, false, "input.ini", List.of(CoreSnapshots.ENTRIES));
        final ConformanceCase subject = new ConformanceCase("lexical/ini", root, manifest);

        assertThatThrownBy(() -> CoreSubject.create().hasErrors(subject))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("not at XINI level");
    }

    /**
     * Creates one marked corpus case used only for layout controls.
     *
     * @return complete LF-only corpus text
     */
    @NotNull
    private static String markedCorpus() {
        return "===\ncase\n:ok\n===\n#xini 1\nk = 1\n---\nk = int 1\n";
    }
}
