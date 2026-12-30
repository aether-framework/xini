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
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that the written value of a key of an enum type is a name of the variant, wherever the enum is declared.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class EnumValueDefinitionTest {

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
     * The declaration of the enum.
     */
    private static final String LEVELS = "script {\npub enum Level { Low, Mid, High }\n}\n";

    /**
     * The header of a file of the module.
     */
    private static final String HEADER = "#xini 1.1\n#module shop\n#scripts allow\n";

    /**
     * The edited text for an enum of another file.
     */
    private static final String USE = "#xini 1.1\n#scripts allow\n#include 'shop/module.xini'\n\n[shop]\n"
            + "quality: shop::Level = High\n";

    /**
     * Verifies the variant of an enum that a part of a module declares.
     */
    @Test
    @DisplayName("a value goes to the variant of an enum in a module part")
    void valueGoesToTheVariantInAPart() {
        assertVariant(USE, disk(HEADER + "#include 'prices.xini'\n", HEADER + LEVELS), PART, HEADER + LEVELS);
    }

    /**
     * Verifies the variant of an enum that the door of a module declares.
     */
    @Test
    @DisplayName("a value goes to the variant of an enum in the door")
    void valueGoesToTheVariantInTheDoor() {
        assertVariant(USE, disk(HEADER + LEVELS, HEADER), DOOR, HEADER + LEVELS);
    }

    /**
     * Verifies the variant of an enum of a module of one file.
     */
    @Test
    @DisplayName("a value goes to the variant of an enum in a module of one file")
    void valueGoesToTheVariantInASingleFileModule() {
        final String text = USE.replace("shop/module.xini", "shop/prices.xini");
        assertVariant(text, new MapFileLoader().put(PART, HEADER + LEVELS), PART, HEADER + LEVELS);
    }

    /**
     * Verifies the variant of an enum of the same file, of an optional type, at both ends of the name.
     */
    @Test
    @DisplayName("a value goes to the variant of an enum in the same file")
    void valueGoesToTheVariantInTheSameFile() {
        for (final String type : List.of("Level", "Level?")) {
            final String text = "#xini 1.1\n#scripts allow\n" + LEVELS + "q: " + type + " = High # best\n";
            assertVariant(text, new MapFileLoader(), MAIN, text);
        }
    }

    /**
     * Verifies that the uses of a variant include the written value, so that a rename changes it too.
     */
    @Test
    @DisplayName("the written value is a use of the variant")
    void valueIsAUse() {
        final MapFileLoader disk = disk(HEADER + "#include 'prices.xini'\n", HEADER + LEVELS);
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, USE, XiniLanguageFeatures.create(), disk)) {
            final List<FileRange> uses = fixture.analysis().references(
                    new FilePosition(fixture.file(), USE.indexOf("High") + 1), true, Cancellation.none());
            final int declared = (HEADER + LEVELS).indexOf("High");
            assertThat(uses).containsExactlyInAnyOrder(
                    new FileRange(fixture.file(), range(USE.indexOf("High"))),
                    new FileRange(fixture.file(PART), range(declared)));
        }
    }

    /**
     * Verifies that the rename of a variant at the written value changes the value and the declaration.
     */
    @Test
    @DisplayName("a rename at the written value changes the value and the variant")
    void renameAtTheValue() {
        final MapFileLoader disk = disk(HEADER + "#include 'prices.xini'\n", HEADER + LEVELS);
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, USE, XiniLanguageFeatures.create(), disk)) {
            final RenameResult result = fixture.analysis().rename(
                    new FilePosition(fixture.file(), USE.indexOf("High") + 1), "Top", Cancellation.none());
            assertThat(result).isInstanceOf(RenameResult.Edits.class);
            final WorkspaceEdit edit = ((RenameResult.Edits) result).edit();
            assertThat(edit.files()).containsExactlyInAnyOrder(fixture.file(), fixture.file(PART));
            assertThat(edit.edits(fixture.file()))
                    .containsExactly(new TextReplacement(range(USE.indexOf("High")), "Top"));
            assertThat(edit.edits(fixture.file(PART)))
                    .containsExactly(new TextReplacement(range((HEADER + LEVELS).indexOf("High")), "Top"));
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
     * Returns the range of the name {@code High} at an offset.
     *
     * @param start the offset
     * @return the range
     */
    @NotNull
    private static TextRange range(final int start) {
        return TextRange.of(start, start + "High".length());
    }

    /**
     * Asserts that both ends of the written value lead to the variant and nowhere else.
     *
     * @param text the edited text, whose last {@code High} is the value
     * @param disk the other files
     * @param file the file that declares the enum
     * @param declaring the text of that file
     */
    private static void assertVariant(@NotNull final String text, @NotNull final MapFileLoader disk,
                                      @NotNull final String file, @NotNull final String declaring) {
        try (XiniAnalysis fixture = XiniAnalysis.open(MAIN, text, XiniLanguageFeatures.create(), disk)) {
            final int value = text.lastIndexOf("High");
            for (final int caret : List.of(value, value + 1, value + 4)) {
                final List<NavigationTarget> targets = fixture.analysis().definition(
                        new FilePosition(fixture.file(), caret), Cancellation.none());
                assertThat(targets).as("caret %s", caret).hasSize(1);
                assertThat(targets.getFirst().file()).isEqualTo(fixture.file(file));
                assertThat(targets.getFirst().focusRange()).isEqualTo(range(declaring.indexOf("High")));
            }
        }
    }
}
