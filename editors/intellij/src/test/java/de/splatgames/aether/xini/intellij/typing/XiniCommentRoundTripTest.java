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
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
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

    /**
     * Tokens that go over several lines, whose files are all commented.
     */
    private static final Pattern LONG_TOKEN = Pattern.compile("\"\"\"|'''|/\\*");

    /**
     * Files with other tokens only that are commented.
     */
    private static final int OTHERS = 400;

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
        assertTrue(changed >= 500, "only " + changed + " files were commented");
    }

    /**
     * Comments different files with an extension in the open editor and takes the comments away again: all with a long
     * token, and others in an order that is the same in each run.
     *
     * @param extension extension of the files with its dot
     * @return the number of files that the first comment changed
     */
    private int eachText(@NotNull final String extension) {
        final Set<String> seen = new HashSet<>();
        int changed = 0;
        int others = 0;
        final List<SampleFiles.Sample> samples = new ArrayList<>(SampleFiles.all());
        Collections.shuffle(samples, new Random(20_261_224));
        for (final SampleFiles.Sample sample : samples) {
            // The action sees the text and the extension only, so the same text again would tell nothing new.
            if (!sample.name().endsWith(extension) || !seen.add(sample.text())) {
                continue;
            }
            // Each line costs the editor more than the action, and most files consist of the same sorts of lines.
            if (!LONG_TOKEN.matcher(sample.text()).find() && others++ >= OTHERS) {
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
        for (final SampleFiles.Sample sample : SampleFiles.ten()) {
            final SyntaxNode whole = sample.parse();
            final int errors = errors(whole);
            for (final SyntaxNode item : whole.descendants()) {
                final XiniKind kind = XiniKind.KINDS.require(item.kind());
                if (kind != XiniKind.ENTRY && kind != XiniKind.FN_ITEM && kind != XiniKind.UNIT_DECLARATION) {
                    continue;
                }
                this.open("a.xini", "");
                this.write(sample.text(), item.range().start(), item.range().end());
                this.perform(IdeActions.ACTION_COMMENT_LINE);
                assertTrue(errors(sample.parse(this.text())) <= errors, () -> sample.path() + ":\n" + this.text());
                commented++;
            }
        }
        assertTrue(commented >= 10, "only " + commented + " items were commented");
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

    /**
     * Counts the syntax errors of a tree.
     *
     * @param root root of the tree
     * @return the number of its error nodes
     */
    private static int errors(@NotNull final SyntaxNode root) {
        int errors = 0;
        for (final SyntaxNode node : root.descendants()) {
            if (XiniKind.KINDS.require(node.kind()) == XiniKind.ERROR) {
                errors++;
            }
        }
        return errors;
    }
}
