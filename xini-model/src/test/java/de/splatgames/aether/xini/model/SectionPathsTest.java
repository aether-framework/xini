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
package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies hierarchical section and path behavior through the model query graph.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionPathsTest {

    @Test
    @DisplayName("equivalent dotted spellings produce the same one path namespace")
    void equivalentSpellingsYieldEqualModels() {
        final XiniResolvedSnapshot header = snapshot("[server.http]\nport = 8080\n");
        final XiniResolvedSnapshot key = snapshot("[server]\nhttp.port = 8080\n");
        final XiniResolvedSnapshot root = snapshot("server.http.port = 8080\n");

        assertAll(
                () -> assertThat(header.paths()).containsExactly(XiniPath.of("server", "http", "port")),
                () -> assertThat(key.paths()).isEqualTo(header.paths()),
                () -> assertThat(root.paths()).isEqualTo(header.paths()),
                () -> assertThat(header.childSections(XiniPath.root()))
                        .containsExactly(XiniPath.of("server")),
                () -> assertThat(header.childSections(XiniPath.of("server")))
                        .containsExactly(XiniPath.of("server", "http")));
    }

    @Test
    @DisplayName("headers and keys create implicit parents but a value is not its own section")
    void sectionExistence() {
        final XiniResolvedSnapshot header = snapshot("[a.b.c]\n");
        final XiniResolvedSnapshot key = snapshot("a.b.c = 1\n");

        assertAll(
                () -> assertThat(header.hasSection(XiniPath.root())).isTrue(),
                () -> assertThat(header.hasSection(XiniPath.of("a"))).isTrue(),
                () -> assertThat(header.hasSection(XiniPath.of("a", "b"))).isTrue(),
                () -> assertThat(header.hasSection(XiniPath.of("a", "b", "c"))).isTrue(),
                () -> assertThat(key.hasSection(XiniPath.of("a"))).isTrue(),
                () -> assertThat(key.hasSection(XiniPath.of("a", "b"))).isTrue(),
                () -> assertThat(key.hasSection(XiniPath.of("a", "b", "c"))).isFalse());
    }

    @Test
    @DisplayName("free header order keeps children in first-appearance order")
    void freeOrderAndAppearanceOrder() {
        final XiniResolvedSnapshot snapshot = snapshot("[b]\nx = 1\n[a.b]\ny = 2\n[a]\nz = 3\n");

        assertAll(
                () -> assertThat(snapshot.childSections(XiniPath.root()))
                        .containsExactly(XiniPath.of("b"), XiniPath.of("a")),
                () -> assertThat(snapshot.childSections(XiniPath.of("a")))
                        .containsExactly(XiniPath.of("a", "b")),
                () -> assertThat(snapshot.sectionDeclarations()).extracting(declaration -> declaration.path())
                        .containsExactly(XiniPath.of("b"), XiniPath.of("a", "b"), XiniPath.of("a")));
    }

    @Test
    @DisplayName("duplicates through quoted and section spellings report the same path")
    void duplicatesThroughSpellings() {
        final ModelLoads.Load load = ModelLoads.load("app.xini",
                "[s]\na.b = 1\n[s.a]\nb = 2\n\"x\" = 1\nx = 2\n");
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1201"),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1201"))
                        .hasSize(2));
    }

    @Test
    @DisplayName("entries below an unusable XINI section header define nothing")
    void unusableSectionSkipsItsEntries() {
        final XiniResolvedSnapshot xini = snapshot("[a..b]\nx = 1\n[ok]\ny = 2\n");

        assertThat(xini.paths()).containsExactly(XiniPath.of("ok", "y"));
    }

    @Test
    @DisplayName("recovered key remainders do not create phantom declarations")
    void rejectedKeyRemaindersDefineNothing() {
        final XiniResolvedSnapshot snapshot = snapshot(
                "a/b = 1\nhosts += 1\nindent size = 2\na = 2\n");

        assertThat(snapshot.paths()).containsExactly(XiniPath.of("a"));
    }

    @Test
    @DisplayName("normalization controls identity while preserving its lint site")
    void nfcIdentity() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "é = 1\né = 2\n");
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(snapshot.paths()).containsExactly(XiniPath.of("é")),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1206", "XINI1201"));
    }

    @Test
    @DisplayName("path diagnostics preserve messages, witnesses, arguments and source spans")
    void pathDiagnosticsCarryTheirWitnessesAndSpans() {
        final ModelLoads.Load reopened = ModelLoads.load("app.xini", "[a.b]\n[a . b]\n[\"a\".'b']\n");
        final ModelLoads.Load valueAndHeader = loadWithPolicy("app.xini", "a = 1\n[a]\n",
                DiagnosticPolicy.builder().level("value-and-section", LintLevel.WARN).build());
        final ModelLoads.Load valueAndDescendant = loadWithPolicy("app.xini", "level = INFO\nlevel.sql = DEBUG\n",
                DiagnosticPolicy.builder().level("value-and-section", LintLevel.WARN).build());
        final ModelLoads.Load confusable = ModelLoads.load("app.xini", "Port = 1\nport = 2\n");
        final ModelLoads.Load normalized = ModelLoads.load("app.xini", "é = 1\n");
        final ModelLoads.Load escape = ModelLoads.load("app.xini", "\"k\\q\" = 1\n");
        final Diagnostic reopenedDiagnostic = diagnostics(reopened).stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI1203")).findFirst().orElseThrow();
        final Diagnostic headerDiagnostic = diagnostics(valueAndHeader).get(1);
        final Diagnostic descendantDiagnostic = diagnostics(valueAndDescendant).get(1);
        final Diagnostic confusableDiagnostic = diagnostics(confusable).get(1);
        final Diagnostic normalizedDiagnostic = diagnostics(normalized).get(1);
        final Diagnostic escapeDiagnostic = diagnostics(escape).get(1);

        assertAll(
                () -> assertThat(diagnostics(reopened)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0005", "XINI1203", "XINI1203"),
                () -> assertThat(diagnostics(valueAndHeader)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0005", "XINI1204"),
                () -> assertThat(diagnostics(valueAndDescendant)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0005", "XINI1204"),
                () -> assertThat(diagnostics(confusable)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0005", "XINI1205"),
                () -> assertThat(diagnostics(normalized)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0005", "XINI1206"),
                () -> assertThat(diagnostics(escape)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0005", "XINI1001"),
                () -> assertThat(reopenedDiagnostic.message().toPlainString()).isEqualTo("section `a.b` is reopened"),
                () -> assertThat(reopenedDiagnostic.labels()).hasSize(2),
                () -> assertThat(reopenedDiagnostic.labels().getFirst().span().range().start()).isEqualTo(7),
                () -> assertThat(reopenedDiagnostic.labels().getFirst().span().range().end()).isEqualTo(12),
                () -> assertThat(reopenedDiagnostic.labels().get(1).span().range().start()).isEqualTo(1),
                () -> assertThat(reopenedDiagnostic.labels().get(1).message().toPlainString())
                        .isEqualTo("first opened here"),
                () -> assertThat(headerDiagnostic.message().toPlainString()).isEqualTo("`a` is a value and a section"),
                () -> assertThat(headerDiagnostic.labels().getFirst().span().range().start()).isZero(),
                () -> assertThat(headerDiagnostic.labels().get(1).span().range().start()).isEqualTo(7),
                () -> assertThat(headerDiagnostic.labels().get(1).message().toPlainString())
                        .isEqualTo("the section is opened here"),
                () -> assertThat(descendantDiagnostic.labels().get(1).span().range().start()).isEqualTo(13),
                () -> assertThat(descendantDiagnostic.labels().get(1).message().toPlainString())
                        .isEqualTo("a key below it is defined here"),
                () -> assertThat(confusableDiagnostic.message().toPlainString())
                        .isEqualTo("keys `Port` and `port` differ only by case or separators"),
                () -> assertThat(confusableDiagnostic.labels().getFirst().span().range().start()).isEqualTo(9),
                () -> assertThat(confusableDiagnostic.labels().get(1).message().toPlainString())
                        .isEqualTo("the other spelling"),
                () -> assertThat(normalizedDiagnostic.message().toPlainString())
                        .isEqualTo("name `é` is not in Unicode normal form NFC"),
                () -> assertThat(normalizedDiagnostic.labels().getFirst().span().range().end()).isEqualTo(2),
                () -> assertThat(escapeDiagnostic.message().toPlainString()).isEqualTo("unknown escape sequence"),
                () -> assertThat(escapeDiagnostic.labels().getFirst().span().range().start()).isEqualTo(2),
                () -> assertThat(escapeDiagnostic.labels().getFirst().span().range().end()).isEqualTo(4));
    }

    @Test
    @DisplayName("confusable keys are scoped to their immediate parent path")
    void confusableKeysUseTheirParentPath() {
        final ModelLoads.Load separateParents = ModelLoads.load("app.xini", "a.Port = 1\nb.port = 2\n");
        final ModelLoads.Load sameParent = ModelLoads.load("app.xini", "s.port = 2\n[s]\nPort = 1\n");
        final ModelLoads.Load spellings = ModelLoads.load("app.xini", "Port = 1\nport = 2\nPORT = 3\n");

        assertAll(
                () -> assertThat(diagnostics(separateParents)).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1205"),
                () -> assertThat(diagnostics(sameParent)).filteredOn(
                        diagnostic -> diagnostic.code().id().equals("XINI1205")).hasSize(1),
                () -> assertThat(diagnostics(spellings)).filteredOn(
                        diagnostic -> diagnostic.code().id().equals("XINI1205")).hasSize(2),
                () -> assertThat(diagnostics(spellings)).filteredOn(
                        diagnostic -> diagnostic.code().id().equals("XINI1205"))
                        .extracting(diagnostic -> diagnostic.labels().get(1).span().range().start())
                        .containsExactly(0, 0));
    }

    @Test
    @DisplayName("path lint levels follow the host diagnostic policy")
    void lintLevelsFollowThePolicy() {
        final String text = "[s]\n[s]\nlevel = INFO\nlevel.sql = DEBUG\n";
        final ModelLoads.Load defaults = loadWithPolicy("app.xini", text, DiagnosticPolicy.DEFAULT);
        final DiagnosticPolicy configuredPolicy = DiagnosticPolicy.builder()
                .level("value-and-section", LintLevel.WARN)
                .level("section-reopened", LintLevel.ALLOW)
                .build();
        final ModelLoads.Load configured = loadWithPolicy("app.xini", text, configuredPolicy);
        final DiagnosticPolicy deniedPolicy = DiagnosticPolicy.builder()
                .level("section-reopened", LintLevel.DENY)
                .build();
        final ModelLoads.Load denied = loadWithPolicy("app.xini", "[s]\n[s]\n", deniedPolicy);

        final var defaultDiagnostics = diagnostics(defaults);
        final var configuredDiagnostics = diagnostics(configured);
        final var deniedDiagnostics = diagnostics(denied);
        assertAll(
                () -> assertThat(defaultDiagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1203").doesNotContain("XINI1204"),
                () -> assertThat(configuredDiagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1204").doesNotContain("XINI1203"),
                () -> assertThat(deniedDiagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1203"))
                        .extracting(diagnostic -> diagnostic.severity()).containsExactly(Severity.ERROR));
    }

    @Test
    @DisplayName("INI path lints require an explicit host level")
    void iniLevelLintNeedsAnExplicitLevel() {
        final String text = "[s]\nx = 1\n[s]\ny = 2\n";
        final ModelLoads.Load defaults = loadWithPolicy("app.ini", text, DiagnosticPolicy.DEFAULT);
        final DiagnosticPolicy explicitPolicy = DiagnosticPolicy.builder()
                .level("section-reopened", LintLevel.WARN).build();
        final ModelLoads.Load explicit = loadWithPolicy("app.ini", text, explicitPolicy);

        assertAll(
                () -> assertThat(diagnostics(defaults)).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1203"),
                () -> assertThat(diagnostics(explicit)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1203"));
    }

    @Test
    @DisplayName("configured INI path lints cover headers, keys, and separator-derived sections")
    void iniLevelEmitsEachExplicitPathLint() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .level("section-reopened", LintLevel.WARN)
                .level("value-and-section", LintLevel.WARN)
                .level("confusable-keys", LintLevel.WARN)
                .level("non-nfc-name", LintLevel.WARN)
                .build();
        final ModelLoads.Load load = loadWithPolicy("app.ini", """
                a = 1
                [a.b]
                [s]
                [s]
                Port = 1
                port = 2
                é = 3
                """, policy, options -> options.withIniSectionSeparator('.'));

        assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                .contains("XINI1203", "XINI1204", "XINI1205", "XINI1206");
    }

    @Test
    @DisplayName("section declaration positions count CRLF and lone CR line endings")
    void sectionDeclarationPositionsHandleCrLfAndLoneCr() {
        final XiniResolvedSnapshot snapshot = snapshot("[a]\r\n\r[b]\r");

        assertAll(
                () -> assertThat(snapshot.sectionDeclarations()).extracting(declaration -> declaration.line())
                        .containsExactly(1, 3),
                () -> assertThat(snapshot.sectionDeclarations()).extracting(declaration -> declaration.column())
                        .containsExactly(2, 2));
    }

    @Test
    @DisplayName("INI level does not emit path lints without an explicit policy level")
    void iniLevelRaisesNoPathLint() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "level = INFO\n[level]\n[a]\n[a]\nPort = 1\n"
                + "port = 2\né = 3\n");

        assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                .doesNotContain("XINI1203", "XINI1204", "XINI1205", "XINI1206");
    }

    @Test
    @DisplayName("equal inputs produce structurally equal memoised entries and snapshots")
    void resultsAreStructurallyEqualAndMemoised() {
        final ModelLoads.Load first = ModelLoads.load("app.xini", "[a]\nk = 1\n");
        final ModelLoads.Load second = ModelLoads.load("app.xini", "[a]\nk = 1\n");
        final FileKey firstKey = new FileKey(first.key(), first.key().root());
        final FileEntries initial = first.evaluator().get(XiniModelQueries.FILE_ENTRIES, firstKey);
        final FileEntries repeated = first.evaluator().get(XiniModelQueries.FILE_ENTRIES, firstKey);
        final FileEntries other = second.evaluator().get(
                XiniModelQueries.FILE_ENTRIES, new FileKey(second.key(), second.key().root()));
        final XiniResolvedSnapshot firstSnapshot = first.evaluator().get(XiniModelQueries.SNAPSHOT, first.key());
        final XiniResolvedSnapshot secondSnapshot = second.evaluator().get(XiniModelQueries.SNAPSHOT, second.key());

        assertAll(
                () -> assertThat(repeated).isSameAs(initial),
                () -> assertThat(other).isEqualTo(initial),
                () -> assertThat(other.hashCode()).isEqualTo(initial.hashCode()),
                () -> assertThat(secondSnapshot).isEqualTo(firstSnapshot),
                () -> assertThat(secondSnapshot.hashCode()).isEqualTo(firstSnapshot.hashCode()));
    }

    @Test
    @DisplayName("a failed root has no root section or children")
    @SuppressWarnings("removal")
    void notLoadedHasNoSections() {
        final XiniResolvedSnapshot snapshot = new XiniResolvedSnapshot(
                LoadKey.of(de.splatgames.aether.nodes.source.ResourceId.parse("mem:/missing.xini")),
                false, false, java.util.List.of(), java.util.List.of());

        assertAll(
                () -> assertThat(snapshot.hasSection(XiniPath.root())).isFalse(),
                () -> assertThat(snapshot.childSections(XiniPath.root())).isEmpty(),
                () -> assertThat(snapshot.sectionDeclarations()).isEmpty());
    }

    /**
     * Builds one model load under an explicit diagnostic policy.
     *
     * @param name source name
     * @param text source text
     * @param policy diagnostic policy
     * @return load fixture
     */
    @org.jetbrains.annotations.NotNull
    private static ModelLoads.Load loadWithPolicy(@org.jetbrains.annotations.NotNull final String name,
                                                  @org.jetbrains.annotations.NotNull final String text,
                                                  @org.jetbrains.annotations.NotNull final DiagnosticPolicy policy) {
        return loadWithPolicy(name, text, policy, UnaryOperator.identity());
    }

    /**
     * Builds one model load with an explicit diagnostic policy and option transformation.
     *
     * @param name source name
     * @param text source text
     * @param policy diagnostic policy
     * @param configure option transformation
     * @return load fixture
     */
    @org.jetbrains.annotations.NotNull
    private static ModelLoads.Load loadWithPolicy(@org.jetbrains.annotations.NotNull final String name,
                                                  @org.jetbrains.annotations.NotNull final String text,
                                                  @org.jetbrains.annotations.NotNull final DiagnosticPolicy policy,
                                                  @org.jetbrains.annotations.NotNull
                                                  final UnaryOperator<XiniLoadOptions> configure) {
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = XiniResolvers.memory(
                Map.of(name, text.getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(name, null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = configure.apply(XiniLoadOptions.of(resources));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .diagnosticPolicy(policy)
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        return new ModelLoads.Load(key, evaluator, options);
    }

    /**
     * Returns accumulated model diagnostics for one load.
     *
     * @param load load fixture
     * @return diagnostics in execution order
     */
    @org.jetbrains.annotations.NotNull
    private static java.util.List<Diagnostic> diagnostics(
            @org.jetbrains.annotations.NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }

    /**
     * Loads one XINI-level source to its snapshot.
     *
     * @param text complete source text
     * @return loaded snapshot
     */
    @org.jetbrains.annotations.NotNull
    private static XiniResolvedSnapshot snapshot(@org.jetbrains.annotations.NotNull final String text) {
        final ModelLoads.Load load = ModelLoads.load("app.xini", text);
        return load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
    }
}
