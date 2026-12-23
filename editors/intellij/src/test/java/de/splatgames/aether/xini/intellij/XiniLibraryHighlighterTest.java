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

package de.splatgames.aether.xini.intellij;

import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.xini.intellij.lang.XiniEditorLexer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that the colours of an index cover a library text without a gap.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniLibraryHighlighterTest {

    /**
     * Highlighter of the text {@code box} of the fixture.
     */
    private final XiniLibraryHighlighter highlighter =
            new XiniLibraryHighlighter(XiniLibraryIndexTest.fixture("box"));

    @Test
    @DisplayName("gives each token its colour and leaves the text between them plain")
    void coloursTokens() {
        final List<String> colours = this.split(LibraryFixture.text("box"), 0, 121);

        assertEquals(List.of("0-5 XINI_DIRECTIVE", "5-10 -", "10-17 XINI_DIRECTIVE", "17-62 -",
                "62-65 XINI_BUILTIN_TYPE", "65-68 -", "68-72 XINI_KEYWORD", "72-73 -", "73-76 XINI_BUILTIN_TYPE",
                "76-81 -", "81-83 XINI_KEYWORD", "83-84 -", "84-88 XINI_FUNCTION_DECLARATION", "88-89 -", "89-92 -",
                "92-94 -", "94-97 XINI_BUILTIN_TYPE", "97-121 -"), colours);
    }

    @Test
    @DisplayName("covers every part of the text without a gap or an overlap")
    void coversEveryPart() {
        final String text = LibraryFixture.text("box");
        for (int start = 0; start <= text.length(); start++) {
            for (final int end : new int[] {Math.min(start + 7, text.length()), text.length()}) {
                final Lexer lexer = this.highlighter.getHighlightingLexer();
                lexer.start(text, start, end, 0);
                int position = start;
                while (lexer.getTokenType() != null) {
                    assertEquals(position, lexer.getTokenStart());
                    assertTrue(lexer.getTokenEnd() > position, "empty token at " + position);
                    position = lexer.getTokenEnd();
                    lexer.advance();
                }
                assertEquals(end, position, "from " + start);
                assertEquals(end, lexer.getBufferEnd());
                assertEquals(0, lexer.getState());
            }
        }
    }

    @Test
    @DisplayName("shows another text as one plain token")
    void leavesAnotherTextPlain() {
        assertEquals(List.of("0-5 -"), this.split("fn a(", 0, 5));
        assertEquals(List.of(), this.split("", 0, 0));
    }

    @Test
    @DisplayName("has one element type for each colour and creates none later")
    void elementTypesAreShared() {
        final XiniLibraryIndex.Token token = new XiniLibraryIndex.Token(0, 1, "keyword", List.of());
        final IElementType type = XiniLibraryHighlighter.typeOf(token);

        assertSame(type, XiniLibraryHighlighter.typeOf(
                new XiniLibraryIndex.Token(4, 9, "keyword", List.of("static"))));
        assertNotEquals(type, XiniLibraryHighlighter.PLAIN);
        assertArrayEquals(new TextAttributesKey[] {XiniColors.KEYWORD}, this.highlighter.getTokenHighlights(type));
    }

    @Test
    @DisplayName("is not used without a file")
    void needsFile() {
        final SyntaxHighlighter plain = new XiniHighlighterFactory().getSyntaxHighlighter(null, null);

        assertFalse(plain instanceof XiniLibraryHighlighter);
        assertInstanceOf(XiniEditorLexer.class, plain.getHighlightingLexer());
    }

    /**
     * Splits a text and describes each token by its range and its colour.
     *
     * @param text complete text
     * @param start first offset
     * @param end offset after the last one
     * @return one line for each token, with {@code -} for plain text
     */
    @NotNull
    private List<String> split(@NotNull final String text, final int start, final int end) {
        final List<String> parts = new ArrayList<>();
        final Lexer lexer = this.highlighter.getHighlightingLexer();
        lexer.start(text, start, end, 0);
        while (lexer.getTokenType() != null) {
            final TextAttributesKey[] keys = this.highlighter.getTokenHighlights(lexer.getTokenType());
            parts.add(lexer.getTokenStart() + "-" + lexer.getTokenEnd() + " "
                    + (keys.length == 0 ? "-" : keys[0].getExternalName()));
            lexer.advance();
        }
        return parts;
    }
}
