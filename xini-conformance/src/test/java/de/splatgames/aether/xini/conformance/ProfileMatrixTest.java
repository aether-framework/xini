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

import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that the checks of the profile corpora find each kind of violation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProfileMatrixTest {

    @Test
    @DisplayName("each profile has its fixed file suffix")
    void suffixes() {
        assertThat(ProfileMatrix.suffix(XiniProfile.INI_1)).isEqualTo("ini1");
        assertThat(ProfileMatrix.suffix(XiniProfile.WINDOWS)).isEqualTo("windows");
        assertThat(ProfileMatrix.suffix(XiniProfile.CONFIGPARSER)).isEqualTo("configparser");
    }

    @Test
    @DisplayName("a complete matrix input has no violation and no finding")
    void acceptsACompleteInput(@NotNull @TempDir final Path root) throws IOException {
        quoting(root);

        assertThat(ProfileMatrix.violations(root)).isEmpty();
        assertThat(ProfileMatrix.check(root.resolve("quoting/a.ini"))).isEmpty();
    }

    @Test
    @DisplayName("a README at the root is no violation")
    void acceptsAReadme(@NotNull @TempDir final Path root) throws IOException {
        quoting(root);
        write(root, "README.md", "notes\n");

        assertThat(ProfileMatrix.violations(root)).isEmpty();
    }

    @Test
    @DisplayName("each missing matrix expectation is reported")
    void reportsMissingExpectations(@NotNull @TempDir final Path root) throws IOException {
        quoting(root);
        Files.delete(root.resolve("quoting/a.diagnostics-windows"));
        Files.delete(root.resolve("quoting/a.model-configparser"));

        assertThat(ProfileMatrix.violations(root)).containsExactly(
                "quoting/a.ini: missing expectation diagnostics-windows",
                "quoting/a.ini: missing expectation model-configparser");
        assertThat(ProfileMatrix.check(root.resolve("quoting/a.ini"))).hasSize(2)
                .allMatch(finding -> finding.contains("frozen expectation is missing"));
    }

    @Test
    @DisplayName("orphaned, misplaced, badly named and unknown matrix files are reported")
    void reportsForeignFiles(@NotNull @TempDir final Path root) throws IOException {
        quoting(root);
        write(root, "quoting/b.model-ini1", "");
        write(root, "quoting/a.model", "");
        write(root, "quoting/B.ini", "");
        write(root, "loose.ini", "");

        assertThat(ProfileMatrix.violations(root)).containsExactly(
                "loose.ini: expected 2 path segments",
                "quoting/B.ini: non-portable case file name",
                "quoting/a.model: unknown kind of file",
                "quoting/b.model-ini1: orphaned expectation");
    }

    @Test
    @DisplayName("a mapping beside a listing with an error is reported")
    void reportsAMappingOfAnError(@NotNull @TempDir final Path root) throws IOException {
        quoting(root);
        write(root, "quoting/a.diagnostics-windows", "error XINI0024 2\n");

        assertThat(ProfileMatrix.violations(root)).containsExactly(
                "quoting/a.model-windows: an input with an error has no mapping");
        assertThat(ProfileMatrix.check(root.resolve("quoting/a.ini"))).hasSize(2)
                .anyMatch(finding -> finding.equals("a under windows: expected at least one error"))
                .anyMatch(finding -> finding.startsWith("a under windows: frozen expectation differs"));
    }

    @Test
    @DisplayName("a corpus without an input is reported")
    void reportsAnEmptyCorpus(@NotNull @TempDir final Path root) {
        assertThat(ProfileMatrix.violations(root)).containsExactly("the corpus has no input");
        assertThat(ProfileMatrix.groupViolations(root)).containsExactly("the corpus has no input");
    }

    @Test
    @DisplayName("an input that every profile reads alike is reported")
    void reportsAnInputWithoutADifference(@NotNull @TempDir final Path root) throws IOException {
        write(root, "names/a.ini", "[s]\na = 1\n");
        for (final String suffix : new String[] {"ini1", "windows", "configparser"}) {
            write(root, "names/a.model-" + suffix, "s\ta\t0\t=1\n");
            write(root, "names/a.diagnostics-" + suffix, "");
        }

        assertThat(ProfileMatrix.check(root.resolve("names/a.ini")))
                .containsExactly("a: every profile reads the input alike");
    }

    @Test
    @DisplayName("a wrong mapping of one profile is reported for that profile only")
    void reportsAWrongMapping(@NotNull @TempDir final Path root) throws IOException {
        quoting(root);
        write(root, "quoting/a.model-windows", "s\ta\t0\t=\"x\"\n");

        assertThat(ProfileMatrix.check(root.resolve("quoting/a.ini"))).singleElement().asString()
                .startsWith("a under windows: frozen expectation differs");
    }

    @Test
    @DisplayName("the corpus of one profile needs a tree, a listing and, without an error, a mapping")
    void checksAProfileGroup(@NotNull @TempDir final Path root) throws IOException {
        write(root, "ok/names/a.ini", "");
        write(root, "err/names/b.ini", "");
        write(root, "err/names/b.tree", "");
        write(root, "err/names/b.diagnostics", "");
        write(root, "err/names/b.model", "");
        write(root, "err/names/c.tree", "");
        write(root, "maybe/names/d.ini", "");

        assertThat(ProfileMatrix.groupViolations(root)).containsExactly(
                "err/names/b.model: an input with an error has no mapping",
                "err/names/c.tree: orphaned expectation",
                "maybe/names/d.ini: unknown mark directory",
                "ok/names/a.ini: missing expectation diagnostics",
                "ok/names/a.ini: missing expectation model",
                "ok/names/a.ini: missing expectation tree");
    }

    @Test
    @DisplayName("the corpus of one profile may hold byte cases with a manifest and the two lists")
    void checksByteCases(@NotNull @TempDir final Path root) throws IOException {
        write(root, "ok/names/a.ini", "");
        write(root, "ok/names/a.tree", "");
        write(root, "ok/names/a.model", "");
        write(root, "ok/names/a.diagnostics", "");
        write(root, "frozen.sha256", "");
        write(root, "provisional.tsv", "");
        write(root, "bytes/ok/marks/a/case.json", "{}");
        write(root, "bytes/ok/marks/a/input.ini", "");
        write(root, "bytes/ok/marks/b/input.ini", "");
        write(root, "bytes/ok/loose.ini", "");
        write(root, "bytes/maybe/marks/c/case.json", "{}");

        assertThat(ProfileMatrix.groupViolations(root)).containsExactly(
                "bytes/maybe/marks/c/case.json: expected bytes/<mark>/<axis>/<case>/<file>",
                "bytes/ok/loose.ini: expected bytes/<mark>/<axis>/<case>/<file>",
                "bytes/ok/marks/b/input.ini: byte case without a manifest");
    }

    @Test
    @DisplayName("null arguments are rejected")
    void rejectsNull() {
        assertThatThrownBy(() -> ProfileMatrix.suffix(null)).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("profile");
        assertThatThrownBy(() -> ProfileMatrix.violations(null)).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("root");
        assertThatThrownBy(() -> ProfileMatrix.groupViolations(null)).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("root");
        assertThatThrownBy(() -> ProfileMatrix.check(null)).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("input");
    }

    /**
     * Writes one complete input whose quoted value only {@code configparser} keeps.
     *
     * @param root temporary matrix root
     * @throws IOException if a file cannot be written
     */
    private static void quoting(@NotNull final Path root) throws IOException {
        write(root, "quoting/a.ini", "[s]\na = \"x\"\n");
        write(root, "quoting/a.model-ini1", "s\ta\t0\t=x\n");
        write(root, "quoting/a.model-windows", "s\ta\t0\t=x\n");
        write(root, "quoting/a.model-configparser", "s\ta\t0\t=\"x\"\n");
        write(root, "quoting/a.diagnostics-ini1", "");
        write(root, "quoting/a.diagnostics-windows", "");
        write(root, "quoting/a.diagnostics-configparser", "");
    }

    /**
     * Writes one file and the directories above it.
     *
     * @param root temporary corpus root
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
