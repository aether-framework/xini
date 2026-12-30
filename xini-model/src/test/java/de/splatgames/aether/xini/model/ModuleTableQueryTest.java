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
import de.splatgames.aether.xini.model.query.FileKey;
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

    /**
     * Help for a file with the name of a module whose folder it does not lie in.
     */
    private static final String OUTSIDE = "the files of a module lie in the folder of its `module.xini` or below; "
            + "move this file there and include it, or give it another module name";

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
                                "remove one include or give one file another module name; a module of "
                                        + "several files has a `module.xini` that includes the others"),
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
                                "remove one include or give one file another module name; a module of "
                                        + "several files has a `module.xini` that includes the others"));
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

    @Test
    @DisplayName("the files a module.xini includes from its folder are one module without a report")
    void doorAndPartsAreOneModule() {
        final ModelLoads.Load load = granted(shop());
        final ModuleTable table = table(load);

        assertAll(
                () -> assertThat(table.find(ModuleName.of("shop")))
                        .isEqualTo(ResourceId.parse("mem:/shop/module.xini")),
                () -> assertThat(table.isDuplicated(ModuleName.of("shop"))).isFalse(),
                () -> assertThat(table.conflicts()).isEmpty(),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id()).isEmpty(),
                () -> assertThat(snapshot(load).files()).extracting(XiniFile::module)
                        .containsExactly(null, "shop", "shop", "shop"));
    }

    @Test
    @DisplayName("a grant for a module reaches its listed files, and nobody when a stranger has its name")
    void moduleGrantReachesListedFilesOnly() {
        final ScriptCeiling grant = ScriptCeiling.of(ScriptMode.ALLOW)
                .withModule(ModuleName.of("shop"), ScriptMode.TEXT);
        final ModelLoads.Load listed = files(shop(), options -> options.withScriptCeiling(grant));
        final Map<String, String> withStranger = shop();
        withStranger.put("input.xini", "#xini 1\n#include 'shop/module.xini'\n#include 'shop/stranger.xini'\n");
        withStranger.put("shop/stranger.xini", "#xini 1\n#module shop\n#scripts allow\n");
        final ModelLoads.Load stranger = files(withStranger, options -> options.withScriptCeiling(grant));

        assertAll(
                () -> assertThat(modes(listed)).containsExactlyInAnyOrder(
                        "mem:/input.xini deny", "mem:/shop/module.xini text", "mem:/shop/prices.xini text",
                        "mem:/shop/stock/limits.xini text"),
                () -> assertThat(modes(stranger)).containsExactlyInAnyOrder(
                        "mem:/input.xini deny", "mem:/shop/module.xini deny", "mem:/shop/prices.xini deny",
                        "mem:/shop/stock/limits.xini deny", "mem:/shop/stranger.xini deny"),
                () -> assertThat(table(stranger).find(ModuleName.of("shop"))).isNull());
    }

    @Test
    @DisplayName("a file that no module.xini lists is told which line to add")
    void unlistedFileIsToldWhatToAdd() {
        final Map<String, String> sources = shop();
        sources.put("input.xini", "#xini 1\n#include 'shop/stock/extra.xini'\n#include 'shop/module.xini'\n");
        sources.put("shop/stock/extra.xini", "#xini 1\n#module shop\n");
        final Diagnostic report = onlyDuplicate(files(sources));

        assertAll(
                () -> assertThat(report.message().toPlainString()).isEqualTo("two files are named `shop`"),
                () -> assertThat(report.labels()).extracting(label -> label.message().toPlainString())
                        .containsExactly("not a file of this module", "the `module.xini` of the module"),
                () -> assertThat(report.notes()).extracting(note -> note.message().toPlainString()).containsExactly(
                        "mem:/shop/stock/extra.xini is included from here",
                        "mem:/shop/module.xini is included from here",
                        "add `#include 'stock/extra.xini'` to `module.xini`, or give this file another module name"));
    }

    @Test
    @DisplayName("a file outside the folder of module.xini is told where the files of a module lie")
    void fileOutsideTheFolderIsToldWhereToGo() {
        final Map<String, String> listed = shop();
        listed.put("shop/module.xini", "#xini 1\n#module shop\n#include '../shopping.xini'\n");
        listed.put("shopping.xini", "#xini 1\n#module shop\n");
        final Map<String, String> unlisted = shop();
        unlisted.put("input.xini", "#xini 1\n#include 'shop/module.xini'\n#include 'shopping.xini'\n");
        unlisted.put("shopping.xini", "#xini 1\n#module shop\n");

        assertAll(
                () -> assertThat(help(onlyDuplicate(files(listed)))).isEqualTo(OUTSIDE),
                () -> assertThat(help(onlyDuplicate(files(unlisted)))).isEqualTo(OUTSIDE));
    }

    @Test
    @DisplayName("a path that cannot be written plainly is not put into the line to add")
    void unusualPathIsNotQuoted() {
        final Map<String, String> sources = shop();
        sources.put("input.xini", "#xini 1\n#include 'shop/module.xini'\n#include \"shop/it's.xini\"\n");
        sources.put("shop/it's.xini", "#xini 1\n#module shop\n");

        assertThat(help(onlyDuplicate(files(sources)))).isEqualTo(
                "include this file in `module.xini`, or give it another module name");
    }

    @Test
    @DisplayName("two files named module.xini with one name are one report between the two")
    void twoDoorsAreReportedOnce() {
        final Map<String, String> sources = shop();
        sources.put("input.xini", "#xini 1\n#include 'shop/module.xini'\n#include 'copy/module.xini'\n");
        sources.put("copy/module.xini", "#xini 1\n#module shop\n#include 'prices.xini'\n");
        sources.put("copy/prices.xini", "#xini 1\n#module shop\n");
        final ModelLoads.Load load = files(sources);
        final ModuleTable table = table(load);

        assertAll(
                () -> assertThat(table.find(ModuleName.of("shop"))).isNull(),
                () -> assertThat(table.conflicts()).singleElement().satisfies(conflict -> assertAll(
                        () -> assertThat(conflict.first().resource().canonical()).isEqualTo("mem:/shop/module.xini"),
                        () -> assertThat(conflict.second().resource().canonical())
                                .isEqualTo("mem:/copy/module.xini"))),
                () -> assertThat(help(onlyDuplicate(load))).isEqualTo("a module has one `module.xini`; remove one "
                        + "include or give one of the two another module name"));
    }

    @Test
    @DisplayName("an include cycle between a part and its module.xini leaves the cycle as the only report")
    void cycleBackToTheDoorIsNoDuplicate() {
        final Map<String, String> doorFirst = shop();
        doorFirst.put("shop/prices.xini", "#xini 1\n#module shop\n#include 'module.xini'\n");
        final Map<String, String> partFirst = new LinkedHashMap<>(doorFirst);
        partFirst.put("input.xini", "#xini 1\n#include 'shop/prices.xini'\n");

        assertAll(
                () -> assertThat(diagnostics(granted(doorFirst))).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1406"),
                () -> assertThat(diagnostics(granted(partFirst))).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1406"));
    }

    @Test
    @DisplayName("an include in an inactive branch of module.xini lists no file")
    void inactiveIncludeListsNothing() {
        final Map<String, String> sources = shop();
        sources.put("input.xini", "#xini 1\n#include 'shop/module.xini'\n#include 'shop/prices.xini'\n");
        sources.put("shop/module.xini",
                "#xini 1\n#module shop\n#if false\n#include 'prices.xini'\n#endif\n");

        assertThat(onlyDuplicate(files(sources)).code().id()).isEqualTo("XINI1502");
    }

    /**
     * Creates a load of one module that consists of a {@code module.xini} and two files, all asking for scripts.
     *
     * @return changeable resource texts
     */
    @NotNull
    private static Map<String, String> shop() {
        final Map<String, String> sources = new LinkedHashMap<>();
        sources.put("input.xini", "#xini 1\n#include 'shop/module.xini'\n");
        sources.put("shop/module.xini", "#xini 1\n#module shop\n#scripts allow\n#include 'prices.xini'\n"
                + "#include 'stock/limits.xini'\n");
        sources.put("shop/prices.xini", "#xini 1\n#module shop\n#scripts allow\n");
        sources.put("shop/stock/limits.xini", "#xini 1\n#module shop\n#scripts allow\n");
        return sources;
    }

    /**
     * Loads files with a host that grants every script they ask for.
     *
     * @param sources resource texts
     * @return fixture
     */
    @NotNull
    private static ModelLoads.Load granted(@NotNull final Map<String, String> sources) {
        return files(sources, options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));
    }

    /**
     * Lists the effective script mode of every file.
     *
     * @param load fixture
     * @return resource and mode per file
     */
    @NotNull
    private static List<String> modes(@NotNull final ModelLoads.Load load) {
        return table(load).files().stream().map(entry -> entry.resource().canonical() + ' '
                + load.evaluator().get(XiniModelQueries.SCRIPT_MODE, new FileKey(load.key(), entry.resource()))
                        .effective().keyword()).toList();
    }

    /**
     * Returns the only report of a duplicated module name.
     *
     * @param load fixture
     * @return the report
     */
    @NotNull
    private static Diagnostic onlyDuplicate(@NotNull final ModelLoads.Load load) {
        final List<Diagnostic> found = diagnostics(load).stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI1502")).toList();
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    /**
     * Returns the help that ends a report.
     *
     * @param diagnostic the report
     * @return help text
     */
    @NotNull
    private static String help(@NotNull final Diagnostic diagnostic) {
        assertThat(diagnostic.notes().getLast().kind()).isEqualTo(NoteKind.HELP);
        return diagnostic.notes().getLast().message().toPlainString();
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
