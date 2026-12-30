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
package de.splatgames.aether.xini.intellij.check;

import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;

/**
 * Checks that the IDE shows the inlay hints of the language server between the characters of a script.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class InlayHintChecks {

    /**
     * Text of a script with a variable whose type is not written and a call with literals.
     */
    @NotNull
    private static final String TEXT = """
            #xini 1
            #scripts allow
            script {
                fn spawn(count: int, loud: bool) -> int { count }
                fn run() -> int { let n = spawn(3, true); n }
            }
            """;

    /**
     * Check that counts the failures.
     */
    @NotNull
    private final LibraryIdeCheck check;

    /**
     * Creates the checks.
     *
     * @param check check that counts the failures
     */
    InlayHintChecks(@NotNull final LibraryIdeCheck check) {
        this.check = check;
    }

    /**
     * Runs the checks.
     *
     * @param project project with a running language server
     * @param directory directory of the project
     * @throws Exception if the IDE cannot answer
     */
    void check(@NotNull final Project project, @NotNull final Path directory) throws Exception {
        final Editor editor = LibraryIdeCheck.openText(project, directory.resolve("config/hints.xini"), TEXT);
        final List<String> expected = List.of("let n<>", "spawn(<>", "3, <>");
        this.check.expect("a script shows the names of parameters and the type of a variable",
                LibraryIdeCheck.await(() -> hints(editor).equals(expected)), hints(editor));

        // A line above moves the hints, and a type of its own makes one of them needless.
        WriteCommandAction.runWriteCommandAction(project, () -> {
            editor.getDocument().insertString(TEXT.indexOf("let n") + 5, ": int");
            editor.getDocument().insertString(TEXT.indexOf("script"), "// A comment.\n");
        });
        this.check.expect("the hints follow an edit",
                LibraryIdeCheck.await(() -> hints(editor).equals(List.of("spawn(<>", "3, <>"))), hints(editor));
    }

    /**
     * Returns the places of the hints in an editor.
     *
     * @param editor the editor
     * @return for each hint the characters in front of it, back to the last word, and {@code <>}
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static List<String> hints(@NotNull final Editor editor) throws Exception {
        return LibraryIdeCheck.read(() -> {
            final String text = editor.getDocument().getText();
            return editor.getInlayModel().getInlineElementsInRange(0, text.length()).stream()
                    .map(Inlay::getOffset)
                    .map(offset -> List.of("let n", "spawn(", "3, ").stream()
                            .filter(text.substring(0, offset)::endsWith).findFirst().orElse("at " + offset) + "<>")
                    .toList();
        });
    }
}
