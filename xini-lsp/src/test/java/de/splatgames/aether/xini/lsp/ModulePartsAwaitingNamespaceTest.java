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
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the editor at the shared namespace of a module of several files.
 *
 * <p>WAITING FOR THE MODEL AND THE SCRIPT CHECKER: these cases are red until the module table accepts a door with its
 * parts (no {@code XINI1502} for a listed part) and the script checker resolves a sibling part's item like an item of
 * the file itself (no {@code XINI2201}). The editor's side is written against that behaviour; nothing here is
 * disabled. The fixtures are those of {@link ModulePartsInEditorTest}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class ModulePartsAwaitingNamespaceTest {

    /**
     * Verifies that a part that calls a private function of its sibling has no error.
     */
    @Test
    @DisplayName("a part that calls a sibling's private function has no error")
    void siblingCallHasNoError() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ModulePartsInEditorTest.ANGLE, ModulePartsInEditorTest.ANGLE_TEXT,
                XiniLanguageFeatures.create(), new MapFileLoader().put(ModulePartsInEditorTest.DOOR,
                        ModulePartsInEditorTest.DOOR_TEXT).put(ModulePartsInEditorTest.VECTOR,
                        ModulePartsInEditorTest.VECTOR_TEXT))) {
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
        final String text = ModulePartsInEditorTest.ANGLE_TEXT;
        try (XiniAnalysis fixture = XiniAnalysis.open(ModulePartsInEditorTest.ANGLE, text,
                XiniLanguageFeatures.create(), new MapFileLoader().put(ModulePartsInEditorTest.DOOR,
                        ModulePartsInEditorTest.DOOR_TEXT).put(ModulePartsInEditorTest.VECTOR,
                        ModulePartsInEditorTest.VECTOR_TEXT))) {
            final List<NavigationTarget> targets = fixture.analysis().definition(
                    new FilePosition(fixture.file(), text.indexOf("helper") + 1), Cancellation.none());
            assertThat(targets).hasSize(1);
            assertThat(targets.getFirst().file()).isEqualTo(fixture.file(ModulePartsInEditorTest.VECTOR));
            final int name = ModulePartsInEditorTest.VECTOR_TEXT.indexOf("helper");
            assertThat(targets.getFirst().focusRange()).isEqualTo(TextRange.of(name, name + "helper".length()));
        }
    }

    /**
     * Verifies that the rename of a private function renames its call in the sibling part.
     */
    @Test
    @DisplayName("a rename in one part renames the uses in its siblings")
    void renameReachesTheSiblings() {
        final String text = ModulePartsInEditorTest.VECTOR_TEXT;
        try (XiniAnalysis fixture = XiniAnalysis.open(ModulePartsInEditorTest.VECTOR, text,
                XiniLanguageFeatures.create(), ModulePartsInEditorTest.disk())) {
            final RenameResult result = fixture.analysis().rename(
                    new FilePosition(fixture.file(), text.indexOf("helper") + 1), "assist", Cancellation.none());
            assertThat(result).isInstanceOf(RenameResult.Edits.class);
            final List<String> changes = new ArrayList<>();
            for (final FileId file : ((RenameResult.Edits) result).edit().files()) {
                final String written = file.equals(fixture.file()) ? text : ModulePartsInEditorTest.ANGLE_TEXT;
                for (final TextReplacement change : ((RenameResult.Edits) result).edit().edits(file)) {
                    changes.add((file.equals(fixture.file()) ? "vector " : "angle ")
                            + written.substring(change.range().start(), change.range().end()) + " -> "
                            + change.newText());
                }
            }
            assertThat(changes).containsExactlyInAnyOrder("vector helper -> assist", "angle helper -> assist");
        }
    }
}
