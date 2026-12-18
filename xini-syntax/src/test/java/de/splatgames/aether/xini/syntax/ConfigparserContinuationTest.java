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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies configparser continuation lines and their joined value view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConfigparserContinuationTest {

    @Test
    @DisplayName("a value continuation is a node kind")
    void valueContinuationIsANodeKind() {
        assertThat(XiniKind.VALUE_CONTINUATION.kind().isNode()).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("continuedValues")
    @DisplayName("continuation lines join as configparser reads them")
    void joinsContinuationLinesAsConfigparserDoes(@NotNull final String name,
                                                  @NotNull final String input,
                                                  @NotNull final String key,
                                                  @NotNull final String expected) {
        final XiniParse parse = ParserSupport.parse(XiniProfile.CONFIGPARSER, input);

        assertThat(value(parse, key).rawText()).isEqualTo(expected);
        assertThat(parse.tree().text()).isEqualTo(input);
    }

    @Test
    @DisplayName("blank and comment trivia remain inside a continued value node")
    void dumpsAContinuedValue() {
        final String input = "list = a\n\n  # c\n\n    b = c  \n  [t] x \nnext: 1\n";
        final XiniParse parse = ParserSupport.parse(XiniProfile.CONFIGPARSER, input);

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1217@0..4");
        assertThat(value(parse, "list").rawText()).isEqualTo("a\n\n\nb = c\n[t] x");
        assertThat(ParserSupport.dump(parse)).isEqualTo("""
                FILE@0..46
                  ROOT_SECTION@0..46
                    ENTRY@0..38
                      KEY_TEXT@0..4 "list"
                      WHITESPACE@4..5 " "
                      EQUALS@5..6 "="
                      WHITESPACE@6..7 " "
                      PLAIN_VALUE@7..38
                        BARE_VALUE@7..8 "a"
                        NEWLINE@8..9 "\\n"
                        VALUE_CONTINUATION@9..29
                          NEWLINE@9..10 "\\n"
                          WHITESPACE@10..12 "  "
                          HASH_COMMENT@12..15 "# c"
                          NEWLINE@15..16 "\\n"
                          NEWLINE@16..17 "\\n"
                          WHITESPACE@17..21 "    "
                          BARE_VALUE@21..22 "b"
                          WHITESPACE@22..23 " "
                          BARE_VALUE@23..24 "="
                          WHITESPACE@24..25 " "
                          BARE_VALUE@25..26 "c"
                          WHITESPACE@26..28 "  "
                          NEWLINE@28..29 "\\n"
                        VALUE_CONTINUATION@29..38
                          WHITESPACE@29..31 "  "
                          BARE_VALUE@31..32 "["
                          BARE_VALUE@32..33 "t"
                          BARE_VALUE@33..34 "]"
                          WHITESPACE@34..35 " "
                          BARE_VALUE@35..36 "x"
                          WHITESPACE@36..37 " "
                          NEWLINE@37..38 "\\n"
                    ENTRY@38..46
                      KEY_TEXT@38..42 "next"
                      COLON@42..43 ":"
                      WHITESPACE@43..44 " "
                      PLAIN_VALUE@44..46
                        BARE_VALUE@44..45 "1"
                        NEWLINE@45..46 "\\n"
                  EOF@46..46 ""
                """);
    }

    @Test
    @DisplayName("a continued empty first line has no direct value token")
    void emptyFirstLineHasNoValueToken() {
        final XiniParse parse = ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[s]\nk =\n  x\n\n  y\n\tz\nq=1\n");
        final PlainValueView value = value(parse, "k");

        assertThat(value.valueToken()).isNull();
        assertThat(value.rawText()).isEqualTo("\nx\n\ny\nz");
        assertThat(value.continuationLines()).hasSize(3);
    }

    @Test
    @DisplayName("headers error lines and empty keys do not begin continuation")
    void noContinuationBehindHeaderErrorLineOrEmptyKey() {
        final XiniParse header = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[s]\n   x = 1\n");
        final XiniParse error = ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[s]\na = 1\nflag\n  deeper = 1\n");
        final XiniParse empty = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[s]\n= x\n  y\n");

        assertThat(new FileView(header.tree().root()).sections().get(0).entries()).hasSize(1);
        assertThat(ParserSupport.codes(error)).containsExactly("XINI0023@10..14");
        assertThat(new FileView(error.tree().root()).sections().get(0).entries()).hasSize(2);
        assertThat(ParserSupport.codes(empty)).containsExactly("XINI0024@4..5", "XINI0023@10..11");
    }

    @Test
    @DisplayName("a byte-order mark does not count toward entry indentation")
    void byteOrderMarkDoesNotCountAsIndentation() {
        final XiniParse parse = ParserSupport.parse(XiniProfile.CONFIGPARSER, "﻿  a = 1\n   b");

        assertThat(value(parse, "a").rawText()).isEqualTo("1\nb");
        assertThat(ParserSupport.codes(parse)).contains("XINI1217@3..4");
    }

    @Test
    @DisplayName("configparser Unicode blanks trim values and blank continuation lines")
    void unicodeBlanksAreBlanks() {
        final XiniParse trimmed = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[s]\na =  x \n");
        final XiniParse blank = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[s]\na = 1\n  \n  b\n");

        assertThat(value(trimmed, "a").rawText()).isEqualTo("x");
        assertThat(value(blank, "a").rawText()).isEqualTo("1\n\nb");
    }

    @Test
    @DisplayName("an indented opening bracket is continuation text rather than a malformed header")
    void openingBracketOnAContinuationLineIsValueText() {
        final XiniParse parse = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[s]\nk = v\n  [\n");

        assertThat(value(parse, "k").rawText()).isEqualTo("v\n[");
        assertThat(ParserSupport.codes(parse)).isEmpty();
    }

    @Test
    @DisplayName("an indented end-of-file character does not begin continuation")
    void indentedEndOfFileCharacterDoesNotBeginContinuation() {
        final XiniParse parse = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[s]\na = 1\n  \u001A");
        final PlainValueView value = value(parse, "a");

        assertThat(value.rawText()).isEqualTo("1");
        assertThat(value.isContinued()).isFalse();
    }

    @Test
    @DisplayName("the reference and Windows profiles do not continue values")
    void otherProfilesDoNotContinue() {
        final String input = "[s]\nlist = a\n    b\n";
        final XiniParse reference = ParserSupport.parse(XiniProfile.INI_1, input);
        final XiniParse windows = ParserSupport.parse(XiniProfile.WINDOWS, input);

        assertThat(new FileView(reference.tree().root()).sections().get(0).entries()).hasSize(2);
        assertThat(new FileView(windows.tree().root()).sections().get(0).entries()).hasSize(2);
        assertThat(ParserSupport.codes(reference)).containsExactly("XINI0022@17..18");
        assertThat(ParserSupport.codes(windows)).isEmpty();
    }

    @Test
    @DisplayName("continuation remains lossless at minimum parser fuel and mode depth")
    void continuationSurvivesMinimumFuelAndModeDepthOne() throws Exception {
        final String[] inputs = {
                "[s]\nlist = a\n    b\n",
                "[s]\na = 1\n  [t]\nb = 2\n",
                "[s]\na=1\nflag\na=2\n"
        };
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxParserFuel(16).withMaxRepeatedErrors(2);
        for (final String input : inputs) {
            final Diagnostics diagnostics = Diagnostics.create();
            assertThat(ParserSupport.strict(XiniProfile.CONFIGPARSER, limits).parse(
                    ParserSupport.unit(input), diagnostics, Cancellation.NONE).text()).isEqualTo(input);
            final Diagnostics shallowDiagnostics = Diagnostics.create();
            assertThat(ParserSupport.strict(XiniProfile.CONFIGPARSER, limits.withMaxModeDepth(1)).parse(
                    ParserSupport.unit(input), shallowDiagnostics, Cancellation.NONE).text()).isEqualTo(input);
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("twenty thousand continuation lines are parsed iteratively")
    void manyContinuationLinesStayLinear() {
        final StringBuilder input = new StringBuilder("[s]\nk=0\n");
        for (int index = 0; index < 20_000; index++) {
            input.append(" x\n");
        }

        final PlainValueView value = value(
                ParserSupport.parse(XiniProfile.CONFIGPARSER, input.toString()), "k");
        assertThat(value.continuationLines()).hasSize(20_000);
        assertThat(value.rawText()).hasSize(40_001);
    }

    /**
     * Supplies literal continuation cases measured against configparser.
     *
     * @return named input and joined-text rows
     */
    @NotNull
    private static Stream<Arguments> continuedValues() {
        return Stream.of(
                Arguments.of("basic", "[s]\nlist = a\n    b\n", "list", "a\nb"),
                Arguments.of("tab indentation", "[s]\nlist = a\n\tb\n", "list", "a\nb"),
                Arguments.of("blank line", "[s]\nlist = a\n\n    b\n", "list", "a\n\nb"),
                Arguments.of("comment line", "[s]\nlist = a\n# c\n    b\n", "list", "a\nb"),
                Arguments.of("blank comment blank", "[s]\nlist = a\n\n# c\n\n    b\n", "list", "a\n\n\nb"),
                Arguments.of("trailing blank lines", "[s]\nlist = a\n    b\n\n\nnext = 1\n", "list", "a\nb"),
                Arguments.of("indented semicolon comment", "[s]\nlist = a\n    b\n    ; c\n    d\n", "list", "a\nb\nd"),
                Arguments.of("delimiter text", "[s]\nlist = a\n    b = c\n", "list", "a\nb = c"),
                Arguments.of("empty-key text", "[s]\nk = v\n = x\n", "k", "v\n= x"),
                Arguments.of("header text", "[s]\na = 1\n  [t]\nb = 2\n", "a", "1\n[t]"),
                Arguments.of("first indentation", "[s]\n  a = 1\n    x\n  y = 2\n b = 3\n", "a", "1\nx"),
                Arguments.of("first line baseline", "[s]\na = 1\n b\n  c\n d\n", "a", "1\nb\nc\nd"),
                Arguments.of("quoted text", "[s]\nk = \"a\n  b\"\n", "k", "\"a\nb\""),
                Arguments.of("mixed terminators", "[s]\na = 1\r\n  b\r  c", "a", "1\nb\nc"),
                Arguments.of("EOF character", "[s]\na = 1\n  x\u001A", "a", "1\nx"));
    }

    /**
     * Finds a named plain value in document order.
     *
     * @param parse completed parse
     * @param key key spelling to select
     * @return matching plain-value view
     * @throws AssertionError if no matching value exists
     */
    @NotNull
    private static PlainValueView value(@NotNull final XiniParse parse, @NotNull final String key) {
        final FileView file = new FileView(parse.tree().root());
        if (file.rootSection() != null) {
            for (final EntryView entry : file.rootSection().entries()) {
                if (entry.key().equals(key)) {
                    return (PlainValueView) entry.value();
                }
            }
        }
        for (final SectionView section : file.sections()) {
            for (final EntryView entry : section.entries()) {
                if (entry.key().equals(key)) {
                    return (PlainValueView) entry.value();
                }
            }
        }
        throw new AssertionError("missing key " + key);
    }
}
