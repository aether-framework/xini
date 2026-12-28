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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the {@code diagnostics} group: one case per diagnostic code that a public entry point raises, and the ledger
 * of the codes that no case can reach.
 *
 * <p>Cases live in {@code diagnostics/<enum>/<code>/}, where {@code <enum>} is the code enum's simple name in kebab
 * case and {@code <code>} the code in lower case, and run through {@link DiagnosticCaseSubject}. Every code of the
 * discovered enums in {@link #REQUIRED} has exactly one of a case directory or a row in {@code exempt.tsv}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiagnosticsConformanceTest {

    /**
     * Root of the diagnostics group.
     */
    @NotNull
    private static final Path DIAGNOSTICS = ConformanceLayout.resolved().resolve("diagnostics");

    /**
     * Ledger of the codes without a case.
     */
    @NotNull
    private static final Path EXEMPTIONS = DIAGNOSTICS.resolve("exempt.tsv");

    /**
     * Longest run of one dynamic test.
     */
    private static final Duration LIMIT = Duration.ofSeconds(60);

    /**
     * Thousands digits of the code ranges whose coverage is complete.
     */
    @NotNull
    @Unmodifiable
    private static final Set<Character> COVERED_RANGES = Set.of('0', '1', '2', '3', '4', '5', '6', '7');

    /**
     * Codes whose coverage this group requires.
     */
    @NotNull
    static final Predicate<String> REQUIRED = code -> COVERED_RANGES.contains(code.charAt(4));

    /**
     * Code enums whose codes may be exempted by a module test: they need Java record types, a second load, a process
     * wire or a protocol session.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> MODULE_ENUMS = Set.of(
            "XiniBindCodes", "XiniSchemaCodes", "XiniReloadCodes", "XiniCommitCodes", "XiniIsolationCodes",
            "XiniLspCodes");

    /**
     * Cases whose committed expectation states the rule while the implementation still deviates, by
     * {@code <enum>/<code>/<kind>}, with the deviation and the exact output it gives.
     */
    @NotNull
    @Unmodifiable
    private static final Map<String, ToolingCaseSubject.Deviation> KNOWN_DEFECTS = Map.of();

    /**
     * Cases whose code cannot occur without another error, by {@code <enum>/<code>}.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> ACCOMPANIED = Set.of(
            // The report limit cuts a report of several errors.
            "xini-access-codes/xini5010",
            // The feature table of this release is empty, so every one of the 33 lines names an unknown feature.
            "xini-directive-codes/xini0229",
            // A required declaration without a type has no value either.
            "xini-modifier-codes/xini1319",
            // A script opener inside a script leaves the outer expression without its operand.
            "xini-script-syntax-codes/xini2007",
            // An unclosed literal runs to the end of the file and takes the region's closing brace with it.
            "xini-script-syntax-codes/xini2009",
            // The continuation line is read as a key line of the file, which has no separator.
            "xini-script-syntax-codes/xini2012");

    @TestFactory
    @Timeout(value = 300, unit = TimeUnit.SECONDS)
    @DisplayName("every diagnostics case raises its own code and renders its expected output")
    @NotNull
    Stream<DynamicNode> cases() {
        return BoundedNodes.bound(AetherDynamicTests.toDynamicNodes(CaseDirectories.of(DIAGNOSTICS,
                DiagnosticCaseSubject.create(KNOWN_DEFECTS, ACCOMPANIED))), LIMIT);
    }

    @Test
    @DisplayName("every required code has exactly one case or exemption, and nothing names an undeclared code")
    void everyCodeIsCoveredOnce() {
        final Set<String> exempted = new HashSet<>();
        for (final DiagnosticExemptions.Exemption row : DiagnosticExemptions.read(EXEMPTIONS, project())) {
            exempted.add(row.code());
        }
        assertThat(coverage(DIAGNOSTICS, declared(), exempted, REQUIRED)).isEmpty();
    }

    @Test
    @DisplayName("the coverage check reports a missing, a doubled and a stale code and an empty enum directory")
    void coverageReportsEveryKindOfGap(@NotNull @TempDir final Path root) throws IOException {
        Files.createDirectories(root.resolve("xini-a-codes/xini0001"));
        Files.createDirectories(root.resolve("xini-a-codes/xini0009"));
        Files.createDirectories(root.resolve("xini-b-codes"));
        Files.createDirectories(root.resolve("xini-c-codes/xini0005"));
        Files.writeString(root.resolve("exempt.tsv"), "", StandardCharsets.UTF_8);
        final Map<String, List<String>> declared = new LinkedHashMap<>();
        declared.put("xini-a-codes", List.of("XINI0001", "XINI0002"));
        declared.put("xini-b-codes", List.of("XINI0003"));
        assertThat(coverage(root, declared, Set.of("XINI0001", "XINI0003", "XINI0007"), code -> true))
                .containsExactly(
                        "XINI0001: has a case and an exemption",
                        "XINI0002: has neither a case nor an exemption",
                        "XINI0007: is exempted but no enum declares it",
                        "xini-a-codes/xini0009: names no code of its enum",
                        "xini-b-codes: enum directory holds no case",
                        "xini-c-codes: names no code enum");
    }

    @Test
    @DisplayName("codes outside the required ranges may stay without a case")
    void coverageSkipsCodesOutsideTheRequiredRanges(@NotNull @TempDir final Path root) {
        assertThat(coverage(root, Map.of("xini-a-codes", List.of("XINI8001")), Set.of(), REQUIRED)).isEmpty();
        assertThat(REQUIRED.test("XINI1408")).isTrue();
        assertThat(REQUIRED.test("XINI3015")).isTrue();
        assertThat(REQUIRED.test("XINI5010")).isTrue();
        assertThat(REQUIRED.test("XINI8001")).isFalse();
    }

    @Test
    @DisplayName("module rows only exempt codes that need a host program, and every row is well formed")
    void exemptionsAreWellFormed() {
        final Map<String, DiagnosticCode> codes = new LinkedHashMap<>();
        final Map<String, String> enums = new LinkedHashMap<>();
        for (final Class<? extends Enum<?>> type : CodeEnums.discover()) {
            for (final DiagnosticCode code : CodeEnums.codes(type)) {
                codes.put(code.id(), code);
                enums.put(code.id(), type.getSimpleName());
            }
        }
        final List<String> misplaced = new ArrayList<>();
        for (final DiagnosticExemptions.Exemption row : DiagnosticExemptions.read(EXEMPTIONS, project())) {
            final DiagnosticCode code = codes.get(row.code());
            if (row.module() && (code == null || !moduleAllowed(enums.get(row.code()), code.defaultSeverity()))) {
                misplaced.add(row.code());
            }
        }
        assertThat(misplaced).as("module rows outside the bind, schema, reload, commit, isolation and LSP enums "
                + "and the BUG codes").isEmpty();
    }

    @Test
    @DisplayName("a module row is allowed for the host-program enums and BUG codes only")
    void moduleRowsAreRestricted() {
        assertThat(moduleAllowed("XiniBindCodes", Severity.ERROR)).isTrue();
        assertThat(moduleAllowed("XiniLspCodes", Severity.WARNING)).isTrue();
        assertThat(moduleAllowed("XiniRuntimeCodes", Severity.BUG)).isTrue();
        assertThat(moduleAllowed("XiniSyntaxCodes", Severity.ERROR)).isFalse();
        assertThat(moduleAllowed("XiniCliCodes", Severity.WARNING)).isFalse();
    }

    @Test
    @DisplayName("every known defect and every accompanied case names a case that exists")
    void knownDefectsNameCases() {
        for (final String defect : KNOWN_DEFECTS.keySet()) {
            final int kind = defect.lastIndexOf('/');
            final String name = defect.substring(0, kind);
            final CaseManifest manifest = CaseManifest.parse(CaseDirectories.readManifest(
                    DIAGNOSTICS.resolve(name).resolve(ConformanceLayout.MANIFEST), name), name);
            assertThat(manifest.snapshots()).as(defect).contains(defect.substring(kind + 1));
        }
        for (final String name : ACCOMPANIED) {
            assertThat(DIAGNOSTICS.resolve(name).resolve(ConformanceLayout.MANIFEST)).as(name).isRegularFile();
        }
    }

    /**
     * Tells whether a code may be exempted by a module test.
     *
     * @param enumName simple name of the code's enum
     * @param severity default severity of the code
     * @return {@code true} for the host-program enums and for {@code BUG} codes
     */
    static boolean moduleAllowed(@NotNull final String enumName, @NotNull final Severity severity) {
        return MODULE_ENUMS.contains(enumName) || severity == Severity.BUG;
    }

    /**
     * Lists the declared codes by the directory of their enum.
     *
     * @return codes in declaration order by kebab-case directory name
     */
    @NotNull
    private static Map<String, List<String>> declared() {
        final Map<String, List<String>> declared = new LinkedHashMap<>();
        for (final Class<? extends Enum<?>> type : CodeEnums.discover()) {
            declared.put(CodeEnums.directory(type), CodeEnums.codes(type).stream().map(DiagnosticCode::id).toList());
        }
        return declared;
    }

    /**
     * Compares the case directories and the exemptions with the declared codes.
     *
     * @param root diagnostics group directory
     * @param declared codes by the directory of their enum
     * @param exempted codes with an exemption row
     * @param required codes that need a case or an exemption
     * @return sorted findings, empty when coverage is exact
     * @throws UncheckedIOException if a directory cannot be listed
     */
    @NotNull
    static List<String> coverage(@NotNull final Path root,
                                 @NotNull final Map<String, List<String>> declared,
                                 @NotNull final Set<String> exempted,
                                 @NotNull final Predicate<String> required) {
        final List<String> findings = new ArrayList<>();
        final Set<String> all = new HashSet<>();
        for (final Map.Entry<String, List<String>> entry : declared.entrySet()) {
            for (final String code : entry.getValue()) {
                all.add(code);
                final boolean hasCase = Files.isDirectory(root.resolve(entry.getKey())
                        .resolve(code.toLowerCase(Locale.ROOT)));
                if (hasCase && exempted.contains(code)) {
                    findings.add(code + ": has a case and an exemption");
                } else if (!hasCase && !exempted.contains(code) && required.test(code)) {
                    findings.add(code + ": has neither a case nor an exemption");
                }
            }
        }
        for (final String code : exempted) {
            if (!all.contains(code)) {
                findings.add(code + ": is exempted but no enum declares it");
            }
        }
        for (final Path directory : children(root)) {
            final String name = directory.getFileName().toString();
            final List<String> codes = declared.get(name);
            if (codes == null) {
                findings.add(name + ": names no code enum");
                continue;
            }
            final List<Path> cases = children(directory);
            if (cases.isEmpty()) {
                findings.add(name + ": enum directory holds no case");
            }
            for (final Path subject : cases) {
                final String code = subject.getFileName().toString().toUpperCase(Locale.ROOT);
                if (!codes.contains(code) || !subject.getFileName().toString().equals(code.toLowerCase(Locale.ROOT))) {
                    findings.add(name + '/' + subject.getFileName() + ": names no code of its enum");
                }
            }
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Lists the child directories of a directory in name order.
     *
     * @param directory directory to list, possibly missing
     * @return child directories, empty when the directory is missing
     * @throws UncheckedIOException if listing fails
     */
    @NotNull
    private static List<Path> children(@NotNull final Path directory) {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.filter(Files::isDirectory).sorted().toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list " + directory, exception);
        }
    }

    /**
     * Returns the project directory that module references are resolved against.
     *
     * @return parent of the module directory
     */
    @NotNull
    private static Path project() {
        final Path module = Path.of(System.getProperty("basedir", System.getProperty("user.dir"))).toAbsolutePath();
        final Path parent = module.getParent();
        return parent == null ? module : parent;
    }
}
