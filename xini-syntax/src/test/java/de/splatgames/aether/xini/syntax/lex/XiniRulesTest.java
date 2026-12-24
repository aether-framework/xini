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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.internal.DirectiveNames;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies XINI-level configuration token rules and lexical diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniRulesTest {

    @Test
    @DisplayName("inline comments follow the blank and completed-form rules")
    void inlineCommentsFollowTheBlankRule() {
        assertAll(
                () -> assertTokens("port = 8080 ; default",
                        "KEY_TEXT<port> WS< > EQUALS<=> WS< > BARE_VALUE<8080> WS< > "
                                + "SEMI_COMMENT<; default>"),
                () -> assertTokens("port = 8080; default",
                        "KEY_TEXT<port> WS< > EQUALS<=> WS< > BARE_VALUE<8080; default>"),
                () -> assertTokens("color = #ff0000 ; red",
                        "KEY_TEXT<color> WS< > EQUALS<=> WS< > BARE_VALUE<#ff0000> WS< > "
                                + "SEMI_COMMENT<; red>"),
                () -> assertTokens("pw = abc #1",
                        "KEY_TEXT<pw> WS< > EQUALS<=> WS< > BARE_VALUE<abc> WS< > HASH_COMMENT<#1>"),
                () -> assertTokens("x = ; note",
                        "KEY_TEXT<x> WS< > EQUALS<=> WS< > BARE_VALUE<; note>"),
                () -> assertTokens("x = a  \t ; c  ",
                        "KEY_TEXT<x> WS< > EQUALS<=> WS< > BARE_VALUE<a> WS<  \\u0009 > SEMI_COMMENT<; c  >"),
                () -> assertTokens("t = \"a\" ; note",
                        "KEY_TEXT<t> WS< > EQUALS<=> WS< > STRING<\"a\"> WS< > SEMI_COMMENT<; note>"),
                () -> assertTokens("t = \"a\"; note",
                        "KEY_TEXT<t> WS< > EQUALS<=> WS< > STRING<\"a\"> STRAY_TEXT<; note>"),
                () -> assertTokens("[server]# main",
                        "L_BRACKET<[> SECTION_TEXT<server> R_BRACKET<]> HASH_COMMENT<# main>"),
                () -> assertTokens("l = [1] ; c",
                        "KEY_TEXT<l> WS< > EQUALS<=> WS< > L_BRACKET<[> BARE_VALUE<1> R_BRACKET<]> WS< > "
                                + "SEMI_COMMENT<; c>"));
    }

    @Test
    @Timeout(60)
    @DisplayName("plain values do not search past their own token")
    void plainValuesRemainLinearWithoutScriptOpeners() {
        final String input = "a = b\n".repeat(400_000);

        final TokenBuffer tokens = LexerSupport.xiniTokens(input);

        assertThat(tokens.diagnostics()).isEmpty();
        assertThat(tokens.size()).isGreaterThan(1_000_000);
    }

    @Test
    @DisplayName("empty and blank values have no value token")
    void emptyAndBlankValuesHaveNoValueToken() {
        assertAll(
                () -> assertTokens("x =", "KEY_TEXT<x> WS< > EQUALS<=>"),
                () -> assertTokens("x =   ", "KEY_TEXT<x> WS< > EQUALS<=> WS<   >"));
    }

    @Test
    @DisplayName("the four string forms are each one token")
    void fourStringFormsAreSingleTokens() {
        assertAll(
                () -> assertTokens("a = \"x\"", "KEY_TEXT<a> WS< > EQUALS<=> WS< > STRING<\"x\">"),
                () -> assertTokens("a = 'x'", "KEY_TEXT<a> WS< > EQUALS<=> WS< > RAW_STRING<'x'>"),
                () -> assertTokens("a = \"\"\"\nline\r\n\"\"\"",
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > TEXT_BLOCK<\"\"\"\\u000Aline\\u000D\\u000A\"\"\">"),
                () -> assertTokens("a = '''\rraw\r'''",
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > RAW_TEXT_BLOCK<'''\\u000Draw\\u000D'''>"));
    }

    @Test
    @DisplayName("interpolation escapes in configuration names use a context-neutral repair")
    void interpolationEscapesInConfigurationNamesAreRejected() {
        final TokenBuffer key = LexerSupport.xiniTokens("\"k\\{\" = 1");
        final TokenBuffer section = LexerSupport.xiniTokens("[\"s\\{\"]");

        final String repair = "interpolation `\\{` needs a script context; use an interpolating string inside "
                + "`${ \"...\" }`";

        assertThat(LexerSupport.diagnostics(key)).contains("XINI2008@2..4 " + repair);
        assertThat(LexerSupport.diagnostics(section)).contains("XINI2008@3..5 " + repair);
    }

    @Test
    @DisplayName("unterminated strings stop at the line and report at the opening quote")
    void unterminatedStringsEndAtTheLine() {
        final TokenBuffer escaped = LexerSupport.xiniTokens("t = \"a\\\"\nnext = 1");
        final TokenBuffer raw = LexerSupport.xiniTokens("t = 'open\rnext = 1");
        assertAll(
                () -> assertThat(LexerSupport.compact(escaped)).isEqualTo(
                        "KEY_TEXT<t> WS< > EQUALS<=> WS< > STRING<\"a\\\"> NL<\\u000A> "
                                + "KEY_TEXT<next> WS< > EQUALS<=> WS< > BARE_VALUE<1>"),
                () -> assertThat(LexerSupport.diagnostics(escaped)).isEqualTo(
                        "XINI1000@4..5 string is not closed; missing `\"`"),
                () -> assertThat(LexerSupport.flags(escaped, 4)).isEqualTo(TokenFlags.UNTERMINATED),
                () -> assertThat(LexerSupport.diagnostics(raw)).isEqualTo(
                        "XINI1007@4..5 raw string is not closed; missing `'`"),
                () -> assertThat(LexerSupport.flags(raw, 4)).isEqualTo(TokenFlags.UNTERMINATED));
    }

    @Test
    @DisplayName("unterminated blocks run to the end of input")
    void unterminatedBlocksRunToTheEndOfInput() {
        final TokenBuffer text = LexerSupport.xiniTokens("t = \"\"\"\nopen\n");
        final TokenBuffer raw = LexerSupport.xiniTokens("t = '''   ");
        assertAll(
                () -> assertThat(LexerSupport.diagnostics(text)).isEqualTo(
                        "XINI1003@4..7 text block is not closed; missing `\"\"\"`"),
                () -> assertThat(LexerSupport.flags(text, 4)).isEqualTo(TokenFlags.UNTERMINATED),
                () -> assertThat(LexerSupport.diagnostics(raw)).isEqualTo(
                        "XINI1005@4..7 raw text block is not closed; missing `'''`"),
                () -> assertThat(LexerSupport.flags(raw, 4)).isEqualTo(TokenFlags.UNTERMINATED));
    }

    @Test
    @DisplayName("a malformed block opener keeps the block open and reports both applicable errors")
    void blockOpenerNeedsALineBreak() {
        final TokenBuffer closed = LexerSupport.xiniTokens("t = \"\"\"abc\"\"\" ; c");
        final TokenBuffer open = LexerSupport.xiniTokens("t = '''x'");
        assertAll(
                () -> assertThat(LexerSupport.diagnostics(closed)).isEqualTo(
                        "XINI1004@4..7 the opening `\"\"\"` must be followed by a line break"),
                () -> assertThat(LexerSupport.flags(closed, 4)).isEqualTo(TokenFlags.MALFORMED),
                () -> assertThat(LexerSupport.diagnostics(open)).isEqualTo(
                        "XINI1004@4..7 the opening `'''` must be followed by a line break\n"
                                + "XINI1005@4..7 raw text block is not closed; missing `'''`"),
                () -> assertThat(LexerSupport.flags(open, 4))
                        .isEqualTo(TokenFlags.MALFORMED | TokenFlags.UNTERMINATED));
    }

    @Test
    @DisplayName("lists and maps nest across physical lines")
    void listsAndMapsNestAndSpanLines() {
        assertAll(
                () -> assertTokens("hosts = [\"a\", \"b\"]",
                        "KEY_TEXT<hosts> WS< > EQUALS<=> WS< > L_BRACKET<[> STRING<\"a\"> COMMA<,> WS< > "
                                + "STRING<\"b\"> R_BRACKET<]>"),
                () -> assertTokens("m = {a=1,b=2}",
                        "KEY_TEXT<m> WS< > EQUALS<=> WS< > L_BRACE<{> BARE_VALUE<a> EQUALS<=> BARE_VALUE<1> "
                                + "COMMA<,> BARE_VALUE<b> EQUALS<=> BARE_VALUE<2> R_BRACE<}>"),
                () -> assertTokens("l = [\n  1, ; one\n  2  # two\n]\nnext = 1\n",
                        "KEY_TEXT<l> WS< > EQUALS<=> WS< > L_BRACKET<[> NL<\\u000A> WS<  > BARE_VALUE<1> "
                                + "COMMA<,> WS< > SEMI_COMMENT<; one> NL<\\u000A> WS<  > BARE_VALUE<2> WS<  > "
                                + "HASH_COMMENT<# two> NL<\\u000A> R_BRACKET<]> NL<\\u000A> KEY_TEXT<next> WS< > "
                                + "EQUALS<=> WS< > BARE_VALUE<1> NL<\\u000A>"),
                () -> assertTokens("l = [1}",
                        "KEY_TEXT<l> WS< > EQUALS<=> WS< > L_BRACKET<[> BARE_VALUE<1> R_BRACE<}>")
        );
    }

    @Test
    @DisplayName("a composite comment consumes the closer on its line")
    void compositeCommentsStartAnywhere() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("l = [ #ff0000 ]");
        assertAll(
                () -> assertThat(LexerSupport.compact(tokens)).isEqualTo(
                        "KEY_TEXT<l> WS< > EQUALS<=> WS< > L_BRACKET<[> WS< > HASH_COMMENT<#ff0000 ]>"),
                () -> assertThat(tokens.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("reserved template strings are one diagnosed error token")
    void reservedTemplateStringIsOneErrorToken() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("x = $\"a ${b}\" ; c");
        assertAll(
                () -> assertThat(LexerSupport.compact(tokens)).isEqualTo(
                        "KEY_TEXT<x> WS< > EQUALS<=> WS< > ERROR_TOKEN<$\"a ${b}\"> WS< > SEMI_COMMENT<; c>"),
                () -> assertThat(LexerSupport.diagnostics(tokens)).isEqualTo(
                        "XINI1006@4..6 `$\"` is reserved; write a template as `${ \"...\" }`"),
                () -> assertThat(LexerSupport.flags(tokens, 4)).isEqualTo(TokenFlags.MALFORMED));
    }

    @Test
    @DisplayName("key position lexes names quoted segments and punctuation")
    void keyPositionLexesNamesSegmentsAndPunctuation() {
        assertAll(
                () -> assertTokens("secret read-only token = \"abc\"",
                        "KEY_TEXT<secret> WS< > KEY_TEXT<read-only> WS< > KEY_TEXT<token> WS< > EQUALS<=> WS< > "
                                + "STRING<\"abc\">"),
                () -> assertTokens("open('other.xini', \"b\") x = 1",
                        "KEY_TEXT<open> L_PAREN<(> RAW_STRING<'other.xini'> COMMA<,> WS< > STRING<\"b\"> "
                                + "R_PAREN<)> WS< > KEY_TEXT<x> WS< > EQUALS<=> WS< > BARE_VALUE<1>"),
                () -> assertTokens("logging.\"file.name\" = app.log",
                        "KEY_TEXT<logging> DOT<.> STRING<\"file.name\"> WS< > EQUALS<=> WS< > BARE_VALUE<app.log>"),
                () -> assertTokens("@secret", "STRAY_TEXT<@> KEY_TEXT<secret>"),
                () -> assertTokens("hosts += \"c\"",
                        "KEY_TEXT<hosts> WS< > STRAY_TEXT<+> EQUALS<=> WS< > STRING<\"c\">"),
                () -> assertTokens("a#b = 1", "KEY_TEXT<a> HASH_COMMENT<#b = 1>"));
    }

    @Test
    @DisplayName("section headers lex bare and quoted path segments")
    void sectionHeadersLexSegments() {
        assertAll(
                () -> assertTokens("[ my_section . sub ]",
                        "L_BRACKET<[> WS< > SECTION_TEXT<my_section> WS< > DOT<.> WS< > SECTION_TEXT<sub> WS< > "
                                + "R_BRACKET<]>"),
                () -> assertTokens("[a.\"b.c\"]",
                        "L_BRACKET<[> SECTION_TEXT<a> DOT<.> STRING<\"b.c\"> R_BRACKET<]>"),
                () -> assertTokens("[[servers]]",
                        "L_BRACKET<[> L_BRACKET<[> SECTION_TEXT<servers> R_BRACKET<]> STRAY_TEXT<]>"),
                () -> assertTokens("[a ; c]",
                        "L_BRACKET<[> SECTION_TEXT<a> WS< > STRAY_TEXT<;> WS< > SECTION_TEXT<c> R_BRACKET<]>")
        );
    }

    @Test
    @DisplayName("type annotations lex the restricted type token set")
    void typeAnnotationsLexTheTypeTokenSet() {
        assertAll(
                () -> assertTokens("m: Map<string, List<u16>> = {}",
                        "KEY_TEXT<m> COLON<:> WS< > IDENT<Map> LT<<> IDENT<string> COMMA<,> WS< > IDENT<List> "
                                + "LT<<> IDENT<u16> GT<>> GT<>> WS< > EQUALS<=> WS< > L_BRACE<{> R_BRACE<}>"),
                () -> assertTokens("r: app.base::Ticks = 3sec",
                        "KEY_TEXT<r> COLON<:> WS< > IDENT<app> DOT<.> IDENT<base> COLON_COLON<::> IDENT<Ticks> "
                                + "WS< > EQUALS<=> WS< > BARE_VALUE<3sec>"),
                () -> assertTokens("f: fn(int) -> int = x",
                        "KEY_TEXT<f> COLON<:> WS< > IDENT<fn> L_PAREN<(> IDENT<int> R_PAREN<)> WS< > ARROW<->> "
                                + "WS< > IDENT<int> WS< > EQUALS<=> WS< > BARE_VALUE<x>"),
                () -> assertTokens("p: int == 3",
                        "KEY_TEXT<p> COLON<:> WS< > IDENT<int> WS< > EQUALS<=> BARE_VALUE<= 3>"),
                () -> assertTokens("p: a-b = 1",
                        "KEY_TEXT<p> COLON<:> WS< > IDENT<a> STRAY_TEXT<-> IDENT<b> WS< > EQUALS<=> WS< > "
                                + "BARE_VALUE<1>"));
    }

    @Test
    @DisplayName("control characters are reported once per token")
    void controlCharactersAreReportedOncePerToken() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("a = b\u000Bc\u001Ad");
        assertAll(
                () -> assertThat(LexerSupport.diagnostics(tokens)).isEqualTo(
                        "XINI0011@5..6 control character U+000B is not allowed here; use an escape inside a string"),
                () -> assertThat(tokens.diagnostics().getFirst().code()).isSameAs(XiniSyntaxCodes.CONTROL_CHARACTER),
                () -> assertThat(LexerSupport.flags(tokens, 4)).isEqualTo(TokenFlags.MALFORMED));
    }

    @Test
    @DisplayName("text-flow controls are XINI errors with the framework code in a note")
    void textFlowControlsAreReportedByConstruct() {
        final TokenBuffer comment = LexerSupport.xiniTokens("; c" + Character.toString(0x2066));
        final TokenBuffer string = LexerSupport.xiniTokens("a = \"" + Character.toString(0x202A) + "\"");
        final TokenBuffer key = LexerSupport.xiniTokens("k" + Character.toString(0x202E) + " = 1");
        assertAll(
                () -> assertThat(LexerSupport.diagnostics(comment)).isEqualTo(
                        "XINI0013@3..4 text-flow control character U+2066 in a comment"),
                () -> assertThat(comment.diagnostics().getFirst().severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(comment.diagnostics().getFirst().notes())
                        .extracting(note -> note.message().toPlainString())
                        .contains("framework code: AN0105"),
                () -> assertThat(LexerSupport.diagnostics(string)).isEqualTo(
                        "XINI0013@5..6 text-flow control character U+202A in a string"),
                () -> assertThat(comment.diagnostics()).allSatisfy(
                        diagnostic -> assertThat(diagnostic.code().id()).startsWith("XINI")),
                () -> assertThat(string.diagnostics()).allSatisfy(
                        diagnostic -> assertThat(diagnostic.code().id()).startsWith("XINI")),
                () -> assertThat(key.diagnostics()).isEmpty(),
                () -> assertThat(LexerSupport.flags(key, 1)).isZero());
    }

    @Test
    @DisplayName("only an unremoved byte-order mark at complete offset zero is trivia")
    void byteOrderMark() {
        assertTokens("﻿a = 1\n﻿b = 2",
                "BYTE_ORDER_MARK<\\uFEFF> KEY_TEXT<a> WS< > EQUALS<=> WS< > BARE_VALUE<1> NL<\\u000A> "
                        + "STRAY_TEXT<\\uFEFF> KEY_TEXT<b> WS< > EQUALS<=> WS< > BARE_VALUE<2>");
    }

    @Test
    @DisplayName("additional string composite key header and type rows retain their pinned lexical forms")
    void additionalPinnedLexicalRows() {
        assertAll(
                () -> assertTokens("t = \"a\\\\\"", "KEY_TEXT<t> WS< > EQUALS<=> WS< > STRING<\"a\\\\\">"),
                () -> assertTokens("t = 'it''s'", "KEY_TEXT<t> WS< > EQUALS<=> WS< > RAW_STRING<'it'> STRAY_TEXT<'s'>"),
                () -> assertTokens("l = [\"\"\"\n a\n\"\"\", 2]",
                        "KEY_TEXT<l> WS< > EQUALS<=> WS< > L_BRACKET<[> TEXT_BLOCK<\"\"\"\\u000A a\\u000A\"\"\"> "
                                + "COMMA<,> WS< > BARE_VALUE<2> R_BRACKET<]>"),
                () -> assertTokens("waits = [1s, 500ms,]", "KEY_TEXT<waits> WS< > EQUALS<=> WS< > L_BRACKET<[> "
                        + "BARE_VALUE<1s> COMMA<,> WS< > BARE_VALUE<500ms> COMMA<,> R_BRACKET<]>"),
                () -> assertTokens("m = { a: 1 }", "KEY_TEXT<m> WS< > EQUALS<=> WS< > L_BRACE<{> WS< > "
                        + "BARE_VALUE<a:> WS< > BARE_VALUE<1> WS< > R_BRACE<}>"),
                () -> assertTokens("l = [1] x", "KEY_TEXT<l> WS< > EQUALS<=> WS< > L_BRACKET<[> BARE_VALUE<1> "
                        + "R_BRACKET<]> WS< > STRAY_TEXT<x>"),
                () -> assertTokens("http . port = 1", "KEY_TEXT<http> WS< > DOT<.> WS< > KEY_TEXT<port> WS< > "
                        + "EQUALS<=> WS< > BARE_VALUE<1>"),
                () -> assertTokens("key[0] = 1", "KEY_TEXT<key> L_BRACKET<[> SECTION_TEXT<0> R_BRACKET<]> WS< > "
                        + "STRAY_TEXT<= 1>"),
                () -> assertTokens("[*.md]", "L_BRACKET<[> STRAY_TEXT<*> DOT<.> SECTION_TEXT<md> R_BRACKET<]>"),
                () -> assertTokens("[remote \"origin\"]", "L_BRACKET<[> SECTION_TEXT<remote> WS< > STRING<\"origin\"> "
                        + "R_BRACKET<]>"),
                () -> assertTokens("p: List<int>= [1]", "KEY_TEXT<p> COLON<:> WS< > IDENT<List> LT<<> IDENT<int> GT<>> "
                        + "EQUALS<=> WS< > L_BRACKET<[> BARE_VALUE<1> R_BRACKET<]>"),
                () -> assertTokens("p: --->", "KEY_TEXT<p> COLON<:> WS< > STRAY_TEXT<---> GT<>>"),
                () -> assertTokens("x = \t; note", "KEY_TEXT<x> WS< > EQUALS<=> WS< \\u0009> BARE_VALUE<; note>"));
    }

    @Test
    @DisplayName("mode stacks and restart points retain XINI key value composite and trailer context")
    void modeStacksAtEveryToken() {
        final XiniLexer lexer = XiniLexer.xini();
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit("a = [1] ; c\n"), XiniKind.VOCABULARY,
                lexer.lexer(), LexerSupport.xiniOptions());
        final java.util.ArrayList<String> observed = new java.util.ArrayList<>();
        while (stream.advance()) {
            observed.add(XiniKind.of(stream.kind()).name() + " " + stream.modes()
                    + " restartable=" + stream.isRestartable());
        }
        assertThat(observed).containsExactly(
                "KEY_TEXT [Line[header=true, cuts=0, groups=0]] restartable=false",
                "WHITESPACE [Line[header=false, cuts=0, groups=0], Key[]] restartable=false",
                "EQUALS [Line[header=false, cuts=0, groups=0], Key[]] restartable=false",
                "WHITESPACE [Line[header=false, cuts=0, groups=0], Value[]] restartable=false",
                "L_BRACKET [Line[header=false, cuts=0, groups=0], Value[]] restartable=false",
                "BARE_VALUE [Line[header=false, cuts=0, groups=0], Value[], "
                        + "Composite[depth=1, indent=0, passed=-1, closes=false]] restartable=false",
                "R_BRACKET [Line[header=false, cuts=0, groups=0], Value[], "
                        + "Composite[depth=1, indent=0, passed=-1, closes=false]] restartable=false",
                "WHITESPACE [Line[header=false, cuts=0, groups=0], Trailer[spaced=false]] restartable=false",
                "SEMI_COMMENT [Line[header=false, cuts=0, groups=0], Trailer[spaced=true]] restartable=false",
                "NEWLINE [Line[header=false, cuts=0, groups=0], Trailer[spaced=true]] restartable=false",
                "EOF [Line[header=false, cuts=0, groups=0]] restartable=true");
    }

    @Test
    @DisplayName("refused mode pushes preserve the initial base frame")
    void refusedPushesNeverCorruptTheBaseFrame() {
        final String text = "a = [1\nb = 2\n";
        final TokenBuffer depthOne = LexerSupport.xiniTokens(text, LexerSupport.xiniOptions().withMaxModeDepth(1));
        final TokenBuffer depthTwo = LexerSupport.xiniTokens(text, LexerSupport.xiniOptions().withMaxModeDepth(2));
        final TokenBuffer depthThree = LexerSupport.xiniTokens(text, LexerSupport.xiniOptions().withMaxModeDepth(3));
        assertAll(
                () -> assertThat(LexerSupport.compact(depthOne)).isEqualTo(
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > L_BRACKET<[> KEY_TEXT<1> NL<\\u000A> KEY_TEXT<b> WS< > "
                                + "EQUALS<=> WS< > KEY_TEXT<2> NL<\\u000A>"),
                () -> assertThat(depthOne.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0107"),
                () -> assertThat(LexerSupport.compact(depthTwo)).isEqualTo(
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > L_BRACKET<[> STRAY_TEXT<1> NL<\\u000A> "
                                + "KEY_TEXT<b> WS< > EQUALS<=> WS< > BARE_VALUE<2> NL<\\u000A>"),
                () -> assertThat(depthTwo.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0107"),
                () -> assertThat(depthThree.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("foreign base frames return to line context without a base pop")
    void foreignBaseFramesLeaveSafely() {
        final String text = "a ] } = [1] ; c\nk = v\n";
        final TokenBuffer composite = LexerSupport.xiniTokens(text, LexerSupport.xiniOptions()
                .withInitialModes(ModeStack.of(new XiniMode.Composite(2))));
        final TokenBuffer value = LexerSupport.xiniTokens(text, LexerSupport.xiniOptions()
                .withInitialModes(ModeStack.of(new XiniMode.Value())));
        assertAll(
                () -> assertThat(LexerSupport.compact(composite)).isEqualTo(
                        "BARE_VALUE<a> WS< > R_BRACKET<]> WS< > R_BRACE<}> WS< > EQUALS<=> WS< > "
                                + "L_BRACKET<[> BARE_VALUE<1> R_BRACKET<]> WS< > SEMI_COMMENT<; c> NL<\\u000A> "
                                + "KEY_TEXT<k> WS< > EQUALS<=> WS< > BARE_VALUE<v> NL<\\u000A>"),
                () -> assertThat(LexerSupport.compact(value)).isEqualTo(
                        "BARE_VALUE<a ] } = [1]> WS< > SEMI_COMMENT<; c> NL<\\u000A> KEY_TEXT<k> WS< > "
                                + "EQUALS<=> WS< > BARE_VALUE<v> NL<\\u000A>"));
    }

    @Test
    @DisplayName("a token budget retains all remaining source in one error token")
    void tokenLimitKeepsTheRestInOneErrorToken() {
        final TokenBuffer limited = LexerSupport.xiniTokens("a = [1, 2]\nb = 2\n",
                LexerSupport.xiniOptions().withMaxTokens(3));
        assertAll(
                () -> assertThat(LexerSupport.compact(limited)).isEqualTo(
                        "KEY_TEXT<a> WS< > EQUALS<=> ERROR_TOKEN< [1, 2]\\u000Ab = 2\\u000A>"),
                () -> assertThat(limited.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0106"));
    }

    @Test
    @DisplayName("bare-value comment cutting records its complete lookahead")
    void lookaheadIsRecordedThroughTheCommentCut() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("a = b  ; c\n",
                LexerSupport.xiniOptions().withLookahead(true));
        assertThat(tokens.lookaheadEnd(4)).isEqualTo(11);
    }

    @Test
    @DisplayName("an open composite reaches end of input without a lexer diagnostic")
    void anOpenCompositeEndsTheRunWithoutADiagnostic() {
        final String text = "l = [1,\n  2,\n  3\n";
        final TokenBuffer tokens = LexerSupport.xiniTokens(text);
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit(text), XiniKind.VOCABULARY,
                XiniLexer.xini().lexer(), LexerSupport.xiniOptions());
        while (stream.advance() && !stream.kind().isEof()) {
        }
        assertAll(
                () -> assertThat(tokens.diagnostics()).isEmpty(),
                () -> assertThat(stream.modes().top()).isEqualTo(new XiniMode.Composite(1)));
    }

    @Test
    @DisplayName("a range ending inside a text block reports the missing closing delimiter")
    void rangeEndingInsideTextBlockReportsTheUnclosedBlock() {
        final String text = "t = \"\"\"\nabc\n\"\"\"\n";
        final TokenBuffer tokens = LexerSupport.xiniTokens(text, LexerSupport.xiniOptions().withRange(0, 9));
        assertAll(
                () -> assertThat(LexerSupport.compact(tokens)).isEqualTo(
                        "KEY_TEXT<t> WS< > EQUALS<=> WS< > TEXT_BLOCK<\"\"\"\\u000Aa>"),
                () -> assertThat(LexerSupport.diagnostics(tokens)).isEqualTo(
                        "XINI1003@4..7 text block is not closed; missing `\"\"\"`"));
    }

    @Test
    @DisplayName("long escaped and raw text blocks observe cancellation inside one token")
    void cancelsInsideOneLongBlock() {
        assertAll(
                () -> assertCancellationInsideBlock("t = \"\"\"\n"),
                () -> assertCancellationInsideBlock("t = '''\n"),
                () -> assertCancellationInsideToken("t = \"\"\"\n", "\\\"".repeat(200_000)),
                () -> assertCancellationInsideToken("t = \"", "\\a".repeat(200_000)));
    }

    @Test
    @Timeout(60)
    @DisplayName("pathological long tokens and deep composites remain iterative")
    void linearOnPathologicalInput() {
        final String blanks = "x = a" + " ".repeat(200_000) + "; c";
        final String nested = "x = " + "[".repeat(100_000);
        final String escapes = "t = \"\"\"\n" + "\\\"".repeat(150_000) + "\n";
        final String newlines = "x = \"" + "\n".repeat(100_000);
        final String openerBlanks = "t = \"\"\"" + " ".repeat(200_000) + "a";
        final String header = "[[".repeat(100_000);
        final TokenBuffer blankTokens = LexerSupport.xiniTokens(blanks);
        final TokenBuffer nestedTokens = LexerSupport.xiniTokens(nested);
        assertAll(
                () -> assertThat(blankTokens.text(blankTokens.size() - 2)).isEqualTo("; c"),
                () -> assertThat(nestedTokens.size()).isEqualTo(100_005),
                () -> assertThat(nestedTokens.diagnostics()).isEmpty(),
                () -> assertThat(LexerSupport.xiniTokens(escapes).text(4)).isEqualTo(escapes.substring(4)),
                () -> assertThat(LexerSupport.xiniTokens(newlines).size()).isEqualTo(100_006),
                () -> assertThat(LexerSupport.xiniTokens(openerBlanks).text(4)).isEqualTo(openerBlanks.substring(4)),
                () -> assertThat(LexerSupport.xiniTokens(header).size()).isEqualTo(200_001));
    }

    @Test
    @DisplayName("a maximum-depth composite frame saturates when another composite opens")
    void maximumDepthCompositeFrameSaturates() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("[", LexerSupport.xiniOptions()
                .withInitialModes(ModeStack.of(new XiniMode.Composite(Integer.MAX_VALUE))));
        assertAll(
                () -> assertThat(LexerSupport.compact(tokens)).isEqualTo("L_BRACKET<[>"),
                () -> assertThat(tokens.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("escaped closing delimiters remain inside a text block")
    void escapedTextBlockClosingDelimiterDoesNotCloseTheBlock() {
        assertAll(
                () -> assertTokens("t = \"\"\"\na\\\"\"\"b\n\"\"\"x",
                        "KEY_TEXT<t> WS< > EQUALS<=> WS< > TEXT_BLOCK<\"\"\"\\u000Aa\\\"\"\"b\\u000A\"\"\"> "
                                + "STRAY_TEXT<x>"),
                () -> assertThat(LexerSupport.xiniTokens("t = \"\"\"\n\\").diagnostics()).extracting(
                        diagnostic -> diagnostic.code().id()).containsExactly("XINI1003"));
    }

    @Test
    @DisplayName("block delimiter and opener edge cases retain their lexical boundaries")
    void textBlockDelimiterAndOpenerEdges() {
        assertAll(
                () -> assertTokens("t = \"\"\"\"\n\"\"\"\"",
                        "KEY_TEXT<t> WS< > EQUALS<=> WS< > TEXT_BLOCK<\"\"\"\"\\u000A\"\"\"> "
                                + "STRAY_TEXT<\">"),
                () -> assertTokens("t = '''\n\\'''\nx = 1",
                        "KEY_TEXT<t> WS< > EQUALS<=> WS< > RAW_TEXT_BLOCK<'''\\u000A\\'''> NL<\\u000A> "
                                + "KEY_TEXT<x> WS< > EQUALS<=> WS< > BARE_VALUE<1>"),
                () -> assertThat(LexerSupport.xiniTokens("t = \"\"\" \t\r\nx\r\n\"\"\"").diagnostics()).isEmpty(),
                () -> assertThat(LexerSupport.xiniTokens("t = \"open\\").diagnostics()).extracting(
                        diagnostic -> diagnostic.code().id()).containsExactly("XINI1000"));
    }

    @Test
    @DisplayName("trailing XINI blanks are separated from text after closed forms")
    void trailingBlanksAreSeparatedFromClosedFormText() {
        assertAll(
                () -> assertTokens("[a] x ; c  ", "L_BRACKET<[> SECTION_TEXT<a> R_BRACKET<]> WS< > "
                        + "STRAY_TEXT<x ; c> WS<  >"),
                () -> assertTokens("x = \"a\" \"b\"   ", "KEY_TEXT<x> WS< > EQUALS<=> WS< > STRING<\"a\"> "
                        + "WS< > STRAY_TEXT<\"b\"> WS<   >"));
    }

    @Test
    @DisplayName("line terminators and XINI blanks retain their restricted meanings")
    void lineTerminatorsAndBlanks() {
        assertAll(
                () -> assertTokens("a=1\r\nb=2\rc=3\n", "KEY_TEXT<a> EQUALS<=> BARE_VALUE<1> NL<\\u000D\\u000A> "
                        + "KEY_TEXT<b> EQUALS<=> BARE_VALUE<2> NL<\\u000D> KEY_TEXT<c> EQUALS<=> BARE_VALUE<3> "
                        + "NL<\\u000A>"),
                () -> assertTokens("a = \u000Bb", "KEY_TEXT<a> WS< > EQUALS<=> WS< > BARE_VALUE<\\u000Bb>"));
    }

    @Test
    @DisplayName("text-flow controls are reported in bare and stray text contexts")
    void textFlowControlsCoverEveryLexerConstruct() {
        final String control = Character.toString(0x202E);
        final TokenBuffer bare = LexerSupport.xiniTokens("a = " + control + "b");
        final TokenBuffer header = LexerSupport.xiniTokens("[a] " + control);
        final TokenBuffer type = LexerSupport.xiniTokens("a: T " + control);
        final TokenBuffer trailer = LexerSupport.xiniTokens("a = \"x\" " + control);
        final TokenBuffer openHeader = LexerSupport.xiniTokens("[a " + control);
        assertAll(
                () -> assertThat(LexerSupport.diagnostics(bare)).isEqualTo(
                        "XINI0013@4..5 text-flow control character U+202E in text"),
                () -> assertThat(LexerSupport.diagnostics(header)).isEqualTo(
                        "XINI0013@4..5 text-flow control character U+202E in text"),
                () -> assertThat(LexerSupport.diagnostics(type)).isEqualTo(
                        "XINI0013@5..6 text-flow control character U+202E in text"),
                () -> assertThat(LexerSupport.diagnostics(trailer)).isEqualTo(
                        "XINI0013@8..9 text-flow control character U+202E in text"),
                () -> assertThat(openHeader.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("forbidden control boundaries and overlapping diagnostics remain distinct")
    void controlCharacterBoundariesAndPositions() {
        final TokenBuffer controls = LexerSupport.xiniTokens("a = \u0008b\u000Cc\u000Ed\u001Fe\u007Ff");
        final TokenBuffer allowed = LexerSupport.xiniTokens("a = \u0080");
        final TokenBuffer overlap = LexerSupport.xiniTokens("a = \u0001" + Character.toString(0x202E));
        final TokenBuffer key = LexerSupport.xiniTokens("a\u001A = 1");
        final TokenBuffer header = LexerSupport.xiniTokens("[a\u001A");
        final TokenBuffer eof = LexerSupport.xiniTokens("a = \u001A");
        assertAll(
                () -> assertThat(LexerSupport.diagnostics(controls)).isEqualTo(
                        "XINI0011@4..5 control character U+0008 is not allowed here; use an escape inside a string"),
                () -> assertForbiddenControl('\u000C', "000C"),
                () -> assertForbiddenControl('\u000E', "000E"),
                () -> assertForbiddenControl('\u001F', "001F"),
                () -> assertForbiddenControl('\u007F', "007F"),
                () -> assertThat(allowed.diagnostics()).isEmpty(),
                () -> assertThat(LexerSupport.diagnostics(overlap)).isEqualTo(
                        "XINI0011@4..5 control character U+0001 is not allowed here; use an escape inside a string\n"
                                + "XINI0013@5..6 text-flow control character U+202E in text"),
                () -> assertThat(LexerSupport.flags(key, 1)).isEqualTo(TokenFlags.MALFORMED),
                () -> assertThat(LexerSupport.flags(header, 2)).isEqualTo(TokenFlags.MALFORMED),
                () -> assertThat(LexerSupport.diagnostics(eof)).isEqualTo(
                        "XINI0011@4..5 control character U+001A is not allowed here; use an escape inside a string"));
    }

    @Test
    @DisplayName("every permitted foreign base frame remains safe for lexical input")
    void everyForeignBaseFrameLeavesSafely() {
        final String text = "a = [1] ; c\nk = v\n";
        assertAll(
                () -> assertThat(LexerSupport.xiniTokens(text, LexerSupport.xiniOptions().withInitialModes(
                        ModeStack.of(new XiniMode.Key()))).size()).isPositive(),
                () -> assertThat(LexerSupport.xiniTokens(text, LexerSupport.xiniOptions().withInitialModes(
                        ModeStack.of(new XiniMode.Type(XiniMode.Type.Form.ANNOTATION)))).size()).isPositive(),
                () -> assertThat(LexerSupport.xiniTokens(text, LexerSupport.xiniOptions().withInitialModes(
                        ModeStack.of(new XiniMode.Trailer(false)))).size()).isPositive(),
                () -> assertThat(LexerSupport.xiniTokens(text, LexerSupport.xiniOptions().withInitialModes(
                        ModeStack.of(new XiniMode.Trailer(true)))).size()).isPositive(),
                () -> assertThat(LexerSupport.xiniTokens(text, LexerSupport.xiniOptions().withInitialModes(
                        ModeStack.of(new XiniMode.SectionHeader(false)))).size()).isPositive(),
                () -> assertThat(LexerSupport.xiniTokens(text, LexerSupport.xiniOptions().withInitialModes(
                        ModeStack.of(new XiniMode.SectionHeader(true)))).size()).isPositive(),
                () -> assertThat(LexerSupport.xiniTokens(text, LexerSupport.xiniOptions().withInitialModes(
                        ModeStack.of(new XiniMode.Composite(1)))).size()).isPositive(),
                () -> assertThat(LexerSupport.xiniTokens(text, LexerSupport.xiniOptions().withInitialModes(
                        ModeStack.of(new XiniMode.Directive(XiniKind.KW_INCLUDE)))).size()).isPositive());
    }

    @Test
    @DisplayName("recognized directive lines use keyword and blank-separated argument tokens")
    void directiveTokensRetainTheirLineText() {
        assertAll(
                () -> assertTokens("#include 'a' ; note", "KW_INCLUDE<#include> WS< > RAW_STRING<'a'> WS< > "
                        + "SEMI_COMMENT<; note>"),
                () -> assertTokens("#include? 'a' as local", "KW_INCLUDE_OPTIONAL<#include?> WS< > "
                        + "RAW_STRING<'a'> WS< > DIRECTIVE_ARGUMENT<as> WS< > DIRECTIVE_ARGUMENT<local>"),
                () -> assertTokens("#define NAME(a) x", "KW_DEFINE<#define> WS< > "
                        + "DIRECTIVE_ARGUMENT<NAME(a)> WS< > DIRECTIVE_ARGUMENT<x>"),
                () -> assertTokens("#region ; not a comment  ", "KW_REGION<#region> WS< > "
                        + "DIRECTIVE_ARGUMENT<; not a comment> WS<  >"),
                () -> assertTokens("#include 'a';note", "KW_INCLUDE<#include> WS< > STRAY_TEXT<'a';note>"));
    }

    @Test
    @DisplayName("directive edge tokens retain exact comment string label and terminator boundaries")
    void directiveEdgeTokensRetainLiteralBoundaries() {
        assertAll(
                () -> assertTokens("#include?= 1", "HASH_COMMENT<#include?= 1>"),
                () -> assertTokens("#include ?= 1", "KW_INCLUDE<#include> WS< > DIRECTIVE_ARGUMENT<?=> WS< > "
                        + "DIRECTIVE_ARGUMENT<1>"),
                () -> assertTokens("#include 'a'#x", "KW_INCLUDE<#include> WS< > STRAY_TEXT<'a'#x>"),
                () -> assertTokens("#include \"\"\"a\"\"\"", "KW_INCLUDE<#include> WS< > STRAY_TEXT<\"\"\"a\"\"\">"),
                () -> assertTokens("#region", "KW_REGION<#region>"),
                () -> assertTokens("#endregion x # y", "KW_ENDREGION<#endregion> WS< > DIRECTIVE_ARGUMENT<x # y>"),
                () -> assertTokens("#module app.base", "KW_MODULE<#module> WS< > DIRECTIVE_ARGUMENT<app.base>"));
    }

    @Test
    @DisplayName("directive near misses remain comments with one XINI warning")
    void directiveNearMissesRemainComments() {
        final TokenBuffer typo = LexerSupport.xiniTokens("#includes 'a'");
        assertAll(
                () -> assertThat(LexerSupport.compact(typo)).isEqualTo("HASH_COMMENT<#includes 'a'>"),
                () -> assertThat(LexerSupport.diagnostics(typo)).isEqualTo(
                        "XINI0230@0..9 this line is a comment; did you mean the directive `#include`?"),
                () -> assertThat(LexerSupport.flags(typo, 0)).isZero(),
                () -> assertThat(LexerSupport.xiniTokens("#Include = yes").diagnostics()).isEmpty(),
                () -> assertThat(LexerSupport.xiniTokens("#iffy").diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("every directive spelling reaches its matching keyword kind")
    void directiveKeywordTableMatchesEverySpelling() {
        final XiniKind[] expected = {
                XiniKind.KW_XINI, XiniKind.KW_MODULE, XiniKind.KW_INCLUDE, XiniKind.KW_INCLUDE_OPTIONAL,
                XiniKind.KW_SCRIPTS, XiniKind.KW_DEFINE, XiniKind.KW_UNDEF, XiniKind.KW_IF, XiniKind.KW_IFDEF,
                XiniKind.KW_IFNDEF, XiniKind.KW_ELIF, XiniKind.KW_ELSE, XiniKind.KW_ENDIF, XiniKind.KW_ERROR,
                XiniKind.KW_WARNING, XiniKind.KW_REGION, XiniKind.KW_ENDREGION, XiniKind.KW_ELIFDEF,
                XiniKind.KW_ELIFNDEF, XiniKind.KW_OPEN, XiniKind.KW_PRAGMA, XiniKind.KW_ONCE, XiniKind.KW_REQUIRE,
                XiniKind.KW_SCHEMA, XiniKind.KW_STRICT, XiniKind.KW_FEATURE, XiniKind.KW_PREVIEW,
                XiniKind.KW_UNSAFE
        };

        assertThat(DirectiveNames.count()).isEqualTo(expected.length);
        for (int index = 0; index < expected.length; index++) {
            final String spelling = DirectiveNames.spelling(index);
            final TokenBuffer tokens = LexerSupport.xiniTokens("#" + spelling + "\n");

            assertThat(XiniKind.of(tokens.kind(0))).isEqualTo(expected[index]);
            assertThat(expected[index].spec().fixedText()).isEqualTo("#" + spelling);
        }
    }

    @Test
    @DisplayName("directive comments warn at literal spans without framework diagnostics")
    void directiveCommentWarningsRetainLiteralSpansAndMessages() {
        final String expected = "this line is a comment; did you mean the directive `#include`?";
        assertAll(
                () -> assertThat(LexerSupport.diagnostics(LexerSupport.xiniTokens("#includes 'x'")))
                        .isEqualTo("XINI0230@0..9 " + expected),
                () -> assertThat(LexerSupport.diagnostics(LexerSupport.xiniTokens("#INCLUDE 'x'")))
                        .isEqualTo("XINI0230@0..8 " + expected),
                () -> assertThat(LexerSupport.diagnostics(LexerSupport.xiniTokens("#inlcude 'x'")))
                        .isEqualTo("XINI0230@0..8 " + expected),
                () -> assertThat(LexerSupport.diagnostics(LexerSupport.xiniTokens("#include'x'")))
                        .isEqualTo("XINI0230@0..8 " + expected),
                () -> assertThat(LexerSupport.diagnostics(LexerSupport.xiniTokens("#if!x")))
                        .isEqualTo("XINI0230@0..3 this line is a comment; did you mean the directive `#if`?"),
                () -> assertThat(LexerSupport.diagnostics(LexerSupport.xiniTokens("#endif;")))
                        .isEqualTo("XINI0230@0..6 this line is a comment; did you mean the directive `#endif`?"),
                () -> assertThat(LexerSupport.xiniTokens("#include 'x'\n#define A").diagnostics()).allSatisfy(
                        diagnostic -> assertThat(diagnostic.code().id()).doesNotStartWith("AN")));
    }

    @Test
    @DisplayName("directive line endings controls modes and cancellation retain their special rules")
    void directiveLexerLimitsAndBoundariesAreStable() {
        final TokenBuffer lineEndings = LexerSupport.xiniTokens("#include 'a'\r\n#include 'b'\r#include 'c'");
        final TokenBuffer controls = LexerSupport.xiniTokens("#include a" + Character.toString(0x202E) + "\u0001");
        final TokenBuffer depthOne = LexerSupport.xiniTokens("#define X #if\n",
                LexerSupport.xiniOptions().withMaxModeDepth(1));
        final TokenBuffer includeBase = LexerSupport.xiniTokens("path\n", LexerSupport.xiniOptions()
                .withInitialModes(ModeStack.of(new XiniMode.Directive(XiniKind.KW_INCLUDE))));
        final TokenBuffer regionBase = LexerSupport.xiniTokens("label\n", LexerSupport.xiniOptions()
                .withInitialModes(ModeStack.of(new XiniMode.Directive(XiniKind.KW_REGION))));

        assertAll(
                () -> assertThat(LexerSupport.compact(lineEndings)).isEqualTo("KW_INCLUDE<#include> WS< > "
                        + "RAW_STRING<'a'> NL<\\u000D\\u000A> KW_INCLUDE<#include> WS< > RAW_STRING<'b'> "
                        + "NL<\\u000D> KW_INCLUDE<#include> WS< > RAW_STRING<'c'>"),
                () -> assertThat(LexerSupport.diagnostics(controls)).isEqualTo(
                        "XINI0011@11..12 control character U+0001 is not allowed here; "
                                + "use an escape inside a string\n"
                                + "XINI0013@10..11 text-flow control character U+202E in a directive"),
                () -> assertThat(depthOne.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0107"),
                () -> assertThat(LexerSupport.compact(includeBase)).isEqualTo(
                        "DIRECTIVE_ARGUMENT<path> NL<\\u000A>"),
                () -> assertThat(LexerSupport.compact(regionBase)).isEqualTo(
                        "DIRECTIVE_ARGUMENT<label> NL<\\u000A>"),
                () -> assertCancellationInsideToken("#if", " ".repeat(1_000_000) + "="));
    }

    @Test
    @DisplayName("two runs of the same source have identical dumps")
    void everyRunIsDeterministic() {
        final String text = "secret a.b: List<int> = [1, [2]] ; c\n[s] ; x\nk = \"v\" ; c\n";
        assertThat(LexerSupport.xiniTokens(text).dump()).isEqualTo(LexerSupport.xiniTokens(text).dump());
    }

    /**
     * Counts opener-only polling, then cancels at the next poll while the same token scans a long body.
     *
     * @param opener text-block opener including its line terminator
     */
    private static void assertCancellationInsideBlock(@NotNull final String opener) {
        assertCancellationInsideToken(opener, "a".repeat(200_000));
    }

    /**
     * Counts prefix polling, then cancels when the token body performs its next bulk scan.
     *
     * @param prefix source text before the long token body
     * @param body long token body that must observe cancellation
     */
    private static void assertCancellationInsideToken(@NotNull final String prefix, @NotNull final String body) {
        final AtomicInteger prefixPolls = new AtomicInteger();
        LexerSupport.xiniTokens(prefix, LexerSupport.xiniOptions().withCancellation(() -> {
            prefixPolls.incrementAndGet();
            return false;
        }));
        final AtomicInteger polls = new AtomicInteger();
        final LexOptions options = LexerSupport.xiniOptions()
                .withCancellation(() -> polls.incrementAndGet() > prefixPolls.get());
        assertThatThrownBy(() -> LexerSupport.xiniTokens(prefix + body, options))
                .isInstanceOf(CancelledException.class);
        assertThat(polls.get()).isGreaterThan(prefixPolls.get());
    }

    /**
     * Verifies one forbidden-control boundary with its fixed diagnostic spelling.
     *
     * @param control forbidden UTF-16 unit
     * @param code fixed upper-case hexadecimal code
     */
    private static void assertForbiddenControl(final char control, @NotNull final String code) {
        assertThat(LexerSupport.diagnostics(LexerSupport.xiniTokens("a = " + control))).isEqualTo(
                "XINI0011@4..5 control character U+" + code
                        + " is not allowed here; use an escape inside a string");
    }

    /**
     * Compares the compact token sequence with a hand-written literal expectation.
     *
     * @param input source input
     * @param expected expected compact tokens
     */
    private static void assertTokens(@NotNull final String input, @NotNull final String expected) {
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens(input))).isEqualTo(expected);
    }
}
