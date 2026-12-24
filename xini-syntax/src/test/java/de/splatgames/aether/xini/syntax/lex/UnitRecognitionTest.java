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

import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies lexical recognition and framing of unit declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitRecognitionTest {

    @Test
    @DisplayName("unit and public unit heads enter declaration tokenization")
    void recognisesTheTwoPatterns() {
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens(
                "unit Ticks: long { t = 1, sec = 20t }")))
                .isEqualTo("KW_UNIT<unit> WS< > IDENT<Ticks> COLON<:> WS< > IDENT<long> WS< > "
                        + "L_BRACE<{> WS< > BARE_VALUE<t> WS< > EQUALS<=> WS< > BARE_VALUE<1> COMMA<,> WS< > "
                        + "BARE_VALUE<sec> WS< > EQUALS<=> WS< > BARE_VALUE<20t> WS< > R_BRACE<}>");
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens(
                "pub unit Health: int { hp = 1 }")))
                .startsWith("KW_PUB<pub> WS< > KW_UNIT<unit> WS< > IDENT<Health> COLON<:>")
                .endsWith("BARE_VALUE<hp> WS< > EQUALS<=> WS< > BARE_VALUE<1> WS< > R_BRACE<}>");
    }

    @Test
    @DisplayName("ordinary uses of unit and pub remain key-position text")
    void everyOtherUseIsAName() {
        final List<String> inputs = List.of(
                "unit = px", "unit: string = px", "unit.default = 20", "pub = 1", "[unit]",
                "read-only unit = 3", "pub unit = 1", "Unit T { }", "units T { }", "unit-x T { }",
                "pub units T { }", "unit Ticks", "pub unit T", "unit T = 1", "unit T(x) { }", "unit T %{ }");

        for (final String input : inputs) {
            final TokenBuffer tokens = LexerSupport.xiniTokens(input);
            assertThat(containsKind(tokens, XiniKind.KW_UNIT)).as(input).isFalse();
            assertThat(containsKind(tokens, XiniKind.KW_PUB)).as(input).isFalse();
        }
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens("unit = px")))
                .isEqualTo("KEY_TEXT<unit> WS< > EQUALS<=> WS< > BARE_VALUE<px>");
    }

    @Test
    @DisplayName("unit patterns accept tabs, repeated blanks and glued punctuation")
    void patternToleratesBlanksAndGluedPunctuation() {
        final List<String> inputs = List.of(
                "unit\tT\t:\tlong\t{t=1}", "unit T{t=1,s=2t}", "unit T:long{t=1}",
                "pub\tunit T{}", "pub  unit T { }", "  unit T { }");

        for (final String input : inputs) {
            final TokenBuffer tokens = LexerSupport.xiniTokens(input);
            assertThat(containsKind(tokens, XiniKind.KW_UNIT)).as(input).isTrue();
        }
    }

    @Test
    @DisplayName("unit heads keep equals as punctuation and expose a brace after stray text")
    void headKeepsEqualsAndOpensAtTheBrace() {
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens("unit Ticks: long = 5")))
                .endsWith("IDENT<long> WS< > EQUALS<=> WS< > STRAY_TEXT<5>");
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens("unit T: %{ }")))
                .isEqualTo("KW_UNIT<unit> WS< > IDENT<T> COLON<:> WS< > STRAY_TEXT<%> L_BRACE<{> WS< > "
                        + "R_BRACE<}>");
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens("unit my-type { }")))
                .isEqualTo("KW_UNIT<unit> WS< > IDENT<my> STRAY_TEXT<-> IDENT<type> WS< > L_BRACE<{> WS< > "
                        + "R_BRACE<}>");
    }

    @Test
    @DisplayName("a comment behind a unit list closer requires a separating blank")
    void commentBehindTheBraceNeedsABlank() {
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens("unit T { t = 1 } ; c")))
                .endsWith("R_BRACE<}> WS< > SEMI_COMMENT<; c>");
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens("unit T { t = 1 }; c")))
                .endsWith("R_BRACE<}> STRAY_TEXT<; c>");
    }

    @Test
    @DisplayName("refused mode pushes leave unit spellings as ordinary key text")
    void refusedPushesLeaveNames() {
        final TokenBuffer depthOne = LexerSupport.xiniTokens(
                "pub unit T { }", LexerSupport.xiniOptions().withMaxModeDepth(1));
        final TokenBuffer depthTwo = LexerSupport.xiniTokens(
                "pub unit T { }", LexerSupport.xiniOptions().withMaxModeDepth(2));

        assertThat(containsKind(depthOne, XiniKind.KW_PUB)).isFalse();
        assertThat(containsKind(depthOne, XiniKind.KW_UNIT)).isFalse();
        assertThat(containsKind(depthTwo, XiniKind.KW_PUB)).isTrue();
        assertThat(containsKind(depthTwo, XiniKind.KW_UNIT)).isTrue();
    }

    @Test
    @DisplayName("script requests do not change declaration token kinds or text")
    void scriptModeDoesNotChangeTheTokens() {
        final String declaration = "unit T { t = 1, sec = 20t }";
        final String expected = LexerSupport.compact(LexerSupport.xiniTokens(declaration));

        for (final String mode : List.of("deny", "text", "allow")) {
            final String actual = LexerSupport.compact(
                    LexerSupport.xiniTokens("#scripts " + mode + "\n" + declaration));
            assertThat(actual).as(mode).endsWith(expected);
        }
    }

    @Test
    @DisplayName("an unclosed body remains lossless without lexer diagnostics or flags")
    void unclosedBodyRunsToTheEnd() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("unit T {\n t = 1\n x = 2");

        assertThat(tokens.diagnostics()).isEmpty();
        assertThat(LexerSupport.compact(tokens)).endsWith("BARE_VALUE<x> WS< > EQUALS<=> WS< > BARE_VALUE<2>");
        for (int index = 0; index < tokens.size(); index++) {
            assertThat(LexerSupport.flags(tokens, index)).isZero();
        }
    }

    @Test
    @DisplayName("INI profiles never emit unit declaration kinds")
    void iniLevelHasNoUnitKinds() {
        for (final XiniProfile profile : List.of(
                XiniProfile.INI_1, XiniProfile.WINDOWS, XiniProfile.CONFIGPARSER)) {
            final TokenBuffer tokens = LexerSupport.tokens(profile, "unit T { t = 1 }\npub unit U { }\n");
            assertThat(containsKind(tokens, XiniKind.KW_UNIT)).as(profile.name()).isFalse();
            assertThat(containsKind(tokens, XiniKind.KW_PUB)).as(profile.name()).isFalse();
            assertThat(containsKind(tokens, XiniKind.IDENT)).as(profile.name()).isFalse();
            assertThat(containsKind(tokens, XiniKind.L_BRACE)).as(profile.name()).isFalse();
        }
    }

    @Test
    @DisplayName("declaration heads and bodies produce no lexer diagnostic")
    void noLexerDiagnosticAndNoFlagForAnyHead() {
        final List<String> inputs = List.of(
                "unit T { }", "unit T: long { t = 1 }", "pub unit T { t = 1 }", "unit my-type { t = 1 }",
                "unit 2x { t = 1 }", "unit T: %{ t = 1 }", "unit T: long = 5");

        for (final String input : inputs) {
            final TokenBuffer tokens = LexerSupport.xiniTokens(input);
            assertThat(tokens.diagnostics()).as(input).isEmpty();
            for (int index = 0; index < tokens.size(); index++) {
                assertThat(LexerSupport.flags(tokens, index)).as(input + " token " + index).isZero();
            }
        }
    }

    @Test
    @DisplayName("declaration tokens retain their expected mode frames and restart on the next line")
    void framesOfADeclaration() {
        final XiniLexer lexer = XiniLexer.xini();
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit("pub unit T: long { t = 1 } ; c\nx = 1"),
                XiniKind.VOCABULARY, lexer.lexer(), LexerSupport.xiniOptions());

        advanceTo(stream, XiniKind.KW_PUB);
        assertThat(stream.modes()).isEqualTo(ModeStack.of(new XiniMode.Line(true)));
        advanceTo(stream, XiniKind.KW_UNIT);
        assertThat(stream.modes()).isEqualTo(ModeStack.of(new XiniMode.Line(false)).push(new XiniMode.Key()));
        advanceTo(stream, XiniKind.IDENT);
        assertThat(stream.modes()).isEqualTo(ModeStack.of(new XiniMode.Line(false))
                .push(new XiniMode.Type(XiniMode.Type.Form.UNIT_HEAD)));
        advanceTo(stream, XiniKind.L_BRACE);
        assertThat(stream.modes()).isEqualTo(ModeStack.of(new XiniMode.Line(false))
                .push(new XiniMode.Type(XiniMode.Type.Form.UNIT_HEAD)));
        advanceTo(stream, XiniKind.R_BRACE);
        assertThat(stream.modes()).isEqualTo(ModeStack.of(new XiniMode.Line(false)).push(new XiniMode.Composite(1)));
        advanceTo(stream, XiniKind.SEMI_COMMENT);
        assertThat(stream.modes()).isEqualTo(ModeStack.of(new XiniMode.Line(false)).push(new XiniMode.Trailer(true)));
        advanceTo(stream, XiniKind.KEY_TEXT);
        assertThat(stream.modes()).isEqualTo(ModeStack.of(new XiniMode.Line(false)));
        assertThat(stream.isRestartable()).isTrue();
    }

    @Test
    @DisplayName("unit bodies retain CRLF and lone carriage-return terminators")
    void multiLineBodyKeepsTerminators() {
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens("unit T {\r\n t = 1\r\n}\r\nx = 1")))
                .isEqualTo("KW_UNIT<unit> WS< > IDENT<T> WS< > L_BRACE<{> NL<\\u000D\\u000A> WS< > BARE_VALUE<t> "
                        + "WS< > EQUALS<=> WS< > BARE_VALUE<1> NL<\\u000D\\u000A> R_BRACE<}> NL<\\u000D\\u000A> "
                        + "KEY_TEXT<x> WS< > EQUALS<=> WS< > BARE_VALUE<1>");
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens("unit T {\r t = 1\r}\rx = 1")))
                .isEqualTo("KW_UNIT<unit> WS< > IDENT<T> WS< > L_BRACE<{> NL<\\u000D> WS< > BARE_VALUE<t> WS< > "
                        + "EQUALS<=> WS< > BARE_VALUE<1> NL<\\u000D> R_BRACE<}> NL<\\u000D> KEY_TEXT<x> WS< > "
                        + "EQUALS<=> WS< > BARE_VALUE<1>");
    }

    @Test
    @DisplayName("a public keyword is followed by a unit keyword whose head starts in the type frame")
    void keywordIsFollowedByItsHead() {
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit("pub unit T { }"), XiniKind.VOCABULARY,
                XiniLexer.xini().lexer(), LexerSupport.xiniOptions());

        advanceTo(stream, XiniKind.KW_PUB);
        advanceTo(stream, XiniKind.KW_UNIT);
        advanceTo(stream, XiniKind.IDENT);
        assertThat(stream.modes().top()).isEqualTo(new XiniMode.Type(XiniMode.Type.Form.UNIT_HEAD));
        assertThat(stream.modes().depth()).isEqualTo(2);
    }

    @Test
    @DisplayName("a unit-head frame at the base returns to a line frame")
    void foreignBaseFrames() {
        final XiniLexer lexer = XiniLexer.xini();
        final TokenStream declaration = Tokenizer.stream(LexerSupport.unit(" T { t = 1 }\nx = 1"),
                XiniKind.VOCABULARY, lexer.lexer(), LexerSupport.xiniOptions()
                        .withInitialModes(ModeStack.of(new XiniMode.Type(XiniMode.Type.Form.UNIT_HEAD))));
        final TokenStream empty = Tokenizer.stream(LexerSupport.unit("{ }"), XiniKind.VOCABULARY, lexer.lexer(),
                LexerSupport.xiniOptions()
                        .withInitialModes(ModeStack.of(new XiniMode.Type(XiniMode.Type.Form.UNIT_HEAD))));

        while (declaration.advance()) {
            // Exhausts the stream to retain its terminal mode stack.
        }
        while (empty.advance()) {
            // Exhausts the stream to retain its terminal mode stack.
        }
        assertThat(declaration.modes().frames().getFirst()).isEqualTo(new XiniMode.Line(false));
        assertThat(empty.modes().frames().getFirst()).isEqualTo(new XiniMode.Line(false));
    }

    /**
     * Advances a stream to the requested token kind.
     *
     * @param stream stream to advance
     * @param expected token kind to find
     */
    private static void advanceTo(@NotNull final TokenStream stream, @NotNull final XiniKind expected) {
        while (stream.advance()) {
            if (stream.kind().equals(expected.kind())) {
                return;
            }
        }
        throw new AssertionError("missing token " + expected);
    }

    /**
     * Searches a token buffer by declaration kind without depending on enum ordinals.
     *
     * @param tokens token buffer to inspect
     * @param expected declaration kind to find
     * @return whether a matching token occurs
     */
    private static boolean containsKind(@NotNull final TokenBuffer tokens, @NotNull final XiniKind expected) {
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.kind(index).equals(expected.kind())) {
                return true;
            }
        }
        return false;
    }
}
