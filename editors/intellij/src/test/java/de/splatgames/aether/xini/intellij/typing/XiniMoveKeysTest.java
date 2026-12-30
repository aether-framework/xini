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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Presses the keys of <em>Move Statement</em> in an editor, with one caret and with several.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniMoveKeysTest extends EditorTest {

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("several carets move their lines as one block")
    @CsvSource(textBlock = """
            'a = 1|\nb = 2|\nc = 3\n',        'c = 3\na = 1|\nb = 2|\n'
            '|a = 1\n|b = 2\nc = 3\n',        'c = 3\n|a = 1\n|b = 2\n'
            'a = [1|, 2|]\nb = 2\nc = 3\n',   'b = 2\na = [1|, 2|]\nc = 3\n'
            'z = 0\na = 1|\nb = 2|\nc = 3\n', 'z = 0\nc = 3\na = 1|\nb = 2|\n'
            """)
    void together(@NotNull final String text, @NotNull final String moved) {
        this.open("a.xini", text);
        this.perform(IdeActions.ACTION_MOVE_STATEMENT_DOWN_ACTION);

        assertEquals(moved, this.shown());
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("several carets move nothing when they cannot move as one block")
    @CsvSource(textBlock = """
            'a = 1\nb = 2|\nc = 3|\n'
            'a = 1|\nb = 2\nc = 3|\nd = 4\n'
            '[s]\nx = 1|\n\n[t]\ny = 1|\nz = 1\n'
            'a = 1|\n\nb = 2\n|\nc = 3\n'
            """)
    void notAtAll(@NotNull final String text) {
        this.open("a.xini", text);
        this.perform(IdeActions.ACTION_MOVE_STATEMENT_DOWN_ACTION);

        assertEquals(text, this.shown());
    }

    @Test
    @DisplayName("several carets move up as one block")
    void up() {
        this.open("a.xini", "a = 1\nb = 2|\nc = 3|\n");
        this.perform(IdeActions.ACTION_MOVE_STATEMENT_UP_ACTION);

        assertEquals("b = 2|\nc = 3|\na = 1\n", this.shown());
    }

    @Test
    @DisplayName("a file without a final line break gets none from a move")
    void lastLine() {
        this.open("a.xini", "a = 1\nb = 2|");
        this.perform(IdeActions.ACTION_MOVE_STATEMENT_UP_ACTION);

        assertEquals("b = 2|\na = 1", this.shown());

        this.perform(IdeActions.ACTION_MOVE_STATEMENT_DOWN_ACTION);

        assertEquals("a = 1\nb = 2|", this.shown());
        this.undo();
        this.undo();

        assertEquals("a = 1\nb = 2|", this.shown());
    }
}
