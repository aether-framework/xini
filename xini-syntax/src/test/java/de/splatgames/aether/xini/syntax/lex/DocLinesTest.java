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

package de.splatgames.aether.xini.syntax.lex;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies how the XINI-level lexer recognizes documentation lines at the data level.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class DocLinesTest {

    @Test
    @DisplayName("a line of three slashes or of two slashes and an exclamation mark is one token")
    void recognizesBothForms() {
        assertAll(
                () -> assertTokens("/// The port.\nport = 1\n",
                        "DOC_LINE</// The port.> NL<\\u000A> KEY_TEXT<port> WS< > EQUALS<=> WS< > BARE_VALUE<1> "
                                + "NL<\\u000A>"),
                () -> assertTokens("//! The file.\n", "INNER_DOC_LINE<//! The file.> NL<\\u000A>"),
                () -> assertTokens("///", "DOC_LINE<///>"),
                () -> assertTokens("//!", "INNER_DOC_LINE<//!>"),
                () -> assertTokens(" \t///a\r\n///b\r///c", "WS< \\u0009> DOC_LINE<///a> NL<\\u000D\\u000A> "
                        + "DOC_LINE<///b> NL<\\u000D> DOC_LINE<///c>"),
                () -> assertTokens("\uFEFF/// x", "BYTE_ORDER_MARK<\\uFEFF> DOC_LINE</// x>"));
    }

    @Test
    @DisplayName("four slashes, two slashes and slashes behind a value are no documentation")
    void leavesOtherSlashesAlone() {
        assertAll(
                () -> assertSameAsPlain("//// x\n"),
                () -> assertSameAsPlain("// x\n"),
                () -> assertSameAsPlain("a = 8080 /// x\n"),
                () -> assertSameAsPlain("a = //! x\n"),
                () -> assertSameAsPlain("a = [1, ///b\n 2]\n"),
                () -> assertSameAsPlain("a = [ ///a ]\n"),
                () -> assertSameAsPlain("a = [\n ////b\n]\n"),
                () -> assertSameAsPlain("a = \"\"\"\n/// text\n//! text\n\"\"\"\n"),
                () -> assertSameAsPlain("a = '''\n/// text\n'''\n"),
                () -> assertSameAsPlain("#define A ///\n"),
                () -> assertSameAsPlain("script {\n/// doc\nfn f() = 1\n//! x\n}\n"));
    }

    @Test
    @DisplayName("a documentation line inside a value or a unit list takes the whole line")
    void recognizesLinesInComposites() {
        assertAll(
                () -> assertTokens("a = [\n ///x, y]\n 2]",
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > L_BRACKET<[> NL<\\u000A> WS< > DOC_LINE<///x, y]> "
                                + "NL<\\u000A> WS< > BARE_VALUE<2> R_BRACKET<]>"),
                () -> assertTokens("a = {\n//!x\n}",
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > L_BRACE<{> NL<\\u000A> INNER_DOC_LINE<//!x> "
                                + "NL<\\u000A> R_BRACE<}>"));
    }

    @Test
    @DisplayName("neither form ends the header")
    void keepsTheHeader() {
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit("//! f\n/// d\na = 1"), XiniKind.VOCABULARY,
                XiniLexer.xiniDocs().lexer(), LexerSupport.xiniOptions());
        final StringBuilder modes = new StringBuilder();
        while (stream.advance()) {
            if (XiniKind.of(stream.kind()) == XiniKind.KEY_TEXT) {
                modes.append(stream.modes());
            }
        }
        assertThat(modes).hasToString("[Line[header=true, cuts=0, groups=0]]");
    }

    @Test
    @DisplayName("control characters and text-flow characters are reported in both forms")
    void checksTheirText() {
        assertAll(
                () -> assertThat(LexerSupport.diagnostics(LexerSupport.docTokens("/// a\u0001"))).isEqualTo(
                        "XINI0011@5..6 control character U+0001 is not allowed here; use an escape inside a string"),
                () -> assertThat(LexerSupport.docTokens("/// a\u202E").diagnostics())
                        .extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI0013"),
                () -> assertThat(LexerSupport.docTokens("//! a\u202E").diagnostics())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .singleElement().asString().contains("a comment"));
    }

    @Test
    @DisplayName("the lexer of library files reads a documentation line inside a unit list")
    void libraryUnitList() {
        final TokenBuffer tokens = Tokenizer.tokenize(LexerSupport.unit("pub unit Length {\n    /// The base.\n"
                + "    nm = 1\n}\n"), XiniKind.VOCABULARY, XiniLexer.library().lexer(), LexerSupport.xiniOptions());

        assertThat(tokens.diagnostics()).isEmpty();
        assertThat(LexerSupport.compact(tokens)).contains("DOC_LINE</// The base.>");
    }

    @Test
    @DisplayName("a scan from any restart point finds the same tokens, also when a slash comes or goes")
    void restartsAgree() {
        for (final String text : new String[]{"a = 1\n/// d\nb = [\n ///x\n 1]\n//! f\n//// n\nc = 2\n",
                "a = 1\n//! d\n", "a = 1\n  /// d\n"}) {
            for (int offset = 0; offset <= text.length(); offset++) {
                assertRestarts(text.substring(0, offset) + "/" + text.substring(offset));
                if (offset < text.length() && text.charAt(offset) == '/') {
                    assertRestarts(text.substring(0, offset) + text.substring(offset + 1));
                }
            }
        }
    }

    /**
     * Compares a scan from every restartable token with the scan of the whole text.
     *
     * @param text complete source text
     */
    private static void assertRestarts(@NotNull final String text) {
        final TokenBuffer full = LexerSupport.docTokens(text);
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit(text), XiniKind.VOCABULARY,
                XiniLexer.xiniDocs().lexer(), LexerSupport.xiniOptions());
        int index = 0;
        while (stream.advance()) {
            if (stream.isRestartable()) {
                final TokenBuffer suffix = LexerSupport.docTokens(text, LexerSupport.xiniOptions()
                        .withRange(full.start(index), text.length()).withInitialModes(stream.modes()));
                assertThat(suffix.size()).as(text).isEqualTo(full.size() - index);
                for (int at = 0; at < suffix.size(); at++) {
                    assertThat(suffix.kind(at)).as(text).isSameAs(full.kind(index + at));
                    assertThat(suffix.start(at)).as(text).isEqualTo(full.start(index + at));
                }
            }
            index++;
        }
    }

    /**
     * Verifies that documentation comments do not change the tokens of a text.
     *
     * @param text source text
     */
    private static void assertSameAsPlain(@NotNull final String text) {
        assertThat(LexerSupport.docTokens(text).dump()).isEqualTo(LexerSupport.xiniTokens(text).dump());
    }

    /**
     * Compares the compact token sequence with a hand-written expectation.
     *
     * @param input source input
     * @param expected expected compact tokens
     */
    private static void assertTokens(@NotNull final String input, @NotNull final String expected) {
        assertThat(LexerSupport.compact(LexerSupport.docTokens(input))).isEqualTo(expected);
    }
}
