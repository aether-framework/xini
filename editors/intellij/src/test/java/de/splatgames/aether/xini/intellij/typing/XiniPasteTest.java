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
import com.intellij.openapi.ide.CopyPasteManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.awt.datatransfer.StringSelection;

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
}
