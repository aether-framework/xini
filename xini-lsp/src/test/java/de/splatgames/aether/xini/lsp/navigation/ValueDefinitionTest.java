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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the written values of keys: a quantity value names its unit, over the digits too, and a plain value names
 * nothing, so neither definition nor references answers there.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class ValueDefinitionTest {

    /**
     * The file that is edited.
     */
    private static final String MAIN = "file:///w/main.xini";

    /**
     * The door of the module {@code shop}.
     */
    private static final String DOOR = "file:///w/shop/module.xini";

    /**
     * A part of the module {@code shop}.
     */
    private static final String PART = "file:///w/shop/prices.xini";

    /**
     * The header of a file of the module.
     */
    private static final String HEADER = "#xini 1.1\n#module shop\n#scripts allow\n";

    /**
     * The units of the module, one private and one public.
     */
    private static final String UNITS = "unit Gems { g = 1 }\npub unit Coins { coin = 1, gold = 100coin }\n";

    /**
     * The header of the edited file outside the module.
     */
    private static final String OUTSIDE = "#xini 1.1\n#scripts allow\n#include 'shop/module.xini'\n";

    /**
     * Verifies the unit of a public quantity type that a part declares, over the whole value.
     */
    @Test
    @DisplayName("a quantity value goes to its unit in a module part")
    void quantityValueGoesToTheUnitInAPart() {
        final MapFileLoader disk = disk(HEADER + "#include 'prices.xini'\n", HEADER + UNITS);
        assertUnit(OUTSIDE + "x: shop::Coins = 3gold\n", "3gold", disk, PART, HEADER + UNITS, "gold");
    }

    /**
     * Verifies the unit of a private quantity type, which is an error from outside and still leads to the unit.
     */
    @Test
    @DisplayName("a value of a private quantity type goes to its unit")
    void privateQuantityValueGoesToTheUnit() {
        final MapFileLoader disk = disk(HEADER + "#include 'prices.xini'\n", HEADER + UNITS);
        assertUnit(OUTSIDE + "x: shop::Gems = 2g\n", "2g", disk, PART, HEADER + UNITS, "g");
        assertUnit(OUTSIDE + "x: shop::Gems? = 2g # few\n", "2g", disk, PART, HEADER + UNITS, "g");
    }

    /**
     * Verifies the unit of a quantity type that the door declares.
     */
    @Test
    @DisplayName("a quantity value goes to its unit in the door")
    void quantityValueGoesToTheUnitInTheDoor() {
        assertUnit(OUTSIDE + "x: shop::Coins = 3gold\n", "3gold", disk(HEADER + UNITS, HEADER), DOOR, HEADER + UNITS,
                "gold");
    }

    /**
     * Verifies the unit of a module of one file and of the file itself, also in a list.
     */
    @Test
    @DisplayName("a quantity value goes to its unit in a module of one file and in the same file")
    void quantityValueGoesToTheUnitNearby() {
        final String single = OUTSIDE.replace("shop/module.xini", "shop/prices.xini") + "x: shop::Coins = 3gold\n";
        assertUnit(single, "3gold", new MapFileLoader().put(PART, HEADER + UNITS), PART, HEADER + UNITS, "gold");
        final String own = "#xini 1.1\n" + UNITS + "x: Coins = 3gold\n";
        assertUnit(own, "3gold", new MapFileLoader(), MAIN, own, "gold");
        final String list = "#xini 1.1\n" + UNITS + "x: List<Coins> = [1coin, 3gold]\n";
        assertUnit(list, "3gold", new MapFileLoader(), MAIN, list, "gold");
    }

    /**
     * Verifies that the hover over the digits of a quantity value shows the unit.
     */
    @Test
    @DisplayName("the hover over the digits of a quantity value shows its unit")
    void hoverShowsTheUnit() {
        final String text = "#xini 1.1\n" + UNITS + "x: Coins = 3gold\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, text)) {
            final int value = text.indexOf("3gold");
            for (final int caret : List.of(value, value + 2)) {
                final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), caret),
                        Cancellation.none());
                assertThat(hover).as("caret %s", caret).isNotNull();
                assertThat(hover.contents().value()).contains("gold = 100 coin", "3gold = 300 coin");
            }
        }
    }

    /**
     * Verifies that the digits of a value of a library unit lead into the library.
     */
    @Test
    @DisplayName("a value of a library unit goes into the library")
    void libraryUnitValue() {
        final String text = "#xini 1.1\nd: duration = 5min\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, text, XiniLanguageFeatures.create(),
                LibraryDocuments.over(new MapFileLoader()))) {
            final int value = text.indexOf("5min");
            for (int caret = value; caret <= value + 4; caret++) {
                final List<NavigationTarget> targets = fixture.analysis().definition(
                        new FilePosition(fixture.file(), caret), Cancellation.none());
                assertThat(targets).as("caret %s", caret).hasSize(1);
                assertThat(fixture.analysis().path(targets.getFirst().file()).value())
                        .isEqualTo("xini:prelude/quantity/duration");
            }
        }
    }

    /**
     * Verifies that no plain value leads anywhere, so that an editor has nothing to offer there.
     */
    @Test
    @DisplayName("a plain value has neither a definition nor references")
    void plainValuesLeadNowhere() {
        final String text = "#xini 1.1\n"
                + "number = 17\n"
                + "typed: int = 42\n"
                + "text = hello\n"
                + "quoted: string = \"hi there\"\n"
                + "flag: bool = true\n"
                + "list: List<int> = [1001, 2002]\n"
                + "map: Map<string, string> = {first = \"one\", second = two}\n"
                + "lines: string = \"\"\"\n    block line\n    \"\"\"\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, text)) {
            for (final String value : List.of("17", "42", "hello", "hi there", "true", "1001", "2002", "one", "two",
                    "block line")) {
                final int start = text.indexOf(value);
                for (int caret = start; caret <= start + value.length(); caret++) {
                    final FilePosition position = new FilePosition(fixture.file(), caret);
                    assertThat(fixture.analysis().definition(position, Cancellation.none()))
                            .as("definition in %s at %s", value, caret).isEmpty();
                    assertThat(fixture.analysis().references(position, true, Cancellation.none()))
                            .as("references in %s at %s", value, caret).isEmpty();
                }
            }
            assertThat(fixture.analysis().rename(new FilePosition(fixture.file(), text.indexOf("17")), "other",
                    Cancellation.none())).isNotInstanceOf(RenameResult.Edits.class);
        }
    }

    /**
     * Verifies that the uses of a unit include the values written with it, over the whole value's digits too.
     */
    @Test
    @DisplayName("the references of a unit list the written value")
    void valueIsAUseOfTheUnit() {
        final String text = "#xini 1.1\n" + UNITS + "x: Gems = 2g\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, text)) {
            final List<FileRange> uses = fixture.analysis().references(
                    new FilePosition(fixture.file(), text.indexOf("g = 1")), true, Cancellation.none());
            assertThat(uses).extracting(FileRange::range).containsExactlyInAnyOrder(
                    range(text.indexOf("g = 1"), 1), range(text.indexOf("2g") + 1, 1));
        }
    }

    /**
     * Returns the files of the module.
     *
     * @param door the text of the door
     * @param part the text of the part
     * @return the loader
     */
    @NotNull
    private static MapFileLoader disk(@NotNull final String door, @NotNull final String part) {
        return new MapFileLoader().put(DOOR, door).put(PART, part);
    }

    /**
     * Returns a range of the given length.
     *
     * @param start the first offset
     * @param length the length
     * @return the range
     */
    @NotNull
    private static TextRange range(final int start, final int length) {
        return TextRange.of(start, start + length);
    }

    /**
     * Asserts that every offset of a value, its ends included, leads to the unit and nowhere else.
     *
     * @param text the edited text
     * @param value the quantity value
     * @param disk the other files
     * @param file the file that declares the unit
     * @param declaring the text of that file
     * @param unit the name of the unit
     */
    private static void assertUnit(@NotNull final String text, @NotNull final String value,
                                   @NotNull final MapFileLoader disk, @NotNull final String file,
                                   @NotNull final String declaring, @NotNull final String unit) {
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, text, XiniLanguageFeatures.create(), disk)) {
            final int start = text.lastIndexOf(value);
            for (int caret = start; caret <= start + value.length(); caret++) {
                final List<NavigationTarget> targets = fixture.analysis().definition(
                        new FilePosition(fixture.file(), caret), Cancellation.none());
                assertThat(targets).as("caret %s of %s", caret - start, value).hasSize(1);
                assertThat(targets.getFirst().file()).isEqualTo(fixture.file(file));
                assertThat(targets.getFirst().focusRange())
                        .isEqualTo(range(declaring.indexOf(unit + " = "), unit.length()));
            }
        }
    }
}
