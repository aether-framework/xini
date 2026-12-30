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
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the written values of keys: a quantity value names its unit, over the digits too, except that the hover there
 * shows the key, and a plain value names nothing, so neither definition nor references answers there.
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
     * A quantity type with two units.
     */
    private static final String MASS = "unit Mass { g = 1, kg = 1000g }\n";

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
     * Verifies that the hover over the digits of a quantity value shows the key, over the range of the digits only,
     * and the hover over the unit shows the unit, over the range of the unit only.
     */
    @Test
    @DisplayName("the hover over the digits shows the key and over the letters the unit")
    void hoverShowsKeyOverDigitsAndUnitOverLetters() {
        final String text = "#xini 1.1\n" + UNITS + "x: Coins = 1coin\noverride x: Coins = 34gold # many\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, text)) {
            final int value = text.indexOf("34gold");
            for (final int caret : List.of(value, value + 1)) {
                final Hover hover = hover(fixture, caret);
                assertThat(hover.range()).as("caret %s", caret).isEqualTo(range(value, 2));
                assertThat(hover.contents().value())
                        .contains("override x: Coins", "Overrides", "Value", "34gold", "line 5")
                        .isEqualTo(hover(fixture, text.lastIndexOf("x: Coins")).contents().value());
            }
            for (final int caret : List.of(value + 2, value + 5)) {
                final Hover hover = hover(fixture, caret);
                assertThat(hover.range()).as("caret %s", caret).isEqualTo(range(value + 2, 4));
                assertThat(hover.contents().value()).contains("gold = 100 coin", "34gold = 3400 coin");
            }
        }
    }

    /**
     * Verifies the hover in a compound literal in a list: every run of digits belongs to the key.
     */
    @Test
    @DisplayName("the hover over every run of digits of a compound quantity in a list shows the key")
    void hoverInACompoundLiteral() {
        final String text = "#xini 1.1\n" + MASS + "x: List<Mass> = [1kg500g]\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, text)) {
            final int value = text.indexOf("1kg500g");
            assertThat(hover(fixture, value).range()).isEqualTo(range(value, 1));
            assertThat(hover(fixture, value).contents().value()).contains("x: List<Mass>");
            for (int caret = value + 3; caret < value + 6; caret++) {
                final Hover hover = hover(fixture, caret);
                assertThat(hover.range()).as("caret %s", caret).isEqualTo(range(value + 3, 3));
                assertThat(hover.contents().value()).as("caret %s", caret).contains("x: List<Mass>");
            }
            assertThat(hover(fixture, value + 1).range()).isEqualTo(range(value + 1, 2));
            assertThat(hover(fixture, value + 6).range()).isEqualTo(range(value + 6, 1));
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
     * Verifies that a rename that starts at the declaration of a unit changes the values in other files, as the rename
     * that starts at a value does.
     */
    @Test
    @DisplayName("renaming a unit at its declaration changes the values of other files")
    void renameFromTheDeclaration() {
        final String part = HEADER + UNITS;
        final String main = OUTSIDE + "x: shop::Gems = 2g\ny: shop::Coins = 3gold\n";
        final MapFileLoader disk = disk(HEADER + "#include 'prices.xini'\n", part);
        try (XiniAnalysis fixture = XiniAnalysis.open(PART, part, XiniLanguageFeatures.create(), disk)) {
            fixture.overlay(MAIN, main);
            for (final String unit : List.of("g", "gold")) {
                final RenameResult result = fixture.analysis().rename(
                        new FilePosition(fixture.file(), part.indexOf(unit + " = ")), "shiny", Cancellation.none());
                assertThat(result).as(unit).isInstanceOf(RenameResult.Edits.class);
                assertThat(((RenameResult.Edits) result).edit().files()).as(unit)
                        .containsExactlyInAnyOrder(fixture.file(PART), fixture.file(MAIN));
                final String value = unit.equals("g") ? "2g" : "3gold";
                for (final int caret : List.of(main.indexOf(value), main.indexOf(value) + 1)) {
                    final RenameResult used = fixture.analysis().rename(
                            new FilePosition(fixture.file(MAIN), caret), "shiny", Cancellation.none());
                    assertThat(outcome(used)).as("%s at %s", value, caret).isEqualTo(outcome(result));
                }
            }
        }
    }

    /**
     * Verifies that the digits of a quantity mean its unit to references, highlights and rename.
     */
    @Test
    @DisplayName("references, highlights and rename answer on the digits as on the unit")
    void digitsMeanTheUnit() {
        final String text = "#xini 1.1\n" + UNITS + "x: Gems = 25g\ny: List<Gems> = [1g, -37g]\n"
                + "#if nothing\nz: Gems = 48g\n#endif\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, text)) {
            for (final String value : List.of("25g", "1g", "-37g", "48g")) {
                final int start = text.indexOf(value);
                final FilePosition letter = new FilePosition(fixture.file(), start + value.length() - 1);
                final List<FileRange> uses = fixture.analysis().references(letter, true, Cancellation.none());
                assertThat(uses).as(value).hasSize(5);
                for (int caret = start; caret < start + value.length() - 1; caret++) {
                    final FilePosition digit = new FilePosition(fixture.file(), caret);
                    assertThat(fixture.analysis().references(digit, true, Cancellation.none()))
                            .as("references of %s at %s", value, caret - start).isEqualTo(uses);
                    assertThat(fixture.analysis().documentHighlights(digit, Cancellation.none()))
                            .as("highlights of %s at %s", value, caret - start)
                            .isEqualTo(fixture.analysis().documentHighlights(letter, Cancellation.none()));
                    if (!value.equals("48g")) {
                        final RenamePreparation prepared = fixture.analysis().prepareRename(digit,
                                Cancellation.none());
                        assertThat(prepared).as("prepare in %s at %s", value, caret - start)
                                .isInstanceOf(RenameTarget.class);
                        assertThat(((RenameTarget) prepared).range()).isEqualTo(range(start, value.length()));
                        assertThat(((RenameTarget) prepared).placeholder()).isEqualTo("g");
                        assertThat(outcome(fixture.analysis().rename(digit, "stone", Cancellation.none())))
                                .as("rename in %s at %s", value, caret - start)
                                .isEqualTo(outcome(fixture.analysis().rename(letter, "stone", Cancellation.none())));
                    }
                }
            }
        }
    }

    /**
     * Verifies that a unit name that two quantity types share leads to the one of the key's type.
     */
    @Test
    @DisplayName("a unit name shared by two quantity types leads to the type of the key")
    void sharedUnitName() {
        final String units = "#xini 1.1\nunit Apples { piece = 1 }\nunit Pears { piece = 1 }\n";
        final String pears = units + "x: Pears = 2piece\n";
        final String apples = units + "x: Apples = 2piece\n";
        for (final String text : List.of(pears, apples)) {
            final int declared = text.equals(pears) ? text.lastIndexOf("piece = ") : text.indexOf("piece = ");
            try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, text)) {
                final int start = text.indexOf("2piece");
                for (int caret = start; caret <= start + 6; caret++) {
                    final List<NavigationTarget> targets = fixture.analysis().definition(
                            new FilePosition(fixture.file(), caret), Cancellation.none());
                    assertThat(targets).as("caret %s", caret - start).hasSize(1);
                    assertThat(targets.getFirst().focusRange()).isEqualTo(range(declared, 5));
                }
            }
        }
    }

    /**
     * Verifies negative and compound quantity values.
     */
    @Test
    @DisplayName("negative and compound quantities lead to the unit behind the digits")
    void negativeAndCompoundValues() {
        final String text = "#xini 1.1\n" + MASS + "n: Mass = -3g\nc: Mass = 1kg500g\n";
        final int gram = text.indexOf("g = 1");
        final int kilo = text.indexOf("kg = ");
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, text)) {
            final int negative = text.indexOf("-3g");
            for (int caret = negative; caret <= negative + 3; caret++) {
                assertFocus(fixture, caret, range(gram, 1));
            }
            final int compound = text.indexOf("1kg500g");
            for (int caret = compound; caret <= compound + 3; caret++) {
                assertFocus(fixture, caret, range(kilo, 2));
            }
            for (int caret = compound + 4; caret <= compound + 7; caret++) {
                assertFocus(fixture, caret, range(gram, 1));
            }
        }
    }

    /**
     * Verifies that a string and a bool have no references and cannot be renamed.
     */
    @Test
    @DisplayName("a string and a bool value have no references and cannot be renamed")
    void stringAndBoolValues() {
        final String text = "#xini 1.1\ntext: string = hello\nflag: bool = true\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, text)) {
            for (final String value : List.of("hello", "true")) {
                final FilePosition position = new FilePosition(fixture.file(), text.indexOf(value) + 1);
                assertThat(fixture.analysis().references(position, true, Cancellation.none())).isEmpty();
                assertThat(fixture.analysis().rename(position, "other", Cancellation.none()))
                        .isNotInstanceOf(RenameResult.Edits.class);
            }
        }
    }

    /**
     * Describes the answer to a rename.
     *
     * @param result the answer
     * @return the changed ranges and texts of an edit, the reason of a refusal
     */
    @NotNull
    private static String outcome(@Nullable final RenameResult result) {
        if (result instanceof final RenameResult.Edits edits) {
            return edits.edit().files().stream().map(file -> file + " " + edits.edit().edits(file))
                    .collect(Collectors.joining(", "));
        }
        return result instanceof final RenameRefusal refusal ? refusal.reason() : "nothing";
    }

    /**
     * Returns the hover at a caret of the edited file, which there must be.
     *
     * @param fixture the files
     * @param caret the caret
     * @return the hover
     */
    @NotNull
    private static Hover hover(@NotNull final XiniAnalysis fixture, final int caret) {
        return Objects.requireNonNull(fixture.analysis().hover(new FilePosition(fixture.file(), caret),
                Cancellation.none()), "hover");
    }

    /**
     * Asserts the one definition of a caret.
     *
     * @param fixture the files
     * @param caret the caret
     * @param focus the range that the definition focuses
     */
    private static void assertFocus(@NotNull final XiniAnalysis fixture, final int caret,
                                    @NotNull final TextRange focus) {
        final List<NavigationTarget> targets = fixture.analysis().definition(
                new FilePosition(fixture.file(), caret), Cancellation.none());
        assertThat(targets).as("caret %s", caret).hasSize(1);
        assertThat(targets.getFirst().focusRange()).as("caret %s", caret).isEqualTo(focus);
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
