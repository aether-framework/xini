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

package de.splatgames.aether.xini.intellij.typing;

import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.psi.PsiDocumentManager;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.intellij.lang.SampleFiles;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the comment action with the files of the repository.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Commenting the files of the repository")
@Timeout(value = 15, unit = TimeUnit.MINUTES)
class XiniCommentRoundTripTest extends EditorTest {

    @Test
    @DisplayName("all lines and then again gives the same text")
    void allLines() {
        this.open("a.ini", "");
        this.asXini("ini");
        // Opening a file costs more than both comments, so the files of one extension follow each other in one editor.
        int changed = 0;
        for (final String extension : List.of(".ini", ".xini")) {
            this.open("a" + extension, "");
            changed += this.eachText(extension);
        }
        assertTrue(changed >= 1_000, "only " + changed + " files were commented");
    }

    /**
     * Comments every different file with an extension in the open editor and takes the comments away again.
     *
     * @param extension extension of the files with its dot
     * @return the number of files that the first comment changed
     */
    private int eachText(@NotNull final String extension) {
        final Set<String> seen = new HashSet<>();
        int changed = 0;
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            // The action sees the text and the extension only, so the same text again would tell nothing new.
            if (!sample.name().endsWith(extension) || !seen.add(sample.text())) {
                continue;
            }
            if (sample.text().trim().isEmpty()) {
                // The platform's action fails in every language when blanks other than its own are all there is.
                continue;
            }
            this.write(sample.text(), 0, sample.text().length());
            assertDoesNotThrow(() -> this.perform(IdeActions.ACTION_COMMENT_LINE), sample::path);
            if (this.text().length() <= sample.text().length()) {
                continue;
            }
            changed++;
            this.run(() -> this.editor().getSelectionModel().setSelection(0,
                    this.editor().getDocument().getTextLength()));
            this.perform(IdeActions.ACTION_COMMENT_LINE);
            assertEquals(sample.text(), this.text(), sample::path);
        }
        return changed;
    }

    @Test
    @DisplayName("one entry or item adds no syntax error")
    void eachItem() {
        int commented = 0;
        for (final SampleFiles.Sample sample : SampleFiles.tenWithoutErrors()) {
            for (final SyntaxNode item : items(sample)) {
                this.open("a.xini", "");
                this.write(sample.text(), item.range().start(), item.range().end());
                this.perform(IdeActions.ACTION_COMMENT_LINE);
                assertEquals(0, sample.errorNodes(this.text()), () -> sample.path() + ":\n" + this.text());
                commented++;
            }
        }
        assertTrue(commented >= 10, "only " + commented + " items were commented");
    }

    @Test
    @DisplayName("one entry or item of a file with missing brackets loses no text")
    void eachItemOfBrokenFile() {
        final SampleFiles.Sample sample = SampleFiles.all().stream()
                .filter((@NotNull final SampleFiles.Sample file) -> file.path().replace('\\', '/')
                        .endsWith("/tooling/fixes/bracket-missing-in-values/input.xini"))
                .findFirst().orElseThrow();
        int commented = 0;
        for (final SyntaxNode item : items(sample)) {
            this.open("a.xini", "");
            this.write(sample.text(), item.range().start(), item.range().end());
            this.perform(IdeActions.ACTION_COMMENT_LINE);
            assertNotEquals(sample.text(), this.text());
            this.assertKeeps(sample.text());
            // Below an open bracket the new comment can belong to the script, and then it gets one more.
            this.perform(IdeActions.ACTION_COMMENT_LINE);
            this.assertKeeps(sample.text());
            commented++;
        }
        assertTrue(commented >= 5, "only " + commented + " items were commented");
    }

    /**
     * Checks that every line of a text is still there, with nothing but a comment before it.
     *
     * @param before the text before the action
     */
    private void assertKeeps(@NotNull final String before) {
        final List<String> lines = before.lines().toList();
        final List<String> now = this.text().lines().toList();
        assertEquals(lines.size(), now.size(), this::text);
        for (int line = 0; line < lines.size(); line++) {
            final String kept = lines.get(line);
            final String found = now.get(line);
            assertTrue(found.endsWith(kept), this::text);
            assertTrue(List.of("", "; ", "// ", "// ; ").contains(found.substring(0, found.length() - kept.length())),
                    this::text);
        }
    }

    /**
     * Finds what a user would comment as one piece.
     *
     * @param sample file to search
     * @return its entries, functions and units
     */
    @NotNull
    private static List<SyntaxNode> items(@NotNull final SampleFiles.Sample sample) {
        final List<SyntaxNode> items = new ArrayList<>();
        for (final SyntaxNode node : sample.parse().descendants()) {
            final XiniKind kind = XiniKind.KINDS.require(node.kind());
            if (kind == XiniKind.ENTRY || kind == XiniKind.FN_ITEM || kind == XiniKind.UNIT_DECLARATION) {
                items.add(node);
            }
        }
        return items;
    }

    /**
     * Fills the editor and selects a part of the text.
     *
     * @param text the text
     * @param start offset of the selection
     * @param end offset behind the selection
     */
    private void write(@NotNull final String text, final int start, final int end) {
        this.run(() -> {
            WriteCommandAction.runWriteCommandAction(this.ide().getProject(),
                    () -> this.editor().getDocument().setText(text));
            PsiDocumentManager.getInstance(this.ide().getProject()).commitAllDocuments();
            this.editor().getSelectionModel().setSelection(start, end);
        });
    }
}
