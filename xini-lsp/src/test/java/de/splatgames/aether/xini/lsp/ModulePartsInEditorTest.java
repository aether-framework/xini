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
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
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
     * Returns the disk with the door and the part that calls {@code helper}.
     *
     * @return the disk
     */
    @NotNull
    static MapFileLoader disk() {
        return new MapFileLoader().put(DOOR, DOOR_TEXT).put(ANGLE, ANGLE_TEXT);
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
