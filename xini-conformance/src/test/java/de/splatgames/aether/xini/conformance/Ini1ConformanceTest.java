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

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the frozen INI-1 input corpus and guards its separate grammar snapshots against misplaced fixtures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Ini1ConformanceTest {

    @TestFactory
    @DisplayName("INI-1 inputs that load without an error match their snapshots and round-trip")
    @NotNull
    Stream<DynamicNode> ok() {
        return AetherDynamicTests.golden(GoldenGroups.ini(
                        ConformanceLayout.group("ini-1").resolve("ok"),
                        ConformanceLayout.ini1Trees().resolve("ok"),
                        XiniProfile.INI_1,
                        false)
                .check(ModelChecks.frozen(ConformanceLayout.resolved().resolve("ini-1/ok"), false))
                .check(ModelChecks.golden(ConformanceLayout.resolved().resolve("ini-1-human/ok"), false)));
    }

    @TestFactory
    @DisplayName("INI-1 inputs with a specified error match their snapshots and round-trip")
    @NotNull
    Stream<DynamicNode> err() {
        return AetherDynamicTests.golden(GoldenGroups.ini(
                        ConformanceLayout.group("ini-1").resolve("err"),
                        ConformanceLayout.ini1Trees().resolve("err"),
                        XiniProfile.INI_1,
                        true)
                .check(ModelChecks.frozen(ConformanceLayout.resolved().resolve("ini-1/err"), true))
                .check(ModelChecks.golden(ConformanceLayout.resolved().resolve("ini-1-human/err"), true)));
    }

    @TestFactory
    @DisplayName("INI-1 exact-byte cases match frozen model snapshots and ordinary rendered diagnostics")
    @NotNull
    Stream<DynamicNode> bytes() {
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(
                ConformanceLayout.resolved().resolve("ini-1/bytes"),
                IniModelSubject.frozen(ConformanceLayout.resolved().resolve("ini-1-human/bytes"))));
    }

    @Test
    @DisplayName("the INI-1 directories hold inputs and tree snapshots in their separate known axis directories")
    void layout() {
        final Path root = ConformanceLayout.resolved().resolve("ini-1");
        assertThat(Ini1Layout.violations(
                root,
                ConformanceLayout.resolved().resolve("ini-1-trees"),
                ConformanceLayout.resolved().resolve("ini-1-human"))).isEmpty();
        assertThat(Ini1Layout.inputCount(root, "ok")).isGreaterThanOrEqualTo(62);
        assertThat(Ini1Layout.inputCount(root, "err")).isGreaterThanOrEqualTo(16);
        assertThat(Ini1Layout.inputCount(root, "bytes/ok")).isGreaterThanOrEqualTo(5);
        assertThat(Ini1Layout.inputCount(root, "bytes/err")).isGreaterThanOrEqualTo(7);
    }

    @Test
    @DisplayName("the INI-1 layout checker reports misplaced and orphaned tree snapshots")
    void layoutCheckerReportsTreeViolations(@NotNull @TempDir final Path root) throws IOException {
        final Path inputs = root.resolve("ini-1");
        final Path trees = root.resolve("ini-1-trees");
        write(inputs.resolve("ok/comments/misplaced.tree"));
        write(trees.resolve("ok/comments/orphan.tree"));
        final Path rendered = Files.createDirectories(root.resolve("ini-1-human"));

        assertThat(Ini1Layout.violations(inputs, trees, rendered)).containsExactly(
                "ok/comments/misplaced.tree: tree snapshots belong in ini-1-trees",
                "ok/comments/orphan.tree: orphaned tree expectation");
    }

    @Test
    @DisplayName("the INI-1 layout checker reports every structural input violation")
    void layoutCheckerReportsStructuralInputViolations(@NotNull @TempDir final Path root) throws IOException {
        final Path inputs = root.resolve("ini-1");
        write(inputs.resolve("too-deep.ini"));
        write(inputs.resolve("other/axis/case.ini"));
        write(inputs.resolve("ok/not-an-axis/case.ini"));
        write(inputs.resolve("err/empty-key/Upper.ini"));
        Files.createDirectories(root.resolve("ini-1-trees"));
        Files.createDirectories(root.resolve("ini-1-human"));

        assertThat(Ini1Layout.violations(
                inputs, root.resolve("ini-1-trees"), root.resolve("ini-1-human"))).containsExactly(
                "err/empty-key/Upper.ini: non-portable case file name",
                "ok/not-an-axis/case.ini: unknown axis",
                "other/axis/case.ini: unknown mark directory",
                "too-deep.ini: expected <mark>/<axis>/<file>");
    }

    @Test
    @DisplayName("the INI-1 layout checker reports frozen rendered and byte-case violations")
    void layoutCheckerReportsFrozenAndRenderedViolations(@NotNull @TempDir final Path root) throws IOException {
        final Path inputs = root.resolve("ini-1");
        final Path trees = Files.createDirectories(root.resolve("ini-1-trees"));
        final Path rendered = root.resolve("ini-1-human");
        write(inputs.resolve("ok/comments/misplaced.human"));
        write(inputs.resolve("ok/comments/orphan.model"));
        write(inputs.resolve("ok/comments/orphan.diagnostics"));
        write(inputs.resolve("ok/comments/missing.ini"));
        write(inputs.resolve("ok/comments/missing.model"));
        write(inputs.resolve("err/empty-key/error.ini"));
        write(inputs.resolve("err/empty-key/error.model"));
        write(inputs.resolve("err/empty-key/error.diagnostics"));
        write(inputs.resolve("err/empty-key/missing-diagnostics.ini"));
        write(inputs.resolve("bytes/ok/too-shallow.ini"));
        Files.createDirectories(inputs.resolve("bytes/ok/byte-order-mark/missing"));
        write(inputs.resolve("bytes/unknown/axis/case/input.ini"));
        write(inputs.resolve("bytes/ok/not-an-axis/case/input.ini"));
        write(inputs.resolve("ok/comments/no-model.ini"));
        write(inputs.resolve("ok/comments/no-model.diagnostics"));
        final Path byteCase = inputs.resolve("bytes/err/encoding/bad");
        write(byteCase.resolve("case.json"));
        write(byteCase.resolve("input.ini"));
        write(byteCase.resolve("expected.diagnostics"));
        write(byteCase.resolve("expected.model"));
        write(byteCase.resolve("notes.txt"));
        final Path missingByteDiagnostics = inputs.resolve("bytes/err/encoding/missing-diagnostics");
        write(missingByteDiagnostics.resolve("case.json"));
        write(missingByteDiagnostics.resolve("input.ini"));
        write(rendered.resolve("bytes/ok/byte-order-mark/ghost.human"));
        write(rendered.resolve("bytes/ok/x.human"));
        write(rendered.resolve("ok/comments/orphan.human"));

        assertThat(Ini1Layout.violations(inputs, trees, rendered)).containsExactly(
                "bytes/err/encoding/bad/expected.model: an error input has no frozen mapping",
                "bytes/err/encoding/bad/notes.txt: not a file of a byte case",
                "bytes/err/encoding/missing-diagnostics: missing frozen expectation expected.diagnostics",
                "bytes/ok/byte-order-mark/ghost.human: orphaned rendered snapshot",
                "bytes/ok/byte-order-mark/missing: missing frozen expectation case.json",
                "bytes/ok/byte-order-mark/missing: missing frozen expectation expected.diagnostics",
                "bytes/ok/byte-order-mark/missing: missing frozen expectation expected.model",
                "bytes/ok/byte-order-mark/missing: missing frozen expectation input.ini",
                "bytes/ok/not-an-axis/case/input.ini: unknown axis",
                "bytes/ok/too-shallow.ini: expected bytes/<mark>/<axis>/<case>/<file>",
                "bytes/ok/x.human: expected bytes/<mark>/<axis>/<case>.human",
                "bytes/unknown/axis/case/input.ini: unknown mark directory",
                "err/empty-key/error.model: an error input has no frozen mapping",
                "err/empty-key/missing-diagnostics.ini: missing frozen expectation diagnostics",
                "ok/comments/misplaced.human: rendered snapshots belong in ini-1-human",
                "ok/comments/missing.ini: missing frozen expectation diagnostics",
                "ok/comments/no-model.ini: missing frozen expectation model",
                "ok/comments/orphan.diagnostics: orphaned frozen expectation",
                "ok/comments/orphan.human: orphaned rendered snapshot",
                "ok/comments/orphan.model: orphaned frozen expectation");
    }

    @Test
    @DisplayName("the INI-1 layout checker accepts complete inert and edit cases and reports every violation")
    void layoutCheckerReportsInertAndEditViolations(@NotNull @TempDir final Path root) throws IOException {
        final Path inputs = root.resolve("ini-1");
        final Path trees = Files.createDirectories(root.resolve("ini-1-trees"));
        final Path rendered = Files.createDirectories(root.resolve("ini-1-human"));
        write(inputs.resolve("inert/include.ini"));
        write(inputs.resolve("inert/include.model"));
        write(inputs.resolve("inert/include.diagnostics"));
        write(inputs.resolve("inert/include.effects"));
        write(inputs.resolve("inert/missing.ini"));
        write(inputs.resolve("inert/orphan.effects"));
        write(inputs.resolve("inert/Upper.ini"));
        write(inputs.resolve("inert/notes.txt"));
        write(inputs.resolve("inert/deep/case.ini"));
        write(inputs.resolve("edit/value-in-root/case.json"));
        write(inputs.resolve("edit/value-in-root/input.ini"));
        write(inputs.resolve("edit/value-in-root/expected.saved"));
        write(inputs.resolve("edit/missing/case.json"));
        write(inputs.resolve("edit/other/case.json"));
        write(inputs.resolve("edit/other/input.ini"));
        write(inputs.resolve("edit/other/expected.saved"));
        write(inputs.resolve("edit/other/expected.model"));
        write(inputs.resolve("edit/Bad/case.json"));
        write(inputs.resolve("edit/too-shallow.ini"));

        assertThat(Ini1Layout.violations(inputs, trees, rendered)).containsExactly(
                "edit/Bad/case.json: non-portable case file name",
                "edit/missing: missing frozen expectation expected.saved",
                "edit/missing: missing frozen expectation input.ini",
                "edit/other/expected.model: not a file of an edit case",
                "edit/too-shallow.ini: expected edit/<case>/<file>",
                "inert/Upper.ini: non-portable case file name",
                "inert/deep/case.ini: expected inert/<file>",
                "inert/missing.ini: missing frozen expectation diagnostics",
                "inert/missing.ini: missing frozen expectation effects",
                "inert/missing.ini: missing frozen expectation model",
                "inert/notes.txt: not a file of an inert case",
                "inert/orphan.effects: orphaned frozen expectation");
    }

    /**
     * Writes one empty fixture while creating its parent directories.
     *
     * @param path fixture path
     * @throws IOException if the fixture cannot be written
     */
    private static void write(@NotNull final Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, "", StandardCharsets.UTF_8);
    }
}
