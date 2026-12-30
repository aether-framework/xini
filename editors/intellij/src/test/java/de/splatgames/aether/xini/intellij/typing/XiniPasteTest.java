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

import com.intellij.codeInsight.CodeInsightSettings;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.ide.CopyPasteManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.awt.datatransfer.StringSelection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests text pasted into a comment.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Pasting several lines")
class XiniPasteTest extends EditorTest {

    @ParameterizedTest
    @DisplayName("goes on with the comment they are pasted into, and changes nothing elsewhere")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            `; |`#                  `a^b`#      `; a^; b|`
            `;|`#                   `a^b`#      `;a^;b|`
            `# |`#                  `a^b`#      `# a^# b|`
            `/// |`#                `a^b`#      `/// a^/// b|`
            `//! See [k] |`#        `a^b`#      `//! See [k] a^//! b|`
            `; x |y`#               `a^b`#      `; x a^; b|y`
            `k = 1 ; |`#            `a^b`#      `k = 1 ; a^; b|`
            `k = [^  ; |^]`#        `a^b`#      `k = [^  ; a^  ; b|^]`
            `k = ${^  // |^}`#      `a^  b`#    `k = ${^  // a^  // b|^}`
            `; |`#                  `a^; b`#    `; a^; b|`
            `; |`#                  `a^`#       `; a^|`
            `; |x`#                 `a^`#       `; a^; |x`
            `; |`#                  `a^^b`#     `; a^;^; b|`
            `k = ${^  /* |^  */}`#  `a^b`#      `k = ${^  /* a^b|^  */}`
            `|; x`#                 `a^b`#      `a^b|; x`
            `k = |`#                `a^b`#      `k = a^b|`
            """)
    void continuesTheComment(final String before, final String pasted, final String after) {
        this.open("a.xini", before.replace('^', '\n'));
        CopyPasteManager.getInstance().setContents(new StringSelection(pasted.replace('^', '\n')));
        this.perform(IdeActions.ACTION_EDITOR_PASTE);
        assertEquals(after.replace('^', '\n'), this.shown());
    }

    @ParameterizedTest
    @DisplayName("takes its place in a list or a map whose closing bracket is still missing")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            `k = {^    |`#                  `a = 1,^b = 2`#     `k = {^    a = 1,^    b = 2|`
            `k = {|`#                       `a = 1,^b = 2`#     `k = {a = 1,^    b = 2|`
            `k = {^    a = 1,^    |`#       `b = 2,^c = 3`#     `k = {^    a = 1,^    b = 2,^    c = 3|`
            `k = [^    |`#                  `1,^2`#             `k = [^    1,^    2|`
            `[a]^k = [1^|`#                 `b = 2^  c = 3`#    `[a]^k = [1^b = 2^  c = 3|`
            `[a]^k = [1^|`#                 `  b = 2^  c = 3`#  `[a]^k = [1^  b = 2^  c = 3|`
            `[a]^k = [1^  b = 2^  |`#       `c = 3^ d = 4`#     `[a]^k = [1^  b = 2^  c = 3^   d = 4|`
            `[a]^k = [1^    |`#             `c = 3^d = 4`#      `[a]^k = [1^    c = 3^    d = 4|`
            `k = [^    [a]^    |`#          `[b]^[c]`#          `k = [^    [a]^    [b]^    [c]|`
            `k = [^    [a]^    |`#          `[b]^^[c]^d = 1`#   `k = [^    [a]^    [b]^^[c]^d = 1|`
            `k = [^    |`#  `1,^2^^b = 3^[s]^c = 4^`#  `k = [^    1,^    2^^    b = 3^[s]^c = 4^|`
            `k = [|`#       `1,^2^^[s]^c = 4^`#        `k = [1,^    2^^[s]^c = 4^|`
            `k = [^    |`#  `[a],^^[b]^]^`#            `k = [^    [a],^^    [b]^]^|`
            `[a]^k = [1^  b = 2^    |`#  `c = 3^  d = 4^e = 5`#  `[a]^k = [1^  b = 2^    c = 3^      d = 4^    e = 5|`
            `[a]^k = [1^  b = 2^  |`#    `  c = 3^d = 4`#        `[a]^k = [1^  b = 2^    c = 3^  d = 4|`
            `k = [^    |`#  `[1],^^[2],^[3]`#          `k = [^    [1],^^    [2],^    [3]|`
            `k = [^    |`#  `[1],^^["x"]`#             `k = [^    [1],^^    ["x"]|`
            `k = [^    |`#  `1,^^["x"]`#               `k = [^    1,^^    ["x"]|`
            `k = [^    |`#  `[a], ; one^^[b]`#         `k = [^    [a], ; one^^    [b]|`
            `k = [^    |^b = 3`#  `[a],^^[b]`#         `k = [^    [a],^^    [b]|^b = 3`
            `k = [^    |`#  `1,^2,^^[s]^c = 4`#        `k = [^    1,^    2,^^[s]^c = 4|`
            `k = [^    |`#  `[1],^^[s]^^; c^c = 4`#    `k = [^    [1],^^[s]^^; c^c = 4|`
            """)
    void takesItsPlaceInAnOpenValue(final String before, final String pasted, final String after) {
        this.open("a.xini", before.replace('^', '\n'));
        CopyPasteManager.getInstance().setContents(new StringSelection(pasted.replace('^', '\n')));
        this.perform(IdeActions.ACTION_EDITOR_PASTE);
        assertEquals(after.replace('^', '\n'), this.shown());
    }

    @ParameterizedTest
    @DisplayName("moves the lines behind the first one to the column of the caret within a text")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            `k = \"""^    a^    |^    \"""`#             `k = \"""^    a^    x^    y|^    \"""`
            `k = \"""^    |^    \"""`#                   `k = \"""^    x^    y|^    \"""`
            `k = '''^    a^    |^    '''`#             `k = '''^    a^    x^    y|^    '''`
            `k = [^    \"""^    |^    \"""^]`#           `k = [^    \"""^    x^    y|^    \"""^]`
            `k = [^    '''^    |^    '''^]`#           `k = [^    '''^    x^    y|^    '''^]`
            `k = ${^    \"""^    |^    \"""^}`#          `k = ${^    \"""^    x^    y|^    \"""^}`
            `k = ${^    '''^    |^    '''^}`#          `k = ${^    '''^    x^    y|^    '''^}`
            `k = \"""^    \\{ b }|^    \"""`#           `k = \"""^    \\{ b }x^          y|^    \"""`
            `k = ${^    \"""^    \\{ b }|^    \"""^}`#  `k = ${^    \"""^    \\{ b }x^          y|^    \"""^}`
            `k = \"""^    |\\{ b }^    \"""`#           `k = \"""^    x^    y|\\{ b }^    \"""`
            `k = ${^    let a = "x|y";^}`#              `k = ${^    let a = "xx^              y|y";^}`
            """)
    void keepsTheColumnWithinAText(final String before, final String after) {
        final CodeInsightSettings settings = CodeInsightSettings.getInstance();
        final int known = settings.REFORMAT_ON_PASTE;
        try {
            for (final int mode : List.of(CodeInsightSettings.INDENT_BLOCK, CodeInsightSettings.INDENT_EACH_LINE,
                    CodeInsightSettings.REFORMAT_BLOCK)) {
                settings.REFORMAT_ON_PASTE = mode;
                this.open("a.xini", before.replace('^', '\n'));
                CopyPasteManager.getInstance().setContents(new StringSelection("x\ny"));
                this.perform(IdeActions.ACTION_EDITOR_PASTE);
                assertEquals(after.replace('^', '\n'), this.shown(), () -> "setting " + mode);
            }
            settings.REFORMAT_ON_PASTE = CodeInsightSettings.NO_REFORMAT;
            this.open("a.xini", before.replace('^', '\n'));
            CopyPasteManager.getInstance().setContents(new StringSelection("x\ny"));
            this.perform(IdeActions.ACTION_EDITOR_PASTE);
            assertEquals(before.replace('^', '\n').replace("|", "x\ny|"), this.shown());
        } finally {
            settings.REFORMAT_ON_PASTE = known;
        }
    }
}
