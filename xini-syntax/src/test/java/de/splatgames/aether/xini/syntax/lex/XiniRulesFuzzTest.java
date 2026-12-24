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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes XINI-level lexing against losslessness, boundaries, diagnostics and determinism.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniRulesFuzzTest {

    /**
     * Maximum atoms decoded from one fuzz input.
     */
    private static final int MAX_ATOMS = 128;

    /**
     * Atom alphabet covering every configuration delimiter and difficult text class.
     */
    private static final String[] ATOMS = {
            "a", "b", " ", "\t", "=", ":", "[", "]", "{", "}", ",", ";", "#", "\"", "'", "\\",
            "\r", "\n", "$", ".", "(", ")", "<", ">", "?", "-", "_", "0", "9", "\uFEFF", "\u0001",
            "\u000B", "\u0085", "\u2028", "\u202E", "é", "😀", "\uD800", "\uDC00", "%",
            "\"\"\"", "'''", "->", "::", "#include", "#include?", "#if", "#region", "#pragma",
            "#Include", "#includes", "#xini", "'p'", "allow", "A", "#ifdef", "#elif", "#else",
            "#endif", "(", ")", "==", "&&", "!", "defined", "/", "true", "||", "[s]", "key", "value"
    };

    /**
     * Complete kind set returned by this stage's XINI lexer.
     */
    private static final Set<XiniKind> XINI_KINDS = Set.copyOf(EnumSet.of(
            XiniKind.EOF, XiniKind.ERROR_TOKEN, XiniKind.WHITESPACE, XiniKind.NEWLINE,
            XiniKind.BYTE_ORDER_MARK, XiniKind.HASH_COMMENT, XiniKind.SEMI_COMMENT,
            XiniKind.L_BRACKET, XiniKind.R_BRACKET, XiniKind.L_PAREN, XiniKind.R_PAREN,
            XiniKind.L_BRACE, XiniKind.R_BRACE, XiniKind.DOT, XiniKind.COMMA, XiniKind.EQUALS,
            XiniKind.COLON, XiniKind.KEY_TEXT, XiniKind.SECTION_TEXT, XiniKind.BARE_VALUE,
            XiniKind.STRAY_TEXT, XiniKind.STRING, XiniKind.RAW_STRING, XiniKind.TEXT_BLOCK,
            XiniKind.RAW_TEXT_BLOCK, XiniKind.IDENT, XiniKind.LT, XiniKind.GT, XiniKind.QUESTION,
            XiniKind.ARROW, XiniKind.COLON_COLON, XiniKind.DIRECTIVE_ARGUMENT,
            XiniKind.KW_XINI, XiniKind.KW_MODULE, XiniKind.KW_INCLUDE, XiniKind.KW_INCLUDE_OPTIONAL,
            XiniKind.KW_SCRIPTS, XiniKind.KW_DEFINE, XiniKind.KW_UNDEF, XiniKind.KW_IF,
            XiniKind.KW_IFDEF, XiniKind.KW_IFNDEF, XiniKind.KW_ELIF, XiniKind.KW_ELSE,
            XiniKind.KW_ENDIF, XiniKind.KW_ERROR, XiniKind.KW_WARNING, XiniKind.KW_REGION,
            XiniKind.KW_ENDREGION, XiniKind.KW_ELIFDEF, XiniKind.KW_ELIFNDEF, XiniKind.KW_OPEN,
            XiniKind.KW_PRAGMA, XiniKind.KW_ONCE, XiniKind.KW_REQUIRE, XiniKind.KW_SCHEMA,
            XiniKind.KW_STRICT, XiniKind.KW_FEATURE, XiniKind.KW_PREVIEW, XiniKind.KW_UNSAFE,
            XiniKind.INT_LITERAL, XiniKind.FLOAT_LITERAL, XiniKind.DURATION_LITERAL,
            XiniKind.SIZE_LITERAL, XiniKind.UNIT_LITERAL, XiniKind.UNDERSCORE, XiniKind.LET, XiniKind.MUT,
            XiniKind.FN, XiniKind.STRUCT, XiniKind.ENUM, XiniKind.IMPL, XiniKind.CONST, XiniKind.TYPE,
            XiniKind.USE, XiniKind.EXTERN, XiniKind.PUB, XiniKind.AS, XiniKind.SELF, XiniKind.SUPER,
            XiniKind.ROOT, XiniKind.IF, XiniKind.ELSE, XiniKind.MATCH, XiniKind.LOOP, XiniKind.WHILE,
            XiniKind.FOR, XiniKind.IN, XiniKind.BREAK, XiniKind.CONTINUE, XiniKind.RETURN, XiniKind.TRUE,
            XiniKind.FALSE, XiniKind.EQ_EQ, XiniKind.BANG_EQ, XiniKind.LT_EQ, XiniKind.AMP_AMP,
            XiniKind.PIPE_PIPE, XiniKind.PLUS, XiniKind.MINUS, XiniKind.STAR, XiniKind.SLASH,
            XiniKind.SLASH_EQ, XiniKind.PERCENT, XiniKind.AMP, XiniKind.PIPE, XiniKind.CARET, XiniKind.BANG,
            XiniKind.AT, XiniKind.DOT_DOT_EQ, XiniKind.SHL_EQ, XiniKind.DOT_DOT, XiniKind.FAT_ARROW,
            XiniKind.SHL, XiniKind.QUESTION_QUESTION, XiniKind.PLUS_EQ, XiniKind.MINUS_EQ, XiniKind.STAR_EQ,
            XiniKind.PERCENT_EQ, XiniKind.AMP_EQ, XiniKind.PIPE_EQ, XiniKind.CARET_EQ, XiniKind.PLUS_PERCENT,
            XiniKind.MINUS_PERCENT, XiniKind.STAR_PERCENT, XiniKind.PLUS_PIPE, XiniKind.MINUS_PIPE,
            XiniKind.STAR_PIPE));

    /**
     * Diagnostic ids the XINI lexer itself may report under default limits.
     */
    private static final Set<String> XINI_CODES = Set.of(
            "XINI0011", "XINI0013", "XINI0052", "XINI0230", "XINI1000", "XINI1003", "XINI1004", "XINI1005", "XINI1006",
            "XINI1007", "XINI2003", "XINI2004", "XINI2005", "XINI2007", "XINI2008", "XINI2009", "XINI2010",
            "XINI2012", "XINI2013", "XINI2016", "XINI2017", "XINI1720");

    /**
     * Independent canonical spellings used by the string-only reference classifier.
     */
    private static final List<String> DIRECTIVE_NAMES = List.of(
            "xini", "module", "include", "include?", "scripts", "define", "undef", "if", "ifdef", "ifndef",
            "elif", "else", "endif", "error", "warning", "region", "endregion", "elifdef", "elifndef", "open",
            "pragma", "once", "require", "schema", "strict");

    /**
     * Expected keyword kinds parallel to {@link #DIRECTIVE_NAMES}.
     */
    private static final List<XiniKind> DIRECTIVE_KINDS = List.of(
            XiniKind.KW_XINI, XiniKind.KW_MODULE, XiniKind.KW_INCLUDE, XiniKind.KW_INCLUDE_OPTIONAL,
            XiniKind.KW_SCRIPTS, XiniKind.KW_DEFINE, XiniKind.KW_UNDEF, XiniKind.KW_IF,
            XiniKind.KW_IFDEF, XiniKind.KW_IFNDEF, XiniKind.KW_ELIF, XiniKind.KW_ELSE,
            XiniKind.KW_ENDIF, XiniKind.KW_ERROR, XiniKind.KW_WARNING, XiniKind.KW_REGION,
            XiniKind.KW_ENDREGION, XiniKind.KW_ELIFDEF, XiniKind.KW_ELIFNDEF, XiniKind.KW_OPEN,
            XiniKind.KW_PRAGMA, XiniKind.KW_ONCE, XiniKind.KW_REQUIRE, XiniKind.KW_SCHEMA,
            XiniKind.KW_STRICT, XiniKind.KW_FEATURE, XiniKind.KW_PREVIEW, XiniKind.KW_UNSAFE);

    @FuzzTest
    @DisplayName("XINI lexer invariants hold for every prefix of bounded arbitrary input")
    void xiniLexerInvariants(@NotNull final byte[] data) {
        verifyDecoded(decode(data));
    }

    @Test
    @DisplayName("committed fuzz seeds decode to their named lexical input shapes")
    void seedsDecodeToTheirShapes() {
        final List<String> names = List.of(
                "empty", "entry-comment", "comment-at-value-start", "string-trailer", "unterminated-string",
                "text-block", "unterminated-text-block", "block-opener", "list-lines", "open-list", "nested-map",
                "typed-entry", "modifier-section", "stray-key", "control-and-flow", "reserved-template", "surrogates",
                "directive", "optional-include", "near-miss", "comment-guard", "region-label", "glued-string",
                "header-then-body");
        final List<String> expectedTexts = List.of(
                "", "a = b ; a\n", "a = ; a", "a = \"b\"; a", "a = \"a", "a = \"\"\"\na\n\"\"\" ; a",
                "a = \"\"\"\na", "a = '''b'", "a = [\n 0, ; a\n]", "a = [0", "a = {a=[0]}",
                "a: b<a> = [a]", "a [b.a]", "%a -=", "a = " + (char) 1 + (char) 0x202E,
                "a = $\"a\"", "\uD800 = \uDC00", "#include 'p'\n", "#include? 'p'\n",
                "#Include 'p'\n#includes\n", "#Include = a\n#includes: a\n", "#region ; a\n",
                "#include 'p';a\n", "#include 'p'\na = 0\n#pragma\n");
        for (int index = 0; index < names.size(); index++) {
            final String name = names.get(index);
            final String decoded = decode(readSeed(name));
            assertThat(decoded).as(name).isEqualTo(expectedTexts.get(index));
            verifyDecoded(decoded);
        }
    }

    @Test
    @DisplayName("the reference classifier ignores continuation lines outside the base frame")
    void referenceClassifierIgnoresContinuationLines() {
        verifyDecoded("a = \"\"\"\nb = a");
        verifyDecoded("a = [\nb = a b");
        verifyDecoded("a = '''\nb = a\n'''");
    }

    @Test
    @DisplayName("six thousand fixed random inputs exercise the fuzz oracles in the ordinary gate")
    void randomLinesHoldTheOracles() {
        final Random random = new Random(20_261_012L);
        for (int sample = 0; sample < 6_000; sample++) {
            final int length = random.nextInt(29);
            final byte[] data = new byte[length];
            random.nextBytes(data);
            verifyDecoded(decode(data));
        }
    }

    /**
     * Checks every UTF-16 prefix of one bounded decoded input.
     *
     * @param text decoded source text
     */
    private static void verifyDecoded(@NotNull final String text) {
        for (int end = 0; end <= text.length(); end++) {
            verifyPrefix(text.substring(0, end));
        }
    }

    /**
     * Checks losslessness, non-empty real tokens, surrogate boundaries, code ownership and determinism.
     *
     * @param text complete prefix text
     */
    private static void verifyPrefix(@NotNull final String text) {
        final TokenBuffer tokens = LexerSupport.xiniTokens(text);
        final StringBuilder rebuilt = new StringBuilder(text.length());
        int previousStart = -1;
        for (int index = 0; index < tokens.size(); index++) {
            final XiniKind kind = XiniKind.of(tokens.kind(index));
            assertThat(kind).as("foreign kind for %s", escaped(text)).isIn(XINI_KINDS);
            assertThat(tokens.start(index)).as("strict starts for %s", escaped(text)).isGreaterThan(previousStart);
            assertThat(isBetweenSurrogates(text, tokens.start(index)))
                    .as("surrogate boundary for %s", escaped(text)).isFalse();
            if (kind != XiniKind.EOF) {
                assertThat(tokens.text(index)).as("empty token for %s", escaped(text)).isNotEmpty();
                rebuilt.append(tokens.text(index));
            }
            previousStart = tokens.start(index);
        }
        assertThat(rebuilt.toString()).as("lossless for %s", escaped(text)).isEqualTo(text);
        final boolean[] baseStarts = baseTokenStarts(text);
        for (final Diagnostic diagnostic : tokens.diagnostics()) {
            assertThat(diagnostic.code().id()).as("diagnostic for %s", escaped(text)).isIn(XINI_CODES);
            if (diagnostic.code().id().equals("XINI0230")) {
                final int start = diagnostic.anchorSpan().start();
                assertThat(tokenKindAt(tokens, start)).as("near-miss token for %s", escaped(text))
                        .isEqualTo(XiniKind.HASH_COMMENT);
                assertThat(baseStarts[start]).as("near-miss base frame for %s", escaped(text)).isTrue();
            }
        }
        verifyModes(text);
        verifyFlagsAndControls(text, tokens);
        verifyReferenceClassifier(text, tokens);
        verifyRestarts(text, tokens);
        assertThat(LexerSupport.xiniTokens(text).dump()).as("determinism for %s", escaped(text))
                .isEqualTo(tokens.dump());
    }

    /**
     * Checks mode-depth, base-frame and line-start invariants through the token stream.
     *
     * @param text source text
     */
    private static void verifyModes(@NotNull final String text) {
        final XiniLexer lexer = XiniLexer.xini();
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit(text), XiniKind.VOCABULARY, lexer.lexer(),
                LexerSupport.xiniOptions());
        boolean firstNonBlank = true;
        boolean header = true;
        int cuts = 0;
        int groups = 0;
        int expectedCompositeDepth = -1;
        XiniKind activeDirective = null;
        while (stream.advance()) {
            final XiniKind kind = XiniKind.of(stream.kind());
            if (activeDirective != null && kind != XiniKind.EOF) {
                if (activeDirective == XiniKind.KW_IF || activeDirective == XiniKind.KW_ELIF) {
                    assertThat(stream.modes().top()).as("condition frame for %s", escaped(text))
                            .isInstanceOf(XiniMode.Condition.class);
                } else {
                    assertThat(stream.modes().top()).as("directive frame for %s", escaped(text))
                            .isEqualTo(new XiniMode.Directive(activeDirective));
                }
            }
            if (XiniKindSets.DIRECTIVE_KEYWORDS.contains(kind.kind())) {
                assertThat(stream.modes().isBase()).as("directive keyword base for %s", escaped(text)).isTrue();
                assertThat(firstNonBlank).as("directive keyword line position for %s", escaped(text)).isTrue();
                activeDirective = kind;
            }
            assertThat(stream.modes().depth()).as("mode depth for %s", escaped(text)).isLessThanOrEqualTo(3);
            assertThat(stream.modes().frames().getFirst()).as("base mode for %s", escaped(text))
                    .isEqualTo(new XiniMode.Line(header, cuts, groups));
            if (kind == XiniKind.KW_IF || kind == XiniKind.KW_IFDEF || kind == XiniKind.KW_IFNDEF) {
                groups++;
            } else if (kind == XiniKind.KW_ENDIF && groups > 0) {
                groups--;
            }
            if (expectedCompositeDepth >= 0) {
                final int depth = expectedCompositeDepth;
                if (expectedCompositeDepth == 0) {
                    assertThat(stream.modes().top()).as("composite close for %s", escaped(text))
                            .isNotInstanceOf(XiniMode.Composite.class);
                } else {
                    assertThat(stream.modes().top()).as("composite depth for %s", escaped(text))
                            .isInstanceOfSatisfying(XiniMode.Composite.class, found ->
                                    assertThat(found.depth()).isEqualTo(depth));
                }
                expectedCompositeDepth = -1;
            }
            if (stream.modes().top() instanceof XiniMode.Composite composite) {
                if (kind == XiniKind.L_BRACKET || kind == XiniKind.L_BRACE) {
                    expectedCompositeDepth = composite.depth() + 1;
                } else if (kind == XiniKind.R_BRACKET || kind == XiniKind.R_BRACE) {
                    expectedCompositeDepth = composite.depth() - 1;
                }
            }
            if (stream.modes().depth() == 1 && kind != XiniKind.WHITESPACE && kind != XiniKind.NEWLINE
                    && kind != XiniKind.BYTE_ORDER_MARK && kind != XiniKind.EOF) {
                assertThat(firstNonBlank).as("base-frame token starts a line for %s", escaped(text)).isTrue();
                if (!XiniKindSets.DIRECTIVE_KEYWORDS.contains(kind.kind()) && !kind.kind().isTrivia()) {
                    header = false;
                }
            }
            if (kind == XiniKind.NEWLINE) {
                firstNonBlank = true;
                activeDirective = null;
                cuts += (stream.flags() & XiniLexer.REGION_CUT) != 0 ? 1 : 0;
            } else if (kind != XiniKind.WHITESPACE && kind != XiniKind.BYTE_ORDER_MARK && kind != XiniKind.EOF) {
                firstNonBlank = false;
            }
        }
    }

    /**
     * Checks diagnostic flags and the once-per-token forbidden-control diagnostic.
     *
     * @param text source text
     * @param tokens completed tokens
     */
    private static void verifyFlagsAndControls(@NotNull final String text, @NotNull final TokenBuffer tokens) {
        int controlTokens = 0;
        for (int index = 0; index < tokens.size(); index++) {
            final int tokenIndex = index;
            final XiniKind kind = XiniKind.of(tokens.kind(tokenIndex));
            final boolean flaggingDiagnosticStartsInside = tokens.diagnostics().stream()
                    .filter(diagnostic -> !diagnostic.code().id().equals("XINI0230")
                            && !diagnostic.code().id().equals("XINI2003"))
                    .anyMatch(diagnostic -> diagnostic.anchorSpan().start() >= tokens.start(tokenIndex)
                            && diagnostic.anchorSpan().start() < tokens.end(tokenIndex));
            final int flags = LexerSupport.flags(tokens, tokenIndex);
            final int diagnosticFlags = flags & ~(XiniLexer.REGION_END | XiniLexer.REGION_CUT);
            assertThat(diagnosticFlags != 0).as("diagnostic flag for %s at %s", escaped(text), index)
                    .isEqualTo(flaggingDiagnosticStartsInside);
            if (kind == XiniKind.ERROR_TOKEN) {
                assertThat(diagnosticFlags).as("error token flag for %s", escaped(text)).isNotZero();
            }
            if (kind != XiniKind.WHITESPACE && kind != XiniKind.NEWLINE
                    && containsForbiddenControl(tokens.text(index))) {
                controlTokens++;
            }
        }
        final long reportedControls = tokens.diagnostics().stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI0011")).count();
        assertThat(reportedControls).as("control diagnostic count for %s", escaped(text)).isEqualTo(controlTokens);
    }

    /**
     * Checks simple entry lines with an independent string-only bare-value and inline-comment classifier.
     *
     * @param text source text
     * @param tokens completed tokens
     */
    private static void verifyReferenceClassifier(@NotNull final String text, @NotNull final TokenBuffer tokens) {
        final boolean[] baseTokenStarts = baseTokenStarts(text);
        int lineStart = 0;
        while (lineStart < text.length()) {
            int lineEnd = lineStart;
            while (lineEnd < text.length() && text.charAt(lineEnd) != '\r' && text.charAt(lineEnd) != '\n') {
                lineEnd++;
            }
            final String line = text.substring(lineStart, lineEnd);
            verifySimpleEntryLine(line, lineStart, baseTokenStarts, tokens);
            verifyDirectiveLine(line, lineStart, baseTokenStarts, tokens);
            lineStart = lineEnd + (lineEnd < text.length() && text.charAt(lineEnd) == '\r'
                    && lineEnd + 1 < text.length() && text.charAt(lineEnd + 1) == '\n' ? 2 : 1);
        }
    }

    /**
     * Marks non-EOF token starts whose mode stack has only its initial base frame.
     *
     * @param text source text to inspect
     * @return token-start map indexed by UTF-16 offset
     */
    @NotNull
    private static boolean[] baseTokenStarts(@NotNull final String text) {
        final boolean[] starts = new boolean[text.length()];
        final XiniLexer lexer = XiniLexer.xini();
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit(text), XiniKind.VOCABULARY, lexer.lexer(),
                LexerSupport.xiniOptions());
        while (stream.advance()) {
            if (!stream.kind().isEof() && stream.modes().isBase()) {
                starts[stream.start()] = true;
            }
        }
        return starts;
    }

    /**
     * Compares a base-frame hash line with an independent string-only directive classifier.
     *
     * @param line physical line without its terminator
     * @param lineStart absolute line start
     * @param baseTokenStarts offsets at which a base-frame token starts
     * @param tokens completed tokens
     */
    private static void verifyDirectiveLine(@NotNull final String line, final int lineStart,
                                            @NotNull final boolean[] baseTokenStarts,
                                            @NotNull final TokenBuffer tokens) {
        int hash = 0;
        while (hash < line.length() && isXiniBlank(line.charAt(hash))) {
            hash++;
        }
        if (hash == line.length() || line.charAt(hash) != '#' || !baseTokenStarts[lineStart + hash]) {
            return;
        }
        final XiniKind expected = referenceDirectiveKind(line, hash);
        final XiniKind actual = tokenKindAt(tokens, lineStart + hash);
        assertThat(actual).as("reference directive for %s", escaped(line)).isEqualTo(expected);
    }

    /**
     * Classifies one hash line without calling production recognition code.
     *
     * @param line physical line
     * @param hash number-sign offset in {@code line}
     * @return expected keyword kind, or {@link XiniKind#HASH_COMMENT}
     */
    @NotNull
    private static XiniKind referenceDirectiveKind(@NotNull final String line, final int hash) {
        int cursor = hash + 1;
        int units = 0;
        while (cursor < line.length() && isAsciiWord(line.charAt(cursor))) {
            cursor++;
            units++;
            if (units > 13) {
                return XiniKind.HASH_COMMENT;
            }
        }
        String name = line.substring(hash + 1, cursor);
        if (name.equals("include") && cursor < line.length() && line.charAt(cursor) == '?') {
            name = "include?";
            cursor++;
        }
        if (cursor < line.length() && !isXiniBlank(line.charAt(cursor)) && line.charAt(cursor) != '(') {
            return XiniKind.HASH_COMMENT;
        }
        while (cursor < line.length() && isXiniBlank(line.charAt(cursor))) {
            cursor++;
        }
        if (cursor < line.length() && (line.charAt(cursor) == '=' || line.charAt(cursor) == ':')) {
            return XiniKind.HASH_COMMENT;
        }
        final int index = DIRECTIVE_NAMES.indexOf(name);
        return index < 0 ? XiniKind.HASH_COMMENT : DIRECTIVE_KINDS.get(index);
    }

    /**
     * Returns the token kind starting at an exact offset.
     *
     * @param tokens completed tokens
     * @param start expected token start
     * @return matching XINI kind
     */
    @NotNull
    private static XiniKind tokenKindAt(@NotNull final TokenBuffer tokens, final int start) {
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.start(index) == start) {
                return Objects.requireNonNull(XiniKind.of(tokens.kind(index)), "kind");
            }
        }
        throw new AssertionError("no token starts at " + start);
    }

    /**
     * Reports whether a UTF-16 unit belongs to an ASCII directive word.
     *
     * @param unit candidate unit
     * @return whether the unit is an ASCII letter, digit or underscore
     */
    private static boolean isAsciiWord(final char unit) {
        return (unit >= 'A' && unit <= 'Z') || (unit >= 'a' && unit <= 'z')
                || (unit >= '0' && unit <= '9') || unit == '_';
    }

    /**
     * Compares one line that does not contain a structural form with its independently classified value and comment.
     *
     * @param line physical line without its terminator
     * @param lineStart absolute line start
     * @param tokens completed tokens
     */
    private static void verifySimpleEntryLine(@NotNull final String line, final int lineStart,
                                              @NotNull final boolean[] baseTokenStarts,
                                              @NotNull final TokenBuffer tokens) {
        int first = 0;
        while (first < line.length() && isXiniBlank(line.charAt(first))) {
            first++;
        }
        if (first == line.length() || !baseTokenStarts[lineStart + first] || line.charAt(first) == ';'
                || line.charAt(first) == '#'
                || !(Character.isLetterOrDigit(line.charAt(first)) || line.charAt(first) == '_')) {
            return;
        }
        if (line.indexOf('"') >= 0 || line.indexOf('\'') >= 0 || line.indexOf('[') >= 0 || line.indexOf(']') >= 0
                || line.indexOf('{') >= 0 || line.indexOf('}') >= 0 || line.indexOf(':') >= 0 || line.indexOf('$') >= 0
                || containsForbiddenControl(line) || line.codePoints().anyMatch(codePoint ->
                (codePoint >= 0x202A && codePoint <= 0x202E)
                        || (codePoint >= 0x2066 && codePoint <= 0x2069))) {
            return;
        }
        final int equals = line.indexOf('=');
        final int semicolon = line.indexOf(';');
        final int hash = line.indexOf('#');
        if (equals < 0 || (semicolon >= 0 && semicolon < equals) || (hash >= 0 && hash < equals)) {
            return;
        }
        int valueStart = equals + 1;
        while (valueStart < line.length() && isXiniBlank(line.charAt(valueStart))) {
            valueStart++;
        }
        int commentStart = -1;
        for (int index = valueStart + 1; index < line.length(); index++) {
            if ((line.charAt(index) == ';' || line.charAt(index) == '#') && isXiniBlank(line.charAt(index - 1))) {
                commentStart = index;
                break;
            }
        }
        final int untrimmedValueEnd = commentStart < 0 ? line.length() : commentStart;
        int valueEnd = untrimmedValueEnd;
        while (valueEnd > valueStart && isXiniBlank(line.charAt(valueEnd - 1))) {
            valueEnd--;
        }
        final String expectedValue = line.substring(valueStart, valueEnd);
        final String expectedComment = commentStart < 0 ? null : line.substring(commentStart);
        final String actualValue = tokenText(tokens, XiniKind.BARE_VALUE, lineStart + valueStart, lineStart + valueEnd);
        final String actualComment = commentStart < 0 ? null
                : tokenText(tokens, line.charAt(commentStart) == ';' ? XiniKind.SEMI_COMMENT : XiniKind.HASH_COMMENT,
                        lineStart + commentStart, lineStart + line.length());
        assertThat(actualValue).as("reference value for %s", escaped(line)).isEqualTo(expectedValue.isEmpty() ? null
                : expectedValue);
        assertThat(actualComment).as("reference comment for %s", escaped(line)).isEqualTo(expectedComment);
    }

    /**
     * Returns one token's text at an exact source range, or {@code null} when no such token exists.
     *
     * @param tokens completed tokens
     * @param kind required kind
     * @param start expected start
     * @param end expected end
     * @return exact matching token text, or {@code null}
     */
    @Nullable
    private static String tokenText(@NotNull final TokenBuffer tokens, @NotNull final XiniKind kind, final int start,
                                    final int end) {
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.kind(index) == kind.kind() && tokens.start(index) == start && tokens.end(index) == end) {
                return tokens.text(index);
            }
        }
        return null;
    }

    /**
     * Reports whether a UTF-16 unit is a XINI blank.
     *
     * @param unit candidate unit
     * @return whether the unit is U+0020 or U+0009
     */
    private static boolean isXiniBlank(final char unit) {
        return unit == ' ' || unit == '\t';
    }

    /**
     * Checks each stream-reported restart point against a suffix on the original and changed-prefix text.
     *
     * @param text source text
     * @param full completed full token buffer
     */
    private static void verifyRestarts(@NotNull final String text, @NotNull final TokenBuffer full) {
        final XiniLexer lexer = XiniLexer.xini();
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit(text), XiniKind.VOCABULARY, lexer.lexer(),
                LexerSupport.xiniOptions());
        int index = 0;
        while (stream.advance()) {
            if (!stream.kind().isEof() && stream.isRestartable()) {
                final int start = stream.start();
                final ModeStack modes = stream.modes();
                assertRestartSuffix(text, text, start, modes, full, index);
                assertRestartSuffix("x".repeat(start) + text.substring(start), text, start, modes, full, index);
            }
            index++;
        }
    }

    /**
     * Compares one relexed suffix with the corresponding full-token suffix.
     *
     * @param candidate source whose prefix may differ
     * @param label original source used in assertion labels
     * @param start restart offset
     * @param modes restart stack
     * @param full completed original tokens
     * @param fullIndex index of the restart token in {@code full}
     */
    private static void assertRestartSuffix(@NotNull final String candidate,
                                            @NotNull final String label,
                                            final int start,
                                            @NotNull final ModeStack modes,
                                            @NotNull final TokenBuffer full,
                                            final int fullIndex) {
        final TokenBuffer suffix = LexerSupport.xiniTokens(candidate, LexerSupport.xiniOptions()
                .withRange(start, candidate.length()).withInitialModes(modes));
        assertThat(suffix.size()).as("restart size for %s", escaped(label)).isEqualTo(full.size() - fullIndex);
        for (int index = 0; index < suffix.size(); index++) {
            final int expectedIndex = fullIndex + index;
            assertThat(suffix.kind(index)).as("restart kind for %s", escaped(label))
                    .isSameAs(full.kind(expectedIndex));
            assertThat(suffix.start(index)).as("restart start for %s", escaped(label))
                    .isEqualTo(full.start(expectedIndex));
            assertThat(LexerSupport.flags(suffix, index)).as("restart flags for %s", escaped(label))
                    .isEqualTo(LexerSupport.flags(full, expectedIndex));
        }
    }

    /**
     * Reports whether text contains a control character forbidden by the XINI lexical layer.
     *
     * @param text token text
     * @return whether a forbidden control occurs
     */
    private static boolean containsForbiddenControl(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (unit <= 0x08 || unit == 0x0B || unit == 0x0C
                    || (unit >= 0x0E && unit <= 0x1F) || unit == 0x7F) {
                return true;
            }
        }
        return false;
    }

    /**
     * Decodes at most {@link #MAX_ATOMS} unsigned byte-selected atoms.
     *
     * @param data fuzz bytes
     * @return bounded source text
     */
    @NotNull
    private static String decode(@NotNull final byte[] data) {
        final int length = Math.min(data.length, MAX_ATOMS);
        final StringBuilder text = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            text.append(ATOMS[Byte.toUnsignedInt(data[index]) % ATOMS.length]);
        }
        return text.toString();
    }

    /**
     * Reports whether an offset splits a well-formed UTF-16 surrogate pair.
     *
     * @param text source text
     * @param offset candidate boundary
     * @return whether a high surrogate immediately precedes a low surrogate
     */
    private static boolean isBetweenSurrogates(@NotNull final String text, final int offset) {
        return offset > 0 && offset < text.length()
                && Character.isHighSurrogate(text.charAt(offset - 1))
                && Character.isLowSurrogate(text.charAt(offset));
    }

    /**
     * Reads one committed Jazzer replay input without using the fuzzing driver.
     *
     * @param name seed file name
     * @return raw fuzz bytes
     */
    @NotNull
    private static byte[] readSeed(@NotNull final String name) {
        final String resource = "XiniRulesFuzzTestInputs/xiniLexerInvariants/" + name;
        final InputStream resourceStream = Objects.requireNonNull(
                XiniRulesFuzzTest.class.getResourceAsStream(resource), resource);
        try (InputStream input = resourceStream) {
            return input.readAllBytes();
        } catch (final IOException exception) {
            throw new AssertionError("cannot read fuzz seed " + name, exception);
        }
    }

    /**
     * Produces a bounded visible failure label.
     *
     * @param text source text
     * @return escaped text label
     */
    @NotNull
    private static String escaped(@NotNull final String text) {
        return text.replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t");
    }
}
