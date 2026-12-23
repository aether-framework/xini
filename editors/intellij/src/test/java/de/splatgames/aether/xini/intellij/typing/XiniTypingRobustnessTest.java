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
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.codeStyle.lineIndent.LineIndentProvider;
import de.splatgames.aether.xini.intellij.lang.SampleFiles;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that no key fails in an unfinished, a deeply nested and a read-only file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Typing in any text")
@Timeout(value = 5, unit = TimeUnit.MINUTES)
class XiniTypingRobustnessTest extends EditorTest {

    /**
     * Keys that do more than write their character.
     */
    private static final String KEYS = "\"'[{()}]\n";

    /**
     * Number of characters between two unfinished versions of a file.
     */
    private static final int STEP = 5;

    @Test
    @DisplayName("works at the end of each beginning of ten files")
    void unfinishedFiles() {
        this.open("a.xini", "");
        int typed = 0;
        for (final SampleFiles.Sample sample : SampleFiles.ten()) {
            for (int end = 0; end <= sample.text().length(); end += STEP) {
                final String text = sample.text().substring(0, end);
                final char key = KEYS.charAt(typed++ % KEYS.length());
                this.run(() -> {
                    WriteAction.run(() -> this.editor().getDocument().setText(text));
                    this.editor().getCaretModel().moveToOffset(text.length());
                    this.ide().type(key);
                });
                assertTrue(this.text().startsWith(text.stripTrailing()),
                        () -> sample.path() + " lost text after " + text.length());
                // Whatever the key added, Backspace behind it must not fail either.
                this.press("\b");
            }
        }
        assertTrue(typed >= 500, "only " + typed + " keys were pressed");
    }

    @Test
    @DisplayName("works in an empty file")
    void emptyFile() {
        for (final char key : KEYS.toCharArray()) {
            this.open("a.xini", "|");
            this.press(String.valueOf(key));
            assertTrue(this.text().indexOf(key) >= 0, () -> "nothing was typed for " + (int) key);
            this.press("\b\b");
        }
        this.open("a.xini", "|");
        this.perform(IdeActions.ACTION_COMMENT_BLOCK);
        assertEquals("", this.text());
    }

    @Test
    @DisplayName("leaves the line alone when the open bracket is too far away")
    void deepNesting() {
        this.open("a.xini", "k = " + "[\n".repeat(5_000) + "|\n");
        this.press("]");
        assertTrue(this.shown().endsWith("[\n]|\n"));

        this.open("b.xini", "  k = [\n" + "1,\n".repeat(XiniTypingContext.MAX_TOKENS) + "|\n");
        this.press("]");
        assertTrue(this.shown().endsWith("1,\n]|\n"));
        this.run(() -> assertSame(LineIndentProvider.DO_NOT_ADJUST, new XiniLineIndentProvider().getLineIndent(
                this.ide().getProject(), this.editor(), XiniPsiLanguage.INSTANCE,
                this.editor().getCaretModel().getOffset() - 1)));
    }

    @Test
    @DisplayName("changes nothing in a read-only file")
    void readOnly() throws IOException {
        this.open("a.xini", "k = [|]\n");
        this.<IOException>run(() -> {
            final VirtualFile file = this.ide().getFile().getVirtualFile();
            WriteAction.run(() -> file.setWritable(false));
            try {
                this.ide().performEditorAction(IdeActions.ACTION_COMMENT_LINE);
                this.ide().type("\n");
            } finally {
                WriteAction.run(() -> file.setWritable(true));
            }
        });
        assertEquals("k = [|]\n", this.shown());
    }
}
