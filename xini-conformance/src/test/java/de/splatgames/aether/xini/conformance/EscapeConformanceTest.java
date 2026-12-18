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
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the sandbox-escape corpus {@code security/escape}.
 *
 * <p>Every case is a directory with a manifest, checked by {@link ScriptCaseSubject} against its committed
 * snapshots. Every case is refused: its diagnostics snapshot names an error code, or, for the two listed warning-only
 * cases, a {@code modes} snapshot shows the effective mode {@code deny} in every file. The exception
 * are the {@value #LITERAL_PREFIX} cases: they load without error, and their {@code values} snapshot proves that a
 * lookup spelling such as {@code ${env:HOME}} in a plain value stays the same text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EscapeConformanceTest {

    /**
     * Name prefix of the cases whose plain value must stay literal text.
     */
    private static final String LITERAL_PREFIX = "literal-";

    /**
     * Cases that no error code refuses: the script is requested but the effective mode is {@code deny}.
     */
    private static final Set<String> WARNING_ONLY = new TreeSet<>(
            List.of("included-file-raises-mode", "mode-in-comment"));

    /**
     * Secret marker written into the sources of cases that hold a secret.
     */
    private static final String MARKER = "HUSH";

    /**
     * Start of the diagnostic row that reports a script the effective mode does not run.
     */
    private static final String NOT_RUN = "warning XINI2015 ";

    /**
     * Root of the escape corpus.
     */
    @NotNull
    private static final Path ESCAPE = ConformanceLayout.resolved().resolve("security").resolve("escape");

    @TestFactory
    @DisplayName("escape cases match their snapshots")
    @NotNull
    Stream<DynamicNode> escapes() {
        return AetherDynamicTests.toDynamicNodes(ScriptGroups.directories(ESCAPE));
    }

    @Test
    @DisplayName("every escape case is a directory with a manifest")
    void corpusIsComplete() throws IOException {
        final List<Path> cases = cases();

        assertThat(cases).hasSizeGreaterThanOrEqualTo(38).allMatch(Files::isDirectory);
        assertThat(cases).allSatisfy(directory -> {
            assertThat(directory.resolve(ConformanceLayout.MANIFEST)).isRegularFile();
            assertThat(directory.getFileName().toString()).matches(ScriptGroups.NAME);
        });
    }

    @Test
    @DisplayName("every case but the literal ones is refused and names its code")
    void everyEscapeIsRefused() throws IOException {
        final List<String> findings = new ArrayList<>();
        final Set<String> warningOnly = new TreeSet<>();
        for (final Path directory : cases()) {
            final String name = directory.getFileName().toString();
            final CaseManifest manifest = CaseManifest.parse(CaseDirectories.readManifest(
                    directory.resolve(ConformanceLayout.MANIFEST), name), name);
            final List<String> diagnostics = read(directory.resolve("expected.diagnostics")).lines().toList();
            if (name.startsWith(LITERAL_PREFIX)) {
                if (manifest.expectErrors() || !manifest.snapshots().contains("values")) {
                    findings.add(name + ": a literal case loads without error and has a values snapshot");
                }
                continue;
            }
            if (diagnostics.stream().noneMatch(line -> line.startsWith("error XINI"))) {
                warningOnly.add(name);
            }
            final Path modes = directory.resolve("expected.modes");
            final String finding = refusalFinding(name, diagnostics,
                    manifest.snapshots().contains("modes") && Files.isRegularFile(modes) ? read(modes) : null);
            if (finding != null) {
                findings.add(finding);
            }
        }
        assertThat(findings).isEmpty();
        assertThat(warningOnly).as("cases refused by a warning only").containsExactlyElementsOf(WARNING_ONLY);
    }

    @Test
    @DisplayName("a warning-only case needs the proof that its script does not run")
    void warningOnlyNeedsProof() {
        final List<String> warning = List.of("warning XINI2015 3:1");
        final String denied = "mode mem:/input.xini request=allow grant=deny effective=deny requested\n";

        assertThat(refusalFinding("mode-in-comment", warning, denied)).isNull();
        assertThat(refusalFinding("mode-in-comment", warning,
                denied.replace("effective=deny", "effective=allow"))).isNotNull();
        assertThat(refusalFinding("mode-in-comment", warning, null)).isNotNull();
        assertThat(refusalFinding("mode-in-comment", warning, "")).isNotNull();
        assertThat(refusalFinding("mode-in-comment", List.of(), denied)).isNotNull();
        assertThat(refusalFinding("anywhere-else", warning, denied)).isNotNull();
        assertThat(refusalFinding("anywhere-else", List.of("error XINI2301 1:1"), null)).isNull();
    }

    /**
     * Judges whether one refused escape case proves its refusal.
     *
     * <p>A case with an error row is refused by that code. A case without one is refused only because the effective
     * script mode does not run the script, which the diagnostics alone do not prove, since the {@code values}
     * snapshot prints {@code script} for a computed key whatever the mode. Such a case must be named in
     * {@code WARNING_ONLY}, report the not-run warning and carry a {@code modes} snapshot in which every file has
     * the effective mode {@code deny}.
     *
     * @param name case name
     * @param diagnostics rows of the diagnostics snapshot
     * @param modes content of the {@code modes} snapshot, or {@code null} when the case has none
     * @return the finding, or {@code null} when the case proves its refusal
     */
    @Nullable
    static String refusalFinding(@NotNull final String name,
                                 @NotNull final List<String> diagnostics,
                                 @Nullable final String modes) {
        if (diagnostics.stream().anyMatch(line -> line.startsWith("error XINI"))) {
            return null;
        }
        if (!WARNING_ONLY.contains(name)) {
            return name + ": no error code and not a listed warning-only case";
        }
        if (diagnostics.stream().noneMatch(line -> line.startsWith(NOT_RUN))) {
            return name + ": a warning-only case reports no not-run warning";
        }
        if (modes == null || modes.isBlank()) {
            return name + ": a warning-only case needs a modes snapshot";
        }
        final boolean denied = modes.lines().allMatch(line -> line.contains(" effective=deny"));
        return denied ? null : name + ": the modes snapshot does not show the effective mode deny in every file";
    }

    @Test
    @DisplayName("a lookup spelling in a plain value stays the same text")
    void lookupsStayText() throws IOException {
        final List<Path> literals = cases().stream()
                .filter(directory -> directory.getFileName().toString().startsWith(LITERAL_PREFIX))
                .toList();

        assertThat(literals).hasSizeGreaterThanOrEqualTo(3);
        for (final Path directory : literals) {
            final String source = read(directory.resolve("input.xini"));
            final String lookup = source.substring(source.indexOf("\"${") + 1, source.indexOf("}\"") + 1);
            assertThat(read(directory.resolve("expected.values"))).as("values of %s", directory.getFileName())
                    .contains(lookup);
        }
    }

    @Test
    @DisplayName("the secret marker occurs in escape sources but never in their snapshots")
    void secretsNeverReachSnapshots() throws IOException {
        int sources = 0;
        for (final Path directory : cases()) {
            try (Stream<Path> files = Files.list(directory)) {
                for (final Path file : files.sorted().toList()) {
                    final String name = file.getFileName().toString();
                    final String content = read(file);
                    if (ConformanceLayout.isExpectationName(name)) {
                        assertThat(content).as("masked snapshot %s", file).doesNotContain(MARKER);
                    } else if (content.contains(MARKER)) {
                        sources++;
                    }
                }
            }
        }
        assertThat(sources).isGreaterThanOrEqualTo(2);
    }

    @Test
    @DisplayName("no escape case's audit shows a granted host function or a use that a load would run")
    void auditsGrantNothing() throws IOException {
        final List<String> findings = new ArrayList<>();
        int audited = 0;
        for (final Path directory : cases()) {
            final CaseManifest manifest = manifest(directory);
            final ScriptLoad load = load(directory, manifest);
            findings.addAll(grantFindings(directory.getFileName().toString(), AuditSnapshots.report(load),
                    ScriptSnapshots.hasErrors(load), manifest.host().grants()));
            audited++;
        }

        assertThat(audited).isGreaterThanOrEqualTo(38);
        assertThat(findings).isEmpty();
    }

    @Test
    @DisplayName("the grant check of the audit finds a granted function and a use in a load that runs")
    void grantCheckFindsAGrant() {
        final Path hostCallDirectory = ScriptGroups.root().resolve("secrets").resolve(ScriptGroups.FILES)
                .resolve("secret-host-call");
        final CaseManifest hostCallManifest = manifest(hostCallDirectory);
        final ScriptLoad hostCall = load(hostCallDirectory, hostCallManifest);
        final HostGrants none = HostGrants.NONE;
        final ScriptLoad plain = ScriptLoad.single("#xini 1\n#scripts allow\nk = 1\n");

        assertThat(ScriptSnapshots.hasErrors(hostCall)).isFalse();
        assertThat(grantFindings("host-call", AuditSnapshots.report(hostCall), false, none)).containsExactly(
                "host-call: granted host function f",
                "host-call: a load without error lists the uses of the script at 5:8",
                "host-call: a load without error lists the uses of the script at 6:1");
        assertThat(grantFindings("host-call", AuditSnapshots.report(hostCall), true, none))
                .containsExactly("host-call: granted host function f");
        assertThat(grantFindings("plain", AuditSnapshots.report(plain), false, none)).isEmpty();
    }

    @Test
    @DisplayName("the grant check of the audit finds a granted capability row of a load that runs")
    void grantCheckFindsACapabilityRow() {
        final HostGrants writes = HostGrants.NONE.withWrites();
        final HostGrants clock = HostGrants.NONE.withClock().withVariables(List.of("HOME"));
        final ScriptLoad mutating = ScriptLoad.of(Map.of("input.xini",
                ("#xini 1\n#scripts allow\nk: int = 1\nmut fn w() { self.k = 2; }\n")
                        .getBytes(StandardCharsets.UTF_8)), "input.xini", XiniProfile.INI_1,
                new CaseHost(ScriptCeiling.of(ScriptMode.ALLOW), false, null,
                        XiniLoadOptions.NO_INI_SECTION_SEPARATOR, Collections.emptySortedMap(),
                        Collections.emptySortedSet(), CaseHost.Platform.DEFAULT, writes));
        final XiniAuditReport report = AuditSnapshots.report(mutating);

        assertThat(report.files().getFirst().capabilities()).containsExactly("write");
        assertThat(grantFindings("mutating", report, false, writes))
                .contains("mutating: a load without error lists the granted capability write");
        assertThat(grantFindings("mutating", report, true, writes))
                .noneMatch(finding -> finding.contains("capability"));
        assertThat(grantFindings("mutating", report, false, HostGrants.NONE))
                .noneMatch(finding -> finding.contains("capability"));
        assertThat(grantsCapability(clock, "clock")).isTrue();
        assertThat(grantsCapability(clock, "env:HOME")).isTrue();
        assertThat(grantsCapability(clock, "env:PATH")).isFalse();
        assertThat(grantsCapability(clock, "random")).isFalse();
        assertThat(grantsCapability(clock, "write")).isFalse();
    }

    /**
     * Judges the audit of one escape case against the grants it must not show.
     *
     * <p>The audit names one grant of its own, a host function that the host binds; no escape case may show one. A
     * script row of a file whose effective mode is not {@code allow} lists nothing, since such a body is neither
     * checked nor run. A capability, host function, written key or effect that a script row lists, and a capability
     * row of a file that the host grants, may appear only in a case that an error refuses, because only then is it
     * certain that nothing of the load runs.
     *
     * @param name case name
     * @param report audit of the case under its host
     * @param refused whether an error refuses the load
     * @param grants host functions and capabilities that the host of the case grants
     * @return the findings, empty when the audit shows no grant
     */
    @NotNull
    static List<String> grantFindings(@NotNull final String name,
                                      @NotNull final XiniAuditReport report,
                                      final boolean refused,
                                      @NotNull final HostGrants grants) {
        final List<String> findings = new ArrayList<>();
        for (final AuditedFile file : report.files()) {
            if (!refused) {
                for (final String capability : file.capabilities()) {
                    if (grantsCapability(grants, capability)) {
                        findings.add(name + ": a load without error lists the granted capability " + capability);
                    }
                }
            }
            for (final AuditedFile.Extern extern : file.externs()) {
                if (extern.bound()) {
                    findings.add(name + ": granted host function " + extern.name());
                }
            }
        }
        for (final AuditedScript script : report.scripts()) {
            final boolean uses = !script.capabilities().isEmpty() || !script.hostFunctions().isEmpty()
                    || !script.writes().isEmpty() || !script.effects().equals(AuditedScript.Effects.NONE);
            if (script.mode() != ScriptMode.ALLOW && (uses || script.analysed())) {
                findings.add(name + ": a script that does not run lists its uses at " + script.line() + ':'
                        + script.column());
            } else if (uses && !refused) {
                findings.add(name + ": a load without error lists the uses of the script at " + script.line() + ':'
                        + script.column());
            }
        }
        return findings;
    }

    /**
     * Tells whether the host grants the capability that a file row names.
     *
     * @param grants grants of the host
     * @param capability {@code clock}, {@code random}, {@code write} or {@code env:NAME}
     * @return whether the host grants it
     */
    private static boolean grantsCapability(@NotNull final HostGrants grants, @NotNull final String capability) {
        if (capability.startsWith("env:")) {
            return grants.grantsVariable(capability.substring("env:".length()));
        }
        return switch (capability) {
            case "clock" -> grants.grantsClock();
            case "random" -> grants.grantsRandom();
            case "write" -> grants.grantsAnyWrite();
            default -> false;
        };
    }

    @Test
    @DisplayName("no audit of an escape case shows the secret marker")
    void auditsHoldNoSecret() throws IOException {
        final AuditLeaks.Result result = AuditLeaks.below(ESCAPE);

        assertThat(result.audited()).isGreaterThanOrEqualTo(2);
        assertThat(result.leaks()).isEmpty();
    }

    /**
     * Reads the manifest of one case directory.
     *
     * @param directory case directory
     * @return the parsed manifest
     */
    @NotNull
    private static CaseManifest manifest(@NotNull final Path directory) {
        final String name = directory.getFileName().toString();
        return CaseManifest.parse(CaseDirectories.readManifest(
                directory.resolve(ConformanceLayout.MANIFEST), name), name);
    }

    /**
     * Loads one case directory with its manifest host.
     *
     * @param directory case directory
     * @param manifest manifest of the directory
     * @return script-checked load
     */
    @NotNull
    private static ScriptLoad load(@NotNull final Path directory, @NotNull final CaseManifest manifest) {
        final String name = directory.getFileName().toString();
        final ConformanceCase subject = new ConformanceCase(name, directory, manifest);
        final Map<String, byte[]> files = new LinkedHashMap<>();
        for (final String file : subject.files()) {
            files.put(file, subject.bytes(file));
        }
        return ScriptLoad.of(files, manifest.root(), manifest.profile(), manifest.host());
    }

    /**
     * Lists the case directories of the escape corpus.
     *
     * @return sorted case directories
     * @throws IOException if the corpus cannot be listed
     */
    @NotNull
    private static List<Path> cases() throws IOException {
        try (Stream<Path> children = Files.list(ESCAPE)) {
            return children.sorted().toList();
        }
    }

    /**
     * Reads a UTF-8 file of the corpus.
     *
     * @param file file to read
     * @return file content
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static String read(@NotNull final Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }
}
