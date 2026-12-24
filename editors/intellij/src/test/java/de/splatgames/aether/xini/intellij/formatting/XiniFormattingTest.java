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

package de.splatgames.aether.xini.intellij.formatting;

import com.intellij.openapi.util.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests what the formatting of the plugin asks for and says.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Formatting in the plugin")
class XiniFormattingTest {

    /**
     * Text with three lines of two characters and an empty last one.
     */
    private static final String TEXT = "aa\nbb\ncc\n";

    @Test
    @DisplayName("asks for whole lines, and for no lines when the whole text is meant")
    void lines() {
        assertNull(XiniFormattingService.lines(TEXT, List.of(new TextRange(0, 9))));
        assertNull(XiniFormattingService.lines("", List.of(new TextRange(0, 0))));
        assertLines(0, 0, new TextRange(1, 2));
        assertLines(1, 1, new TextRange(3, 6));
        assertLines(1, 2, new TextRange(4, 7));
        assertLines(1, 1, new TextRange(3, 3));
        assertLines(3, 3, new TextRange(9, 9));
        final List<int[]> two = XiniFormattingService.lines(TEXT, List.of(new TextRange(0, 1), new TextRange(6, 8)));
        assertArrayEquals(new int[] {0, 0}, two.get(0));
        assertArrayEquals(new int[] {2, 2}, two.get(1));
    }

    @Test
    @DisplayName("says why a text stays, and nothing when it changed as a whole")
    void messages() {
        assertNull(XiniFormattingTask.message(true, null));
        assertEquals("The layout is already right", XiniFormattingTask.message(false, null));
        assertEquals("Not formatted: line 2 has a syntax error",
                XiniFormattingTask.message(false, "line 2 has a syntax error"));
        assertEquals("Formatted only in part: line 2 has a syntax error",
                XiniFormattingTask.message(true, "line 2 has a syntax error"));
    }

    /**
     * Expects the lines of one part.
     *
     * @param first its first line
     * @param last its last line
     * @param range the part
     */
    private static void assertLines(final int first, final int last, final TextRange range) {
        assertArrayEquals(new int[] {first, last}, XiniFormattingService.lines(TEXT, List.of(range)).getFirst());
    }
}
