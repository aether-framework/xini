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

package de.splatgames.aether.xini.model.internal.include;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.resource.SymlinkPolicy;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the report for include paths that a resolver accepts only because it ignores case.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeCaseMismatchTest {

    /**
     * Marker shared by XINI fixtures.
     */
    private static final String MARKER = "#xini 1\n";

    /**
     * Parent of the fixtures on the real file system.
     */
    @TempDir
    @NotNull
    private Path temporary;

    @Test
    @DisplayName("a miscased include is reported once at its path and still loads")
    void reportsOnceAndLoads() {
        final Scenario scenario = load(Map.of(
                "input.xini", MARKER + "#include 'Base.xini'\nroot = 1\n",
                "base.xini", MARKER + "base = 1\n"));
        final Diagnostic report = scenario.diagnostics().getFirst();

        assertAll(
                () -> assertThat(scenario.codes()).containsExactly("XINI1413"),
                () -> assertThat(report.severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(report.message().toPlainString()).isEqualTo(
                        "include path differs from the file name only by case: \"Base.xini\" names \"base.xini\""),
                () -> assertThat(report.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("write the path as the file is named: `base.xini`"),
                () -> assertThat(report.anchorSpan().start()).isEqualTo(17),
                () -> assertThat(report.anchorSpan().end()).isEqualTo(28),
                () -> assertThat(scenario.documents()).containsExactly("mem:/base.xini", "mem:/input.xini"));
    }

    @Test
    @DisplayName("an optional include and a directory name are reported in the same way")
    void optionalAndDirectory() {
        final Scenario scenario = load(Map.of(
                "input.xini", MARKER + "#include? 'Conf/base.xini'\n",
                "conf/base.xini", MARKER + "base = 1\n"));

        assertAll(
                () -> assertThat(scenario.codes()).containsExactly("XINI1413"),
                () -> assertThat(scenario.diagnostics().getFirst().message().toPlainString()).endsWith(
                        ": \"Conf/base.xini\" names \"conf/base.xini\""),
                () -> assertThat(scenario.documents()).containsExactly("mem:/conf/base.xini", "mem:/input.xini"));
    }

    @Test
    @DisplayName("two spellings name one document and one module")
    void twoSpellingsOneDocument() {
        final Scenario scenario = load(Map.of(
                "input.xini", MARKER + "#module app.main\n#include 'base.xini'\n#include 'BASE.xini'\n",
                "base.xini", MARKER + "#module app.base\nbase = 1\n"));

        assertAll(
                () -> assertThat(scenario.codes()).containsExactly("XINI1413", "XINI1411"),
                () -> assertThat(scenario.documents()).containsExactly("mem:/base.xini", "mem:/input.xini"),
                () -> assertThat(scenario.graph().edges()).extracting(IncludeEdgeInfo::outcome)
                        .containsExactly(IncludeEdgeInfo.Outcome.ENTERED, IncludeEdgeInfo.Outcome.CACHED));
    }

    @Test
    @DisplayName("every miscased include line gets one report")
    void oneReportPerLine() {
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("input.xini", MARKER + "#include 'a.xini'\n#include 'b.xini'\n");
        files.put("a.xini", MARKER + "#include 'Leaf.xini'\n");
        files.put("b.xini", MARKER + "#include 'LEAF.xini'\n");
        files.put("leaf.xini", MARKER + "leaf = 1\n");
        final Scenario scenario = load(files);

        assertAll(
                () -> assertThat(scenario.codes()).containsExactly("XINI1413", "XINI1413"),
                () -> assertThat(scenario.diagnostics()).extracting(report -> report.message().toPlainString())
                        .containsExactly(
                                "include path differs from the file name only by case: "
                                        + "\"Leaf.xini\" names \"leaf.xini\"",
                                "include path differs from the file name only by case: "
                                        + "\"LEAF.xini\" names \"leaf.xini\""),
                () -> assertThat(scenario.documents()).hasSize(4));
    }

    @Test
    @DisplayName("a miscased line in a file that is included twice is reported once")
    void sharedFileReportsOnce() {
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("input.xini", MARKER + "#include 'a.xini'\n#include 'b.xini'\n");
        files.put("a.xini", MARKER + "#include 'shared.xini'\n");
        files.put("b.xini", MARKER + "#include 'shared.xini'\n");
        files.put("shared.xini", MARKER + "#include 'Leaf.xini'\n");
        files.put("leaf.xini", MARKER + "leaf = 1\n");

        assertThat(load(files).codes()).containsExactly("XINI1413");
    }

    @Test
    @DisplayName("a cycle keeps its own report and the mismatch follows it")
    void cycleCarriesBoth() {
        final Scenario scenario = load(Map.of("input.xini", MARKER + "#include 'INPUT.xini'\n"));

        assertThat(scenario.codes()).containsExactly("XINI1406", "XINI1413");
    }

    @Test
    @DisplayName("a file that cannot be read keeps its own report and the mismatch follows it")
    void unreadableCarriesBoth() {
        final Scenario scenario = load(Map.of(
                "input.xini", MARKER + "#include 'Broken.xini'\n",
                "broken.xini", MARKER), "input.xini", DiagnosticPolicy.DEFAULT);

        assertThat(scenario.codes()).containsExactly("XINI1405", "XINI1413");
    }

    @Test
    @DisplayName("a file that does not exist has no name to compare")
    void missingFile() {
        assertThat(load(Map.of("input.xini", MARKER + "#include 'Gone.xini'\n")).codes())
                .containsExactly("XINI1403");
    }

    @Test
    @DisplayName("the request for the root file is not an include path")
    void rootRequestIsNotJudged() {
        final Scenario scenario = load(Map.of("input.xini", MARKER + "root = 1\n"), "INPUT.xini",
                DiagnosticPolicy.DEFAULT);

        assertAll(
                () -> assertThat(scenario.codes()).isEmpty(),
                () -> assertThat(scenario.documents()).containsExactly("mem:/input.xini"));
    }

    @Test
    @DisplayName("a path grant gets no report")
    void grantPathIsNotJudged() {
        final Scenario scenario = load(Map.of(
                "input.xini", MARKER + "#scripts allow\n#include 'base.xini'\n",
                "base.xini", MARKER + "#scripts allow\nopen('Input.xini') base = 1\n"));

        assertThat(scenario.codes()).doesNotContain("XINI1413");
    }

    @Test
    @DisplayName("a lint policy lowers the report to a warning and keeps the included keys")
    void policyLowersReport() {
        final Scenario scenario = load(Map.of(
                        "input.xini", MARKER + "#include 'Base.xini'\nroot = 1\n",
                        "base.xini", MARKER + "base = 1\n"), "input.xini",
                DiagnosticPolicy.builder().level("include-case-mismatch", LintLevel.WARN).build());

        assertAll(
                () -> assertThat(scenario.codes()).containsExactly("XINI1413"),
                () -> assertThat(scenario.diagnostics().getFirst().severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(scenario.keys()).containsExactly("root", "base"));
    }

    @Test
    @DisplayName("exact and miscased includes cost the same resolver calls")
    void costsNoResolverCall() {
        final Scenario exact = load(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\n", "base.xini", MARKER + "base = 1\n"));
        final Scenario miscased = load(Map.of(
                "input.xini", MARKER + "#include 'Base.xini'\n", "base.xini", MARKER + "base = 1\n"));

        assertAll(
                () -> assertThat(exact.calls()).containsExactly(
                        "resolve input.xini", "load mem:/input.xini", "resolve base.xini", "load mem:/base.xini"),
                () -> assertThat(miscased.calls()).containsExactly(
                        "resolve input.xini", "load mem:/input.xini", "resolve Base.xini", "load mem:/base.xini"));
    }

    @Test
    @DisplayName("a long path is bounded in the message and in the help")
    void boundsLongPaths() {
        final String stored = "a".repeat(200) + "/" + "b".repeat(200) + "/" + "c".repeat(200) + ".xini";
        final Scenario scenario = load(Map.of(
                "input.xini", MARKER + "#include 'A" + stored.substring(1) + "'\n",
                stored, MARKER + "base = 1\n"));
        final Diagnostic report = scenario.diagnostics().getFirst();

        assertAll(
                () -> assertThat(scenario.codes()).containsExactly("XINI1413"),
                () -> assertThat(report.message().toPlainString()).hasSizeLessThan(700)
                        .contains("\"Aaaa").contains("\"aaaa").doesNotContain("cccc"),
                () -> assertThat(report.notes().getFirst().message().toPlainString()).doesNotContain("cccc"));
    }

    @Test
    @DisplayName("a correct include through a directory link is not reported")
    void exactNameOfDirectoryLink() throws IOException {
        final Path root = this.linkedDirectory();
        write(root.resolve("app.xini"), "#include 'config/db.xini'\nroot = 1\n");

        final Scenario scenario = loadFiles(root, "app.xini", Map.of());

        assertAll(
                () -> assertThat(scenario.codes()).isEmpty(),
                () -> assertThat(scenario.documents()).containsExactly(
                        identity(root.resolve("releases/Config/db.xini")), identity(root.resolve("app.xini"))));
    }

    @Test
    @DisplayName("a correct absolute include through a directory link is not reported as miscased")
    void exactAbsoluteNameOfDirectoryLink() throws IOException {
        final Path root = this.linkedDirectory();
        // the link has the depth of its target and differs by case only, which a directory that ignores case refuses
        Assumptions.assumeFalse(Files.exists(root.resolve("releases/CONFIG")), "the directory ignores case");
        link(root.resolve("releases/config"), Path.of("Config"));
        write(root.resolve("app.xini"), "#include '" + root.resolve("releases/config/db.xini") + "'\n");

        assertThat(loadFiles(root, "app.xini", Map.of()).codes()).containsExactly("XINI1415");
    }

    @Test
    @DisplayName("a correct include of a file link is not reported")
    void exactNameOfFileLink() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("filelink")).toRealPath();
        write(root.resolve("store/db.xini"), "db = 1\n");
        link(root.resolve("conf/Db.xini"), Path.of("../store/db.xini"));
        write(root.resolve("conf/app.xini"), "#include 'Db.xini'\n");

        assertThat(loadFiles(root, "conf/app.xini", Map.of()).codes()).isEmpty();
    }

    @Test
    @DisplayName("a miscased include beside and through a link is reported with the name of the link")
    void miscasedNameBesideLink() throws IOException {
        final Path root = this.linkedDirectory();
        write(root.resolve("releases/Config/other.xini"), "other = 1\n");
        write(root.resolve("app.xini"), "#include 'releases/CONFIG/other.xini'\n#include 'CONFIG/db.xini'\n");

        final Scenario scenario = loadFiles(root, "app.xini", Map.of(
                "releases/CONFIG/other.xini", "releases/Config/other.xini", "CONFIG/db.xini", "config/db.xini"));

        assertAll(
                () -> assertThat(scenario.codes()).containsExactly("XINI1413", "XINI1413"),
                () -> assertThat(scenario.diagnostics()).extracting(report -> report.message().toPlainString())
                        .containsExactly(
                                "include path differs from the file name only by case: "
                                        + "\"releases/CONFIG/other.xini\" names \"releases/Config/other.xini\"",
                                "include path differs from the file name only by case: "
                                        + "\"CONFIG/db.xini\" names \"config/db.xini\""));
    }

    @Test
    @DisplayName("an include whose directory entries do not lead to the found file is not reported")
    void unprovenMismatchIsSilent() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("unproven")).toRealPath();
        write(root.resolve("store/db.xini"), "db = 1\n");
        write(root.resolve("conf/DB.xini"), "db = 2\n");
        write(root.resolve("conf/app.xini"), "#include 'Db.xini'\n#include 'Store/db.xini'\n");

        assertThat(loadFiles(root, "conf/app.xini", Map.of(
                "Db.xini", "../store/db.xini", "Store/db.xini", "../store/db.xini")).codes())
                .doesNotContain("XINI1413");
    }

    @Test
    @DisplayName("the scan checks cancellation every 1,024 includes")
    void scanChecksCancellation() {
        final XiniSourceGraph graph = load(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\n", "base.xini", MARKER + "base = 1\n")).graph();
        final List<Integer> indexes = Collections.nCopies(2_049, 0);
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation counting = () -> {
            polls.incrementAndGet();
            return false;
        };
        final AtomicInteger remaining = new AtomicInteger(1);

        assertAll(
                () -> assertThat(GraphReports.caseMismatches(graph, indexes, counting)).isEmpty(),
                () -> assertThat(polls).hasValue(3),
                () -> assertThatThrownBy(() -> GraphReports.caseMismatches(graph, indexes,
                        () -> remaining.getAndDecrement() <= 0)).isInstanceOf(CancelledException.class));
    }

    @Test
    @DisplayName("null arguments of the scan are rejected by name")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNulls() {
        final XiniSourceGraph graph = load(Map.of("input.xini", MARKER)).graph();

        assertAll(
                () -> assertThatThrownBy(() -> GraphReports.caseMismatches(null, List.of(), Cancellation.NONE))
                        .isInstanceOf(NullPointerException.class).hasMessage("graph"),
                () -> assertThatThrownBy(() -> GraphReports.caseMismatches(graph, null, Cancellation.NONE))
                        .isInstanceOf(NullPointerException.class).hasMessage("edgeIndexes"),
                () -> assertThatThrownBy(() -> GraphReports.caseMismatches(graph, List.of(), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("cancellation"));
    }

    /**
     * Loads {@code input.xini} through a resolver that ignores case, with default lint levels.
     *
     * @param files stored names and texts
     * @return completed load
     */
    @NotNull
    private static Scenario load(@NotNull final Map<String, String> files) {
        return load(files, "input.xini", DiagnosticPolicy.DEFAULT);
    }

    /**
     * Loads one root through a resolver that ignores case.
     *
     * @param files stored names and texts
     * @param rootRequest request for the root file
     * @param policy diagnostic policy
     * @return completed load
     */
    @NotNull
    private static Scenario load(@NotNull final Map<String, String> files, @NotNull final String rootRequest,
                                 @NotNull final DiagnosticPolicy policy) {
        final CaseFoldingResolver resolver = new CaseFoldingResolver(files);
        return load(resolver, resolver.calls, rootRequest, policy);
    }

    /**
     * Loads one root through the file resolver, which follows links below the granted root.
     *
     * @param root granted real directory
     * @param name root file below the directory
     * @param accepted requests accepted in another spelling, with the request that finds the file
     * @return completed load
     */
    @NotNull
    private static Scenario loadFiles(@NotNull final Path root, @NotNull final String name,
                                      @NotNull final Map<String, String> accepted) {
        final ResourceResolver files = XiniResolvers.fileSystem(ResourcePolicy.builder().allowRoot(root)
                .symlinks(SymlinkPolicy.FOLLOW_WITHIN_ROOTS)
                .loader(XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING)).build());
        final ResourceResolver resolver = accepted.isEmpty() ? files : new AcceptingResolver(files, accepted);
        return load(resolver, List.of(), root.resolve(name).toString(), DiagnosticPolicy.DEFAULT);
    }

    /**
     * Creates {@code config} as a link to {@code releases/Config} with one file.
     *
     * @return the real directory that holds the link
     * @throws IOException if a fixture cannot be created
     */
    @NotNull
    private Path linkedDirectory() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("linked")).toRealPath();
        write(root.resolve("releases/Config/db.xini"), "db = 1\n");
        link(root.resolve("config"), Path.of("releases/Config"));
        return root;
    }

    /**
     * Creates a symbolic link, or skips the test where the system refuses links.
     *
     * @param link link to create
     * @param target target text of the link
     * @throws IOException if the parent directory cannot be created
     */
    private static void link(@NotNull final Path link, @NotNull final Path target) throws IOException {
        Files.createDirectories(link.getParent());
        try {
            Files.createSymbolicLink(link, target);
        } catch (final IOException | UnsupportedOperationException refused) {
            Assumptions.abort("symbolic links cannot be created: " + refused);
        }
    }

    /**
     * Writes one marked fixture with its parent directories.
     *
     * @param path file to write
     * @param text text behind the marker
     * @throws IOException if writing fails
     */
    private static void write(@NotNull final Path path, @NotNull final String text) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, MARKER + text, StandardCharsets.UTF_8);
    }

    /**
     * Returns the canonical identity of a stored file.
     *
     * @param path path without links
     * @return canonical identity
     */
    @NotNull
    private static String identity(@NotNull final Path path) {
        return ResourceId.file(path).canonical();
    }

    /**
     * Loads one root through any resolver.
     *
     * @param resolver resolver under test
     * @param calls calls the resolver records
     * @param rootRequest request for the root file
     * @param policy diagnostic policy
     * @return completed load
     */
    @NotNull
    private static Scenario load(@NotNull final ResourceResolver resolver, @NotNull final List<String> calls,
                                 @NotNull final String rootRequest, @NotNull final DiagnosticPolicy policy) {
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(rootRequest, null);
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .diagnosticPolicy(policy)
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        evaluator.get(XiniModelQueries.MODEL_CHECK, key);
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        return new Scenario(graph,
                evaluator.accumulated(XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS),
                snapshot.entries().stream().map(entry -> entry.path().toString()).toList(),
                List.copyOf(calls));
    }

    /**
     * Holds the observable results of one load.
     *
     * @param graph completed source graph
     * @param diagnostics reports in emission order
     * @param keys paths of the resolved entries
     * @param calls resolver calls in call order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Scenario(@NotNull XiniSourceGraph graph, @NotNull List<Diagnostic> diagnostics,
                            @NotNull List<String> keys, @NotNull List<String> calls) {

        /**
         * Returns the code identifiers in emission order.
         *
         * @return code identifiers
         */
        @NotNull
        private List<String> codes() {
            return this.diagnostics.stream().map(diagnostic -> diagnostic.code().id()).toList();
        }

        /**
         * Returns the identities of the loaded documents in load order.
         *
         * @return canonical identities
         */
        @NotNull
        private List<String> documents() {
            return this.graph.documents().stream().map(document -> document.image().resource().canonical()).toList();
        }
    }

    /**
     * Accepts chosen requests in another spelling on top of a real file resolver.
     *
     * @param files resolver that answers
     * @param accepted accepted requests with the request that finds the file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record AcceptingResolver(@NotNull ResourceResolver files, @NotNull Map<String, String> accepted)
            implements ResourceResolver {

        /**
         * Resolves the request in its accepted spelling.
         *
         * @param request requested name
         * @param base base identity, or {@code null}
         * @return answer of the file resolver
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            return this.files.resolve(this.accepted.getOrDefault(request, request), base);
        }

        /**
         * Loads a file.
         *
         * @param resource identity of the file
         * @param cancellation cooperative cancellation
         * @return answer of the file resolver
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            return this.files.load(resource, cancellation);
        }
    }

    /**
     * Behaves like a file system that ignores case and reports the stored spelling.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CaseFoldingResolver implements ResourceResolver {

        /**
         * Stored names in insertion order.
         */
        @NotNull
        private final List<String> names;

        /**
         * Exact resolver that holds the content.
         */
        @NotNull
        private final ResourceResolver memory;

        /**
         * Calls in call order.
         */
        @NotNull
        private final List<String> calls = new ArrayList<>();

        /**
         * Creates a resolver over stored texts.
         *
         * @param files stored names and texts
         */
        private CaseFoldingResolver(@NotNull final Map<String, String> files) {
            final Map<String, byte[]> bytes = new LinkedHashMap<>();
            for (final Map.Entry<String, String> entry : files.entrySet()) {
                bytes.put(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8));
            }
            final SourceLoader decoder = XiniResolvers.decoder(
                    StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
            this.names = List.copyOf(files.keySet());
            this.memory = XiniResolvers.memory(bytes, decoder);
        }

        /**
         * Records the call and finds a name in any case.
         *
         * @param request requested name
         * @param base base identity, or {@code null}
         * @return lookup with the stored name
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            this.calls.add("resolve " + request);
            final ResourceLookup exact = this.memory.resolve(request, base);
            if (exact instanceof ResourceLookup.NotFound(final List<String> tried) && !tried.isEmpty()) {
                final String wanted = tried.getFirst().substring("mem:/".length());
                for (final String name : this.names) {
                    if (name.equalsIgnoreCase(wanted)) {
                        return this.memory.resolve(name, null);
                    }
                }
            }
            return exact;
        }

        /**
         * Records the call and loads the stored file.
         *
         * @param resource stored identity
         * @param cancellation cooperative cancellation
         * @return loaded file, or a failure for {@code broken.xini}
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            this.calls.add("load " + resource.canonical());
            if (resource.canonical().endsWith("/broken.xini")) {
                return new LoadResult.Failed(new LoadProblem(
                        resource.canonical(), LoadProblem.Kind.IO, -1, "device failure"), null);
            }
            return this.memory.load(resource, cancellation);
        }
    }
}
