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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.psi.TokenType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that the tokens the platform gets are the text of the file, without a gap.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The tokens of a tree")
class XiniRoundTripTest {

    /**
     * Runs the lexer over a text and checks each token.
     *
     * @param sample file whose name and language count
     * @param text text to split
     */
    static void assertCovers(@NotNull final SampleFiles.Sample sample, @NotNull final String text) {
        final XiniTreeLexer lexer = new XiniTreeLexer((@NotNull final CharSequence part) ->
                XiniTreeTokens.of(sample.parse(part.toString())));
        lexer.start(text);
        final StringBuilder joined = new StringBuilder();
        while (lexer.getTokenType() != null) {
            assertEquals(joined.length(), lexer.getTokenStart(), sample.path());
            assertTrue(lexer.getTokenStart() < lexer.getTokenEnd(), sample.path());
            joined.append(lexer.getTokenText());
            lexer.advance();
        }
        assertEquals(text, joined.toString(), sample.path());
    }

    @Test
    @DisplayName("are the text of every sample file")
    void coversEverySample() {
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            assertCovers(sample, sample.text());
        }
    }

    @Test
    @DisplayName("join a blank and the line ends beside it")
    void joinsBlanks() {
        final XiniTreeTokens tokens = XiniTreeTokens.of(
                XiniTreeSource.parse("a = 1  \n\n  b = 2", "x.xini", false, () -> {
                }));
        int joined = -1;
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.start(index) == 5) {
                joined = index;
            }
        }
        assertTrue(joined > 0, "no token starts behind the value");
        assertEquals(TokenType.WHITE_SPACE, tokens.type(joined));
        assertEquals(11, tokens.end(joined));
    }

    @Test
    @DisplayName("of a part have the offsets of the whole text")
    void readsAPart() {
        final XiniTreeLexer lexer = new XiniTreeLexer((@NotNull final CharSequence part) ->
                XiniTreeTokens.of(XiniTreeSource.parse(part, "x.xini", false, () -> {
                })));
        lexer.start("??a = 1??", 2, 7, 0);
        assertEquals(2, lexer.getTokenStart());
        assertEquals("a", lexer.getTokenText());
        while (lexer.getTokenType() != null) {
            lexer.advance();
        }
        assertEquals(7, lexer.getTokenStart());
        assertEquals(7, lexer.getTokenEnd());
    }

    @Test
    @DisplayName("of an empty text are none")
    void splitsAnEmptyText() {
        final XiniTreeLexer lexer = new XiniTreeLexer((@NotNull final CharSequence part) ->
                XiniTreeTokens.of(XiniTreeSource.parse(part, "x.xini", false, () -> {
                })));
        lexer.start("");
        assertNull(lexer.getTokenType());
    }
}
