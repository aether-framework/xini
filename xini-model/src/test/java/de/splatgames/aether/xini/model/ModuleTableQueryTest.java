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
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies load-wide module-table queries, conflict reports and snapshot exposure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModuleTableQueryTest {

    @Test
    @DisplayName("source graph post-order determines module entry order")
    void preservesGraphPostOrder() {
        final ModelLoads.Load load = files(Map.of(
                "input.xini", "#xini 1\n#module app.main\n#include 'a.xini'\n#include 'b.ini'\n",
                "a.xini", "#xini 1\n#module app.a\na=1\n",
                "b.ini", "#module app.ignored\nb=1\n"));
        final ModuleTable table = table(load);
        assertAll(
                () -> assertThat(table.files()).extracting(entry -> entry.resource().canonical())
                        .containsExactly("mem:/a.xini", "mem:/b.ini", "mem:/input.xini"),
                () -> assertThat(table.named()).extracting(entry -> entry.name().text())
                        .containsExactly("app.a", "app.main"),
                () -> assertThat(table.unnamed()).extracting(ResourceId::canonical)
                        .containsExactly("mem:/b.ini"),
                () -> assertThat(table.conflicts()).isEmpty());
    }

    @Test
    @DisplayName("an exact duplicate emits a complete two-site diagnostic")
    void reportsExactDuplicateWithBothIncludeSites() {
        final Map<String, String> sources = new LinkedHashMap<>();
        sources.put("input.xini", """
                #xini 1
                #module app.main
                #include 'conf/base.xini'
                #include 'copy/base.xini'
                """);
        sources.put("conf/base.xini", "#xini 1\n#module app.base\n");
        sources.put("copy/base.xini", "#xini 1\n#module app.base\n");
        final ModelLoads.Load load = files(sources);
        final ModuleTable table = table(load);
        final List<Diagnostic> diagnostics = diagnostics(load);
        final Diagnostic duplicate = diagnostics.stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI1502"))
                .findFirst().orElseThrow();

        assertAll(
                () -> assertThat(table.files()).extracting(entry -> entry.resource().canonical())
                        .containsExactly("mem:/conf/base.xini", "mem:/copy/base.xini", "mem:/input.xini"),
                () -> assertThat(table.find(ModuleName.of("app.base"))).isNull(),
                () -> assertThat(table.isDuplicated(ModuleName.of("app.base"))).isTrue(),
                () -> assertThat(table.conflicts()).hasSize(1),
                () -> assertThat(duplicate.message().toPlainString())
                        .isEqualTo("two files are named `app.base`"),
                () -> assertThat(duplicate.labels()).hasSize(2),
                () -> assertThat(duplicate.labels().get(0).isPrimary()).isTrue(),
                () -> assertThat(duplicate.labels().get(0).span().range().start()).isEqualTo(16),
                () -> assertThat(duplicate.labels().get(0).span().range().end()).isEqualTo(24),
                () -> assertThat(duplicate.labels().get(0).message().toPlainString())
                        .isEqualTo("second file with this name"),
                () -> assertThat(duplicate.labels().get(1).message().toPlainString())
                        .isEqualTo("first file with this name"),
                () -> assertThat(duplicate.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly(
                                "mem:/copy/base.xini is included from here",
                                "mem:/conf/base.xini is included from here",
                                "a name must be unique in one load; remove one include or rename one file"),
                () -> assertThat(duplicate.notes()).extracting(note -> note.kind())
                        .containsExactly(NoteKind.NOTE, NoteKind.NOTE, NoteKind.HELP),
                () -> assertThat(duplicate.notes().get(0).labels().getFirst().span().range().start()).isEqualTo(60),
                () -> assertThat(duplicate.notes().get(1).labels().getFirst().span().range().start()).isEqualTo(34),
                () -> assertThat(snapshot(load).files()).extracting(XiniFile::module)
                        .containsExactly("app.main", "app.base", "app.base"));
    }

    @Test
    @DisplayName("case-only spellings remain resolvable and produce one conflict")
    void reportsCaseOnlyConflict() {
        final ModelLoads.Load load = files(Map.of(
                "input.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n",
                "a.xini", "#xini 1\n#module app.base\n",
                "b.xini", "#xini 1\n#module app.Base\n"));
        final ModuleTable table = table(load);
        final List<Diagnostic> diagnostics = diagnostics(load);
        assertAll(
                () -> assertThat(table.find(ModuleName.of("app.base"))).isEqualTo(ResourceId.parse("mem:/a.xini")),
                () -> assertThat(table.find(ModuleName.of("app.Base"))).isEqualTo(ResourceId.parse("mem:/b.xini")),
                () -> assertThat(table.conflicts()).extracting(conflict -> conflict.kind())
                        .containsExactly(ModuleTable.ConflictKind.CASE_ONLY),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1503"),
                () -> assertThat(diagnostics.stream().filter(
                        diagnostic -> diagnostic.code().id().equals("XINI1503")).findFirst().orElseThrow()
                        .message().toPlainString())
                        .isEqualTo("module names `app.Base` and `app.base` differ only by case"));
    }

    @Test
    @DisplayName("conflict diagnostics bound each module name to 63 units")
    void boundsConflictNamesInMessages() {
        final String duplicateName = "a".repeat(255);
        final ModelLoads.Load duplicateLoad = files(Map.of(
                "input.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n",
                "a.xini", "#xini 1\n#module " + duplicateName + "\n",
                "b.xini", "#xini 1\n#module " + duplicateName + "\n"));
        final String caseVariant = "A" + "a".repeat(254);
        final ModelLoads.Load caseLoad = files(Map.of(
                "input.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n",
                "a.xini", "#xini 1\n#module " + duplicateName + "\n",
                "b.xini", "#xini 1\n#module " + caseVariant + "\n"));

        final Diagnostic duplicate = diagnostics(duplicateLoad).stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI1502"))
                .findFirst().orElseThrow();
        final Diagnostic caseOnly = diagnostics(caseLoad).stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI1503"))
                .findFirst().orElseThrow();

        assertAll(
                () -> assertThat(duplicate.message().toPlainString()).isEqualTo(
                        "two files are named `aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa...`"),
                () -> assertThat(caseOnly.message().toPlainString()).isEqualTo("module names `A"
                        + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa...` and `"
                        + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa...` differ only by case"));
    }

    @Test
    @DisplayName("three equal claims produce one conflict per later file against the first")
    void reportsEveryLaterDuplicate() {
        final ModelLoads.Load load = files(Map.of(
                "input.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n#include 'c.xini'\n",
                "a.xini", "#xini 1\n#module m\n",
                "b.xini", "#xini 1\n#module m\n",
                "c.xini", "#xini 1\n#module m\n"));
        final ModuleTable table = table(load);
        final List<Diagnostic> duplicates = diagnostics(load).stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI1502"))
                .toList();
        assertAll(
                () -> assertThat(table.conflicts()).hasSize(2),
                () -> assertThat(table.conflicts()).extracting(
                        conflict -> conflict.first().resource().canonical())
                        .containsExactly("mem:/a.xini", "mem:/a.xini"),
                () -> assertThat(duplicates).hasSize(2));
    }

    @Test
    @DisplayName("root conflicts retain the root as later primary without an include note")
    void duplicateRootHasNoRootIncludeNote() {
        final ModelLoads.Load load = files(Map.of(
                "input.xini", "#xini 1\n#module app\n#include 'a.xini'\n",
                "a.xini", "#xini 1\n#module app\n"));
        final Diagnostic diagnostic = diagnostics(load).stream()
                .filter(candidate -> candidate.code().id().equals("XINI1502"))
                .findFirst().orElseThrow();
        assertAll(
                () -> assertThat(diagnostic.anchorSpan().unit())
                        .isEqualTo(table(load).files().get(1).nameSpan().unit()),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("mem:/a.xini is included from here",
                                "a name must be unique in one load; remove one include or rename one file"));
    }

    @Test
    @DisplayName("one shared named file in a diamond has one table entry")
    void diamondHasOneEntry() {
        final ModelLoads.Load load = files(Map.of(
                "input.xini", "#xini 1\n#include 'b.xini'\n#include 'c.xini'\n",
                "b.xini", "#xini 1\n#include 'd.xini'\n",
                "c.xini", "#xini 1\n#include 'd.xini'\n",
                "d.xini", "#xini 1\n#module shared.d\n"));
        final ModuleTable table = table(load);
        assertAll(
                () -> assertThat(table.named()).hasSize(1),
                () -> assertThat(table.find(ModuleName.of("shared.d")))
                        .isEqualTo(ResourceId.parse("mem:/d.xini")),
                () -> assertThat(table.conflicts()).isEmpty(),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1502", "XINI1503"));
    }

    @Test
    @DisplayName("unsupported and INI module-looking lines stay unnamed")
    void unsupportedAndIniIncludedFilesStayUnnamed() {
        final ModelLoads.Load load = files(Map.of(
                "input.xini", "#xini 1\n#module app.base\n#include 'old.ini'\n#include 'future.xini'\n",
                "old.ini", "#module app.base\nold=1\n",
                "future.xini", "#xini 2\n#module app.base\n"));
        final ModuleTable table = table(load);
        assertAll(
                () -> assertThat(table.named()).hasSize(1),
                () -> assertThat(table.unnamed()).hasSize(2),
                () -> assertThat(table.conflicts()).isEmpty());
    }

    @Test
    @DisplayName("identical content under different identities is still duplicated")
    void identicalContentUnderTwoIdentitiesConflicts() {
        final String base = "#xini 1\n#module app.base\n";
        final ModelLoads.Load load = files(Map.of(
                "input.xini", "#xini 1\n#include 'a.xini'\n#include 'copy.xini'\n",
                "a.xini", base,
                "copy.xini", base));
        assertThat(table(load).conflicts()).singleElement().satisfies(conflict ->
                assertThat(conflict.kind()).isEqualTo(ModuleTable.ConflictKind.DUPLICATE_NAME));
    }

    @Test
    @DisplayName("a failed root produces the shared empty table without module diagnostics")
    void failedRootHasEmptyTable() {
        final LoadKey key = LoadKey.of(ResourceId.parse("mem:/missing.xini"));
        final XiniLoadOptions options = XiniLoadOptions.of(XiniResolvers.snapshot(ResourceResolvers.denyAll()));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        final ModuleTable table = evaluator.get(XiniModelQueries.MODULE_TABLE, key);
        evaluator.get(XiniModelQueries.MODEL_CHECK, key);
        final List<Diagnostic> diagnostics = evaluator.accumulated(
                XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS);
        assertAll(
                () -> assertThat(table).isSameAs(ModuleTable.empty()),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1405"));
    }

    @Test
    @DisplayName("module table conflicts are reported once across query order and equal evaluations")
    void queryOrderIsMemoizedAndDeterministic() {
        final Map<String, String> sources = new LinkedHashMap<>();
        sources.put("input.xini", "#xini 1\n#module app.base\n#scripts allow\n#include 'a.xini'\n");
        sources.put("a.xini", "#xini 1\n#module app.base\n#scripts allow\n");
        final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.ALLOW)
                .withModule(ModuleName.of("app.base"), ScriptMode.TEXT);
        final ModelLoads.Load first = files(sources, options -> options.withScriptCeiling(ceiling));
        final ModuleTable before = table(first);
        snapshot(first);
        final ModuleTable after = table(first);
        final List<Diagnostic> firstDiagnostics = diagnostics(first);
        final ModelLoads.Load second = files(sources, options -> options.withScriptCeiling(ceiling));
        snapshot(second);
        final ModuleTable repeated = table(second);
        final List<Diagnostic> secondDiagnostics = diagnostics(second);
        assertAll(
                () -> assertThat(after).isSameAs(before),
                () -> assertThat(repeated).isEqualTo(before).hasSameHashCodeAs(before),
                () -> assertThat(firstDiagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1502"))
                        .hasSize(1),
                () -> assertThat(secondDiagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1502"))
                        .hasSize(1));
    }

    @Test
    @DisplayName("module grants require a unique claimant and can only lower directory authority")
    void moduleGrantUsesUniqueResolutionAndResourceCeiling() {
        final ScriptCeiling grant = ScriptCeiling.of(ScriptMode.ALLOW)
                .withModule(ModuleName.of("app.base"), ScriptMode.TEXT);
        final ModelLoads.Load unique = ModelLoads.load("input.xini",
                "#xini 1\n#module app.base\n#scripts allow\n", options -> options.withScriptCeiling(grant));
        final ModelLoads.Load duplicated = files(Map.of(
                "input.xini", "#xini 1\n#module app.base\n#scripts allow\n#include 'a.xini'\n",
                "a.xini", "#xini 1\n#module app.base\n#scripts allow\n"),
                options -> options.withScriptCeiling(grant));
        assertAll(
                () -> assertThat(snapshot(unique).files()).extracting(XiniFile::scriptMode)
                        .containsExactly(ScriptMode.TEXT),
                () -> assertThat(snapshot(duplicated).files()).extracting(XiniFile::scriptMode)
                        .containsExactly(ScriptMode.DENY, ScriptMode.DENY));
    }

    @Test
    @DisplayName("a case-variant claim keeps the directory script ceiling")
    void caseVariantModuleClaimKeepsDirectoryAnswer() {
        final ScriptCeiling ceiling = ScriptCeiling.silent()
                .withBelow(ResourceId.parse("mem:/conf/"), ScriptMode.ALLOW)
                .withModule(ModuleName.of("app.base"), ScriptMode.TEXT);
        final ModelLoads.Load load = ModelLoads.load("conf/app.xini",
                "#xini 1\n#module app.Base\n#scripts allow\n",
                options -> options.withScriptCeiling(ceiling));

        assertAll(
                () -> assertThat(table(load).find(ModuleName.of("app.Base")))
                        .isEqualTo(ResourceId.parse("mem:/conf/app.xini")),
                () -> assertThat(snapshot(load).files()).extracting(XiniFile::scriptMode)
                        .containsExactly(ScriptMode.ALLOW));
    }

    /**
     * Builds a multi-file default-options fixture rooted at {@code input.xini}.
     *
     * @param sources resource texts
     * @return load fixture
     */
    @NotNull
    private static ModelLoads.Load files(@NotNull final Map<String, String> sources) {
        return files(sources, options -> options);
    }

    /**
     * Builds a multi-file fixture with transformed options.
     *
     * @param sources resource texts
     * @param configure options transformation
     * @return load fixture
     */
    @NotNull
    private static ModelLoads.Load files(@NotNull final Map<String, String> sources,
                                         @NotNull final java.util.function.UnaryOperator<
                                                 de.splatgames.aether.xini.model.load.XiniLoadOptions> configure) {
        return ModelLoads.files(sources, "input.xini", configure);
    }

    /**
     * Demands the module table.
     *
     * @param load fixture
     * @return table result
     */
    @NotNull
    private static ModuleTable table(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.MODULE_TABLE, load.key());
    }

    /**
     * Demands the resolved snapshot.
     *
     * @param load fixture
     * @return snapshot result
     */
    @NotNull
    private static XiniResolvedSnapshot snapshot(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
    }

    /**
     * Demands full model checking and returns all accumulated diagnostics.
     *
     * @param load fixture
     * @return accumulated diagnostics
     */
    @NotNull
    private static List<Diagnostic> diagnostics(@NotNull final ModelLoads.Load load) {
        load.evaluator().get(XiniModelQueries.MODEL_CHECK, load.key());
        return load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }
}
