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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies line-oriented parse behaviour across INI profiles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniLanguageParseTest {

    @Test
    @DisplayName("empty, blank and comment-only files have no root section")
    void noRootForTriviaOnly() {
        for (final String text : List.of("", "\n", "; comment\n")) {
            final XiniParse parse = ParserSupport.parse(XiniProfile.INI_1, text);
            assertThat(parse.tree().text()).isEqualTo(text);
            assertThat(new FileView(parse.tree().root()).rootSection()).isNull();
            assertThat(parse.diagnostics()).isEmpty();
        }
    }

    @Test
    @DisplayName("entries and sections retain their three optional entry parts")
    void parsesEntryShapes() {
        final String text = "name = root\nflag\n[s]\nempty=\n=value\n";
        final XiniParse parse = ParserSupport.parse(XiniProfile.INI_1, text);
        final FileView file = new FileView(parse.tree().root());

        assertThat(parse.tree().text()).isEqualTo(text);
        assertThat(file.rootSection().entries()).hasSize(2);
        assertThat(file.rootSection().entries().get(1).hasDelimiter()).isFalse();
        assertThat(file.sections()).singleElement().satisfies(section -> {
            assertThat(section.name()).isEqualTo("s");
            assertThat(section.entries()).hasSize(2);
            assertThat(section.entries().get(0).hasDelimiter()).isTrue();
            assertThat(section.entries().get(0).value()).isNull();
            assertThat(section.entries().get(1).key()).isNull();
        });
        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0022@12..16", "XINI0024@28..29");
    }

    @Test
    @DisplayName("empty and malformed section headers report exact section diagnostics")
    void diagnosesSectionHeaders() {
        final XiniParse empty = ParserSupport.parse(XiniProfile.INI_1, "[] x\n");
        final XiniParse open = ParserSupport.parse(XiniProfile.INI_1, "[a\nk=v\n");

        assertThat(ParserSupport.codes(empty)).containsExactly("XINI1218@0..2", "XINI0021@3..4");
        assertThat(ParserSupport.codes(open)).containsExactly("XINI0020@0..1");
        assertThat(empty.tree().text()).isEqualTo("[] x\n");
        assertThat(open.tree().text()).isEqualTo("[a\nk=v\n");
    }

    @Test
    @DisplayName("a key without a delimiter follows its selected profile")
    void profileControlsKeyWithoutDelimiter() {
        final XiniParse reference = ParserSupport.parse(XiniProfile.INI_1, "flag\n");
        final XiniParse windows = ParserSupport.parse(XiniProfile.WINDOWS, "flag\n");
        final XiniParse configparser = ParserSupport.parse(XiniProfile.CONFIGPARSER, "flag\n");

        assertThat(ParserSupport.codes(reference)).containsExactly("XINI0022@0..4");
        assertThat(ParserSupport.codes(windows)).containsExactly("XINI1222@0..4");
        assertThat(ParserSupport.codes(configparser)).containsExactly("XINI1217@0..4", "XINI0023@0..4");
        assertThat(new FileView(configparser.tree().root()).rootSection().entries()).isEmpty();
    }

    @Test
    @DisplayName("marker-like INI comments outside marker position report their physical lines")
    void diagnosesMarkerComments() {
        final XiniParse parse = ParserSupport.parse(XiniProfile.INI_1,
                "#xini 1\n; note\n #xini\n#xini=2\n#xini (x)\n");

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0004@16..21", "XINI0004@30..39");
    }

    @Test
    @DisplayName("marker comments honour marker position, line endings and profile comments")
    void diagnosesMarkerCommentsAtTheirPhysicalLines() {
        final XiniParse afterShebang = ParserSupport.parse(XiniProfile.INI_1, "#!x\r\n#xini 1\r\n#xini 1\r\n");
        final String bom = Character.toString(0xFEFF);
        final XiniParse afterMark = ParserSupport.parse(XiniProfile.INI_1, bom + "#xini 1\n#xini 2\n");
        final XiniParse windows = ParserSupport.parse(XiniProfile.WINDOWS, ";xini 1\n#xini 1\n");
        final SourceUnit decoded = SourceUnit.standalone(SourceText.of("test.ini", "#xini 1\n#xini 2\n", 3));
        final XiniParse decoderRemovedMark = XiniLanguage.ini().parse(decoded);

        assertThat(afterShebang.diagnostics()).singleElement().satisfies(diagnostic -> assertThat(diagnostic.message()
                .toPlainString()).contains("line 3"));
        assertThat(afterMark.diagnostics()).singleElement().satisfies(diagnostic -> assertThat(diagnostic.message()
                .toPlainString()).contains("line 2"));
        assertThat(ParserSupport.codes(windows)).containsExactly("XINI1222@8..15");
        assertThat(ParserSupport.codes(decoderRemovedMark)).containsExactly("XINI0004@8..15");
    }

    @Test
    @DisplayName("INI tree shapes retain headers, values, errors and line trivia")
    void pinsIniTreeShapesAndTrivia() {
        assertThat(ParserSupport.dump(ParserSupport.parse(XiniProfile.INI_1, "a = 1\n"))).isEqualTo("""
                FILE@0..6
                  ROOT_SECTION@0..6
                    ENTRY@0..6
                      KEY_TEXT@0..1 "a"
                      WHITESPACE@1..2 " "
                      EQUALS@2..3 "="
                      WHITESPACE@3..4 " "
                      PLAIN_VALUE@4..6
                        BARE_VALUE@4..5 "1"
                        NEWLINE@5..6 "\\n"
                  EOF@6..6 ""
                """);
        assertThat(ParserSupport.dump(ParserSupport.parse(XiniProfile.INI_1, "[a] ; note\n"))).isEqualTo("""
                FILE@0..11
                  SECTION@0..11
                    SECTION_HEADER@0..11
                      L_BRACKET@0..1 "["
                      SECTION_TEXT@1..2 "a"
                      R_BRACKET@2..3 "]"
                      WHITESPACE@3..4 " "
                      ERROR@4..11
                        STRAY_TEXT@4..10 "; note"
                        NEWLINE@10..11 "\\n"
                  EOF@11..11 ""
                """);
        assertThat(ParserSupport.dump(ParserSupport.parse(XiniProfile.INI_1, "[a = 1\n"))).isEqualTo("""
                FILE@0..7
                  SECTION@0..7
                    SECTION_HEADER@0..7
                      L_BRACKET@0..1 "["
                      SECTION_TEXT@1..6 "a = 1"
                      NEWLINE@6..7 "\\n"
                  EOF@7..7 ""
                """);
        assertThat(ParserSupport.dump(ParserSupport.parse(XiniProfile.CONFIGPARSER, "flag\n"))).isEqualTo("""
                FILE@0..5
                  ROOT_SECTION@0..5
                    ERROR@0..5
                      KEY_TEXT@0..4 "flag"
                      NEWLINE@4..5 "\\n"
                  EOF@5..5 ""
                """);
    }

    @Test
    @DisplayName("section and entry edge forms preserve their specified structure")
    void parsesSectionAndEntryEdgeForms() {
        final XiniParse blankSection = ParserSupport.parse(XiniProfile.INI_1, "[ ]\n");
        final XiniParse openBracket = ParserSupport.parse(XiniProfile.INI_1, "[ \n");
        final XiniParse repeatedEquals = ParserSupport.parse(XiniProfile.INI_1, "a==b\n]\n");

        final FileView file = new FileView(repeatedEquals.tree().root());

        assertThat(ParserSupport.codes(blankSection)).containsExactly("XINI1218@0..3");
        assertThat(ParserSupport.codes(openBracket)).containsExactly("XINI0020@0..1");
        assertThat(repeatedEquals.diagnostics().codeIds()).containsExactly("XINI0022");
        assertThat(file.rootSection().entries().getFirst().key()).isEqualTo("a");
        assertThat(file.rootSection().entries().getFirst().value().syntax().text()).isEqualTo("=b");
        assertThat(file.rootSection().entries().get(1).key()).isEqualTo("]");
    }

    @Test
    @DisplayName("trivia between root entries and sections belongs to the section header")
    void attachesInterveningTriviaToSectionHeader() {
        final XiniParse parse = ParserSupport.parse(XiniProfile.INI_1, "root=v\n\n; section comment\n[s]\n");

        assertThat(ParserSupport.dump(parse)).contains("SECTION_HEADER@7..30\n      NEWLINE@7..8")
                .contains("SEMI_COMMENT@8..25 \"; section comment\"");
        assertThat(ParserSupport.dump(parse)).doesNotContain("ROOT_SECTION@0..26");
    }

    @Test
    @DisplayName("mixed terminators retain a leading mark and ignore a trailing end-of-file character")
    void retainsMixedTerminatorsAndControlCharacters() {
        final String text = Character.toString(0xFEFF) + "a=1\r\nb=2\rc=3\nlast=v\u001A";
        final XiniParse parse = ParserSupport.parse(XiniProfile.INI_1, text);

        assertThat(parse.tree().text()).isEqualTo(text);
        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0012@20..21");
        assertThat(new FileView(parse.tree().root()).rootSection().entries().getLast().value().syntax().text())
                .isEqualTo("v");
    }

    @Test
    @DisplayName("profiles preserve their distinct colon and marker-comment rules")
    void profilesRetainDistinctDelimiterAndCommentRules() {
        final XiniParse configParser = ParserSupport.parse(XiniProfile.CONFIGPARSER, "k: v\n: y\n");
        final XiniParse reference = ParserSupport.parse(XiniProfile.INI_1, "host: example.org\n");
        final XiniParse windows = ParserSupport.parse(XiniProfile.WINDOWS, "#xini 1\n");

        assertThat(configParser.diagnostics().codeIds()).containsExactly("XINI1217", "XINI0024");
        assertThat(new FileView(configParser.tree().root()).rootSection().entries().getFirst().key()).isEqualTo("k");
        assertThat(new FileView(reference.tree().root()).rootSection().entries().getFirst().key())
                .isEqualTo("host: example.org");
        assertThat(windows.diagnostics().codeIds()).containsExactly("XINI1222");
        assertThat(new FileView(windows.tree().root()).rootSection().entries().getFirst().key()).isEqualTo("#xini 1");
    }

    @Test
    @DisplayName("marker-like comments distinguish exact directive spellings and physical positions")
    void distinguishesMarkerLikeCommentSpellings() {
        final XiniParse ordinary = ParserSupport.parse(XiniProfile.INI_1,
                "#xinix\n#XINI 1\n# xini 1\n#xini: 1\n#xini = 1\n; #xini 1\n#!x\n#xini 1\n");

        assertThat(ParserSupport.codes(ordinary)).containsExactly("XINI0004@57..64");
    }

    @Test
    @DisplayName("undelimited entry diagnostics stop before a possible value position")
    void omitsPossibleValuesFromMissingDelimiterDiagnostics() {
        final XiniParse parse = ParserSupport.parse(XiniProfile.INI_1, "password: hunter2\n");

        assertThat(parse.diagnostics()).singleElement().satisfies(diagnostic -> assertThat(diagnostic.message()
                .toPlainString()).isEqualTo("key `password` has no `=`; it is stored without a value"));
    }

    @Test
    @DisplayName("a hundred-thousand-unit key is bounded in its diagnostic excerpt")
    void boundsVeryLongKeyDiagnosticExcerpt() {
        final String key = "k".repeat(100_000);
        final XiniParse parse = ParserSupport.parse(XiniProfile.INI_1, key + "\n");

        final String expected = "key `" + "k".repeat(60) + "...` has no `=`; it is stored without a value";

        assertThat(parse.diagnostics()).singleElement().satisfies(
                diagnostic -> assertThat(diagnostic.message().toPlainString()).isEqualTo(expected));
    }

    @Test
    @DisplayName("token-limit recovery remains lossless and carries the public limit code")
    void tokenLimitRecoveryIsLossless() {
        final String text = "a = b\nc = d\n";
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxTokens(3);
        final XiniParse parse = XiniLanguage.ini(XiniParseOptions.defaults().withLimits(limits))
                .parse(ParserSupport.unit(text));

        assertThat(parse.tree().text()).isEqualTo(text);
        assertThat(parse.diagnostics().codeIds()).containsExactly("XINI0040");
        assertThat(parse.diagnostics().get(0).notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("framework code: AN0106",
                        "raise the limit with `SyntaxLimits.withMaxTokens(int)` or split the file");
        assertThat(ParserSupport.dump(parse)).isEqualTo("""
                FILE@0..12
                  ROOT_SECTION@0..12
                    ENTRY@0..12
                      KEY_TEXT@0..1 "a"
                      WHITESPACE@1..2 " "
                      EQUALS@2..3 "="
                      ERROR@3..12
                        ERROR_TOKEN@3..12 " b\\nc = d\\n"
                  EOF@12..12 ""
                """);
    }

    @Test
    @DisplayName("token limits do not add parser diagnostics to incomplete section and entry lines")
    void tokenLimitsSuppressIncompleteLineDiagnostics() {
        final SyntaxLimits oneToken = SyntaxLimits.defaults().withMaxTokens(1);
        final SyntaxLimits twoTokens = SyntaxLimits.defaults().withMaxTokens(2);
        final SyntaxLimits fiveTokens = SyntaxLimits.defaults().withMaxTokens(5);

        final XiniParse openingBracket = XiniLanguage.ini(XiniParseOptions.defaults().withLimits(oneToken))
                .parse(ParserSupport.unit("[s]\nk=v\n"));
        final XiniParse sectionName = XiniLanguage.ini(XiniParseOptions.defaults().withLimits(twoTokens))
                .parse(ParserSupport.unit("[s]\nk=v\n"));
        final XiniParse key = XiniLanguage.ini(XiniParseOptions.defaults().withLimits(fiveTokens))
                .parse(ParserSupport.unit("a=1\nkey = v\n"));
        final XiniParse configParserKey = XiniLanguage.ini(XiniParseOptions.defaults()
                        .withProfile(XiniProfile.CONFIGPARSER).withLimits(oneToken))
                .parse(ParserSupport.unit("key = v\n"));

        assertThat(openingBracket.diagnostics().codeIds()).containsExactly("XINI0040");
        assertThat(sectionName.diagnostics().codeIds()).containsExactly("XINI0040");
        assertThat(key.diagnostics().codeIds()).containsExactly("XINI0040");
        assertThat(configParserKey.diagnostics().codeIds()).containsExactly("XINI1217", "XINI0040");
        assertThat(List.of(openingBracket, sectionName, key, configParserKey)).allSatisfy(
                parse -> assertThat(parse.diagnostics().all()).filteredOn(
                        diagnostic -> diagnostic.code() == XiniSyntaxCodes.LIMIT_EXCEEDED).singleElement()
                        .satisfies(diagnostic -> assertThat(diagnostic.notes())
                                .extracting(note -> note.message().toPlainString())
                                .containsExactly("framework code: AN0106",
                                        "raise the limit with `SyntaxLimits.withMaxTokens(int)` or split the file")));
    }

    @Test
    @DisplayName("an empty configparser colon entry names its actual delimiter")
    void reportsColonForEmptyConfigparserColonEntry() {
        final XiniParse parse = ParserSupport.parse(XiniProfile.CONFIGPARSER, ": y\n");

        assertThat(parse.diagnostics()).hasSize(2);
        assertThat(parse.diagnostics().get(0).code().id()).isEqualTo("XINI1217");
        assertThat(parse.diagnostics().get(1)).satisfies(diagnostic -> {
            assertThat(diagnostic.code().id()).isEqualTo("XINI0024");
            assertThat(diagnostic.message().toPlainString()).isEqualTo("empty key before `:`");
            assertThat(diagnostic.anchorSpan().start()).isZero();
            assertThat(diagnostic.anchorSpan().end()).isEqualTo(1);
        });
    }

    @Test
    @DisplayName("mode-depth recovery wraps the rest of each malformed line")
    void recoversAtLineStartWhenModeDepthIsOne() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxModeDepth(1);
        final XiniParse parse = XiniLanguage.ini(XiniParseOptions.defaults().withLimits(limits))
                .parse(ParserSupport.unit("a = b\n[s] x\nc = d\n"));

        assertThat(ParserSupport.codes(parse)).containsExactly(
                "XINI0040@2..3", "XINI0031@4..5", "XINI0020@6..7", "XINI0031@7..11", "XINI0031@16..17");
        assertThat(parse.diagnostics().get(0).notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("framework code: AN0107",
                        "raise the limit with `SyntaxLimits.withMaxModeDepth(int)` or split the file");
        assertThat(ParserSupport.dump(parse)).contains("ENTRY@0..6\n      KEY_TEXT@0..1 \"a\"")
                .contains("EQUALS@2..3 \"=\"")
                .contains("ERROR@4..6\n        KEY_TEXT@4..5 \"b\"");
    }

    @Test
    @DisplayName("missing-delimiter key excerpts stop before a surrogate pair")
    void excerptsMissingDelimiterKeysSafely() {
        final String key = "k".repeat(59) + "😀rest";
        final XiniParse parse = ParserSupport.parse(XiniProfile.INI_1, key + "\n");

        final String expected = "key `" + "k".repeat(59) + "...` has no `=`; it is stored without a value";

        assertThat(parse.diagnostics()).singleElement()
                .satisfies(diagnostic -> assertThat(diagnostic.message().toPlainString()).isEqualTo(expected));
    }

    @Test
    @DisplayName("configparser key excerpts stop at each profile blank")
    void configparserKeyExcerptsStopAtProfileBlanks() {
        final XiniParse parse = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[s]\nflag more words here\n");

        assertThat(parse.diagnostics()).singleElement()
                .satisfies(diagnostic -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("expected `=` or `:` after key `flag`"));
    }

    @Test
    @DisplayName("marker-comment scanning observes cancellation at its first poll")
    void checksCancellationDuringMarkerCommentScan() {
        final String text = "#xini 1\n".repeat(1_024);
        final XiniLanguage language = XiniLanguage.ini();
        final SourceUnit unit = ParserSupport.unit(text);
        final AtomicInteger frameworkPolls = new AtomicInteger();
        final TokenBuffer tokens = language.language().tokenize(unit, () -> {
            frameworkPolls.incrementAndGet();
            return false;
        });
        final Diagnostics diagnostics = language.language().newDiagnostics();
        final var frameworkParse = language.language().parse(tokens, diagnostics, () -> {
            frameworkPolls.incrementAndGet();
            return false;
        });
        assertThat(frameworkParse.text()).isEqualTo(text);
        final int firstMarkerScanPoll = frameworkPolls.get() + 2;
        final AtomicInteger cancelledPolls = new AtomicInteger();

        assertThatThrownBy(() -> language.parse(unit,
                () -> cancelledPolls.incrementAndGet() == firstMarkerScanPoll))
                .isInstanceOf(CancelledException.class);
        assertThat(cancelledPolls).hasValue(firstMarkerScanPoll);
    }

    @Test
    @DisplayName("cancellation is checked before tokenization begins")
    void checksCancellationAtStart() {
        assertThatThrownBy(() -> XiniLanguage.ini().parse(ParserSupport.unit("a=1\n"), () -> true))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @Timeout(60)
    @DisplayName("two hundred thousand entries parse losslessly within a hang guard")
    void parsesLargeFlatFileIteratively() {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < 200_000; index++) {
            text.append("key").append(index).append(" = value\n");
        }
        final String input = text.toString();
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxTokens(2_000_000);
        final XiniParse parse = XiniLanguage.ini(XiniParseOptions.defaults().withLimits(limits))
                .parse(ParserSupport.unit(input));

        assertThat(parse.tree().text()).isEqualTo(input);
        assertThat(parse.hasErrors()).isFalse();
    }
}
