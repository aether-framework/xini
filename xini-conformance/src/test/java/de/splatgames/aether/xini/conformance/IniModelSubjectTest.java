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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies exact-byte directory cases and their frozen model subject.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IniModelSubjectTest {

    @Test
    @DisplayName("a UTF-16 byte case passes all frozen and model checks")
    void aUtf16CasePasses(@NotNull @TempDir final Path root) throws IOException {
        final byte[] body = "a = 1\n".getBytes(StandardCharsets.UTF_16LE);
        final byte[] marked = new byte[body.length + 2];
        marked[0] = (byte) 0xFF;
        marked[1] = (byte) 0xFE;
        System.arraycopy(body, 0, marked, 2, body.length);
        final Path cases = root.resolve("cases");
        writeCase(cases.resolve("ok/byte-order-mark/utf16"), marked,
                "{\"level\": \"ini\", \"expect\": \"ok\", "
                        + "\"snapshots\": [\"model\", \"diagnostics\"]}\n",
                "\ta\t0\t=1\n", "");

        final Map<String, Throwable> results = TestNodes.run(CaseDirectories.of(
                cases, IniModelSubject.frozen(root.resolve("human"))));

        assertThat(results).containsKey("ok/byte-order-mark/utf16");
        assertThat(results.get("ok/byte-order-mark/utf16")).isNull();
    }

    @Test
    @DisplayName("a malformed encoded byte case passes its frozen error listing")
    void aMalformedCasePasses(@NotNull @TempDir final Path root) throws IOException {
        final Path cases = root.resolve("cases");
        final Path directory = cases.resolve("err/encoding/truncated");
        writeCase(directory, new byte[] {'a', ' ', '=', ' ', (byte) 0xC3},
                "{\"level\": \"ini\", \"expect\": \"error\", "
                        + "\"snapshots\": [\"diagnostics\"]}\n",
                null, "error XINI0010 -\n");
        final Path rendered = root.resolve("human/err/encoding/truncated.human");
        Files.createDirectories(rendered.getParent());
        Files.writeString(rendered, """
                error[XINI0010]: malformed UTF-8 input at byte 4
                  |
                  | = note: in mem:/input.ini
                  | = help: pass the charset of the file to the loader, or save it as UTF-8

                error: aborting due to 1 previous error
                """, StandardCharsets.UTF_8);

        final Map<String, Throwable> results = TestNodes.run(CaseDirectories.of(
                cases, IniModelSubject.frozen(root.resolve("human"))));

        assertThat(results).containsKey("err/encoding/truncated");
        assertThat(results.get("err/encoding/truncated")).isNull();
    }

    @Test
    @DisplayName("a subject of one profile rejects a case that declares another one")
    void caseOfAnotherProfileIsRejected(@NotNull @TempDir final Path root) throws IOException {
        final ConformanceCase subject = subject(root, "err/encoding/marker", XiniLevel.INI, XiniProfile.INI_1,
                true, List.of("diagnostics"));
        Files.writeString(subject.directory().resolve("input.ini"), "[a\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> IniModelSubject.frozen(root.resolve("human"), XiniProfile.WINDOWS).check(subject))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("does not use the windows profile");
    }

    @Test
    @DisplayName("an error byte case selected at XINI level is rejected")
    void errorByteCaseReadAtXiniLevelIsRejected(@NotNull @TempDir final Path root) throws IOException {
        final ConformanceCase subject = subject(root, "err/encoding/marker", XiniLevel.INI, XiniProfile.INI_1,
                true, List.of("diagnostics"));
        Files.writeString(subject.directory().resolve("input.ini"), "#xini 1\n[a\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> IniModelSubject.frozen(root.resolve("human")).check(subject))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("not read at INI level");
    }

    @Test
    @DisplayName("a differing frozen expectation fails and is not rewritten")
    void aDifferingFrozenExpectationFailsAndIsNotRewritten(@NotNull @TempDir final Path root) throws IOException {
        final Path cases = root.resolve("cases");
        final Path directory = cases.resolve("ok/byte-order-mark/a");
        writeCase(directory, "a=1\n".getBytes(StandardCharsets.UTF_8),
                "{\"level\": \"ini\", \"expect\": \"ok\", "
                        + "\"snapshots\": [\"model\", \"diagnostics\"]}\n",
                "wrong\n", "");
        final byte[] before = Files.readAllBytes(directory.resolve("expected.model"));

        final Throwable failure = TestNodes.run(CaseDirectories.of(
                cases, IniModelSubject.frozen(root.resolve("human"))))
                .get("ok/byte-order-mark/a");

        assertThat(failure).isInstanceOf(AssertionError.class).hasMessageContaining("frozen expectation differs");
        assertThat(Files.readAllBytes(directory.resolve("expected.model"))).containsExactly(before);
    }

    @Test
    @DisplayName("a missing frozen expectation fails and is not created")
    void aMissingFrozenExpectationFailsAndIsNotCreated(@NotNull @TempDir final Path root) throws IOException {
        final Path cases = root.resolve("cases");
        final Path directory = cases.resolve("ok/byte-order-mark/a");
        writeCase(directory, "a=1\n".getBytes(StandardCharsets.UTF_8),
                "{\"level\": \"ini\", \"expect\": \"ok\", "
                        + "\"snapshots\": [\"model\", \"diagnostics\"]}\n",
                null, "");
        final Path missing = directory.resolve("expected.model");

        final Throwable failure = TestNodes.run(CaseDirectories.of(
                cases, IniModelSubject.frozen(root.resolve("human"))))
                .get("ok/byte-order-mark/a");

        assertThat(failure).isInstanceOf(AssertionError.class).hasMessageContaining("frozen expectation is missing");
        assertThat(missing).doesNotExist();
    }

    @Test
    @DisplayName("the byte subject rejects human and tree snapshot kinds")
    void rejectsAnUnknownKind(@NotNull @TempDir final Path root) throws IOException {
        final ConformanceCase subject = subject(root, "ok/byte-order-mark/a", XiniLevel.INI, XiniProfile.INI_1,
                false, List.of("model", "diagnostics"));
        final IniModelSubject model = IniModelSubject.frozen(root.resolve("human"));

        assertThatThrownBy(() -> model.snapshot(subject, "human"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("human");
        assertThatThrownBy(() -> model.snapshot(subject, "tree"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("tree");
    }

    @Test
    @DisplayName("the byte subject rejects XINI level and non-reference profiles")
    void rejectsXiniLevelAndOtherProfiles(@NotNull @TempDir final Path root) throws IOException {
        final IniModelSubject model = IniModelSubject.frozen(root.resolve("human"));
        final ConformanceCase xini = subject(root.resolve("x"), "ok/byte-order-mark/x", XiniLevel.XINI,
                XiniProfile.INI_1, false, List.of("model", "diagnostics"));
        final ConformanceCase profile = subject(root.resolve("p"), "ok/byte-order-mark/p", XiniLevel.INI,
                XiniProfile.WINDOWS, false, List.of("model", "diagnostics"));

        assertThatThrownBy(() -> model.hasErrors(xini))
                .isInstanceOf(AssertionError.class).hasMessageContaining("INI level");
        assertThatThrownBy(() -> model.hasErrors(profile))
                .isInstanceOf(AssertionError.class).hasMessageContaining("INI-1 profile");
    }

    @Test
    @DisplayName("error and ok cases require their exact frozen snapshot sets")
    void snapshotSetsMatchTheExpectedMark(@NotNull @TempDir final Path root) throws IOException {
        final IniModelSubject model = IniModelSubject.frozen(root.resolve("human"));
        final ConformanceCase error = subject(root.resolve("e"), "err/encoding/e", XiniLevel.INI,
                XiniProfile.INI_1, true, List.of("model", "diagnostics"));
        final ConformanceCase ok = subject(root.resolve("o"), "ok/byte-order-mark/o", XiniLevel.INI,
                XiniProfile.INI_1, false, List.of("diagnostics"));

        assertThatThrownBy(() -> model.check(error))
                .isInstanceOf(AssertionError.class).hasMessageContaining("no frozen mapping");
        assertThatThrownBy(() -> model.check(ok))
                .isInstanceOf(AssertionError.class).hasMessageContaining("model and diagnostics");
    }

    @Test
    @DisplayName("the path mark must agree with the manifest expectation")
    void theMarkSegmentMustAgreeWithTheManifest(@NotNull @TempDir final Path root) throws IOException {
        final ConformanceCase subject = subject(root, "err/encoding/a", XiniLevel.INI, XiniProfile.INI_1,
                false, List.of("model", "diagnostics"));

        assertThatThrownBy(() -> IniModelSubject.frozen(root.resolve("human")).check(subject))
                .isInstanceOf(AssertionError.class).hasMessageContaining("ok mark directory");
    }

    /**
     * Writes one complete case directory, omitting a nullable model expectation.
     *
     * @param directory case directory
     * @param bytes exact root bytes
     * @param manifest manifest JSON
     * @param model frozen mapping, or {@code null}
     * @param diagnostics frozen diagnostic listing
     * @throws IOException if a fixture cannot be written
     */
    private static void writeCase(@NotNull final Path directory,
                                  @NotNull final byte @NotNull [] bytes,
                                  @NotNull final String manifest,
                                  @Nullable final String model,
                                  @NotNull final String diagnostics) throws IOException {
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("case.json"), manifest, StandardCharsets.UTF_8);
        Files.write(directory.resolve("input.ini"), bytes);
        if (model != null) {
            Files.writeString(directory.resolve("expected.model"), model, StandardCharsets.UTF_8);
        }
        Files.writeString(directory.resolve("expected.diagnostics"), diagnostics, StandardCharsets.UTF_8);
    }

    /**
     * Builds a direct subject fixture with a UTF-8 root file.
     *
     * @param directory case directory
     * @param name slash-separated case name
     * @param level selected language level
     * @param profile selected loader profile
     * @param errors expected error mark
     * @param snapshots declared snapshot kinds
     * @return direct conformance case
     * @throws IOException if the root cannot be written
     */
    @NotNull
    private static ConformanceCase subject(@NotNull final Path directory,
                                           @NotNull final String name,
                                           @NotNull final XiniLevel level,
                                           @NotNull final XiniProfile profile,
                                           final boolean errors,
                                           @NotNull final List<String> snapshots) throws IOException {
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("input.ini"), "a=1\n", StandardCharsets.UTF_8);
        return new ConformanceCase(name, directory,
                new CaseManifest(level, profile, errors, "input.ini", snapshots));
    }
}
