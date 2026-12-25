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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.StringJoiner;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests what the lexer of the colours decides from the rest of a line.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The lexer of the colours")
class XiniColorLexerTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "secret a = 1             | SECRET KEY_TEXT EQUALS BARE_VALUE",
            "final read-only a = 1    | FINAL READ_ONLY KEY_TEXT EQUALS BARE_VALUE",
            "secret \"a b\" = 1         | SECRET STRING EQUALS BARE_VALUE",
            "deprecated(\"x\") a = 1    | DEPRECATED L_PAREN STRING R_PAREN KEY_TEXT EQUALS BARE_VALUE",
            "secret = 1               | KEY_TEXT EQUALS BARE_VALUE",
            "secret: int = 1          | KEY_TEXT COLON IDENT EQUALS BARE_VALUE",
            "secret.a = 1             | KEY_TEXT DOT KEY_TEXT EQUALS BARE_VALUE",
            "secret                   | KEY_TEXT",
            "secrets a = 1            | KEY_TEXT KEY_TEXT EQUALS BARE_VALUE",
            "mut fn a() = 1           | KW_MUT KW_FN IDENT L_PAREN R_PAREN EQUALS INT_LITERAL",
            "mut\tfn a() = 1           | KW_MUT KW_FN IDENT L_PAREN R_PAREN EQUALS INT_LITERAL",
            "mut fn\ta() = 1           | KW_MUT KW_FN IDENT L_PAREN R_PAREN EQUALS INT_LITERAL",
            "mut = 1                  | KEY_TEXT EQUALS BARE_VALUE",
            "secret -k = 1            | KEY_TEXT STRAY_TEXT KEY_TEXT EQUALS BARE_VALUE",
            "secret _k = 1            | SECRET KEY_TEXT EQUALS BARE_VALUE",
            "a = secret b             | KEY_TEXT EQUALS BARE_VALUE"})
    @DisplayName("tells a modifier from a key")
    void modifiers(@NotNull final String line, @NotNull final String kinds) {
        assertEquals(kinds, kinds("#xini 1\n" + line, 8));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "a = { b = 1, c = d }     | KEY_TEXT EQUALS L_BRACE IDENT EQUALS BARE_VALUE COMMA IDENT EQUALS BARE_VALUE "
                    + "R_BRACE",
            "a = 20t                  | KEY_TEXT EQUALS IDENT",
            "a = -0.5sec              | KEY_TEXT EQUALS IDENT",
            "a = 20                   | KEY_TEXT EQUALS BARE_VALUE",
            "a = 1.2.3b               | KEY_TEXT EQUALS BARE_VALUE",
            "a = 20t b                | KEY_TEXT EQUALS BARE_VALUE",
            "a = t20                  | KEY_TEXT EQUALS BARE_VALUE",
            "a = 1h30min              | KEY_TEXT EQUALS IDENT",
            "a = 0x1F                 | KEY_TEXT EQUALS BARE_VALUE",
            "a = -0b1010              | KEY_TEXT EQUALS BARE_VALUE",
            "a = 1e5                  | KEY_TEXT EQUALS BARE_VALUE",
            "a: Ticks = 40sec         | KEY_TEXT COLON IDENT EQUALS IDENT",
            "a: duration = 40sec      | KEY_TEXT COLON IDENT EQUALS IDENT",
            "a: size? = 4KB           | KEY_TEXT COLON IDENT QUESTION EQUALS IDENT",
            "a: string = 3rd          | KEY_TEXT COLON IDENT EQUALS BARE_VALUE",
            "a: int? = 3rd            | KEY_TEXT COLON IDENT QUESTION EQUALS BARE_VALUE"})
    @DisplayName("leaves names between braces and amounts without a colour")
    void names(@NotNull final String line, @NotNull final String kinds) {
        assertEquals(kinds, kinds("#xini 1\n" + line, 8));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "a: int = 1                             | int",
            "a : int? = 1                           | int",
            "a: path = b                            | path",
            "a: Ticks = 1                           | ``",
            "int = 1                                | ``",
            "fn a(n: int, s: string) -> bool = n;   | int string bool",
            "script { fn a(n: int) -> path = n; }   | int path",
            "script { let x: long = int; }          | long",
            "script { let p = P { x: path }; }      | ``",
            "script { let p: duration = d; }        | duration",
            "script { let p = Mode::int; }          | ``",
            "script { let p = a > int; }            | ``"})
    @DisplayName("tells a built-in type from another name")
    void builtInTypes(@NotNull final String line, @NotNull final String types) {
        assertEquals(types, typesOf("x.xini", "#xini 1\n" + line));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "/// Joins [a] and [List::push].           | a List::push",
            "//! Uses [server.port], [take()], [Box<T>] | server.port take Box",
            "/// @see half                             | half",
            "/// @param cores the [cores]              | cores cores",
            "/// Escaped \\[b], [1], [c]: d, [e](f)     | ``",
            "/// See <https://example.org/[a]>         | ``",
            "/// A [text](https://example.org)         | ``",
            "/// - [ ] open and - [x] later            | x",
            "/// - [x] done                            | ``",
            "///     [a] as code                       | ``",
            "// [a] is no documentation                | ``"})
    @DisplayName("finds the names in a documentation line")
    void documentationNames(@NotNull final String line, @NotNull final String names) {
        assertEquals(names, docNames("#xini 1.1\n" + line.strip() + "\n"));
    }

    @Test
    @DisplayName("keeps the kind of a documentation line in each of its pieces")
    void documentationPieces() {
        final String text = "#xini 1.1\n/// Of [a].\n//! [b]\n";
        final XiniColorLexer lexer = new XiniColorLexer("x.xini", false);
        final StringJoiner pieces = new StringJoiner(" ");
        for (lexer.start(text); lexer.getTokenType() != null; lexer.advance()) {
            if (lexer.getTokenStart() >= 10 && lexer.getTokenType() != TokenType.WHITE_SPACE) {
                pieces.add(XiniElementTypes.kindOf(lexer.getTokenType()).name() + "<" + lexer.getTokenText() + ">"
                        + (lexer.getState() == -1 ? "-" : ""));
            }
        }
        assertEquals("DOC_LINE</// Of [> DOC_LINE<a>- DOC_LINE<].>- INNER_DOC_LINE<//! [> INNER_DOC_LINE<b>- "
                + "INNER_DOC_LINE<]>-", pieces.toString());
        assertEquals("c", docNames("#xini 1.1\n/// Code `[a]`, ``x ` [b]`` and [c]\n"));
    }

    @Test
    @DisplayName("knows no built-in type in INI")
    void noTypesInIni() {
        assertEquals("", typesOf("x.ini", "a: int = 1"));
    }

    @Test
    @DisplayName("looks at one line only")
    void looksAtOneLine() {
        assertEquals("KEY_TEXT KEY_TEXT EQUALS BARE_VALUE", kinds("#xini 1\nsecret\na = 1", 8));
    }

    /**
     * Finds the built-in types of a text.
     *
     * @param name name of the file
     * @param text the text
     * @return the names of the built-in types in their order
     */
    @NotNull
    private static String typesOf(@NotNull final String name, @NotNull final String text) {
        final XiniColorLexer lexer = new XiniColorLexer(name, false);
        final StringJoiner types = new StringJoiner(" ");
        for (lexer.start(text); lexer.getTokenType() != null; lexer.advance()) {
            if (lexer.getTokenType() == XiniElementTypes.BUILTIN_TYPE) {
                types.add(lexer.getTokenText());
            }
        }
        return types.toString();
    }

    /**
     * Finds the names that the documentation lines of a text refer to.
     *
     * @param text the text
     * @return the names in their order
     */
    @NotNull
    private static String docNames(@NotNull final String text) {
        final XiniColorLexer lexer = new XiniColorLexer("x.xini", false);
        final StringJoiner names = new StringJoiner(" ");
        for (lexer.start(text); lexer.getTokenType() != null; lexer.advance()) {
            if (lexer.getTokenType() == XiniElementTypes.DOC_LINE_NAME
                    || lexer.getTokenType() == XiniElementTypes.INNER_DOC_LINE_NAME) {
                names.add(lexer.getTokenText());
            }
        }
        return names.toString();
    }

    /**
     * Splits a text.
     *
     * @param text the text
     * @param from offset of the first token that counts
     * @return the names of the kinds of its tokens without the blanks
     */
    @NotNull
    private static String kinds(@NotNull final String text, final int from) {
        final XiniColorLexer lexer = new XiniColorLexer("x.xini", false);
        final StringJoiner kinds = new StringJoiner(" ");
        for (lexer.start(text); lexer.getTokenType() != null; lexer.advance()) {
            if (lexer.getTokenStart() >= from && lexer.getTokenType() != TokenType.WHITE_SPACE) {
                kinds.add(XiniElementTypes.kindOf(lexer.getTokenType()).name());
            }
        }
        return kinds.toString();
    }
}
