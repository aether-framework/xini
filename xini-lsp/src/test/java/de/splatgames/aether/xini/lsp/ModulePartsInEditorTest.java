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
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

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
     * The door of the module {@code geo} that a file outside the module uses.
     */
    static final String USED_DOOR = "file:///w/lib/geo/module.xini";

    /**
     * The text of the used door.
     */
    static final String USED_DOOR_TEXT = "#xini 1.1\n#module geo\n#include 'shapes.xini'\n#include 'sizes.xini'\n";

    /**
     * The part with a public function and a public unit.
     */
    static final String USED_SHAPES = "file:///w/lib/geo/shapes.xini";

    /**
     * The text of the part with the function and the unit.
     */
    static final String USED_SHAPES_TEXT = "#xini 1.1\n#module geo\n#scripts allow\n"
            + "script { pub fn helper() -> int = 1; }\npub unit Ticks { t = 1, sec = 20t }\n";

    /**
     * The part with a section that other files read.
     */
    static final String USED_SIZES = "file:///w/lib/geo/sizes.xini";

    /**
     * The text of the part with the section.
     */
    static final String USED_SIZES_TEXT = "#xini 1.1\n#module geo\n[area]\nsize = 4\n";

    /**
     * The file outside the module that names it in a {@code use}, a script path, an annotation and a read.
     */
    static final String USER = "file:///w/app.xini";

    /**
     * The text of the file outside the module.
     */
    static final String USER_TEXT = "#xini 1.1\n#scripts allow\n#include 'lib/geo/module.xini'\n"
            + "script { use geo::helper; fn g() -> int = helper(); }\n[a]\nd = ${ geo::helper() }\n"
            + "t: geo::Ticks = 3t\nr = ${ geo::area.size }\n";

    /**
     * Verifies that the module name in front of a {@code ::} renames the module as its {@code #module} line does.
     *
     * @param marker the text whose {@code geo} holds the caret
     */
    @ParameterizedTest(name = "{0}")
    @DisplayName("the module name of a path renames the module like its `#module` line")
    @ValueSource(strings = {"use geo::", "${ geo::helper", "t: geo::", "${ geo::area"})
    void modulePathRenamesTheModule(@NotNull final String marker) {
        try (XiniAnalysis fixture = XiniAnalysis.open(USER, USER_TEXT, XiniLanguageFeatures.create(), used())) {
            final int caret = USER_TEXT.indexOf(marker) + marker.indexOf("geo") + 1;
            assertThat(fixture.analysis().prepareRename(new FilePosition(fixture.file(), caret), Cancellation.none()))
                    .isInstanceOfSatisfying(RenameTarget.class, target -> assertThat(target.range())
                            .isEqualTo(TextRange.of(caret - 1, caret + 2)));
            final RenameResult result = fixture.analysis().rename(new FilePosition(fixture.file(), caret), "shapes",
                    Cancellation.none());
            assertThat(changes(fixture, result)).containsExactlyInAnyOrder(
                    "module.xini 18 geo -> shapes", "shapes.xini 18 geo -> shapes", "sizes.xini 18 geo -> shapes",
                    "app.xini 69 geo -> shapes", "app.xini 121 geo -> shapes", "app.xini 140 geo -> shapes",
                    "app.xini 163 geo -> shapes");
        }
    }

    /**
     * Verifies that the module name of a library or an unknown module is not offered for a rename.
     *
     * @param text the text of the open file
     * @param marker the module name that holds the caret
     */
    @ParameterizedTest(name = "{1}")
    @DisplayName("the module name of a library or an unknown module cannot be renamed")
    @CsvSource(delimiter = '~', value = {
            "#xini 1.1\\n#scripts allow\\nscript { extern clock; fn f() -> int = clock::now().year(); }\\n~clock::now",
            "#xini 1.1\\n#scripts allow\\n[a]\\nd = ${ nope::helper() }\\n~nope::",
            "#xini 1.1\\n#scripts allow\\n#include 'lib/geo/module.xini'\\nt: nope::Ticks = 3t\\n~nope::"})
    void foreignModuleIsNotRenamed(@NotNull final String text, @NotNull final String marker) {
        final String unescaped = text.replace("\\n", "\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(USER, unescaped, XiniLanguageFeatures.create(), used())) {
            final FilePosition caret = new FilePosition(fixture.file(), unescaped.indexOf(marker) + 1);
            assertThat(fixture.analysis().prepareRename(caret, Cancellation.none()))
                    .isNotInstanceOf(RenameTarget.class);
            assertThat(fixture.analysis().rename(caret, "other", Cancellation.none()))
                    .isNotInstanceOf(RenameResult.Edits.class);
        }
    }

    /**
     * Returns the files of the module {@code geo} that a file outside it uses.
     *
     * @return a loader with the door, both parts and the file outside
     */
    @NotNull
    private static MapFileLoader used() {
        return new MapFileLoader().put(USED_DOOR, USED_DOOR_TEXT).put(USED_SHAPES, USED_SHAPES_TEXT)
                .put(USED_SIZES, USED_SIZES_TEXT).put(USER, USER_TEXT);
    }

    /**
     * Describes the changes of a rename as file name, offset, replaced text and new text.
     *
     * @param fixture the open document
     * @param result the result of the rename
     * @return one line per change
     */
    @NotNull
    private static List<String> changes(@NotNull final XiniAnalysis fixture, @NotNull final RenameResult result) {
        assertThat(result).isInstanceOf(RenameResult.Edits.class);
        final List<String> changes = new ArrayList<>();
        for (final String uri : List.of(USED_DOOR, USED_SHAPES, USED_SIZES, USER)) {
            final String written = switch (uri) {
                case USED_DOOR -> USED_DOOR_TEXT;
                case USED_SHAPES -> USED_SHAPES_TEXT;
                case USED_SIZES -> USED_SIZES_TEXT;
                default -> USER_TEXT;
            };
            final FileId file = fixture.file(uri);
            if (file == null) {
                // a file that the host never saw has no change
                continue;
            }
            for (final TextReplacement change : ((RenameResult.Edits) result).edit().edits(file)) {
                changes.add(uri.substring(uri.lastIndexOf('/') + 1) + " " + change.range().start() + " "
                        + written.substring(change.range().start(), change.range().end()) + " -> "
                        + change.newText());
            }
        }
        return changes;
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
