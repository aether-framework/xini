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
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies model-load invariants and frozen and rendered callback behaviour.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModelChecksTest {

    @Test
    @DisplayName("conforming accepts the complete example file")
    void conformingAcceptsTheExampleFile() {
        final IniLoad load = IniModel.loadText("""
                ; settings
                name = demo
                [paths]
                home = "C:\\Users\\bob"
                tmp=C:\\temp\\
                tmp = D:\\temp
                [*.md]
                indent size = 2
                flag
                """);

        assertThatCode(() -> ModelChecks.conforming("example.ini", load)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("conforming rejects a failed load before reading its root")
    void conformingRejectsAFailedLoad() {
        final IniLoad load = IniModel.load(new byte[] {(byte) 0xC3});

        assertThatThrownBy(() -> ModelChecks.conforming("bad.ini", load))
                .isInstanceOf(AssertionError.class)
                .hasMessageEndingWith("is not loaded");
    }

    @Test
    @DisplayName("conforming rejects a file selected at XINI level by its marker")
    void conformingRejectsAFileReadAtXiniLevel() {
        final IniLoad load = IniModel.loadText("#xini 1\na = 1\n");

        assertThatThrownBy(() -> ModelChecks.conforming("marker.ini", load))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("not read at INI level");
    }

    @Test
    @DisplayName("all rejects an error under an ok mark")
    void allRejectsAnErrorUnderOk() {
        assertThatThrownBy(() -> ModelChecks.all("bad.ini", "[a\n".getBytes(StandardCharsets.UTF_8), false))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("expected no errors");
    }

    @Test
    @DisplayName("all rejects a clean file under an error mark")
    void allRejectsACleanFileUnderErr() {
        assertThatThrownBy(() -> ModelChecks.all("clean.ini", "a=1\n".getBytes(StandardCharsets.UTF_8), true))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("expected at least one error");
    }

    @Test
    @DisplayName("all rejects an error-marked input selected at XINI level")
    void allRejectsAnErrorMarkedFileReadAtXiniLevel() {
        assertThatThrownBy(() -> ModelChecks.all("marker.ini", "#xini 1\n[a\n".getBytes(StandardCharsets.UTF_8), true))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("not read at INI level");
    }

    @Test
    @DisplayName("determinism accepts clean warning syntax-error and malformed loads")
    void deterministicAcceptsEveryKindOfLoad() {
        assertThatCode(() -> ModelChecks.deterministic("clean", "a=1\n".getBytes(StandardCharsets.UTF_8)))
                .doesNotThrowAnyException();
        assertThatCode(() -> ModelChecks.deterministic("warning", "flag\n".getBytes(StandardCharsets.UTF_8)))
                .doesNotThrowAnyException();
        assertThatCode(() -> ModelChecks.deterministic("error", "[a\n".getBytes(StandardCharsets.UTF_8)))
                .doesNotThrowAnyException();
        assertThatCode(() -> ModelChecks.deterministic("malformed", new byte[] {(byte) 0xC3}))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rendered rejects a file for a clean load in every expectation mode")
    void renderedRejectsAFileForACleanLoad(@NotNull @TempDir final Path root) throws IOException {
        final Path file = root.resolve("clean.human");
        Files.writeString(file, "unexpected\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> ModelChecks.rendered("clean.ini", IniModel.loadText("a=1\n"), file))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("has no rendered snapshot");
    }

    @Test
    @DisplayName("rendered compares diagnostics against the supplied file")
    void renderedComparesAgainstTheFile(@NotNull @TempDir final Path root) throws IOException {
        final IniLoad load = IniModel.loadText("a = 1\nb = 2\na = 3\na = 4\n");
        final String expected = """
                warning[XINI1202]: key a is defined again; the last value is used
                 --> mem:/input.ini:3:1
                  |
                1 | a = 1
                  | - first defined here
                2 | b = 2
                3 | a = 3
                  | ^

                warning[XINI1202]: key a is defined again; the last value is used
                 --> mem:/input.ini:4:1
                  |
                1 | a = 1
                  | - first defined here
                ...
                4 | a = 4
                  | ^

                warning: 2 warnings emitted
                """;
        final Path file = root.resolve("warnings.human");
        Files.writeString(file, expected, StandardCharsets.UTF_8);

        assertThatCode(() -> ModelChecks.rendered("warnings.ini", load, file)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rendered missing and differing files fail outside update mode")
    void renderedFailuresOutsideUpdateMode(@NotNull @TempDir final Path root) throws IOException {
        Assumptions.assumeFalse(ExpectMode.current().rewritesMismatches(),
                "update mode rewrites mismatched expectations by contract");
        final IniLoad load = IniModel.loadText("flag\n");
        final Path differing = root.resolve("different.human");
        Files.writeString(differing, "different\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> ModelChecks.rendered("warning.ini", load, root.resolve("missing.human")))
                .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> ModelChecks.rendered("warning.ini", load, differing))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    @DisplayName("frozen callback compares model and diagnostics for an ok input")
    void frozenComparesModelAndDiagnosticsOfAnOkInput(@NotNull @TempDir final Path root) throws Exception {
        final Path axis = Files.createDirectories(root.resolve("comments"));
        Files.writeString(axis.resolve("a.model"), "\ta\t0\t=1\n", StandardCharsets.UTF_8);
        Files.writeString(axis.resolve("a.diagnostics"), "", StandardCharsets.UTF_8);

        assertThatCode(() -> ModelChecks.frozen(root, false).check("comments/a.ini", "a=1\n"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("frozen callback rejects a differing model expectation")
    void frozenRejectsADifferingModelExpectation(@NotNull @TempDir final Path root) throws IOException {
        final Path axis = Files.createDirectories(root.resolve("comments"));
        Files.writeString(axis.resolve("a.model"), "wrong\n", StandardCharsets.UTF_8);
        Files.writeString(axis.resolve("a.diagnostics"), "", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> ModelChecks.frozen(root, false).check("comments/a.ini", "a=1\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("frozen expectation differs");
    }

    @Test
    @DisplayName("frozen callback rejects a differing diagnostics expectation")
    void frozenRejectsADifferingDiagnosticsExpectation(@NotNull @TempDir final Path root) throws IOException {
        final Path axis = Files.createDirectories(root.resolve("comments"));
        Files.writeString(axis.resolve("a.model"), "\ta\t0\t=1\n", StandardCharsets.UTF_8);
        Files.writeString(axis.resolve("a.diagnostics"), "wrong\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> ModelChecks.frozen(root, false).check("comments/a.ini", "a=1\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("frozen expectation differs");
    }

    @Test
    @DisplayName("frozen callback rejects and does not create a missing model expectation")
    void frozenRejectsAndDoesNotCreateAMissingModelExpectation(@NotNull @TempDir final Path root) throws IOException {
        final Path axis = Files.createDirectories(root.resolve("comments"));
        final Path model = axis.resolve("a.model");
        Files.writeString(axis.resolve("a.diagnostics"), "", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> ModelChecks.frozen(root, false).check("comments/a.ini", "a=1\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("frozen expectation is missing");
        assertThat(model).doesNotExist();
    }

    @Test
    @DisplayName("frozen callback rejects and does not create a missing diagnostics expectation")
    void frozenRejectsAndDoesNotCreateAMissingDiagnosticsExpectation(@NotNull @TempDir final Path root)
            throws IOException {
        final Path axis = Files.createDirectories(root.resolve("comments"));
        final Path diagnostics = axis.resolve("a.diagnostics");
        Files.writeString(axis.resolve("a.model"), "\ta\t0\t=1\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> ModelChecks.frozen(root, false).check("comments/a.ini", "a=1\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("frozen expectation is missing");
        assertThat(diagnostics).doesNotExist();
    }

    @Test
    @DisplayName("frozen callback rejects differing error diagnostics")
    void frozenRejectsDifferingErrorDiagnostics(@NotNull @TempDir final Path root) throws IOException {
        final Path axis = Files.createDirectories(root.resolve("section-header"));
        Files.writeString(axis.resolve("a.diagnostics"), "wrong\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> ModelChecks.frozen(root, true).check("section-header/a.ini", "[a\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("frozen expectation differs");
    }

    @Test
    @DisplayName("frozen callback ignores a model beside an error input")
    void frozenComparesOnlyDiagnosticsOfAnErrInput(@NotNull @TempDir final Path root) throws Exception {
        final Path axis = Files.createDirectories(root.resolve("section-header"));
        Files.writeString(axis.resolve("a.model"), "not read\n", StandardCharsets.UTF_8);
        Files.writeString(axis.resolve("a.diagnostics"), "error XINI0020 1\n", StandardCharsets.UTF_8);

        assertThatCode(() -> ModelChecks.frozen(root, true).check("section-header/a.ini", "[a\n"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("golden callback rejects a rendered snapshot for a clean input")
    void goldenRejectsARenderedSnapshotForACleanInput(@NotNull @TempDir final Path root) throws IOException {
        final Path axis = Files.createDirectories(root.resolve("comments"));
        Files.writeString(axis.resolve("a.human"), "unexpected\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> ModelChecks.golden(root, false).check("comments/a.ini", "a=1\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("has no rendered snapshot");
    }

    @Test
    @DisplayName("golden callback rejects an error under an ok mark")
    void goldenRejectsAnErrorUnderAnOkMark(@NotNull @TempDir final Path root) {
        assertThatThrownBy(() -> ModelChecks.golden(root, false).check("comments/a.ini", "[a\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("expected no errors");
    }

    @Test
    @DisplayName("golden callback rejects an input selected at XINI level")
    void goldenRejectsAnInputSelectedAtXiniLevel(@NotNull @TempDir final Path root) {
        assertThatThrownBy(() -> ModelChecks.golden(root, false).check("comments/a.ini", "#xini 1\na=1\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("not read at INI level");
    }

    @Test
    @DisplayName("conforming holds each profile to its own winner")
    void conformingChecksTheWinnerOfTheProfile() {
        final String text = "[s]\na = 1\na = 2\n";
        final IniLoad windows = IniModel.loadText(text, XiniProfile.WINDOWS);
        final IniLoad reference = IniModel.loadText(text);

        assertThatCode(() -> ModelChecks.conforming("a.ini", windows, XiniProfile.WINDOWS)).doesNotThrowAnyException();
        assertThatThrownBy(() -> ModelChecks.conforming("a.ini", windows, XiniProfile.CONFIGPARSER))
                .isInstanceOf(AssertionError.class)
                .hasMessageEndingWith("is not the last occurrence");
        assertThatThrownBy(() -> ModelChecks.conforming("a.ini", reference, XiniProfile.WINDOWS))
                .isInstanceOf(AssertionError.class)
                .hasMessageEndingWith("is not the first occurrence");
    }

    @Test
    @DisplayName("conforming expects the first occurrence with a value under windows")
    void conformingSkipsOccurrencesWithoutValue() {
        final IniLoad later = IniModel.loadText("[s]\na\na = 1\na = 2\n", XiniProfile.WINDOWS);
        final IniLoad never = IniModel.loadText("[s]\na\na\n", XiniProfile.WINDOWS);

        assertThat(later.snapshot().entries().getFirst().winner().occurrence()).isEqualTo(1);
        assertThat(never.snapshot().entries().getFirst().winner().occurrence()).isZero();
        assertThatCode(() -> ModelChecks.conforming("a.ini", later, XiniProfile.WINDOWS)).doesNotThrowAnyException();
        assertThatCode(() -> ModelChecks.conforming("a.ini", never, XiniProfile.WINDOWS)).doesNotThrowAnyException();
        assertThatThrownBy(() -> ModelChecks.conforming("a.ini", later, XiniProfile.CONFIGPARSER))
                .isInstanceOf(AssertionError.class)
                .hasMessageEndingWith("is not the last occurrence");
    }

    @Test
    @DisplayName("profiled callback loads under its profile and compares mapping and diagnostics")
    void profiledComparesUnderItsProfile(@NotNull @TempDir final Path root) throws Exception {
        final Path axis = Files.createDirectories(root.resolve("names"));
        Files.writeString(axis.resolve("a.model"), "s\tport\t0\t=1\n", StandardCharsets.UTF_8);
        Files.writeString(axis.resolve("a.diagnostics"), "", StandardCharsets.UTF_8);

        assertThatCode(() -> ModelChecks.profiled(root, XiniProfile.CONFIGPARSER, false)
                .check("names/a.ini", "[s]\nPORT: 1\n")).doesNotThrowAnyException();
        assertThatThrownBy(() -> ModelChecks.profiled(root, XiniProfile.WINDOWS, false)
                .check("names/a.ini", "[s]\nPORT = 1\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("frozen expectation differs");
        assertThatThrownBy(() -> ModelChecks.profiled(root, XiniProfile.CONFIGPARSER, true)
                .check("names/a.ini", "[s]\nPORT: 1\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("expected at least one error");
    }
}
