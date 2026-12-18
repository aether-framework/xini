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
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Tests the requirements that {@link DiagnosticCaseSubject} places on a diagnostics case.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiagnosticCaseSubjectTest {

    /**
     * Manifest of a facade case.
     */
    private static final String MANIFEST = "{\"level\":\"xini\",\"expect\":\"error\",\"root\":\"input.xini\","
            + "\"snapshots\":[\"rendered\",\"facade\"]}";

    @Test
    @DisplayName("a case named for a code it does not raise fails its check")
    void rejectsACaseThatMissesItsCode(@NotNull @TempDir final Path directory) throws IOException {
        final ConformanceCase subject = fixture(directory, "xini-syntax-codes/xini0024", "#xini 1\n#fi\n");
        assertThatThrownBy(() -> DiagnosticCaseSubject.create(Map.of(), Set.of()).check(subject))
                .isInstanceOf(AssertionError.class)
                .hasMessageStartingWith("xini-syntax-codes/xini0024: the case does not raise XINI0024, it raises [");
    }

    @Test
    @DisplayName("a case that raises its own code and nothing else passes its check")
    void acceptsACaseThatRaisesItsCode(@NotNull @TempDir final Path directory) throws IOException {
        final ConformanceCase subject = fixture(directory, "xini-preprocess-syntax-codes/xini1712",
                "#xini 1\n#if A\n");
        DiagnosticCaseSubject.create(Map.of(), Set.of()).check(subject);
        assertThat(DiagnosticCaseSubject.create(Map.of(), Set.of()).snapshot(subject, "facade"))
                .startsWith("error XINI1712 ");
    }

    @Test
    @DisplayName("a kind the group does not produce is rejected")
    void rejectsAnUnknownKind(@NotNull @TempDir final Path directory) throws IOException {
        final ConformanceCase subject = fixture(directory, "xini-preprocess-syntax-codes/xini1712",
                "#xini 1\n#if A\n");
        assertThatThrownBy(() -> DiagnosticCaseSubject.create(Map.of(), Set.of()).snapshot(subject, "tree"))
                .isInstanceOf(AssertionError.class)
                .hasMessage("xini-preprocess-syntax-codes/xini1712: diagnostics cases do not produce kind 'tree'");
    }

    @Test
    @DisplayName("a code that only occurs in a file name of a command case is no raised code")
    void ignoresACodeInAFileName(@NotNull @TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("input.ini"), "[a]\nk = 1\n", StandardCharsets.UTF_8);
        final String name = "xini-cli-codes/xini7101";
        final ConformanceCase subject = new ConformanceCase(name, directory, CaseManifest.parse(
                "{\"level\":\"ini\",\"expect\":\"error\",\"cli\":[\"migrate\",\"XINI7101.ini\"],"
                        + "\"snapshots\":[\"rendered\"]}", name));
        assertThatThrownBy(() -> DiagnosticCaseSubject.create(Map.of(), Set.of()).check(subject))
                .isInstanceOf(AssertionError.class)
                .hasMessageStartingWith(name + ": the case does not raise XINI7101, it raises [XINI7108]");
    }

    @Test
    @DisplayName("the secret marker is found as a token and not inside a longer word")
    void findsTheSecretAsAToken() {
        assertThat(DiagnosticCaseSubject.showsSecret("value HUSH here")).isTrue();
        assertThat(DiagnosticCaseSubject.showsSecret("`HUSH-pw`")).isTrue();
        assertThat(DiagnosticCaseSubject.showsSecret("a=HUSH\n")).isTrue();
        assertThat(DiagnosticCaseSubject.showsSecret("HUSHED and xHUSH and HUSH1")).isFalse();
    }

    @Test
    @DisplayName("a manifest with two triggers, or a command with a host or profile, is refused")
    void refusesConflictingTriggers(@NotNull @TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("input.xini"), "#xini 1\nk = 1\n", StandardCharsets.UTF_8);
        final String name = "xini-access-codes/xini5001";
        final String head = "{\"level\":\"xini\",\"expect\":\"error\",\"snapshots\":[\"rendered\"],";
        assertTrigger(directory, name, head + "\"cli\":[\"check\",\"input.xini\"],"
                        + "\"export\":{\"computed\":\"source\"}}",
                name + ": the manifest members [cli, export] each select a trigger; a diagnostics case sets one");
        assertTrigger(directory, name, head + "\"access\":[{\"get\":\"int\",\"path\":\"k\"}],"
                        + "\"edits\":[{\"remove\":\"k\"}]}",
                name + ": the manifest members [edits, access] each select a trigger; a diagnostics case sets one");
        assertTrigger(directory, name, head + "\"cli\":[\"check\",\"input.xini\"],\"profile\":\"windows\"}",
                name + ": a command case runs without a host and a profile; remove 'host' and 'profile'");
        assertTrigger(directory, name, head + "\"cli\":[\"check\",\"input.xini\"],"
                        + "\"host\":{\"markerRequired\":true}}",
                name + ": a command case runs without a host and a profile; remove 'host' and 'profile'");
        assertTrigger(directory, name, head + "\"host\":{\"ceiling\":\"allow\",\"clock\":true}}",
                name + ": a diagnostics case makes no host call and sets no clock");
    }

    /**
     * Asserts that a manifest is refused with a message.
     *
     * @param directory case directory
     * @param name case name
     * @param manifest manifest text
     * @param message expected message
     */
    private static void assertTrigger(@NotNull final Path directory,
                                      @NotNull final String name,
                                      @NotNull final String manifest,
                                      @NotNull final String message) {
        final ConformanceCase subject = new ConformanceCase(name, directory, CaseManifest.parse(manifest, name));
        assertThatThrownBy(() -> DiagnosticCaseSubject.requireOneTrigger(subject))
                .isInstanceOf(AssertionError.class).hasMessage(message);
    }

    @Test
    @DisplayName("a removal that fails is suppressed under the failure that ends the run and never replaces it")
    void aFailedRemovalDoesNotReplaceTheFailure(@NotNull @TempDir final Path directory) throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        final Path locked = Files.createDirectories(directory.resolve("case/locked"));
        Files.writeString(locked.resolve("f"), "x", StandardCharsets.UTF_8);
        final Set<java.nio.file.attribute.PosixFilePermission> none = java.nio.file.attribute.PosixFilePermissions
                .fromString("r-x------");
        Files.setPosixFilePermissions(locked, none);
        final AssertionError timeout = new AssertionError("the command did not end");
        try {
            DiagnosticCaseSubject.removeBeside(directory.resolve("case"), timeout);
            assertThat(timeout).hasMessage("the command did not end");
            assertThat(timeout.getSuppressed()).hasSize(1);
        } finally {
            Files.setPosixFilePermissions(locked, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        }
    }

    /**
     * Writes a one-file facade case.
     *
     * @param directory case directory
     * @param name case name
     * @param input content of {@code input.xini}
     * @return the case
     * @throws IOException if writing fails
     */
    @NotNull
    private static ConformanceCase fixture(@NotNull final Path directory,
                                           @NotNull final String name,
                                           @NotNull final String input) throws IOException {
        Files.writeString(directory.resolve("input.xini"), input, StandardCharsets.UTF_8);
        return new ConformanceCase(name, directory, CaseManifest.parse(MANIFEST, name));
    }
}
