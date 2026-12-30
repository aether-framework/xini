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
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies conformance resource layout discovery and ownership checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConformanceLayoutTest {

    @Test
    @DisplayName("the real corpus has no layout violations")
    void realCorpusHasNoViolations() {
        assertThat(ConformanceLayout.violations(ConformanceLayout.resolved(), ConformanceLayout.RUNNABLE)).isEmpty();
    }

    @Test
    @DisplayName("the group list contains the stable directories in order")
    void groupsAreTheStableDirectories() {
        assertThat(ConformanceLayout.GROUPS).containsExactly(
                "ini-1", "profile-windows", "profile-configparser", "profile-matrix", "level", "migrate", "core",
                "header", "include", "safety", "named", "override", "preprocess", "script", "prelude", "security",
                "limits", "diagnostics", "save", "export", "tooling", "lifecycle");
    }

    @Test
    @DisplayName("an unknown top-level directory is rejected")
    void rejectsAnUnknownGroup(@NotNull @TempDir final Path root) throws IOException {
        final Path unknown = Files.createDirectories(root.resolve("ini1"));
        Files.writeString(unknown.resolve("x.ini"), "a=1\n", StandardCharsets.UTF_8);

        assertThat(ConformanceLayout.violations(root, Set.of("ini-1")))
                .containsExactly("ini1: not a conformance group");
    }

    @Test
    @DisplayName("the INI-1 tree-snapshot root is not treated as a runnable group")
    void allowsTheIni1TreeSnapshotRoot(@NotNull @TempDir final Path root) throws IOException {
        Files.createDirectories(root.resolve(ConformanceLayout.INI_1_TREES));

        assertThat(ConformanceLayout.violations(root, Set.of())).isEmpty();
    }

    @Test
    @DisplayName("the INI-1 rendered-snapshot root is not treated as a runnable group")
    void allowsTheIni1RenderedSnapshotRoot(@NotNull @TempDir final Path root) throws IOException {
        Files.createDirectories(root.resolve(ConformanceLayout.INI_1_HUMAN));

        assertThat(ConformanceLayout.violations(root, Set.of())).isEmpty();
        assertThat(ConformanceLayout.ini1Human()).isEqualTo(
                ConformanceLayout.ROOT.resolve(ConformanceLayout.INI_1_HUMAN));
    }

    @Test
    @DisplayName("a populated known group without a runner is reported")
    void reportsAGroupWithoutARunner(@NotNull @TempDir final Path root) throws IOException {
        final Path core = Files.createDirectories(root.resolve("core"));
        Files.writeString(core.resolve("a.xini"), "a=1\n", StandardCharsets.UTF_8);

        assertThat(ConformanceLayout.violations(root, Set.of("ini-1")))
                .containsExactly("core: group has no runner");
    }

    @Test
    @DisplayName("an empty known group does not require a runner")
    void ignoresAnEmptyGroupDirectory(@NotNull @TempDir final Path root) throws IOException {
        Files.createDirectory(root.resolve("core"));

        assertThat(ConformanceLayout.violations(root, Set.of("ini-1"))).isEmpty();
    }

    @Test
    @DisplayName("README.md is allowed at the corpus root")
    void allowsTheReadme(@NotNull @TempDir final Path root) throws IOException {
        Files.writeString(root.resolve("README.md"), "fixtures\n", StandardCharsets.UTF_8);

        assertThat(ConformanceLayout.violations(root, Set.of())).isEmpty();
    }

    @Test
    @DisplayName("another regular file at the corpus root is rejected")
    void rejectsAnotherRootFile(@NotNull @TempDir final Path root) throws IOException {
        Files.writeString(root.resolve("notes.txt"), "notes\n", StandardCharsets.UTF_8);

        assertThat(ConformanceLayout.violations(root, Set.of()))
                .containsExactly("notes.txt: unexpected file at the corpus root");
    }

    @Test
    @DisplayName("a missing corpus root is one explicit violation")
    void reportsAMissingRoot(@NotNull @TempDir final Path root) {
        final Path missing = root.resolve("missing");

        assertThat(ConformanceLayout.violations(missing, Set.of()))
                .containsExactly("conformance root is missing: " + missing);
    }

    @Test
    @DisplayName("layout validation rejects null arguments")
    void violationsRejectsNullArguments() {
        assertThatThrownBy(() -> ConformanceLayout.violations(null, Set.of()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("root");
        assertThatThrownBy(() -> ConformanceLayout.violations(Path.of("fixtures"), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("runnable");
    }

    @Test
    @DisplayName("group rejects an unknown stable name")
    void groupRejectsAnUnknownName() {
        assertThatThrownBy(() -> ConformanceLayout.group("ini1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ini1");
        assertThatThrownBy(() -> ConformanceLayout.group(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName("saved and saved-<stem> are byte kinds, every other kind is text")
    void recognizesByteKinds() {
        assertThat(ConformanceLayout.isByteKind("saved")).isTrue();
        assertThat(ConformanceLayout.isByteKind("saved-base")).isTrue();
        assertThat(ConformanceLayout.isByteKind("saved-a1-b")).isTrue();
        assertThat(ConformanceLayout.isByteKind("saved-")).isFalse();
        assertThat(ConformanceLayout.isByteKind("saved-Base")).isFalse();
        assertThat(ConformanceLayout.isByteKind("saved_base")).isFalse();
        assertThat(ConformanceLayout.isByteKind("savedx")).isFalse();
        assertThat(ConformanceLayout.isByteKind("unsaved")).isFalse();
        assertThat(ConformanceLayout.isByteKind("model")).isFalse();
        assertThat(ConformanceLayout.isByteKind("formatted")).isTrue();
        assertThat(ConformanceLayout.isByteKind("migrated")).isTrue();
        assertThat(ConformanceLayout.isByteKind("format")).isFalse();
        assertThat(ConformanceLayout.isByteKind("formatted-x")).isFalse();
        assertThatThrownBy(() -> ConformanceLayout.isByteKind(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("kind");
    }
}
