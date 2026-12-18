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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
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
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies host application and the snapshot-kind contract of the graph-backed conformance subject.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoadGraphSubjectTest {

    /**
     * Required graph snapshot declaration used by executable controls.
     */
    private static final List<String> GRAPH_SNAPSHOTS = List.of("graph", "diagnostics");

    @Test
    @DisplayName("the graph subject explicitly accepts manifest host settings")
    void acceptsHostSettings() {
        assertThat(LoadGraphSubject.create().acceptsHost()).isTrue();
    }

    @Test
    @DisplayName("host symbols reach conditional evaluation")
    void hostSymbolsAffectConditions(@NotNull @TempDir final Path root) throws IOException {
        final String input = """
                #xini 1
                #if PROFILE == "prod"
                k = 1
                #endif
                """;
        final LoadGraphSubject subject = LoadGraphSubject.create();
        final ConformanceCase supplied = caseIn(
                Files.createDirectory(root.resolve("supplied")), input,
                host("{\"symbols\":{\"PROFILE\":\"prod\"}}"), GRAPH_SNAPSHOTS);
        final ConformanceCase missing = caseIn(
                Files.createDirectory(root.resolve("missing")), input, CaseHost.NONE, GRAPH_SNAPSHOTS);

        assertThat(subject.snapshot(supplied, "merged"))
                .isEqualTo("k\t1\tmem:/input.xini:3:1\t[]\t1\n");
        assertThat(subject.snapshot(missing, "diagnostics")).contains("XINI1721");
    }

    @Test
    @DisplayName("default and overridden platforms are pinned independently of the running machine")
    void platformIsPinnedWithoutHost(@NotNull @TempDir final Path root) throws IOException {
        final String input = "#xini 1\nf = ${os.family}\n";
        final LoadGraphSubject subject = LoadGraphSubject.create();
        final ConformanceCase defaults = caseIn(
                Files.createDirectory(root.resolve("defaults")), input, CaseHost.NONE, GRAPH_SNAPSHOTS);
        final ConformanceCase windows = caseIn(
                Files.createDirectory(root.resolve("windows")), input,
                host("""
                        {"platform":{"os.name":"Windows 11","os.arch":"amd64","java.version":25}}
                        """), GRAPH_SNAPSHOTS);

        assertThat(subject.snapshot(defaults, "merged"))
                .isEqualTo("f\tlinux\tmem:/input.xini:2:1\t[]\t1\n");
        assertThat(subject.snapshot(windows, "merged"))
                .isEqualTo("f\twindows\tmem:/input.xini:2:1\t[]\t1\n");
    }

    @Test
    @DisplayName("the notes of a host with drive letters are turned into those of a host without them")
    void driveNotesAreTranslated() {
        assertThat(LoadGraphSubject.withoutDrives("""
                  | = note: no file-system root is granted
                  | = note: this path names no drive
                  | = note: framework code: AN0401
                """)).isEqualTo("""
                  | = note: drive letters exist only on Windows file systems
                  | = note: no file-system root is granted
                  | = note: framework code: AN0401
                """);
    }

    @Test
    @DisplayName("the host ceiling controls whether requested scripts are permitted")
    void hostCeilingAffectsScripts(@NotNull @TempDir final Path root) throws IOException {
        final String input = "#xini 1\n#scripts allow\nvalue = ${NOPE}\n";
        final LoadGraphSubject subject = LoadGraphSubject.create();
        final ConformanceCase denied = caseIn(
                Files.createDirectory(root.resolve("denied")), input,
                host("{\"ceiling\":\"deny\"}"), GRAPH_SNAPSHOTS);
        final ConformanceCase allowed = caseIn(
                Files.createDirectory(root.resolve("allowed")), input,
                host("{\"ceiling\":\"allow\"}"), GRAPH_SNAPSHOTS);

        assertThat(subject.snapshot(denied, "diagnostics"))
                .contains("XINI0241")
                .contains("XINI1727");
        assertThat(subject.snapshot(allowed, "diagnostics")).isEmpty();
    }

    @Test
    @DisplayName("a required marker reaches extension-selected XINI loads")
    void markerRequirementAffectsLoads(@NotNull @TempDir final Path root) throws IOException {
        final ConformanceCase fixture = caseIn(root, "k = 1\n",
                host("{\"markerRequired\":true}"), GRAPH_SNAPSHOTS);

        assertThat(LoadGraphSubject.create().snapshot(fixture, "diagnostics")).contains("XINI0006");
    }

    @Test
    @DisplayName("a forced INI level reaches root language detection")
    void forcedLevelAffectsLoads(@NotNull @TempDir final Path root) throws IOException {
        final ConformanceCase fixture = caseIn(root, "number: int = 1\n",
                host("{\"forcedLevel\":\"ini\"}"), GRAPH_SNAPSHOTS);

        assertThat(LoadGraphSubject.create().snapshot(fixture, "merged"))
                .isEqualTo("\"number: int\"\t1\tmem:/input.xini:1:1\t[]\t1\n");
    }

    @Test
    @DisplayName("an INI section separator reaches path resolution")
    void iniSectionSeparatorAffectsLoads(@NotNull @TempDir final Path root) throws IOException {
        final String input = "[server.http]\na.b = 1\n";
        final LoadGraphSubject subject = LoadGraphSubject.create();
        final ConformanceCase noSeparator = caseIn(
                Files.createDirectory(root.resolve("no-separator")), input,
                host("{\"forcedLevel\":\"ini\"}"), GRAPH_SNAPSHOTS);
        final ConformanceCase dotSeparator = caseIn(
                Files.createDirectory(root.resolve("dot-separator")), input,
                host("{\"forcedLevel\":\"ini\",\"iniSectionSeparator\":\".\"}"), GRAPH_SNAPSHOTS);

        assertAll(
                () -> assertThat(subject.snapshot(noSeparator, "merged"))
                        .isEqualTo("\"server.http\".\"a.b\"\t1\tmem:/input.xini:2:1\t[]\t1\n"),
                () -> assertThat(subject.snapshot(dotSeparator, "merged"))
                        .isEqualTo("server.http.\"a.b\"\t1\tmem:/input.xini:2:1\t[]\t1\n"));
    }

    @Test
    @DisplayName("values snapshots contain core value lines without diagnostics")
    void valuesSnapshotUsesCoreFormat(@NotNull @TempDir final Path root) throws IOException {
        final ConformanceCase fixture = caseIn(root,
                "#xini 1\n#define M 64\nm = ${M}\n",
                CaseHost.NONE, List.of("graph", "diagnostics", "values"));

        assertThat(LoadGraphSubject.create().snapshot(fixture, "values"))
                .isEqualTo("m = integer adaptable int 64 | 64\n");
    }

    @Test
    @DisplayName("values is accepted as an optional graph snapshot")
    void valuesIsAnAcceptedOptionalSnapshot(@NotNull @TempDir final Path root) throws IOException {
        final LoadGraphSubject subject = LoadGraphSubject.create();
        final ConformanceCase accepted = caseIn(root, "#xini 1\nk = 1\n", CaseHost.NONE,
                List.of("graph", "diagnostics", "values"));

        subject.check(accepted);
        assertThatThrownBy(() -> subject.check(caseWith(List.of("graph", "diagnostics", "model"))))
                .isInstanceOf(AssertionError.class)
                .hasMessage("fixture: graph cases require graph and diagnostics snapshots; "
                        + "only level, modes, modules, merged, values and rendered may be added");
    }

    @Test
    @DisplayName("graph cases reject missing required and unknown snapshot kinds")
    void checkRejectsMissingRequiredAndUnknownSnapshotKinds() {
        final LoadGraphSubject subject = LoadGraphSubject.create();

        assertAll(
                () -> assertThatThrownBy(() -> subject.check(caseWith(List.of("diagnostics"))))
                        .isInstanceOf(AssertionError.class)
                        .hasMessageStartingWith("fixture: graph cases require graph and diagnostics snapshots"),
                () -> assertThatThrownBy(() -> subject.check(caseWith(List.of("graph"))))
                        .isInstanceOf(AssertionError.class)
                        .hasMessageStartingWith("fixture: graph cases require graph and diagnostics snapshots"),
                () -> assertThatThrownBy(() -> subject.check(caseWith(List.of("graph", "diagnostics", "model"))))
                        .isInstanceOf(AssertionError.class)
                        .hasMessageStartingWith("fixture: graph cases require graph and diagnostics snapshots"),
                () -> assertThatThrownBy(() -> subject.check(caseWith(List.of("level"))))
                        .isInstanceOf(AssertionError.class)
                        .hasMessageStartingWith("fixture: graph cases require graph and diagnostics snapshots"));
    }

    @Test
    @DisplayName("the level snapshot includes a forced INI file's valid marker")
    void snapshotsLevelDetection(@NotNull @TempDir final Path root) throws IOException {
        Files.writeString(root.resolve("app.xini"), "#xini 1\nk = 1\n", StandardCharsets.UTF_8);
        final CaseHost host = new CaseHost(ScriptCeiling.silent(), false, XiniLevel.INI,
                XiniLoadOptions.NO_INI_SECTION_SEPARATOR);
        final CaseManifest manifest = new CaseManifest(
                XiniLevel.XINI, XiniProfile.INI_1, false, "app.xini", List.of("level", "diagnostics"), host);
        final ConformanceCase conformanceCase = new ConformanceCase("fixture", root, manifest);

        assertThat(LoadGraphSubject.create().snapshot(conformanceCase, "level"))
                .isEqualTo("file mem:/app.xini ini forced valid 1.0\n");
    }

    @Test
    @DisplayName("the modes snapshot includes request, ceiling and effective mode")
    void snapshotsScriptModes(@NotNull @TempDir final Path root) throws IOException {
        Files.writeString(root.resolve("input.xini"), "#xini 1\n#scripts allow\nk = 1\n", StandardCharsets.UTF_8);
        final CaseHost host = new CaseHost(ScriptCeiling.of(ScriptMode.TEXT), false, null,
                XiniLoadOptions.NO_INI_SECTION_SEPARATOR);
        final CaseManifest manifest = new CaseManifest(
                XiniLevel.XINI, XiniProfile.INI_1, false, "input.xini", List.of("graph", "modes", "diagnostics"),
                host);
        final ConformanceCase conformanceCase = new ConformanceCase("fixture", root, manifest);

        assertThat(LoadGraphSubject.create().snapshot(conformanceCase, "modes"))
                .isEqualTo("mode mem:/input.xini request=allow grant=text effective=text requested\n");
    }

    /**
     * Creates one graph-subject case whose snapshot declaration can be rejected before loading files.
     *
     * @param snapshots requested snapshot kinds
     * @return conformance case with the requested declaration
     */
    @NotNull
    private static ConformanceCase caseWith(@NotNull final List<String> snapshots) {
        return new ConformanceCase("fixture", Path.of("fixture"),
                new CaseManifest(
                        XiniLevel.XINI, XiniProfile.INI_1, false, "input.xini", snapshots, CaseHost.NONE));
    }

    /**
     * Creates one executable graph case in a temporary directory.
     *
     * @param directory case directory
     * @param input exact root input
     * @param host deterministic host settings
     * @param snapshots requested snapshot kinds
     * @return conformance case over the written input
     * @throws IOException if the input cannot be written
     */
    @NotNull
    private static ConformanceCase caseIn(@NotNull final Path directory,
                                          @NotNull final String input,
                                          @NotNull final CaseHost host,
                                          @NotNull final List<String> snapshots) throws IOException {
        Files.writeString(directory.resolve("input.xini"), input, StandardCharsets.UTF_8);
        return new ConformanceCase(directory.getFileName().toString(), directory,
                new CaseManifest(XiniLevel.XINI, XiniProfile.INI_1, false, "input.xini", snapshots, host));
    }

    /**
     * Parses one host object for a unit fixture.
     *
     * @param json complete host-object JSON
     * @return parsed host settings
     */
    @NotNull
    private static CaseHost host(@NotNull final String json) {
        return CaseHost.parse(Json.parse(json), "fixture");
    }
}
