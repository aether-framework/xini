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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.resource.SymlinkPolicy;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies file-system roots, canonical identities, symbolic links and absolute include spellings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncludeFileSystemConformanceTest {

    @Test
    @DisplayName("a parent segment may stay inside the granted root")
    void dotDotInsideRoot(@NotNull @TempDir final Path temporary) throws IOException {
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        final Path app = write(root.resolve("sub/app.xini"), "#xini 1\n#include '../base.xini'\n");
        write(root.resolve("base.xini"), "#xini 1\nbase = 1\n");

        final Scenario scenario = load(app, policy(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS));

        assertThat(scenario.graph().documents()).hasSize(2);
        assertThat(scenario.diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("an existing and missing target outside the root are indistinguishable")
    void dotDotOutsideRootSameForMissingAndExisting(@NotNull @TempDir final Path temporary) throws IOException {
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        final Path app = write(root.resolve("app.xini"), "#xini 1\n#include '../outside.xini'\n");
        final ResourcePolicy policy = policy(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        final DiagnosticFact missing = onlyFact(load(app, policy), "XINI1404");
        write(temporary.resolve("outside.xini"), "#xini 1\nleak = 1\n");
        final DiagnosticFact existing = onlyFact(load(app, policy), "XINI1404");

        assertThat(existing.file()).isEqualTo("app.xini");
        assertThat(existing.line()).isEqualTo(2);
        assertThat(existing.column()).isEqualTo(10);
        assertThat(existing).isEqualTo(missing);
    }

    @Test
    @DisplayName("an absolute target inside the root loads with portability lint")
    void absoluteInsideRootLoadsWithLint(@NotNull @TempDir final Path temporary) throws IOException {
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        final Path target = write(root.resolve("base.xini"), "#xini 1\nbase = 1\n");
        final Path app = write(root.resolve("app.xini"), include(absoluteRequest(target)));

        final Scenario scenario = load(app, policy(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS));

        assertThat(codes(scenario)).containsExactly("XINI1415");
        assertThat(scenario.graph().documents()).hasSize(2);
        assertThat(scenario.snapshot().entries()).hasSize(1);
    }

    @Test
    @DisplayName("an absolute target outside the root is denied")
    void absoluteOutsideRoot(@NotNull @TempDir final Path temporary) throws IOException {
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        final Path outside = write(temporary.resolve("outside/base.xini"), "#xini 1\nleak = 1\n");
        final Path app = write(root.resolve("app.xini"), include(absoluteRequest(outside)));

        final Scenario scenario = load(app, policy(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS));

        assertThat(codes(scenario)).contains("XINI1404");
        assertThat(scenario.snapshot().entries()).isEmpty();
    }

    @Test
    @DisplayName("a second explicitly granted root may supply an absolute include")
    void secondGrantedRoot(@NotNull @TempDir final Path temporary) throws IOException {
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        final Path second = Files.createDirectories(temporary.resolve("second")).toRealPath();
        final Path target = write(second.resolve("base.xini"), "#xini 1\nbase = 1\n");
        final Path app = write(root.resolve("app.xini"), include(absoluteRequest(target)));
        final ResourcePolicy policy = ResourcePolicy.builder()
                .allowRoot(root)
                .allowRoot(second)
                .symlinks(SymlinkPolicy.FOLLOW_WITHIN_ROOTS)
                .loader(decoder())
                .build();

        final Scenario scenario = load(app, policy);

        assertThat(scenario.graph().documents()).hasSize(2);
        assertThat(scenario.snapshot().entries()).hasSize(1);
        assertThat(codes(scenario)).containsExactly("XINI1415");
    }

    @Test
    @DisplayName("relative, absolute and normalized spellings load one identity")
    void spellingsLoadOnce(@NotNull @TempDir final Path temporary) throws IOException {
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        final Path target = write(root.resolve("sub/base.xini"), "#xini 1\nbase = 1\n");
        final String input = "#xini 1\n#include 'sub/base.xini'\n#include '" + absoluteRequest(target)
                + "'\n#include './sub/x/../base.xini'\n";
        final Path app = write(root.resolve("app.xini"), input);

        final Scenario scenario = load(app, policy(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS));

        assertThat(scenario.graph().documents()).hasSize(2);
        assertThat(codes(scenario)).containsExactly("XINI1415", "XINI1411", "XINI1411");
    }

    @Test
    @DisplayName("a drive form is denied on a file system without drives")
    void driveFormWithoutDrives(@NotNull @TempDir final Path temporary) throws IOException {
        Assumptions.assumeFalse(File.separatorChar == '\\', "drive form belongs to Windows on this file system");
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        final Path app = write(root.resolve("app.xini"), "#xini 1\n#include 'C:\\x.xini'\n");

        final Scenario scenario = load(app, policy(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS));
        final Diagnostic denied = onlyDiagnostic(scenario, "XINI1404");

        assertThat(codes(scenario)).containsExactly("XINI1415", "XINI1404");
        assertThat(denied.notes()).extracting(note -> note.message().toPlainString())
                .contains("drive letters exist only on Windows file systems");
    }

    @Test
    @DisplayName("a string load without a resolver denies mandatory and optional includes")
    void stringLoadWithoutResolver() {
        final XiniLoadResult result = Xini.tryParse(
                "#xini 1\n#include 'base.xini'\n#include? 'optional.xini'\n");

        assertThat(result.codes()).containsExactly("XINI1404", "XINI1404");
        assertThat(result.diagnostics()).allSatisfy(diagnostic ->
                assertThat(diagnostic.render()).contains("this source has no resolver; pass one to the loader"));
    }

    @Test
    @DisplayName("a link within the root has its target's single canonical identity")
    void symlinkInsideRootIsOneFile(@NotNull @TempDir final Path temporary) throws IOException {
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        final Path target = write(root.resolve("base.xini"), "#xini 1\nbase = 1\n");
        createLink(root.resolve("alias.xini"), target);
        final Path app = write(root.resolve("app.xini"),
                "#xini 1\n#include 'base.xini'\n#include 'alias.xini'\n");

        final Scenario scenario = load(app, policy(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS));

        assertThat(scenario.graph().documents()).hasSize(2);
        assertThat(codes(scenario)).containsExactly("XINI1411");
    }

    @Test
    @DisplayName("a link that leaves the root is denied")
    void symlinkLeavingRoot(@NotNull @TempDir final Path temporary) throws IOException {
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        final Path outside = write(temporary.resolve("outside/base.xini"), "#xini 1\nleak = 1\n");
        createLink(root.resolve("escape.xini"), outside);
        final Path app = write(root.resolve("app.xini"), "#xini 1\n#include 'escape.xini'\n");

        final Scenario scenario = load(app, policy(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS));

        assertThat(codes(scenario)).containsExactly("XINI1404");
        assertThat(scenario.snapshot().entries()).isEmpty();
    }

    @Test
    @DisplayName("the strict preset refuses mandatory and optional symbolic links")
    void strictPresetRefusesEveryLink(@NotNull @TempDir final Path temporary) throws IOException {
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        final Path target = write(root.resolve("base.xini"), "#xini 1\nbase = 1\n");
        createLink(root.resolve("alias.xini"), target);
        final Path app = write(root.resolve("app.xini"),
                "#xini 1\n#include 'alias.xini'\n#include? 'alias.xini'\n");

        final Scenario scenario = load(app, policy(root, SymlinkPolicy.NEVER_FOLLOW));

        assertThat(codes(scenario)).containsExactly("XINI1404", "XINI1404");
        assertThat(scenario.snapshot().entries()).isEmpty();
    }

    @Test
    @DisplayName("a relative include missing on disk is not answered by a memory member of the same chain")
    void relativeIncludeStaysWithItsOwner(@NotNull @TempDir final Path temporary) throws IOException {
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        final Path app = write(root.resolve("app.xini"),
                "#xini 1\n#include? 'optional.xini'\n#include 'required.xini'\nown = 1\n");
        final ResourceResolver memory = memory(Map.of(
                "optional.xini", "#xini 1\noptional = 1\n", "required.xini", "#xini 1\nrequired = 1\n"));
        final ResourceResolver chain = XiniResolvers.chain(List.of(
                XiniResolvers.fileSystem(policy(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS)), memory));

        final Scenario scenario = load(chain, app.toAbsolutePath().normalize().toString());

        assertThat(codes(scenario)).containsExactly("XINI1403");
        assertThat(scenario.graph().documents()).hasSize(1);
        assertThat(scenario.snapshot().entries()).hasSize(1);
    }

    @Test
    @DisplayName("text with one include member takes its includes there and skips a missing optional one")
    void textWithOneIncludeMember() {
        final ResourceResolver text = XiniResolvers.standalone("input.xini",
                "#xini 1\n#include? 'optional.xini'\n#include 'required.xini'\n".getBytes(StandardCharsets.UTF_8),
                decoder());
        final ResourceResolver chain = XiniResolvers.chain(List.of(text,
                memory(Map.of("required.xini", "#xini 1\nrequired = 1\n"))));

        final Scenario scenario = load(chain, "input.xini");

        assertThat(codes(scenario)).isEmpty();
        assertThat(scenario.graph().documents()).hasSize(2);
    }

    @Test
    @DisplayName("text with several include members is refused, for an optional include as well")
    void textWithSeveralIncludeMembers() {
        final ResourceResolver text = XiniResolvers.standalone("input.xini",
                "#xini 1\n#include? 'optional.xini'\n#include 'required.xini'\n".getBytes(StandardCharsets.UTF_8),
                decoder());
        final ResourceResolver chain = XiniResolvers.chain(List.of(text,
                memory(Map.of("required.xini", "#xini 1\nrequired = 1\n")),
                memory(Map.of("other.xini", "#xini 1\nother = 1\n"))));

        final Scenario scenario = load(chain, "input.xini");

        assertThat(codes(scenario)).containsExactly("XINI1423", "XINI1423");
        assertThat(scenario.graph().documents()).hasSize(1);
    }

    @Test
    @DisplayName("a deny-all file policy refuses mandatory and optional absolute requests")
    void denyAllPolicy(@NotNull @TempDir final Path temporary) throws IOException {
        final Path outside = write(temporary.resolve("outside.xini"), "#xini 1\nleak = 1\n");
        final String request = absoluteRequest(outside);
        final ResourceResolver memory = memory(Map.of(
                "input.xini", "#xini 1\n#include '" + request + "'\n#include? '" + request + "'\n"));
        final ResourceResolver denied = XiniResolvers.fileSystem(ResourcePolicy.denyAll());

        final Scenario scenario = load(XiniResolvers.chain(List.of(memory, denied)), "input.xini");

        assertThat(codes(scenario)).filteredOn("XINI1404"::equals).hasSize(2);
        assertThat(scenario.snapshot().entries()).isEmpty();
    }

    @Test
    @DisplayName("a path grant matches the canonical target behind a symbolic link")
    void grantByLinkIdentity(@NotNull @TempDir final Path temporary) throws IOException {
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        write(root.resolve("base.xini"),
                "#xini 1\n#scripts allow\nopen('alias.xini') k = ${ 1 }\n");
        final Path app = write(root.resolve("app.xini"),
                "#xini 1\n#scripts allow\n#include 'base.xini'\noverride k = ${ 2 }\n");
        createLink(root.resolve("alias.xini"), app);

        final Scenario scenario = load(app, policy(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS));

        assertThat(scenario.diagnostics()).isEmpty();
        assertThat(scenario.snapshot().entries()).hasSize(1);
    }

    /**
     * Loads a root through a file-system policy.
     *
     * @param rootFile root configuration path
     * @param policy file-system policy
     * @return completed graph, diagnostics and snapshot
     */
    @NotNull
    private static Scenario load(@NotNull final Path rootFile, @NotNull final ResourcePolicy policy) {
        return load(XiniResolvers.fileSystem(policy), rootFile.toAbsolutePath().normalize().toString());
    }

    /**
     * Loads one root through a supplied resolver and immutable resource snapshot.
     *
     * @param resolver complete resolver
     * @param rootRequest root request
     * @return completed graph, diagnostics and snapshot
     * @throws AssertionError if the root cannot be resolved
     */
    @NotNull
    private static Scenario load(@NotNull final ResourceResolver resolver, @NotNull final String rootRequest) {
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup lookup = resources.resolve(rootRequest, null);
        if (!(lookup instanceof ResourceLookup.Found found)) {
            throw new AssertionError("root resource not found: " + rootRequest + " -> " + lookup);
        }
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(resources)
                .withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        evaluator.get(XiniModelQueries.MODEL_CHECK, key);
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final List<Diagnostic> diagnostics = evaluator.accumulated(
                XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS);
        return new Scenario(graph, diagnostics, snapshot);
    }

    /**
     * Creates the ordinary UTF-8 file policy for one root and link rule.
     *
     * @param root granted root
     * @param links symbolic-link policy
     * @return immutable resource policy
     */
    @NotNull
    private static ResourcePolicy policy(@NotNull final Path root, @NotNull final SymlinkPolicy links) {
        return ResourcePolicy.builder().allowRoot(root).symlinks(links).loader(decoder()).build();
    }

    /**
     * Creates the bounded UTF-8 decoder shared by scenario resolvers.
     *
     * @return source loader
     */
    @NotNull
    private static SourceLoader decoder() {
        return XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
    }

    /**
     * Builds a memory resolver from UTF-8 text.
     *
     * @param texts relative names and contents
     * @return immutable memory resolver
     */
    @NotNull
    private static ResourceResolver memory(@NotNull final Map<String, String> texts) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : texts.entrySet()) {
            files.put(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8));
        }
        return XiniResolvers.memory(files, decoder());
    }

    /**
     * Writes one UTF-8 fixture, creating its parent directories.
     *
     * @param path target path
     * @param text exact text
     * @return the normalized target path
     * @throws IOException if fixture creation fails
     */
    @NotNull
    private static Path write(@NotNull final Path path, @NotNull final String text) throws IOException {
        Files.createDirectories(Objects.requireNonNull(path.getParent(), "fixture parent"));
        return Files.writeString(path, text, StandardCharsets.UTF_8);
    }

    /**
     * Creates a symbolic link or aborts the owning test when links are unavailable.
     *
     * @param link link path
     * @param target target path
     * @throws IOException if a non-link file-system operation fails
     */
    private static void createLink(@NotNull final Path link, @NotNull final Path target) throws IOException {
        try {
            Files.createSymbolicLink(link, target);
        } catch (final UnsupportedOperationException | FileSystemException | SecurityException exception) {
            Assumptions.assumeTrue(false, "symbolic links unavailable: " + exception);
        }
    }

    /**
     * Returns a portable absolute spelling derived from the real target path.
     *
     * @param target existing target
     * @return absolute request with a drive when the file system has one, otherwise a leading slash
     * @throws IOException if the real path cannot be read
     */
    @NotNull
    private static String absoluteRequest(@NotNull final Path target) throws IOException {
        return target.toRealPath().toString();
    }

    /**
     * Builds one mandatory include input around an absolute request.
     *
     * @param request absolute request spelling
     * @return complete XINI input
     */
    @NotNull
    private static String include(@NotNull final String request) {
        return "#xini 1\n#include '" + request + "'\n";
    }

    /**
     * Returns diagnostic codes in emission order.
     *
     * @param scenario completed load
     * @return code identifiers
     */
    @NotNull
    private static List<String> codes(@NotNull final Scenario scenario) {
        return scenario.diagnostics().stream().map(diagnostic -> diagnostic.code().id()).toList();
    }

    /**
     * Selects one diagnostic by code and maps it to path-independent facts.
     *
     * @param scenario completed load
     * @param code expected code
     * @return the only matching diagnostic fact
     */
    @NotNull
    private static DiagnosticFact onlyFact(@NotNull final Scenario scenario, @NotNull final String code) {
        final Diagnostic diagnostic = onlyDiagnostic(scenario, code);
        final Span span = Objects.requireNonNull(diagnostic.anchorSpan(), "diagnostic anchor");
        final SourceUnit unit = scenario.graph().sources().unit(span.unit());
        final String sourceName = unit.text().name();
        final int slash = Math.max(sourceName.lastIndexOf('/'), sourceName.lastIndexOf('\\'));
        final String file = slash < 0 ? sourceName : sourceName.substring(slash + 1);
        return new DiagnosticFact(file, unit.text().lines().lineOf(span.start()) + 1,
                unit.text().lines().column(span.start(), ColumnUnit.CODE_POINT) + 1,
                diagnostic.message().toPlainString());
    }

    /**
     * Selects exactly one diagnostic with the requested code.
     *
     * @param scenario completed load
     * @param code expected code
     * @return matching diagnostic
     */
    @NotNull
    private static Diagnostic onlyDiagnostic(@NotNull final Scenario scenario, @NotNull final String code) {
        return scenario.diagnostics().stream()
                .filter(item -> item.code().id().equals(code))
                .reduce((first, second) -> {
                    throw new AssertionError("more than one " + code + " diagnostic");
                })
                .orElseThrow(() -> new AssertionError("missing diagnostic " + code));
    }

    /**
     * Holds completed values for one file-system scenario.
     *
     * @param graph source graph
     * @param diagnostics accumulated diagnostics
     * @param snapshot resolved values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Scenario(@NotNull XiniSourceGraph graph,
                            @NotNull List<Diagnostic> diagnostics,
                            @NotNull XiniResolvedSnapshot snapshot) {
    }

    /**
     * Holds location and message facts that intentionally omit absolute paths.
     *
     * @param file final file name
     * @param line one-based line
     * @param column one-based code-point column
     * @param message plain diagnostic message
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DiagnosticFact(@NotNull String file, int line, int column, @NotNull String message) {
    }
}
