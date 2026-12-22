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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
     * @param start offset of a token the lexer may start at
     * @param state state of that token
     * @return the tokens
     */
    @NotNull
    private static List<Token> split(@NotNull final XiniEditorLexer lexer, @NotNull final String text,
                                     final int start, final int state) {
        final List<Token> tokens = new ArrayList<>();
        lexer.start(text, start, text.length(), state);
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
            final List<Token> all = split(lexer, sample.text(), 0, 0);
            int end = 0;
            final List<Integer> places = new ArrayList<>();
            for (int position = 0; position < all.size(); position++) {
                final Token token = all.get(position);
                assertEquals(end, token.start(), sample.path());
                assertTrue(token.end() > token.start(), sample.path());
                end = token.end();
                if (lexer.isRestartableState(token.state())) {
                    places.add(position);
                }
            }
            assertEquals(sample.text().length(), end, sample.path());
            for (int attempt = 0; attempt < 5 && !places.isEmpty(); attempt++) {
                final int position = places.get(random.nextInt(places.size()));
                middle += position > 0 ? 1 : 0;
                final Token token = all.get(position);
                assertEquals(all.subList(position, all.size()),
                        split(lexer, sample.text(), token.start(), token.state()),
                        () -> sample.path() + " from token " + position);
            }
        }
        assertTrue(middle > 1_000, "only " + middle + " starts in the middle of a text");
    }

    /**
     * Returns where the platform may start.
     *
     * @param name name of the file
     * @param text its text
     * @return offsets of the tokens it may start at
     */
    @NotNull
    private static List<Integer> places(@NotNull final String name, @NotNull final String text) {
        final XiniEditorLexer lexer = new XiniEditorLexer(name, false);
        return split(lexer, text, 0, 0).stream()
                .filter((@NotNull final Token token) -> lexer.isRestartableState(token.state()))
                .map(Token::start)
                .toList();
    }

    @Test
    @DisplayName("can start at each line, also inside a script and a list")
    void startsAtLines() {
        assertEquals(List.of(0, 8, 14, 20), places("x.xini", "#xini 1\na = 1\nb = 2\nc = 3\n"));
        assertEquals(List.of(0, 8, 17, 30, 42, 44),
                places("x.xini", "#xini 1\nscript {\n    fn f() {\n        1 }\n}\nl = [\n]\n")
                        .subList(0, 6));
    }

    @Test
    @DisplayName("does not start in the lines that decide between INI and XINI")
    void startsBelowTheMarkerOfIni() {
        assertEquals(List.of(0), places("x.ini", "a = 1\nb = [2]\n"));
        assertEquals(List.of(0, 14), places("x.ini", "#xini 1\na = 1\nb = [2]\n"));
        final XiniEditorLexer ini = new XiniEditorLexer("x.ini", false);
        final XiniEditorLexer xini = new XiniEditorLexer("x.ini", false);
        assertTrue(split(xini, "#xini 1\nb = [2]\n", 0, 0).size() > split(ini, "b = [2]\n", 0, 0).size() + 2,
                "the list has no tokens of its own");
    }

    @Test
    @DisplayName("gives each language level states of its own")
    void tellsTheLevelsApart() {
        final XiniEditorLexer lexer = new XiniEditorLexer("x.ini", false);
        final int ini = split(lexer, "a\nb\nc = 1\n", 0, 0).getLast().state();
        final List<Token> xini = split(lexer, "#xini 1\nb\nc = 1\n", 0, 0);
        assertNotEquals(ini, xini.stream().filter((@NotNull final Token token) -> token.start() >= 10)
                .filter((@NotNull final Token token) -> lexer.isRestartableState(token.state()))
                .findFirst().orElseThrow().state());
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
