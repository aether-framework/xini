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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies INI-level tokenization, profile differences, modes and lexer limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniLexerTest {

    /**
     * End-of-file character used by literal fixtures.
     */
    private static final String SUB = "\u001A";

    /**
     * Byte-order mark used by literal fixtures.
     */
    private static final String BOM = "\uFEFF";

    @Test
    @DisplayName("INI lexer factories return one shared instance for each profile")
    void iniReturnsOneInstancePerProfile() {
        assertAll(
                () -> assertThat(XiniLexer.ini(XiniProfile.INI_1))
                        .isSameAs(XiniLexer.ini(XiniProfile.INI_1)),
                () -> assertThat(XiniLexer.ini(XiniProfile.WINDOWS))
                        .isSameAs(XiniLexer.ini(XiniProfile.WINDOWS)),
                () -> assertThat(XiniLexer.ini(XiniProfile.CONFIGPARSER))
                        .isSameAs(XiniLexer.ini(XiniProfile.CONFIGPARSER)),
                () -> assertThat(XiniLexer.ini(XiniProfile.INI_1))
                        .isNotSameAs(XiniLexer.ini(XiniProfile.WINDOWS)));
    }

    @Test
    @DisplayName("the INI lexer factory rejects a null profile")
    void iniRejectsNull() {
        assertThatThrownBy(() -> XiniLexer.ini(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("profile");
    }

    @Test
    @DisplayName("the lexer callback rejects a null context")
    void nextRejectsNull() {
        assertThatThrownBy(() -> XiniLexer.ini(XiniProfile.INI_1).next(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("cx");
    }

    @Test
    @DisplayName("lexer summaries name the INI level and selected profile")
    void toStringNamesTheProfile() {
        assertThat(Stream.of(XiniProfile.values()).map(profile -> XiniLexer.ini(profile).toString()))
                .containsExactly(
                        "XiniLexer[ini, profile=ini-1]",
                        "XiniLexer[ini, profile=windows]",
                        "XiniLexer[ini, profile=configparser]");
    }

    /**
     * Distinguishes the shared XINI-level lexers.
     */
    @Test
    @DisplayName("the library lexer and the documentation lexer are shared instances of their own")
    void libraryLexerIsShared() {
        assertThat(XiniLexer.library()).isSameAs(XiniLexer.library()).isNotSameAs(XiniLexer.xini());
        assertThat(XiniLexer.library()).hasToString("XiniLexer[xini, library]");
        assertThat(XiniLexer.xini()).hasToString("XiniLexer[xini]");
        assertThat(XiniLexer.xiniDocs()).isSameAs(XiniLexer.xiniDocs()).isNotSameAs(XiniLexer.xini());
        assertThat(XiniLexer.xiniDocs()).hasToString("XiniLexer[xini, docs]");
    }

    @Test
    @DisplayName("each XINI lexer caches its framework adapter")
    void lexerIsCreatedOnce() {
        final XiniLexer lexer = XiniLexer.ini(XiniProfile.INI_1);
        assertThat(lexer.lexer()).isSameAs(lexer.lexer());
    }

    @Test
    @DisplayName("whole-file INI runs start in a non-header line base frame")
    void initialModesIsTheBodyLine() {
        final ModeStack modes = XiniLexer.ini(XiniProfile.INI_1).initialModes();
        assertAll(
                () -> assertThat(modes.depth()).isEqualTo(1),
                () -> assertThat(modes.top()).isEqualTo(new XiniMode.Line(false)),
                () -> assertThat(XiniLexer.ini(XiniProfile.WINDOWS).initialModes()).isSameAs(modes));
    }

    @Test
    @DisplayName("restartability accepts exactly a base non-header line frame")
    void restartabilityIsRestrictedToBodyLineBaseFrames() {
        final XiniLexer lexer = XiniLexer.ini(XiniProfile.INI_1);
        assertAll(
                () -> assertThat(lexer.isRestartable(ModeStack.of(new XiniMode.Line(false)))).isTrue(),
                () -> assertThat(lexer.isRestartable(ModeStack.of(new XiniMode.Line(true)))).isFalse(),
                () -> assertThat(lexer.isRestartable(
                        ModeStack.of(new XiniMode.Line(false)).push(new XiniMode.Value()))).isFalse(),
                () -> assertThat(lexer.isRestartable(ModeStack.of(new XiniMode.Value()))).isFalse(),
                () -> assertThatThrownBy(() -> lexer.isRestartable(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("modes"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("referenceProfileLines")
    @DisplayName("reference-profile lines have their specified token shapes")
    void lexesTheReferenceProfileLines(@NotNull final String name,
                                       @NotNull final String input,
                                       @NotNull final String expected) {
        assertThat(LexerSupport.compact(LexerSupport.tokens(XiniProfile.INI_1, input)))
                .as(name)
                .isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("profileKnobLines")
    @DisplayName("loader profiles change only configured blanks comments and delimiters")
    void lexesTheProfileKnobs(@NotNull final String name,
                              @NotNull final XiniProfile profile,
                              @NotNull final String input,
                              @NotNull final String expected) {
        assertThat(LexerSupport.compact(LexerSupport.tokens(profile, input))).as(name).isEqualTo(expected);
    }

    @Test
    @DisplayName("script-shaped text remains opaque at INI level")
    void scriptShapesRemainIniData() {
        final TokenBuffer tokens = LexerSupport.tokens(XiniProfile.INI_1,
                "home = ${HOME}/data\nfn x(y) = 1\n");

        assertThat(LexerSupport.compact(tokens)).isEqualTo(
                "KEY_TEXT<home> WS< > EQUALS<=> WS< > BARE_VALUE<${HOME}/data> NL<\\u000A> "
                        + "KEY_TEXT<fn x(y)> WS< > EQUALS<=> WS< > BARE_VALUE<1> NL<\\u000A>");
        for (int index = 0; index < tokens.size(); index++) {
            assertThat(tokens.flags(index) & XiniLexer.REGION_END).isZero();
        }
    }

    @Test
    @DisplayName("an entry dump retains offsets flags terminator and end of input")
    void dumpsAnEntryWithFlagsAndOffsets() {
        assertThat(LexerSupport.tokens(XiniProfile.INI_1, "indent size = 2\n").dump()).isEqualTo("""
                KEY_TEXT@0..11 "indent size" [AT_LINE_START]
                WHITESPACE@11..12 " "
                EQUALS@12..13 "="
                WHITESPACE@13..14 " "
                BARE_VALUE@14..15 "2"
                NEWLINE@15..16 "\\n"
                EOF@16..16 "" [PRECEDED_BY_NEWLINE,AT_LINE_START]
                """);
    }

    @Test
    @DisplayName("a representative file retains every comment quote bracket and trailing backslash")
    void dumpsTheSampleFile() {
        final String text = """
                ; settings
                name = demo
                [paths]
                home = "C:\\Users\\bob"
                tmp=C:\\temp\\
                [*.md]
                flag
                """;
        assertThat(LexerSupport.tokens(XiniProfile.INI_1, text).dump()).isEqualTo("""
                SEMI_COMMENT@0..10 "; settings"
                NEWLINE@10..11 "\\n"
                KEY_TEXT@11..15 "name" [PRECEDED_BY_NEWLINE,AT_LINE_START]
                WHITESPACE@15..16 " "
                EQUALS@16..17 "="
                WHITESPACE@17..18 " "
                BARE_VALUE@18..22 "demo"
                NEWLINE@22..23 "\\n"
                L_BRACKET@23..24 "[" [JOINT_WITH_NEXT,PRECEDED_BY_NEWLINE,AT_LINE_START]
                SECTION_TEXT@24..29 "paths" [JOINT_WITH_NEXT]
                R_BRACKET@29..30 "]"
                NEWLINE@30..31 "\\n"
                KEY_TEXT@31..35 "home" [PRECEDED_BY_NEWLINE,AT_LINE_START]
                WHITESPACE@35..36 " "
                EQUALS@36..37 "="
                WHITESPACE@37..38 " "
                BARE_VALUE@38..52 "\\\"C:\\\\Users\\\\bob\\\""
                NEWLINE@52..53 "\\n"
                KEY_TEXT@53..56 "tmp" [JOINT_WITH_NEXT,PRECEDED_BY_NEWLINE,AT_LINE_START]
                EQUALS@56..57 "=" [JOINT_WITH_NEXT]
                BARE_VALUE@57..65 "C:\\\\temp\\\\"
                NEWLINE@65..66 "\\n"
                L_BRACKET@66..67 "[" [JOINT_WITH_NEXT,PRECEDED_BY_NEWLINE,AT_LINE_START]
                SECTION_TEXT@67..71 "*.md" [JOINT_WITH_NEXT]
                R_BRACKET@71..72 "]"
                NEWLINE@72..73 "\\n"
                KEY_TEXT@73..77 "flag" [PRECEDED_BY_NEWLINE,AT_LINE_START]
                NEWLINE@77..78 "\\n"
                EOF@78..78 "" [PRECEDED_BY_NEWLINE,AT_LINE_START]
                """);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("endOfFileCharacterCases")
    @DisplayName("the final end-of-file character is retained and diagnosed at its exact span")
    void endOfFileCharacter(@NotNull final String name,
                            @NotNull final String input,
                            @NotNull final String expected,
                            final int diagnosticStart) {
        final TokenBuffer tokens = LexerSupport.tokens(XiniProfile.INI_1, input);
        assertThat(LexerSupport.compact(tokens)).as(name).isEqualTo(expected);
        if (diagnosticStart < 0) {
            assertThat(tokens.diagnostics()).as(name).isEmpty();
        } else {
            assertAll(
                    () -> assertThat(tokens.diagnostics()).as(name).hasSize(1),
                    () -> assertThat(tokens.diagnostics().getFirst().code()).isSameAs(XiniSyntaxCodes.EOF_CHARACTER),
                    () -> assertThat(tokens.diagnostics().getFirst().severity().name()).isEqualTo("WARNING"),
                    () -> assertThat(tokens.diagnostics().getFirst().message().toPlainString())
                            .isEqualTo("end-of-file character U+001A is ignored"),
                    () -> assertThat(tokens.diagnostics().getFirst().anchorSpan().start()).isEqualTo(diagnosticStart),
                    () -> assertThat(tokens.diagnostics().getFirst().anchorSpan().end())
                            .isEqualTo(diagnosticStart + 1));
        }
    }

    @Test
    @DisplayName("the end-of-file character depends on complete text end rather than selected range end")
    void endOfFileCharacterIsDecidedByTheTextEnd() {
        final TokenBuffer keyThenEndOfRange = LexerSupport.tokens(XiniProfile.INI_1, "a" + SUB + "\n",
                LexerSupport.options(XiniProfile.INI_1).withRange(0, 2));
        final TokenBuffer atRangeStart = LexerSupport.tokens(XiniProfile.INI_1, SUB + "\n",
                LexerSupport.options(XiniProfile.INI_1).withRange(0, 1));
        final TokenBuffer afterBlank = LexerSupport.tokens(XiniProfile.INI_1, " " + SUB + "\n",
                LexerSupport.options(XiniProfile.INI_1).withRange(0, 2));
        assertAll(
                () -> assertThat(LexerSupport.compact(keyThenEndOfRange)).isEqualTo("KEY_TEXT<a\\u001A>"),
                () -> assertThat(keyThenEndOfRange.diagnostics()).isEmpty(),
                () -> assertThat(LexerSupport.compact(atRangeStart)).isEqualTo("KEY_TEXT<\\u001A>"),
                () -> assertThat(atRangeStart.diagnostics()).isEmpty(),
                () -> assertThat(LexerSupport.compact(afterBlank)).isEqualTo("WS< > KEY_TEXT<\\u001A>"),
                () -> assertThat(afterBlank.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("the final end-of-file character dump carries one warning and exact source range")
    void dumpsTheEndOfFileCharacterDiagnostic() {
        assertThat(LexerSupport.tokens(XiniProfile.INI_1, "a = 1" + SUB).dump()).isEqualTo("""
                KEY_TEXT@0..1 "a" [AT_LINE_START]
                WHITESPACE@1..2 " "
                EQUALS@2..3 "="
                WHITESPACE@3..4 " "
                BARE_VALUE@4..5 "1"
                EOF_CHARACTER@5..6 "\\u{001A}"
                  warning[XINI0012] {} @#0:5..6
                EOF@6..6 ""
                """);
    }

    @Test
    @DisplayName("only an unremoved byte-order mark at complete-text offset zero is trivia")
    void byteOrderMark() {
        final TokenBuffer ordinary = LexerSupport.tokens(XiniProfile.INI_1, BOM + "[s]\n" + BOM + "k = v");
        final TokenBuffer doubled = LexerSupport.tokens(XiniProfile.INI_1, BOM + BOM);
        final XiniLexer lexer = XiniLexer.ini(XiniProfile.INI_1);
        final SourceUnit removedUnit = SourceUnit.standalone(SourceText.of("test.ini", BOM + "k=v", 3));
        final TokenBuffer removed = Tokenizer.tokenize(removedUnit, XiniKind.VOCABULARY, lexer.lexer(),
                LexerSupport.options(XiniProfile.INI_1));
        assertAll(
                () -> assertThat(LexerSupport.compact(ordinary)).isEqualTo(
                        "BYTE_ORDER_MARK<\\uFEFF> L_BRACKET<[> SECTION_TEXT<s> R_BRACKET<]> NL<\\u000A> "
                                + "KEY_TEXT<\\uFEFFk> WS< > EQUALS<=> WS< > BARE_VALUE<v>"),
                () -> assertThat(LexerSupport.compact(doubled))
                        .isEqualTo("BYTE_ORDER_MARK<\\uFEFF> KEY_TEXT<\\uFEFF>"),
                () -> assertThat(LexerSupport.compact(removed))
                        .isEqualTo("KEY_TEXT<\\uFEFFk> EQUALS<=> BARE_VALUE<v>"),
                () -> assertThat(ordinary.flags(1) & de.splatgames.aether.nodes.lex.TokenFlags.AT_LINE_START)
                        .isNotZero());
    }

    @Test
    @DisplayName("LF CRLF and lone CR are the only physical line terminators")
    void lineTerminators() {
        final String mixed = "a\r\nb\rc\nd";
        final String comment = ";c\rk = v";
        final TokenBuffer prefix = LexerSupport.tokens(XiniProfile.INI_1, "a\r\nb",
                LexerSupport.options(XiniProfile.INI_1).withRange(0, 2));
        assertAll(
                () -> assertThat(LexerSupport.compact(LexerSupport.tokens(XiniProfile.INI_1, mixed))).isEqualTo(
                        "KEY_TEXT<a> NL<\\u000D\\u000A> KEY_TEXT<b> NL<\\u000D> KEY_TEXT<c> "
                                + "NL<\\u000A> KEY_TEXT<d>"),
                () -> assertThat(LexerSupport.compact(LexerSupport.tokens(XiniProfile.INI_1, comment))).isEqualTo(
                        "SEMI_COMMENT<;c> NL<\\u000D> KEY_TEXT<k> WS< > EQUALS<=> WS< > BARE_VALUE<v>"),
                () -> assertThat(LexerSupport.compact(prefix)).isEqualTo("KEY_TEXT<a> NL<\\u000D>"));
    }

    @Test
    @DisplayName("non-profile whitespace and non-ASCII separators remain content")
    void contentCharacters() {
        final String text = "k\u00A0 = a\u000Bb\u0085c\u2028d\u0000\n";
        final TokenBuffer tokens = LexerSupport.tokens(XiniProfile.INI_1, text);
        assertAll(
                () -> assertThat(LexerSupport.compact(tokens)).isEqualTo(
                        "KEY_TEXT<k\\u00A0> WS< > EQUALS<=> WS< > "
                                + "BARE_VALUE<a\\u000Bb\\u0085c\\u2028d\\u0000> NL<\\u000A>"),
                () -> assertThat(tokens.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("valid pairs and lone surrogates remain lossless token content")
    void surrogates() {
        final String text = "\uD83D\uDE00 = \uD83D\uDE00\n\uD800=\uDC00";
        assertThat(LexerSupport.compact(LexerSupport.tokens(XiniProfile.INI_1, text))).isEqualTo(
                "KEY_TEXT<\\uD83D\\uDE00> WS< > EQUALS<=> WS< > BARE_VALUE<\\uD83D\\uDE00> "
                        + "NL<\\u000A> KEY_TEXT<\\uD800> EQUALS<=> BARE_VALUE<\\uDC00>");
    }

    @Test
    @DisplayName("empty input has only EOF and blank input has one whitespace token")
    void emptyAndBlankInput() {
        assertAll(
                () -> assertThat(LexerSupport.compact(LexerSupport.tokens(XiniProfile.INI_1, ""))).isEmpty(),
                () -> assertThat(LexerSupport.tokens(XiniProfile.INI_1, "").size()).isEqualTo(1),
                () -> assertThat(LexerSupport.compact(LexerSupport.tokens(XiniProfile.INI_1, "  \t")))
                        .isEqualTo("WS<  \\u0009>"));
    }

    @Test
    @DisplayName("token-stream mode stacks preserve section and value context through line ends")
    void modeStacksAtTokenStarts() {
        final XiniLexer lexer = XiniLexer.ini(XiniProfile.INI_1);
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit("[s] t\nk = v"), XiniKind.VOCABULARY,
                lexer.lexer(), LexerSupport.options(XiniProfile.INI_1));
        final List<String> observed = new ArrayList<>();
        while (stream.advance()) {
            observed.add(stream.kind().name() + "@" + stream.start() + " " + stream.modes()
                    + " restartable=" + stream.isRestartable());
        }
        assertThat(observed).containsExactly(
                "L_BRACKET@0 [Line[header=false, cuts=0, groups=0]] restartable=true",
                "SECTION_TEXT@1 [Line[header=false, cuts=0, groups=0], SectionHeader[closed=false]] restartable=false",
                "R_BRACKET@2 [Line[header=false, cuts=0, groups=0], SectionHeader[closed=false]] restartable=false",
                "WHITESPACE@3 [Line[header=false, cuts=0, groups=0], SectionHeader[closed=true]] restartable=false",
                "STRAY_TEXT@4 [Line[header=false, cuts=0, groups=0], SectionHeader[closed=true]] restartable=false",
                "NEWLINE@5 [Line[header=false, cuts=0, groups=0], SectionHeader[closed=true]] restartable=false",
                "KEY_TEXT@6 [Line[header=false, cuts=0, groups=0]] restartable=true",
                "WHITESPACE@7 [Line[header=false, cuts=0, groups=0]] restartable=true",
                "EQUALS@8 [Line[header=false, cuts=0, groups=0]] restartable=true",
                "WHITESPACE@9 [Line[header=false, cuts=0, groups=0], Value[]] restartable=false",
                "BARE_VALUE@10 [Line[header=false, cuts=0, groups=0], Value[]] restartable=false",
                "EOF@11 [Line[header=false, cuts=0, groups=0], Value[]] restartable=false");
    }

    @Test
    @DisplayName("refused pushes continue in the unchanged mode and report one framework diagnostic")
    void refusedPushesLexOn() {
        final String text = "a = b\n[s] x\nc = d\n";
        final TokenBuffer refused = LexerSupport.tokens(XiniProfile.INI_1, text,
                LexerSupport.options(XiniProfile.INI_1).withMaxModeDepth(1));
        final TokenBuffer accepted = LexerSupport.tokens(XiniProfile.INI_1, text,
                LexerSupport.options(XiniProfile.INI_1).withMaxModeDepth(2));
        assertAll(
                () -> assertThat(LexerSupport.compact(refused)).isEqualTo(
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > KEY_TEXT<b> NL<\\u000A> L_BRACKET<[> "
                                + "KEY_TEXT<s] x> NL<\\u000A> KEY_TEXT<c> WS< > EQUALS<=> WS< > KEY_TEXT<d> "
                                + "NL<\\u000A>"),
                () -> assertThat(refused.diagnostics()).hasSize(1),
                () -> assertThat(refused.diagnostics().getFirst().code().id()).isEqualTo("AN0107"),
                () -> assertThat(refused.diagnostics().getFirst().anchorSpan().start()).isEqualTo(2),
                () -> assertThat(LexerSupport.compact(accepted)).isEqualTo(
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > BARE_VALUE<b> NL<\\u000A> L_BRACKET<[> "
                                + "SECTION_TEXT<s> R_BRACKET<]> WS< > STRAY_TEXT<x> NL<\\u000A> "
                                + "KEY_TEXT<c> WS< > EQUALS<=> WS< > BARE_VALUE<d> NL<\\u000A>"),
                () -> assertThat(accepted.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("foreign base frames leave safely and default framework modes behave as line context")
    void foreignBaseFrames() {
        final String continuation = "x y\nk = v\n";
        final TokenBuffer value = LexerSupport.tokens(XiniProfile.INI_1, continuation,
                LexerSupport.options(XiniProfile.INI_1).withInitialModes(ModeStack.of(new XiniMode.Value())));
        final TokenBuffer header = LexerSupport.tokens(XiniProfile.INI_1, "x]y\nk = v\n",
                LexerSupport.options(XiniProfile.INI_1)
                        .withInitialModes(ModeStack.of(new XiniMode.SectionHeader(false))));
        final TokenBuffer foreign = LexerSupport.tokens(XiniProfile.INI_1, "[s]\nk = v\n",
                LexOptions.defaults().withContractPolicy(GrammarBugPolicy.THROW));
        assertAll(
                () -> assertThat(LexerSupport.compact(value)).isEqualTo(
                        "BARE_VALUE<x y> NL<\\u000A> KEY_TEXT<k> WS< > EQUALS<=> WS< > BARE_VALUE<v> "
                                + "NL<\\u000A>"),
                () -> assertThat(LexerSupport.compact(header)).isEqualTo(
                        "SECTION_TEXT<x> R_BRACKET<]> STRAY_TEXT<y> NL<\\u000A> KEY_TEXT<k> WS< > EQUALS<=> "
                                + "WS< > BARE_VALUE<v> NL<\\u000A>"),
                () -> assertThat(LexerSupport.compact(foreign)).isEqualTo(
                        "L_BRACKET<[> SECTION_TEXT<s> R_BRACKET<]> NL<\\u000A> KEY_TEXT<k> WS< > EQUALS<=> "
                                + "WS< > BARE_VALUE<v> NL<\\u000A>"));
    }

    @Test
    @DisplayName("token limits retain unscanned text in one framework error token")
    void tokenLimitAbortKeepsTheText() {
        final String text = "a = b\nc = d\n";
        final TokenBuffer limited = LexerSupport.tokens(XiniProfile.INI_1, text,
                LexerSupport.options(XiniProfile.INI_1).withMaxTokens(3));
        final TokenBuffer exact = LexerSupport.tokens(XiniProfile.INI_1, text,
                LexerSupport.options(XiniProfile.INI_1).withMaxTokens(12));
        final TokenBuffer oneShort = LexerSupport.tokens(XiniProfile.INI_1, text,
                LexerSupport.options(XiniProfile.INI_1).withMaxTokens(11));
        assertAll(
                () -> assertThat(LexerSupport.compact(limited)).isEqualTo(
                        "KEY_TEXT<a> WS< > EQUALS<=> ERROR_TOKEN< b\\u000Ac = d\\u000A>"),
                () -> assertThat(limited.diagnostics()).hasSize(1),
                () -> assertThat(limited.diagnostics().getFirst().code().id()).isEqualTo("AN0106"),
                () -> assertThat(exact.diagnostics()).isEmpty(),
                () -> assertThat(oneShort.diagnostics()).hasSize(1),
                () -> assertThat(oneShort.diagnostics().getFirst().code().id()).isEqualTo("AN0106"));
    }

    @Test
    @DisplayName("trimmed key and section tokens retain lookahead through their stopping delimiter")
    void recordsLookaheadBehindTrimmedTokens() {
        final ModeTable modes = ModeTable.create(XiniLexer.ini(XiniProfile.INI_1).initialModes());
        final LexOptions options = LexerSupport.options(XiniProfile.INI_1)
                .withStates(modes)
                .withLookahead(true);
        assertThat(LexerSupport.tokens(XiniProfile.INI_1, "ab  = 1 \n[x]y]\n", options).dump()).isEqualTo("""
                KEY_TEXT@0..2 "ab" [AT_LINE_START] {lookahead=5}
                WHITESPACE@2..4 "  " {lookahead=5}
                EQUALS@4..5 "="
                WHITESPACE@5..6 " " {state=1} {lookahead=7}
                BARE_VALUE@6..7 "1" {state=1} {lookahead=9}
                WHITESPACE@7..8 " " {state=1} {lookahead=9}
                NEWLINE@8..9 "\\n" {state=1}
                L_BRACKET@9..10 "[" [JOINT_WITH_NEXT,PRECEDED_BY_NEWLINE,AT_LINE_START]
                SECTION_TEXT@10..13 "x]y" [JOINT_WITH_NEXT] {state=2} {lookahead=15}
                R_BRACKET@13..14 "]" {state=2} {lookahead=15}
                NEWLINE@14..15 "\\n" {state=3}
                EOF@15..15 "" [PRECEDED_BY_NEWLINE,AT_LINE_START] {state=-1}
                """);
    }

    @Test
    @DisplayName("one long token observes cancellation at the framework scan interval")
    void cancelsInsideOneLongToken() {
        final AtomicInteger cancellingPolls = new AtomicInteger();
        final Cancellation cancellation = () -> cancellingPolls.incrementAndGet() >= 2;
        final LexOptions cancelling = LexerSupport.options(XiniProfile.INI_1).withCancellation(cancellation);
        assertThatThrownBy(() -> LexerSupport.tokens(XiniProfile.INI_1, "a".repeat(65_536), cancelling))
                .isInstanceOf(CancelledException.class);
        assertThat(cancellingPolls).hasValue(2);

        final AtomicInteger completedPolls = new AtomicInteger();
        final LexOptions completed = LexerSupport.options(XiniProfile.INI_1)
                .withCancellation(() -> {
                    completedPolls.incrementAndGet();
                    return false;
                });
        final TokenBuffer tokens = LexerSupport.tokens(XiniProfile.INI_1, "a".repeat(65_535), completed);
        assertAll(
                () -> assertThat(tokens.size()).isEqualTo(2),
                () -> assertThat(completedPolls).hasValue(1));
    }

    @Test
    @Timeout(60)
    @DisplayName("pathological section and trailing-blank lines perform bounded scanning work")
    void linearOnAPathologicalLine() {
        final TokenBuffer header = LexerSupport.tokens(XiniProfile.INI_1, "[" + "]".repeat(50_000));
        final AtomicInteger polls = new AtomicInteger();
        final LexOptions options = LexerSupport.options(XiniProfile.INI_1)
                .withCancellation(() -> {
                    polls.incrementAndGet();
                    return false;
                });
        final TokenBuffer entry = LexerSupport.tokens(
                XiniProfile.INI_1, "k" + " ".repeat(200_000) + "= v", options);
        final TokenBuffer repeatedHeaders = LexerSupport.tokens(
                XiniProfile.INI_1, "]\n" + "[x\n".repeat(260_000));
        assertAll(
                () -> assertThat(header.size()).isEqualTo(4),
                () -> assertThat(header.kind(0)).isSameAs(XiniKind.L_BRACKET.kind()),
                () -> assertThat(header.text(1)).hasSize(49_999),
                () -> assertThat(header.kind(2)).isSameAs(XiniKind.R_BRACKET.kind()),
                () -> assertThat(entry.size()).isEqualTo(6),
                () -> assertThat(repeatedHeaders.size()).isEqualTo(780_003),
                () -> assertThat(polls.get()).isLessThanOrEqualTo(16));
    }

    @Test
    @DisplayName("all current profiles keep inline comments disabled")
    void noProfileHasInlineComments() {
        assertThat(XiniProfile.values()).allSatisfy(
                profile -> assertThat(profile.lexicalRules().inlineComments()).isFalse());
    }

    /**
     * Supplies the reference-profile lexical rows as literal compact expectations.
     *
     * @return named input and expected-token arguments
     */
    @NotNull
    private static Stream<Arguments> referenceProfileLines() {
        return Stream.of(
                row("URL fragment", "url = http://host/#anchor",
                        "KEY_TEXT<url> WS< > EQUALS<=> WS< > BARE_VALUE<http://host/#anchor>"),
                row("semicolon in value", "port = 8080 ; default",
                        "KEY_TEXT<port> WS< > EQUALS<=> WS< > BARE_VALUE<8080 ; default>"),
                row("quoted path and suffix", "cmd = \"C:\\Program Files\\x.exe\" /s",
                        "KEY_TEXT<cmd> WS< > EQUALS<=> WS< > BARE_VALUE<\"C:\\Program Files\\x.exe\" /s>"),
                row("two quote groups", "a = \"x\" \"y\"",
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > BARE_VALUE<\"x\" \"y\">"),
                row("single quote character value", "q = \"",
                        "KEY_TEXT<q> WS< > EQUALS<=> WS< > BARE_VALUE<\">"),
                row("empty quoted value", "e = \"\"",
                        "KEY_TEXT<e> WS< > EQUALS<=> WS< > BARE_VALUE<\"\">"),
                row("delimiters in value", "filter = (a=b);(c=d)",
                        "KEY_TEXT<filter> WS< > EQUALS<=> WS< > BARE_VALUE<(a=b);(c=d)>"),
                row("colon path key", "C:\\path = x",
                        "KEY_TEXT<C:\\path> WS< > EQUALS<=> WS< > BARE_VALUE<x>"),
                row("time key", "12:30 = lunch",
                        "KEY_TEXT<12:30> WS< > EQUALS<=> WS< > BARE_VALUE<lunch>"),
                row("key with spaces", "read-only mode = 1",
                        "KEY_TEXT<read-only mode> WS< > EQUALS<=> WS< > BARE_VALUE<1>"),
                row("type-shaped key", "port: int = 1",
                        "KEY_TEXT<port: int> WS< > EQUALS<=> WS< > BARE_VALUE<1>"),
                row("script-shaped value", "x = ${a}",
                        "KEY_TEXT<x> WS< > EQUALS<=> WS< > BARE_VALUE<${a}>"),
                row("comment-shaped value", "x = ; note",
                        "KEY_TEXT<x> WS< > EQUALS<=> WS< > BARE_VALUE<; note>"),
                row("include-shaped comment", "#include extra.ini", "HASH_COMMENT<#include extra.ini>"),
                row("conditional-shaped comment", "#if DEBUG", "HASH_COMMENT<#if DEBUG>"),
                row("indented comment", "   ; indented", "WS<   > SEMI_COMMENT<; indented>"),
                row("comment trailing blank", " # x ", "WS< > HASH_COMMENT<# x >"),
                row("minimal comments", "#\n;", "HASH_COMMENT<#> NL<\\u000A> SEMI_COMMENT<;>"),
                row("last bracket closes", "[a]b]", "L_BRACKET<[> SECTION_TEXT<a]b> R_BRACKET<]>"),
                row("glob section", "[*.[ch]]", "L_BRACKET<[> SECTION_TEXT<*.[ch]> R_BRACKET<]>"),
                row("spaced section", "[ spaced name ]",
                        "L_BRACKET<[> WS< > SECTION_TEXT<spaced name> WS< > R_BRACKET<]>"),
                row("domain section", "[www.example.org]",
                        "L_BRACKET<[> SECTION_TEXT<www.example.org> R_BRACKET<]>"),
                row("text behind section", "[a] ; note",
                        "L_BRACKET<[> SECTION_TEXT<a> R_BRACKET<]> WS< > STRAY_TEXT<; note>"),
                row("later closing bracket", "[a] b ] c",
                        "L_BRACKET<[> SECTION_TEXT<a] b> WS< > R_BRACKET<]> WS< > STRAY_TEXT<c>"),
                row("many closing brackets", "[x]]]", "L_BRACKET<[> SECTION_TEXT<x]]> R_BRACKET<]>"),
                row("nested opening bracket", "[[a]", "L_BRACKET<[> SECTION_TEXT<[a> R_BRACKET<]>"),
                row("empty section", "[]", "L_BRACKET<[> R_BRACKET<]>"),
                row("blank section", "[  ]", "L_BRACKET<[> WS<  > R_BRACKET<]>"),
                row("closing bracket as name", "[]]", "L_BRACKET<[> SECTION_TEXT<]> R_BRACKET<]>"),
                row("stray behind blank section", "[ ]x", "L_BRACKET<[> WS< > R_BRACKET<]> STRAY_TEXT<x>"),
                row("unterminated section", "[abc", "L_BRACKET<[> SECTION_TEXT<abc>"),
                row("equals in unterminated section", "[a = 1", "L_BRACKET<[> SECTION_TEXT<a = 1>"),
                row("unterminated section line", "[ a\n", "L_BRACKET<[> WS< > SECTION_TEXT<a> NL<\\u000A>"),
                row("opening bracket only", "[", "L_BRACKET<[>"),
                row("opening bracket and blank", "[ ", "L_BRACKET<[> WS< >"),
                row("right bracket key", "]", "KEY_TEXT<]>"),
                row("right bracket entry", "]a = 1", "KEY_TEXT<]a> WS< > EQUALS<=> WS< > BARE_VALUE<1>"),
                row("right bracket in key", "a]=1", "KEY_TEXT<a]> EQUALS<=> BARE_VALUE<1>"),
                row("brackets in value", "a = [b]", "KEY_TEXT<a> WS< > EQUALS<=> WS< > BARE_VALUE<[b]>"),
                row("empty key", "= x", "EQUALS<=> WS< > BARE_VALUE<x>"),
                row("delimiter only", "=", "EQUALS<=>"),
                row("blank delimiter blank", " = ", "WS< > EQUALS<=> WS< >"),
                row("first delimiter", "a==b", "KEY_TEXT<a> EQUALS<=> BARE_VALUE<=b>"),
                row("key without delimiter", "flag", "KEY_TEXT<flag>"),
                row("trimmed key", "  flag  ", "WS<  > KEY_TEXT<flag> WS<  >"),
                row("tab trimming", "key\t=\tv\t",
                        "KEY_TEXT<key> WS<\\u0009> EQUALS<=> WS<\\u0009> BARE_VALUE<v> WS<\\u0009>"),
                row("internal blanks", "a b\tc = d e\tf",
                        "KEY_TEXT<a b\\u0009c> WS< > EQUALS<=> WS< > BARE_VALUE<d e\\u0009f>"),
                row("quotes retained", "\"k\" = 'v'",
                        "KEY_TEXT<\"k\"> WS< > EQUALS<=> WS< > BARE_VALUE<'v'>"),
                row("non-breaking blank is content", "a\u00A0= 1",
                        "KEY_TEXT<a\\u00A0> EQUALS<=> WS< > BARE_VALUE<1>"),
                row("NEL is content", "\u0085a = 1",
                        "KEY_TEXT<\\u0085a> WS< > EQUALS<=> WS< > BARE_VALUE<1>"),
                row("backslash does not continue", "dir = C:\\temp\\\nnext = 1",
                        "KEY_TEXT<dir> WS< > EQUALS<=> WS< > BARE_VALUE<C:\\temp\\> NL<\\u000A> "
                                + "KEY_TEXT<next> WS< > EQUALS<=> WS< > BARE_VALUE<1>"),
                row("CRLF", "[a]\r\n", "L_BRACKET<[> SECTION_TEXT<a> R_BRACKET<]> NL<\\u000D\\u000A>"),
                row("empty value before CRLF", "a=\r\nb",
                        "KEY_TEXT<a> EQUALS<=> NL<\\u000D\\u000A> KEY_TEXT<b>"),
                row("mixed line ends", "a\rb\n\nc",
                        "KEY_TEXT<a> NL<\\u000D> KEY_TEXT<b> NL<\\u000A> NL<\\u000A> KEY_TEXT<c>"),
                row("blank line", "\t \n", "WS<\\u0009 > NL<\\u000A>"),
                row("value trailing blank", "a = 1 \n",
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > BARE_VALUE<1> WS< > NL<\\u000A>"));
    }

    /**
     * Supplies profile-specific character-set fixtures.
     *
     * @return named profile, input and expectation arguments
     */
    @NotNull
    private static Stream<Arguments> profileKnobLines() {
        return Stream.of(
                Arguments.of("Windows hash key", XiniProfile.WINDOWS, "#debug = 1",
                        "KEY_TEXT<#debug> WS< > EQUALS<=> WS< > BARE_VALUE<1>"),
                Arguments.of("Windows blanks", XiniProfile.WINDOWS,
                        "a\u001A=\u000B1\u000C\u001A",
                        "KEY_TEXT<a> WS<\\u001A> EQUALS<=> WS<\\u000B> BARE_VALUE<1> "
                                + "WS<\\u000C\\u001A>"),
                Arguments.of("Windows vertical-tab comment", XiniProfile.WINDOWS, "\u000B;c",
                        "WS<\\u000B> SEMI_COMMENT<;c>"),
                Arguments.of("Windows semicolon comment", XiniProfile.WINDOWS, ";c",
                        "SEMI_COMMENT<;c>"),
                Arguments.of("Windows hash key", XiniProfile.WINDOWS, " #c",
                        "WS< > KEY_TEXT<#c>"),
                Arguments.of("Windows section and trailing text trim", XiniProfile.WINDOWS,
                        "[\u000Ba\u001A]\u000Cx\u000B",
                        "L_BRACKET<[> WS<\\u000B> SECTION_TEXT<a> WS<\\u001A> R_BRACKET<]> "
                                + "WS<\\u000C> STRAY_TEXT<x> WS<\\u000B>"),
                Arguments.of("Windows first closing bracket", XiniProfile.WINDOWS, "[a]b]",
                        "L_BRACKET<[> SECTION_TEXT<a> R_BRACKET<]> STRAY_TEXT<b]>"),
                Arguments.of("Windows section header without a bracket", XiniProfile.WINDOWS, "[ a ",
                        "L_BRACKET<[> WS< > SECTION_TEXT<a> WS< >"),
                Arguments.of("Windows end-of-file character is a blank before a comment", XiniProfile.WINDOWS,
                        "\u001A;c", "WS<\\u001A> SEMI_COMMENT<;c>"),
                Arguments.of("configparser colon", XiniProfile.CONFIGPARSER, "host: example.org",
                        "KEY_TEXT<host> COLON<:> WS< > BARE_VALUE<example.org>"),
                Arguments.of("configparser leading delimiter", XiniProfile.CONFIGPARSER, ": x",
                        "COLON<:> WS< > BARE_VALUE<x>"),
                Arguments.of("configparser colon in section", XiniProfile.CONFIGPARSER, "[a:b]",
                        "L_BRACKET<[> SECTION_TEXT<a:b> R_BRACKET<]>"),
                Arguments.of("configparser equals in section", XiniProfile.CONFIGPARSER, "[a=b]",
                        "L_BRACKET<[> SECTION_TEXT<a=b> R_BRACKET<]>"),
                Arguments.of("configparser semicolon comment", XiniProfile.CONFIGPARSER, ";c",
                        "SEMI_COMMENT<;c>"),
                Arguments.of("configparser spaced hash comment", XiniProfile.CONFIGPARSER, " #c",
                        "WS< > HASH_COMMENT<#c>"),
                Arguments.of("configparser equals first", XiniProfile.CONFIGPARSER, "a = b: c",
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > BARE_VALUE<b: c>"),
                Arguments.of("configparser colon first", XiniProfile.CONFIGPARSER, "a: b = c",
                        "KEY_TEXT<a> COLON<:> WS< > BARE_VALUE<b = c>"),
                Arguments.of("reference colon content", XiniProfile.INI_1, "host: example.org",
                        "KEY_TEXT<host: example.org>"));
    }

    @Test
    @DisplayName("the XINI factory returns one distinct shared instance")
    void xiniReturnsOneSharedInstance() {
        final XiniLexer lexer = XiniLexer.xini();
        assertAll(
                () -> assertThat(lexer).isSameAs(XiniLexer.xini()),
                () -> assertThat(lexer).isNotSameAs(XiniLexer.ini(XiniProfile.INI_1)),
                () -> assertThat(lexer).hasToString("XiniLexer[xini]"),
                () -> assertThat(lexer.lexer()).isSameAs(lexer.lexer()),
                () -> assertThat(lexer.initialModes()).isSameAs(XiniLexer.xini().initialModes()),
                () -> assertThat(lexer.initialModes()).isNotSameAs(
                        XiniLexer.ini(XiniProfile.INI_1).initialModes()),
                () -> assertThat(lexer.initialModes().frames()).containsExactly(new XiniMode.Line(true)));
    }

    @Test
    @DisplayName("the XINI lexer callback rejects a null context")
    void xiniNextRejectsNull() {
        assertThatThrownBy(() -> XiniLexer.xini().next(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("cx");
    }

    /**
     * Supplies final-U+001A placements and their exact diagnostics.
     *
     * @return named input, token expectation and diagnostic-start arguments
     */
    @NotNull
    private static Stream<Arguments> endOfFileCharacterCases() {
        return Stream.of(
                Arguments.of("after value", "a = 1" + SUB,
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > BARE_VALUE<1> EOF_CHARACTER<\\u001A>", 5),
                Arguments.of("after blank", "a = 1 " + SUB,
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > BARE_VALUE<1> WS< > EOF_CHARACTER<\\u001A>", 6),
                Arguments.of("alone", SUB, "EOF_CHARACTER<\\u001A>", 0),
                Arguments.of("twice", SUB + SUB, "KEY_TEXT<\\u001A> EOF_CHARACTER<\\u001A>", 1),
                Arguments.of("before newline", "a = 1" + SUB + "\n",
                        "KEY_TEXT<a> WS< > EQUALS<=> WS< > BARE_VALUE<1\\u001A> NL<\\u000A>", -1),
                Arguments.of("after key", "k" + SUB, "KEY_TEXT<k> EOF_CHARACTER<\\u001A>", 1),
                Arguments.of("open header", "[s" + SUB,
                        "L_BRACKET<[> SECTION_TEXT<s> EOF_CHARACTER<\\u001A>", 2),
                Arguments.of("closed header", "[s]" + SUB,
                        "L_BRACKET<[> SECTION_TEXT<s> R_BRACKET<]> EOF_CHARACTER<\\u001A>", 3),
                Arguments.of("after comment", ";c" + SUB,
                        "SEMI_COMMENT<;c> EOF_CHARACTER<\\u001A>", 2),
                Arguments.of("after empty value", "a =" + SUB,
                        "KEY_TEXT<a> WS< > EQUALS<=> EOF_CHARACTER<\\u001A>", 3));
    }

    /**
     * Creates one named reference-profile row.
     *
     * @param name case label
     * @param input source text
     * @param expected compact token sequence
     * @return one parameterized-test argument tuple
     */
    @NotNull
    private static Arguments row(@NotNull final String name,
                                 @NotNull final String input,
                                 @NotNull final String expected) {
        return Arguments.of(name, input, expected);
    }
}
