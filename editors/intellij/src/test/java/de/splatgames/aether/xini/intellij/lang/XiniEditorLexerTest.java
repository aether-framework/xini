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

import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the lexer of the editor, above all its starts in the middle of a text.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The lexer of the editor")
class XiniEditorLexerTest {

    /**
     * Splits a text from an offset to its end.
     *
     * @param lexer lexer of the file
     * @param text complete text
     * @param start offset of a token with state zero
     * @return the tokens
     */
    @NotNull
    private static List<Token> split(@NotNull final XiniEditorLexer lexer, @NotNull final String text,
                                     final int start) {
        final List<Token> tokens = new ArrayList<>();
        lexer.start(text, start, text.length(), 0);
        while (lexer.getTokenType() != null) {
            tokens.add(new Token(lexer.getTokenType(), lexer.getTokenStart(), lexer.getTokenEnd(), lexer.getState()));
            lexer.advance();
        }
        assertEquals(text.length(), lexer.getTokenEnd());
        return tokens;
    }

    @Test
    @DisplayName("covers every sample file and gives the same tokens from any place it may start at")
    void startsAnywhere() {
        final Random random = new Random(20_261_222L);
        int middle = 0;
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            final XiniEditorLexer lexer = new XiniEditorLexer(sample.name(), sample.library());
            final List<Token> all = split(lexer, sample.text(), 0);
            int end = 0;
            final List<Integer> places = new ArrayList<>();
            for (int position = 0; position < all.size(); position++) {
                final Token token = all.get(position);
                assertEquals(end, token.start(), sample.path());
                assertTrue(token.end() > token.start(), sample.path());
                end = token.end();
                if (token.state() == 0) {
                    places.add(position);
                }
            }
            assertEquals(sample.text().length(), end, sample.path());
            for (int attempt = 0; attempt < 5 && !places.isEmpty(); attempt++) {
                final int position = places.get(random.nextInt(places.size()));
                middle += position > 0 ? 1 : 0;
                assertEquals(all.subList(position, all.size()), split(lexer, sample.text(), all.get(position).start()),
                        () -> sample.path() + " from token " + position);
            }
        }
        assertTrue(middle > 1_000, "only " + middle + " starts in the middle of a text");
    }

    @Test
    @DisplayName("can start at each line below the first setting")
    void startsAtLines() {
        final String text = "#xini 1\na = 1\nb = 2\nc = 3\n";
        final List<Integer> places = split(new XiniEditorLexer("x.xini", false), text, 0).stream()
                .filter((@NotNull final Token token) -> token.state() == 0)
                .map(Token::start)
                .toList();
        assertEquals(List.of(0, 14, 20), places);
    }

    @Test
    @DisplayName("starts only at the beginning when the first line decides between INI and XINI")
    void startsAtTheBeginningOfIni() {
        final String text = "a = 1\nb = [2]\n";
        final List<Token> ini = split(new XiniEditorLexer("x.ini", false), text, 0);
        final List<Token> xini = split(new XiniEditorLexer("x.ini", false), "#xini 1\n" + text, 0);
        assertEquals(1, ini.stream().filter((@NotNull final Token token) -> token.state() == 0).count());
        assertEquals(1, xini.stream().filter((@NotNull final Token token) -> token.state() == 0).count());
        assertTrue(xini.size() > ini.size() + 2, "the list has no tokens of its own");
    }

    @Test
    @DisplayName("has state zero before it has a token")
    void beginsWithStateZero() {
        final XiniEditorLexer lexer = new XiniEditorLexer("x.ini", false);
        lexer.start("");
        assertEquals(0, lexer.getState());
    }

    /**
     * One token.
     *
     * @param type its type
     * @param start offset of its first character
     * @param end offset after its last character
     * @param state state of the lexer before it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Token(@NotNull IElementType type, int start, int end, int state) {
    }
}
