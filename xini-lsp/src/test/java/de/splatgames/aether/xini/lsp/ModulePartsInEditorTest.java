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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the editor at a module of several files: a door {@code module.xini} that lists its parts, which share one
 * namespace.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class ModulePartsInEditorTest {

    /**
     * The door of the module {@code geo}; its module name stands at {@code [18,21)}.
     */
    static final String DOOR = "file:///w/geo/module.xini";

    /**
     * The text of the door.
     */
    static final String DOOR_TEXT = "#xini 1.1\n#module geo\n#include 'vector.xini'\n#include 'angle.xini'\n";

    /**
     * The part that declares two private functions.
     */
    static final String VECTOR = "file:///w/geo/vector.xini";

    /**
     * The text of the part with the functions; its module name stands at {@code [18,21)}.
     */
    static final String VECTOR_TEXT = "#xini 1.1\n#module geo\n#scripts allow\nscript {\nfn helper() -> int = 1;\n"
            + "fn idle() -> int = 2;\n}\n";

    /**
     * The part that uses a function of its sibling.
     */
    static final String ANGLE = "file:///w/geo/angle.xini";

    /**
     * The text of the part that calls {@code helper}.
     */
    static final String ANGLE_TEXT = "#xini 1.1\n#module geo\n#scripts allow\n[a]\nd = ${ helper() }\n";

    /**
     * Verifies that the module name of a part leads to the door.
     */
    @Test
    @DisplayName("the module name of a part goes to the door")
    void moduleNameGoesToTheDoor() {
        try (XiniAnalysis fixture = XiniAnalysis.open(VECTOR, VECTOR_TEXT, XiniLanguageFeatures.create(), disk())) {
            final List<NavigationTarget> targets = fixture.analysis().definition(
                    new FilePosition(fixture.file(), 19), Cancellation.none());
            assertThat(targets).hasSize(1);
            assertThat(targets.getFirst().file()).isEqualTo(fixture.file(DOOR));
            assertThat(targets.getFirst().focusRange()).isEqualTo(TextRange.of(18, 21));
        }
    }

    /**
     * Verifies that the module name of a part that no door lists is its own definition, as before.
     */
    @Test
    @DisplayName("the module name of a file read alone has no definition")
    void moduleNameAloneHasNone() {
        try (XiniAnalysis fixture = XiniAnalysis.open(VECTOR, VECTOR_TEXT, XiniLanguageFeatures.create(),
                new MapFileLoader().put(DOOR, "#xini 1.1\n#module geo\n").put(ANGLE, ANGLE_TEXT))) {
            assertThat(fixture.analysis().definition(new FilePosition(fixture.file(), 19), Cancellation.none()))
                    .isEmpty();
        }
    }

    /**
     * Verifies that a private item that a sibling names is not greyed, and one that nobody names is.
     */
    @Test
    @DisplayName("a private item named by a sibling part is not unused")
    void siblingUseIsAUse() {
        try (XiniAnalysis fixture = XiniAnalysis.open(VECTOR, VECTOR_TEXT, XiniLanguageFeatures.create(), disk())) {
            assertThat(unused(fixture)).containsExactly("function `idle` is never used");
        }
    }

    /**
     * Verifies that the same part read alone greys both functions, as nothing else can name them.
     */
    @Test
    @DisplayName("a file read alone keeps its hints")
    void aloneKeepsItsHints() {
        try (XiniAnalysis fixture = XiniAnalysis.open(VECTOR, VECTOR_TEXT, XiniLanguageFeatures.create(),
                new MapFileLoader().put(ANGLE, ANGLE_TEXT))) {
            assertThat(unused(fixture)).containsExactly("function `helper` is never used",
                    "function `idle` is never used");
        }
    }

    /**
     * Verifies that completion offers the items of a sibling part by their bare names, without an import.
     */
    @Test
    @DisplayName("completion offers a sibling's items without an import")
    void siblingItemsAreCompleted() {
        final String text = "#xini 1.1\n#module geo\n#scripts allow\n[a]\nd = ${ hel }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ANGLE, text, XiniLanguageFeatures.create(),
                new MapFileLoader().put(DOOR, DOOR_TEXT).put(VECTOR, VECTOR_TEXT))) {
            final CompletionList list = fixture.analysis().completion(
                    new FilePosition(fixture.file(), text.indexOf("hel") + 3), CompletionTrigger.invoked(),
                    Cancellation.none());
            final List<CompletionItem> helper = list.items().stream()
                    .filter(item -> item.label().startsWith("helper")).toList();
            assertThat(helper).isNotEmpty();
            assertThat(helper).allSatisfy(item -> {
                assertThat(item.additionalEdits()).isEmpty();
                assertThat(item.insertText()).startsWith("helper");
            });
        }
    }

    /**
     * Verifies that a part that calls a private function of its sibling has no error.
     */
    @Test
    @DisplayName("a part that calls a sibling's private function has no error")
    void siblingCallHasNoError() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ANGLE, ANGLE_TEXT,
                XiniLanguageFeatures.create(), new MapFileLoader().put(DOOR,
                        DOOR_TEXT).put(VECTOR,
                        VECTOR_TEXT))) {
            final List<String> errors = new ArrayList<>();
            for (final FileDiagnostic item : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
                if (item.diagnostic().severity() == Severity.ERROR) {
                    errors.add(item.diagnostic().code() + " " + item.diagnostic().message().toPlainString());
                }
            }
            assertThat(errors).isEmpty();
        }
    }

    /**
     * Verifies that the call of a sibling's function goes to its declaration.
     */
    @Test
    @DisplayName("a call of a sibling's function goes to its declaration")
    void siblingCallGoesToTheDeclaration() {
        final String text = ANGLE_TEXT;
        try (XiniAnalysis fixture = XiniAnalysis.open(ANGLE, text,
                XiniLanguageFeatures.create(), new MapFileLoader().put(DOOR,
                        DOOR_TEXT).put(VECTOR,
                        VECTOR_TEXT))) {
            final List<NavigationTarget> targets = fixture.analysis().definition(
                    new FilePosition(fixture.file(), text.indexOf("helper") + 1), Cancellation.none());
            assertThat(targets).hasSize(1);
            assertThat(targets.getFirst().file()).isEqualTo(fixture.file(VECTOR));
            final int name = VECTOR_TEXT.indexOf("helper");
            assertThat(targets.getFirst().focusRange()).isEqualTo(TextRange.of(name, name + "helper".length()));
        }
    }

    /**
     * Verifies that the rename of a private function renames its call in the sibling part.
     */
    @Test
    @DisplayName("a rename in one part renames the uses in its siblings")
    void renameReachesTheSiblings() {
        final String text = VECTOR_TEXT;
        try (XiniAnalysis fixture = XiniAnalysis.open(VECTOR, text,
                XiniLanguageFeatures.create(), disk())) {
            final RenameResult result = fixture.analysis().rename(
                    new FilePosition(fixture.file(), text.indexOf("helper") + 1), "assist", Cancellation.none());
            assertThat(result).isInstanceOf(RenameResult.Edits.class);
            final List<String> changes = new ArrayList<>();
            for (final FileId file : ((RenameResult.Edits) result).edit().files()) {
                final String written = file.equals(fixture.file()) ? text : ANGLE_TEXT;
                for (final TextReplacement change : ((RenameResult.Edits) result).edit().edits(file)) {
                    changes.add((file.equals(fixture.file()) ? "vector " : "angle ")
                            + written.substring(change.range().start(), change.range().end()) + " -> "
                            + change.newText());
                }
            }
            assertThat(changes).containsExactlyInAnyOrder("vector helper -> assist", "angle helper -> assist");
        }
    }
    /**
     * Verifies that a sibling's public types are offered behind the module name, not only the door's.
     */
    @Test
    @DisplayName("completion behind the module name offers the types of every file of the module")
    void moduleTypesOfEveryFileAreCompleted() {
        final String part = "#xini 1.1\n#module geo\n#scripts allow\nscript { pub struct Point { x: int } }\n";
        final String app = "#xini 1.1\n#include 'geo/module.xini'\np: geo:: = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/app.xini", app, XiniLanguageFeatures.create(),
                new MapFileLoader().put(DOOR, DOOR_TEXT).put(VECTOR, part).put(ANGLE, ANGLE_TEXT))) {
            assertThat(fixture.analysis().completion(new FilePosition(fixture.file(), app.indexOf("geo:: ") + 5),
                    CompletionTrigger.invoked(), Cancellation.none()).items())
                    .extracting(CompletionItem::label).contains("Point");
        }
    }

    /**
     * Verifies that a part whose door does not include it in this reading keeps its own messages and hover: the line
     * of the door stands in an inactive branch or after a section.
     */
    @Test
    @DisplayName("a part that its door does not include keeps its messages and hover")
    void partNotIncludedIsReadAlone() {
        final String part = "#xini 1.1\n#module geo\n#scripts allow\nscript {\nfn helper() -> int = \"x\";\n}\n";
        final String angle = "#include 'angle.xini'\n";
        final String vector = "#include 'vector.xini'\n";
        final List<String> doors = List.of(
                "#xini 1.1\n#module geo\n#if false\n" + vector + "#endif\n" + angle,
                "#xini 1.1\n#module geo\n#if defined(WIN)\n" + vector + "#endif\n" + angle,
                "#xini 1.1\n#module geo\n" + angle + "[s]\nk = 1\n" + vector);
        for (final String door : doors) {
            assertHelperIsChecked(part, door);
        }
    }

    /**
     * Verifies that a line of an active branch of the door still lists its part.
     */
    @Test
    @DisplayName("a part that an active branch of its door includes is read through the door")
    void partOfAnActiveBranchSeesItsSiblings() {
        final String door = "#xini 1.1\n#module geo\n#if true\n#include 'vector.xini'\n#include 'angle.xini'\n"
                + "#endif\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(VECTOR, VECTOR_TEXT, XiniLanguageFeatures.create(),
                new MapFileLoader().put(DOOR, door).put(ANGLE, ANGLE_TEXT))) {
            assertThat(unused(fixture)).containsExactly("function `idle` is never used");
        }
    }

    /**
     * Asserts that the wrong result of {@code helper} is reported and that its name has a hover.
     *
     * @param part the text of the part with the functions
     * @param door the text of the door
     */
    private static void assertHelperIsChecked(@NotNull final String part, @NotNull final String door) {
        try (XiniAnalysis fixture = XiniAnalysis.open(VECTOR, part, XiniLanguageFeatures.create(),
                new MapFileLoader().put(DOOR, door).put(ANGLE, ANGLE_TEXT))) {
            assertThat(fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE))
                    .as(door)
                    .extracting(item -> String.valueOf(item.diagnostic().code()))
                    .contains("XINI2301");
            assertThat(fixture.analysis().hover(new FilePosition(fixture.file(), part.indexOf("helper") + 1),
                    Cancellation.none())).as(door).isNotNull();
        }
    }

    /**
     * Returns the disk with the door and the part that calls {@code helper}.
     *
     * @return the disk
     */
    @NotNull
    static MapFileLoader disk() {
        return new MapFileLoader().put(DOOR, DOOR_TEXT).put(ANGLE, ANGLE_TEXT);
    }

    @Test
    @DisplayName("renaming the module name of a part renames every `#module` line and every path to the module")
    void moduleRenameChangesEveryFile() {
        final String angle = ANGLE_TEXT + "e = ${ geo::helper() }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(VECTOR, VECTOR_TEXT, XiniLanguageFeatures.create(),
                new MapFileLoader().put(DOOR, DOOR_TEXT).put(ANGLE, angle))) {
            final RenameResult result = fixture.analysis().rename(
                    new FilePosition(fixture.file(), VECTOR_TEXT.indexOf("geo") + 1), "shapes", Cancellation.none());
            assertThat(result).isInstanceOf(RenameResult.Edits.class);
            final List<FileId> files = new ArrayList<>(((RenameResult.Edits) result).edit().files());
            assertThat(files).containsExactlyInAnyOrder(fixture.file(DOOR), fixture.file(VECTOR),
                    fixture.file(ANGLE));
            assertThat(((RenameResult.Edits) result).edit().edits(fixture.file(ANGLE))).hasSize(2);
        }
    }

    /**
     * The door of the module {@code shop}, whose parts declare a struct and its methods apart.
     */
    static final String SHOP_DOOR = "file:///w/shop/module.xini";

    /**
     * The part that declares the struct and calls a method of it.
     */
    static final String SHOP_TYPES = "file:///w/shop/types.xini";

    /**
     * The text of the part with the struct.
     */
    static final String SHOP_TYPES_TEXT = "#xini 1.1\n#module shop\n#scripts allow\nscript {\n"
            + "struct Price { cents: int }\nfn doubled() -> int { Price { cents: 4 }.twice() }\n}\n";

    /**
     * The part whose {@code impl} block gives the struct its method.
     */
    static final String SHOP_METHODS = "file:///w/shop/methods.xini";

    /**
     * The text of the part with the method.
     */
    static final String SHOP_METHODS_TEXT = "#xini 1.1\n#module shop\n#scripts allow\nscript {\n"
            + "impl Price { fn twice(self) -> int { self.cents * 2 } }\n}\n";

    /**
     * Verifies that an {@code impl} block for a struct of a sibling part has no error.
     */
    @Test
    @DisplayName("an impl block for a sibling's struct has no error")
    void siblingImplHasNoError() {
        try (XiniAnalysis fixture = XiniAnalysis.open(SHOP_METHODS, SHOP_METHODS_TEXT,
                XiniLanguageFeatures.create(), shop())) {
            assertThat(errors(fixture)).isEmpty();
        }
    }

    /**
     * Verifies that the call of a method that a sibling part declares has no error and goes to the declaration.
     */
    @Test
    @DisplayName("a call of a method from a sibling's impl block goes to its declaration")
    void siblingMethodGoesToTheDeclaration() {
        try (XiniAnalysis fixture = XiniAnalysis.open(SHOP_TYPES, SHOP_TYPES_TEXT,
                XiniLanguageFeatures.create(), shop())) {
            assertThat(errors(fixture)).isEmpty();
            final List<NavigationTarget> targets = fixture.analysis().definition(
                    new FilePosition(fixture.file(), SHOP_TYPES_TEXT.indexOf("twice") + 1), Cancellation.none());
            assertThat(targets).hasSize(1);
            assertThat(targets.getFirst().file()).isEqualTo(fixture.file(SHOP_METHODS));
            final int name = SHOP_METHODS_TEXT.indexOf("twice");
            assertThat(targets.getFirst().focusRange()).isEqualTo(TextRange.of(name, name + "twice".length()));
        }
    }

    /**
     * Returns the files of the module {@code shop}.
     *
     * @return a loader with the door and both parts
     */
    @NotNull
    private static MapFileLoader shop() {
        return new MapFileLoader().put(SHOP_DOOR, "#xini 1.1\n#module shop\n#include 'types.xini'\n"
                + "#include 'methods.xini'\n").put(SHOP_TYPES, SHOP_TYPES_TEXT).put(SHOP_METHODS, SHOP_METHODS_TEXT);
    }

    /**
     * Returns the errors of the open document.
     *
     * @param fixture the open document
     * @return their codes and messages in the order of the file
     */
    @NotNull
    private static List<String> errors(@NotNull final XiniAnalysis fixture) {
        final List<String> errors = new ArrayList<>();
        for (final FileDiagnostic item : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
            if (item.diagnostic().severity() == Severity.ERROR) {
                errors.add(item.diagnostic().code() + " " + item.diagnostic().message().toPlainString());
            }
        }
        return errors;
    }

    /**
     * Returns the messages of the greyed names of the open document.
     *
     * @param fixture the open document
     * @return the messages in the order of the file
     */
    @NotNull
    private static List<String> unused(@NotNull final XiniAnalysis fixture) {
        final List<String> messages = new ArrayList<>();
        for (final FileDiagnostic item : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
            if ("XINI7202".equals(String.valueOf(item.diagnostic().code()))) {
                messages.add(item.diagnostic().message().toPlainString());
            }
        }
        return messages;
    }
}
