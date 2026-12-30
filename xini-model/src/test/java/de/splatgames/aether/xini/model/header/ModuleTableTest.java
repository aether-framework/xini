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

package de.splatgames.aether.xini.model.header;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.load.LoadLimits;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable module-table indexing, conflict order and caller contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModuleTableTest {

    /**
     * Reusable source identity for synthetic name spans.
     */
    private static final SourceId SOURCE = SourceId.of(0);

    @Test
    @DisplayName("empty table exposes empty immutable views")
    void emptyTable() {
        final ModuleTable table = ModuleTable.empty();
        assertAll(
                () -> assertThat(table.files()).isEmpty(),
                () -> assertThat(table.named()).isEmpty(),
                () -> assertThat(table.unnamed()).isEmpty(),
                () -> assertThat(table.conflicts()).isEmpty(),
                () -> assertThat(table.size()).isZero(),
                () -> assertThat(table.toString()).isEqualTo("ModuleTable[0 named, 0 unnamed, 0 conflicts]"));
    }

    @Test
    @DisplayName("views and lookups preserve caller order")
    void indexesUniqueAndUnnamedEntries() {
        final ResourceId firstResource = ResourceId.parse("mem:/first.xini");
        final ResourceId unnamedResource = ResourceId.parse("mem:/legacy.ini");
        final ResourceId secondResource = ResourceId.parse("mem:/second.xini");
        final ModuleName firstName = ModuleName.of("app.first");
        final ModuleName secondName = ModuleName.of("app.second");
        final ModuleTable.Entry first = entry(firstResource, firstName, 1);
        final ModuleTable.Entry unnamed = new ModuleTable.Entry(unnamedResource, null, null);
        final ModuleTable.Entry second = entry(secondResource, secondName, 2);
        final ModuleTable table = ModuleTable.of(List.of(first, unnamed, second));
        assertAll(
                () -> assertThat(table.files()).containsExactly(first, unnamed, second),
                () -> assertThat(table.named()).containsExactly(first, second),
                () -> assertThat(table.unnamed()).containsExactly(unnamedResource),
                () -> assertThat(table.find(firstName)).isEqualTo(firstResource),
                () -> assertThat(table.nameOf(secondResource)).isEqualTo(secondName),
                () -> assertThat(table.nameOf(unnamedResource)).isNull(),
                () -> assertThat(table.contains(unnamedResource)).isTrue(),
                () -> assertThat(table.contains(ResourceId.parse("mem:/missing.xini"))).isFalse(),
                () -> assertThat(table.isDuplicated(firstName)).isFalse(),
                () -> assertThat(table.conflicts()).isEmpty());
    }

    @Test
    @DisplayName("exact duplicates resolve to no file and target the earliest exact spelling")
    void recordsExactDuplicates() {
        final ModuleTable.Entry first = entry("mem:/first.xini", "app.base", 1);
        final ModuleTable.Entry caseOnly = entry("mem:/case.xini", "app.Base", 2);
        final ModuleTable.Entry third = entry("mem:/third.xini", "app.base", 3);
        final ModuleTable table = ModuleTable.of(List.of(first, caseOnly, third));
        assertAll(
                () -> assertThat(table.find(ModuleName.of("app.base"))).isNull(),
                () -> assertThat(table.isDuplicated(ModuleName.of("app.base"))).isTrue(),
                () -> assertThat(table.find(ModuleName.of("app.Base"))).isEqualTo(caseOnly.resource()),
                () -> assertThat(table.conflicts()).containsExactly(
                        new ModuleTable.Conflict(ModuleTable.ConflictKind.CASE_ONLY, first, caseOnly),
                        new ModuleTable.Conflict(ModuleTable.ConflictKind.DUPLICATE_NAME, first, third)));
    }

    @Test
    @DisplayName("every later exact claimant conflicts with the first")
    void recordsEveryLaterDuplicate() {
        final ModuleTable.Entry first = entry("mem:/first.xini", "m", 1);
        final ModuleTable.Entry second = entry("mem:/second.xini", "m", 2);
        final ModuleTable.Entry third = entry("mem:/third.xini", "m", 3);
        final ModuleTable table = ModuleTable.of(List.of(first, second, third));
        assertThat(table.conflicts()).containsExactly(
                new ModuleTable.Conflict(ModuleTable.ConflictKind.DUPLICATE_NAME, first, second),
                new ModuleTable.Conflict(ModuleTable.ConflictKind.DUPLICATE_NAME, first, third));
    }

    @Test
    @DisplayName("entries and conflicts enforce their correspondence")
    void nestedValuesRejectInvalidShapes() {
        final ModuleTable.Entry named = entry("mem:/a.xini", "a", 1);
        final ModuleTable.Entry other = entry("mem:/b.xini", "b", 2);
        final ModuleTable.Entry caseOnly = entry("mem:/A.xini", "A", 3);
        final ModuleTable.Entry unnamed = new ModuleTable.Entry(ResourceId.parse("mem:/u.ini"), null, null);
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ModuleTable.Entry(null, null, null)).withMessage("resource"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ModuleTable.Entry(named.resource(), named.name(), null)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ModuleTable.Entry(named.resource(), null, named.nameSpan())),
                () -> assertThatNullPointerException().isThrownBy(() -> new ModuleTable.Conflict(
                        null, named, named)).withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> new ModuleTable.Conflict(
                        ModuleTable.ConflictKind.DUPLICATE_NAME, null, named)).withMessage("first"),
                () -> assertThatNullPointerException().isThrownBy(() -> new ModuleTable.Conflict(
                        ModuleTable.ConflictKind.DUPLICATE_NAME, named, null)).withMessage("second"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new ModuleTable.Conflict(
                        ModuleTable.ConflictKind.DUPLICATE_NAME, named, unnamed)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new ModuleTable.Conflict(
                        ModuleTable.ConflictKind.DUPLICATE_NAME, named, other)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new ModuleTable.Conflict(
                        ModuleTable.ConflictKind.CASE_ONLY, named, other)),
                () -> assertThat(new ModuleTable.Conflict(
                        ModuleTable.ConflictKind.CASE_ONLY, named, caseOnly).kind())
                        .isEqualTo(ModuleTable.ConflictKind.CASE_ONLY));
    }

    @Test
    @DisplayName("table rejects duplicate resources and null arguments")
    void rejectsInvalidCallerLists() {
        final ModuleTable.Entry entry = entry("mem:/a.xini", "a", 1);
        final List<ModuleTable.Entry> withNull = Arrays.asList(entry, null);
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ModuleTable.of(null)).withMessage("files"),
                () -> assertThatNullPointerException().isThrownBy(() -> ModuleTable.of(withNull)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ModuleTable.of(List.of(entry, entry)))
                        .withMessageContaining("resource occurs twice"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ModuleTable.empty().find(null)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ModuleTable.empty().nameOf(null)).withMessage("file"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ModuleTable.empty().contains(null)).withMessage("file"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ModuleTable.empty().isDuplicated(null)).withMessage("name"));
    }

    @Test
    @DisplayName("table accepts exactly the load graph file ceiling")
    void enforcesFileCeiling() {
        assertThat(ModuleTable.MAX_FILES).isEqualTo(LoadLimits.MAX_FILES_CEILING);
        final List<ModuleTable.Entry> entries = new ArrayList<>(ModuleTable.MAX_FILES + 1);
        for (int index = 0; index <= ModuleTable.MAX_FILES; index++) {
            entries.add(new ModuleTable.Entry(ResourceId.parse("mem:/f/" + index), null, null));
        }
        assertAll(
                () -> assertThat(ModuleTable.of(entries.subList(0, ModuleTable.MAX_FILES))).hasToString(
                        "ModuleTable[0 named, 65536 unnamed, 0 conflicts]"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ModuleTable.of(entries))
                        .withMessage("more than 65536 files"));
    }

    @Test
    @DisplayName("equality derives from ordered entries and display text stays bounded")
    void equalityAndDisplay() {
        final String longIdentity = "mem:/" + "a".repeat(100);
        final ModuleTable.Entry longEntry = new ModuleTable.Entry(ResourceId.parse(longIdentity), null, null);
        final ModuleTable first = ModuleTable.of(List.of(longEntry));
        final ModuleTable equal = ModuleTable.of(List.of(longEntry));
        final ModuleTable otherOrder = ModuleTable.of(List.of(
                new ModuleTable.Entry(ResourceId.parse("mem:/b"), null, null), longEntry));
        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(otherOrder),
                () -> assertThat(longEntry.toString()).hasSizeLessThanOrEqualTo(73).startsWith("..."));
    }

    @Test
    @DisplayName("module.xini and the files it includes are one module, in the order of its includes")
    void moduleOfSeveralFiles() {
        final ModuleTable table = ModuleTable.of(
                List.of(entry("mem:/m/b.xini", "shop", 1), entry("mem:/m/sub/a.xini", "shop", 2),
                        entry("mem:/m/module.xini", "shop", 3)),
                Map.of(id("mem:/m/module.xini"), List.of(id("mem:/m/sub/a.xini"), id("mem:/other.xini"),
                        id("mem:/m/b.xini"), id("mem:/m/sub/a.xini"))));
        final ModuleName shop = ModuleName.of("shop");

        assertAll(
                () -> assertThat(table.find(shop)).isEqualTo(id("mem:/m/module.xini")),
                () -> assertThat(table.filesOf(shop)).containsExactly(
                        id("mem:/m/module.xini"), id("mem:/m/sub/a.xini"), id("mem:/m/b.xini")),
                () -> assertThat(table.conflicts()).isEmpty(),
                () -> assertThat(table.isDuplicated(shop)).isFalse(),
                () -> assertThat(table.isMember(shop, id("mem:/m/b.xini"))).isTrue(),
                () -> assertThat(table.isMember(shop, id("mem:/other.xini"))).isFalse(),
                () -> assertThat(table.isMember(ModuleName.of("Shop"), id("mem:/m/b.xini"))).isFalse());
    }

    @Test
    @DisplayName("a single file is a module of one file under every file name")
    void moduleOfOneFile() {
        final ModuleTable table = ModuleTable.of(List.of(
                entry("mem:/a.xini", "a", 1), entry("mem:/module.xini", "b", 2)));

        assertAll(
                () -> assertThat(table.filesOf(ModuleName.of("a"))).containsExactly(id("mem:/a.xini")),
                () -> assertThat(table.filesOf(ModuleName.of("b"))).containsExactly(id("mem:/module.xini")),
                () -> assertThat(table.filesOf(ModuleName.of("c"))).isEmpty(),
                () -> assertThat(table.isMember(ModuleName.of("a"), id("mem:/a.xini"))).isTrue());
    }

    @Test
    @DisplayName("one additional file takes the name from all, and only it is reported against module.xini")
    void strangerRefusesTheWholeName() {
        final ModuleTable table = ModuleTable.of(
                List.of(entry("mem:/m/stranger.xini", "shop", 1), entry("mem:/m/a.xini", "shop", 2),
                        entry("mem:/m/module.xini", "shop", 3)),
                Map.of(id("mem:/m/module.xini"), List.of(id("mem:/m/a.xini"))));
        final ModuleName shop = ModuleName.of("shop");

        assertAll(
                () -> assertThat(table.isDuplicated(shop)).isTrue(),
                () -> assertThat(table.find(shop)).isNull(),
                () -> assertThat(table.filesOf(shop)).isEmpty(),
                () -> assertThat(table.isMember(shop, id("mem:/m/module.xini"))).isFalse(),
                () -> assertThat(table.isMember(shop, id("mem:/m/a.xini"))).isFalse(),
                () -> assertThat(table.isMember(shop, id("mem:/m/stranger.xini"))).isFalse(),
                () -> assertThat(conflicts(table)).containsExactly(
                        "DUPLICATE_NAME mem:/m/module.xini mem:/m/stranger.xini"));
    }

    @Test
    @DisplayName("only files in the folder of module.xini or below can belong to its module")
    void folderBoundary() {
        final String door = "mem:/m/module.xini";

        assertAll(
                () -> assertThat(accepted(door, "mem:/m/a.xini")).isTrue(),
                () -> assertThat(accepted(door, "mem:/m/x/y/a.xini")).isTrue(),
                () -> assertThat(accepted(door, "mem:/a.xini")).isFalse(),
                () -> assertThat(accepted(door, "mem:/m2/a.xini")).isFalse(),
                () -> assertThat(accepted(door, "mem:/M/a.xini")).isFalse(),
                () -> assertThat(accepted(door, "mem:/m/../a.xini")).isFalse(),
                () -> assertThat(accepted(door, "mem:/m/x/..")).isFalse(),
                () -> assertThat(accepted(door, "file:/m/a.xini")).isFalse(),
                () -> assertThat(accepted("mem:/m/Module.xini", "mem:/m/a.xini")).isFalse(),
                () -> assertThat(accepted("mem:/m/mymodule.xini", "mem:/m/a.xini")).isFalse(),
                () -> assertThat(accepted("mem:module.xini", "mem:a.xini")).isFalse());
    }

    @Test
    @DisplayName("a file listed by a part is not a part, and only the listing of module.xini counts")
    void listingOfAPartDoesNotCount() {
        final ModuleTable table = ModuleTable.of(
                List.of(entry("mem:/m/b.xini", "shop", 1), entry("mem:/m/a.xini", "shop", 2),
                        entry("mem:/m/module.xini", "shop", 3)),
                Map.of(id("mem:/m/module.xini"), List.of(id("mem:/m/a.xini")),
                        id("mem:/m/a.xini"), List.of(id("mem:/m/b.xini"))));

        assertThat(conflicts(table)).containsExactly("DUPLICATE_NAME mem:/m/module.xini mem:/m/b.xini");
    }

    @Test
    @DisplayName("two files named module.xini conflict with each other and leave their listed files alone")
    void twoModuleFiles() {
        final ModuleTable table = ModuleTable.of(
                List.of(entry("mem:/m/a.xini", "shop", 1), entry("mem:/m/module.xini", "shop", 2),
                        entry("mem:/n/a.xini", "shop", 3), entry("mem:/n/module.xini", "shop", 4),
                        entry("mem:/x.xini", "shop", 5)),
                Map.of(id("mem:/m/module.xini"), List.of(id("mem:/m/a.xini")),
                        id("mem:/n/module.xini"), List.of(id("mem:/n/a.xini"))));
        final ModuleTable nested = ModuleTable.of(
                List.of(entry("mem:/m/n/module.xini", "shop", 1), entry("mem:/m/module.xini", "shop", 2)),
                Map.of(id("mem:/m/module.xini"), List.of(id("mem:/m/n/module.xini"))));

        assertAll(
                () -> assertThat(conflicts(table)).containsExactly(
                        "DUPLICATE_NAME mem:/m/module.xini mem:/n/module.xini",
                        "DUPLICATE_NAME mem:/m/module.xini mem:/x.xini"),
                () -> assertThat(table.filesOf(ModuleName.of("shop"))).isEmpty(),
                () -> assertThat(conflicts(nested)).containsExactly(
                        "DUPLICATE_NAME mem:/m/n/module.xini mem:/m/module.xini"));
    }

    @Test
    @DisplayName("names that differ by case stay two modules, compared by the files that stand for them")
    void caseOnlyBesideAModuleOfSeveralFiles() {
        final ModuleTable table = ModuleTable.of(
                List.of(entry("mem:/x.xini", "Shop", 1), entry("mem:/m/a.xini", "shop", 2),
                        entry("mem:/m/module.xini", "shop", 3)),
                Map.of(id("mem:/m/module.xini"), List.of(id("mem:/m/a.xini"), id("mem:/x.xini"))));

        assertAll(
                () -> assertThat(conflicts(table)).containsExactly("CASE_ONLY mem:/x.xini mem:/m/module.xini"),
                () -> assertThat(table.filesOf(ModuleName.of("shop"))).hasSize(2),
                () -> assertThat(table.filesOf(ModuleName.of("Shop"))).containsExactly(id("mem:/x.xini")));
    }

    @Test
    @DisplayName("tables of the same files differ when other files are included")
    void equalityCoversMembership() {
        final List<ModuleTable.Entry> files = List.of(entry("mem:/m/a.xini", "shop", 1),
                entry("mem:/m/b.xini", "shop", 2), entry("mem:/m/module.xini", "shop", 3));
        final ResourceId door = id("mem:/m/module.xini");
        final ModuleTable both = ModuleTable.of(files,
                Map.of(door, List.of(id("mem:/m/a.xini"), id("mem:/m/b.xini"))));
        final ModuleTable reordered = ModuleTable.of(files,
                Map.of(door, List.of(id("mem:/m/b.xini"), id("mem:/m/a.xini"))));
        final ModuleTable onlyA = ModuleTable.of(files, Map.of(door, List.of(id("mem:/m/a.xini"))));
        final ModuleTable onlyB = ModuleTable.of(files, Map.of(door, List.of(id("mem:/m/b.xini"))));
        final ModuleTable same = ModuleTable.of(files, Map.of(id("mem:/z.xini"), List.of(door),
                door, List.of(id("mem:/m/a.xini"), id("mem:/m/b.xini"))));

        assertAll(
                () -> assertThat(both).isEqualTo(same).hasSameHashCodeAs(same),
                () -> assertThat(both).isNotEqualTo(reordered),
                () -> assertThat(both).isNotEqualTo(onlyA),
                () -> assertThat(onlyA).isNotEqualTo(onlyB));
    }

    @Test
    @DisplayName("the path below the folder of module.xini is what an include there writes")
    void pathFromModuleFile() {
        final ResourceId door = id("mem:/m/module.xini");

        assertAll(
                () -> assertThat(ModuleTable.pathFromModuleFile(door, id("mem:/m/x/a.xini"))).isEqualTo("x/a.xini"),
                () -> assertThat(ModuleTable.pathFromModuleFile(door, id("mem:/a.xini"))).isNull(),
                () -> assertThat(ModuleTable.isModuleFile(door)).isTrue(),
                () -> assertThat(ModuleTable.isModuleFile(id("mem:/m/a.xini"))).isFalse());
    }

    @Test
    @DisplayName("the lookups of modules refuse null")
    void moduleLookupsRefuseNull() {
        final ModuleTable table = ModuleTable.empty();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ModuleTable.of(List.of(), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> table.filesOf(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> table.isMember(null, id("mem:/a"))),
                () -> assertThatNullPointerException().isThrownBy(() -> table.isMember(ModuleName.of("a"), null)));
    }

    /**
     * Checks whether a file that another one includes under the same module name belongs to its module.
     *
     * @param door including resource
     * @param file included resource
     * @return whether the two are one module
     */
    private static boolean accepted(@NotNull final String door, @NotNull final String file) {
        return ModuleTable.of(List.of(entry(file, "shop", 1), entry(door, "shop", 2)),
                Map.of(id(door), List.of(id(file)))).isMember(ModuleName.of("shop"), id(file));
    }

    /**
     * Lists the conflicts of a table.
     *
     * @param table the table
     * @return kind, first and second resource of each conflict
     */
    @NotNull
    private static List<String> conflicts(@NotNull final ModuleTable table) {
        return table.conflicts().stream().map(conflict -> conflict.kind() + " "
                + conflict.first().resource().canonical() + ' ' + conflict.second().resource().canonical()).toList();
    }

    /**
     * Parses a resource identity.
     *
     * @param resource resource spelling
     * @return canonical identity
     */
    @NotNull
    private static ResourceId id(@NotNull final String resource) {
        return ResourceId.parse(resource);
    }

    /**
     * Creates a named entry with a one-unit synthetic span.
     *
     * @param resource resource identity
     * @param name module name
     * @param start span start
     * @return named table entry
     */
    @NotNull
    private static ModuleTable.Entry entry(@NotNull final ResourceId resource, @NotNull final ModuleName name,
                                           final int start) {
        return new ModuleTable.Entry(resource, name, Span.of(SOURCE, start, start + 1));
    }

    /**
     * Creates a named entry from literal spellings.
     *
     * @param resource resource spelling
     * @param name module-name spelling
     * @param start span start
     * @return named table entry
     */
    @NotNull
    private static ModuleTable.Entry entry(@NotNull final String resource, @NotNull final String name,
                                           final int start) {
        return entry(ResourceId.parse(resource), ModuleName.of(name), start);
    }
}
