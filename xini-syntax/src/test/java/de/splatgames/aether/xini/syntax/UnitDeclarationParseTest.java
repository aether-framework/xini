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

import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.xini.syntax.view.unit.UnitDeclarationView;
import de.splatgames.aether.xini.syntax.view.unit.UnitEntryView;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies parsing, recovery and placement diagnostics of unit declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitDeclarationParseTest {

    @Test
    @DisplayName("the headline unit declaration exposes its complete syntax")
    void parsesTheHeadlineExample() {
        final XiniParse parse = ParserSupport.parseXini("unit Ticks: long { t = 1, sec = 20t }\n");
        final UnitDeclarationView unit = root(parse).unitDeclarations().getFirst();

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(unit.name()).isEqualTo("Ticks");
        assertThat(unit.isPublic()).isFalse();
        assertThat(unit.baseType().type().name()).isEqualTo("long");
        assertThat(unit.entries()).extracting(UnitEntryView::name).containsExactly("t", "sec");
        assertThat(unit.entries()).extracting(UnitEntryView::factor).containsExactly("1", "20t");
        assertThat(unit.isClosed()).isTrue();
        assertThat(unit.isWellFormed()).isTrue();
        assertThat(parse.tree().text()).isEqualTo("unit Ticks: long { t = 1, sec = 20t }\n");
        assertThat(ParserSupport.dump(parse)).isEqualTo("""
                FILE@0..38
                  ROOT_SECTION@0..38
                    UNIT_DECLARATION@0..38
                      KW_UNIT@0..4 "unit"
                      WHITESPACE@4..5 " "
                      IDENT@5..10 "Ticks"
                      TYPE_ANNOTATION@10..17
                        COLON@10..11 ":"
                        WHITESPACE@11..12 " "
                        TYPE_REFERENCE@12..17
                          IDENT@12..16 "long"
                          WHITESPACE@16..17 " "
                      UNIT_LIST@17..38
                        L_BRACE@17..18 "{"
                        WHITESPACE@18..19 " "
                        UNIT_ENTRY@19..24
                          IDENT@19..20 "t"
                          WHITESPACE@20..21 " "
                          EQUALS@21..22 "="
                          WHITESPACE@22..23 " "
                          BARE_VALUE@23..24 "1"
                        COMMA@24..25 ","
                        WHITESPACE@25..26 " "
                        UNIT_ENTRY@26..36
                          IDENT@26..29 "sec"
                          WHITESPACE@29..30 " "
                          EQUALS@30..31 "="
                          WHITESPACE@31..32 " "
                          BARE_VALUE@32..35 "20t"
                          WHITESPACE@35..36 " "
                        R_BRACE@36..37 "}"
                        NEWLINE@37..38 "\\n"
                  EOF@38..38 ""
                """);
    }

    @Test
    @DisplayName("a multi-line body retains comments, line endings and a trailing comma")
    void parsesAMultiLineBodyWithComments() {
        final String text = "unit T {\r\n  # c1\r\n  t = 1 ; c2\r\n  , sec = 20t # c3\r\n}\r\nx = 1\r\n";
        final XiniParse parse = ParserSupport.parseXini(text);
        final SectionView root = root(parse);

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(root.unitDeclarations().getFirst().entries()).extracting(UnitEntryView::name)
                .containsExactly("t", "sec");
        assertThat(root.entries()).singleElement().satisfies(entry ->
                assertThat(entry.keyPath().segments().getFirst().text()).isEqualTo("x"));
        assertThat(parse.tree().text()).isEqualTo(text);
    }

    @Test
    @DisplayName("a lone carriage return terminates every declaration body line")
    void loneCarriageReturnTerminatesDeclarationBodyLines() {
        final XiniParse parse = ParserSupport.parseXini("unit T {\r t = 1\r}\rx = 1\r");
        final FileView file = new FileView(parse.tree().root());

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(file.rootSection().unitDeclarations()).singleElement().satisfies(declaration ->
                assertThat(declaration.entries()).extracting(UnitEntryView::name).containsExactly("t"));
        assertThat(file.rootSection().entries()).singleElement().satisfies(entry ->
                assertThat(entry.keyPath().segments().getFirst().text()).isEqualTo("x"));
    }

    @Test
    @DisplayName("malformed heads report one unit declaration diagnostic at the first mismatch")
    void malformedHeads() {
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit Ticks: long = 5")))
                .containsExactly("XINI1120@17..18 this `unit` is not written correctly; expected `{`");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T:")))
                .containsExactly("XINI1120@7..7 this `unit` is not written correctly; expected a type name");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T: long")))
                .containsExactly("XINI1120@12..12 this `unit` is not written correctly; expected `{`");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T: long long { }")))
                .containsExactly("XINI1120@13..17 this `unit` is not written correctly; expected `{`");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit 2x: { t = 1 }")))
                .containsExactly("XINI1120@5..6 this `unit` is not written correctly; expected a name");
    }

    @Test
    @DisplayName("the declaration recognition table fixes malformed head and trailer recovery")
    void recognitionTable() {
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T: { t = 1 }")))
                .containsExactly("XINI1120@8..9 this `unit` is not written correctly; expected a type name");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T: List<int { t = 1 }")))
                .containsExactly("XINI1120@17..18 this `unit` is not written correctly; expected `,` or `>`");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T: long -> { }")))
                .containsExactly("XINI1120@13..15 this `unit` is not written correctly; expected `{`");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T: %{ t = 1 }")))
                .containsExactly("XINI1120@8..9 this `unit` is not written correctly; expected a type name");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit my-type { t = 1 }")))
                .containsExactly("XINI1120@7..8 this `unit` is not written correctly; expected `:` or `{`");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("pub secret unit T { }")))
                .containsExactly("XINI1120@0..3 this `unit` is not written correctly; expected `unit` or `pub unit`");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("pub.unit T { }")))
                .containsExactly("XINI1120@0..3 this `unit` is not written correctly; expected `unit` or `pub unit`");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("open( unit T { }"))).containsExactly("XINI1305@6..10");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("unit T { t = ${1}, s = 2 }")))
                .containsExactly("XINI2016@13..15");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T { t = 1 # }\nx = 1\n")))
                .containsExactly("XINI1120@7..8 this `unit` is not written correctly; expected `}`");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T { t = 1 } }")))
                .containsExactly("XINI1120@17..18 this `unit` is not written correctly; expected the end of the line");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T { t = 1 } unit U { u = 1 }")))
                .containsExactly("XINI1120@17..33 this `unit` is not written correctly; expected the end of the line");
    }

    @Test
    @DisplayName("malformed bodies report fixed expected forms and retain later entries")
    void malformedBodies() {
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T { t2 = 1 }")))
                .containsExactly("XINI1120@9..11 this `unit` is not written correctly; "
                        + "expected a unit name of letters");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T { t = 1 s = 2 }")))
                .containsExactly("XINI1120@15..16 this `unit` is not written correctly; expected `,` or `}`");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T { t 1 }")))
                .containsExactly("XINI1120@11..12 this `unit` is not written correctly; expected `=`");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T { t = }")))
                .containsExactly("XINI1120@13..14 this `unit` is not written correctly; expected a factor");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T { t = 1 ]")))
                .containsExactly("XINI1120@15..16 this `unit` is not written correctly; expected `}`");
    }

    @Test
    @DisplayName("an unclosed unit body reports once at its opening brace")
    void unclosedBodyIsOneDiagnosticAtTheBrace() {
        final XiniParse shortBody = ParserSupport.parseXini("unit T {");
        final XiniParse longBody = ParserSupport.parseXini(
                "unit T { t = 1,\n s = 2t\n[a]\nk = 1\n");

        assertThat(ParserSupport.messages(shortBody))
                .containsExactly("XINI1120@7..8 this `unit` is not written correctly; expected `}`");
        assertThat(ParserSupport.messages(longBody))
                .containsExactly("XINI1120@7..8 this `unit` is not written correctly; expected `}`");
    }

    @Test
    @DisplayName("the declaration trailer admits blanks and one comment")
    void trailerAdmitsBlanksAndOneComment() {
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T { t = 1 } ; note"))).isEmpty();
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T { t = 1 }; note")))
                .containsExactly("XINI1120@16..22 this `unit` is not written correctly; expected the end of the line");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("unit T { t = 1 } x")))
                .containsExactly("XINI1120@17..18 this `unit` is not written correctly; expected the end of the line");
    }

    @Test
    @DisplayName("known modifiers are retained and unknown words before unit recover in one node")
    void wordsBeforeTheKeyword() {
        final XiniParse known = ParserSupport.parseXini("secret pub unit T { }");
        final XiniParse unknown = ParserSupport.parseXini("foo unit T { }");

        assertThat(known.diagnostics()).isEmpty();
        assertThat(root(known).unitDeclarations().getFirst().modifiers()).hasSize(1);
        assertThat(root(known).unitDeclarations().getFirst().isPublic()).isTrue();
        assertThat(ParserSupport.messages(unknown))
                .containsExactly("XINI1120@0..3 this `unit` is not written correctly; expected `unit` or `pub unit`");
    }

    @Test
    @DisplayName("unit declarations after a section point back to the first section")
    void placementBehindTheFirstSection() {
        final XiniParse parse = ParserSupport.parseXini(
                "[a] ; c\nk = 1\nunit T { t = 1 }\n[b]\npub unit U { u = 1 }\n");
        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1131@14..18", "XINI1131@35..43");
        assertThat(parse.diagnostics()).allSatisfy(diagnostic -> {
            assertThat(diagnostic.labels()).hasSize(2);
            assertThat(diagnostic.labels().get(1).span().start()).isZero();
            assertThat(diagnostic.labels().get(1).span().end()).isEqualTo(3);
        });
        assertThat(new FileView(parse.tree().root()).sections()).allSatisfy(
                section -> assertThat(section.unitDeclarations()).hasSize(1));
    }

    @Test
    @DisplayName("a malformed declaration leaves following entries and sections intact")
    void aBrokenDeclarationNeverDamagesTheNextLine() {
        final List<String> broken = List.of(
                "unit Ticks: long = 5", "unit T:", "unit T { t2 = 1 }", "unit T { t = 1 } x", "foo unit T { }");

        for (final String first : broken) {
            final XiniParse parse = ParserSupport.parseXini(first + "\nx = 1\n[s]\ny = 2\n");
            final FileView file = new FileView(parse.tree().root());
            assertThat(file.rootSection().entries()).as(first).singleElement().satisfies(entry ->
                    assertThat(entry.keyPath().segments().getFirst().text()).isEqualTo("x"));
            assertThat(file.sections().getFirst().entries()).as(first).singleElement().satisfies(entry ->
                    assertThat(entry.keyPath().segments().getFirst().text()).isEqualTo("y"));
            assertThat(parse.diagnostics()).as(first).allSatisfy(diagnostic ->
                    assertThat(diagnostic.anchorSpan().start()).isLessThanOrEqualTo(first.length()));
        }
    }

    @Test
    @DisplayName("a token limit inside a body does not add an unclosed-body diagnostic")
    void tokenLimitInsideABodyIsNotAnUnclosedBody() {
        final String input = "unit T { t = 1, s = 2 }\nx = 1\n";

        for (final int limit : List.of(4, 7, 9)) {
            assertLimitReportsOnlyLimit(input, limit);
        }
    }

    @Test
    @DisplayName("a token limit after public declaration keywords does not add a syntax diagnostic")
    void tokenLimitAfterPublicDeclarationKeywordsDoesNotAddSyntaxDiagnostic() {
        final String publicInput = "pub unit T: long { t = 1 }\nx = 1\n";
        final String modifiedInput = "secret pub unit T { }\n";

        assertLimitReportsOnlyLimit(publicInput, 1);
        assertLimitReportsOnlyLimit(publicInput, 2);
        assertLimitReportsOnlyLimit(modifiedInput, 3);
        assertLimitReportsOnlyLimit(modifiedInput, 4);
    }

    @Test
    @DisplayName("an unrecognised declaration head receives the declaration-body help")
    void helpForADeclarationWithoutBody() {
        final String help = "a unit declaration needs a body: `unit Ticks { t = 1 }`";
        final List<String> declarations = List.of(
                "unit Ticks", "pub unit Ticks", "pub  unit Ticks = 1", "secret pub unit T");
        final List<String> ordinaryItems = List.of("units Ticks", "fn x", "pub = 1", "pub x");

        for (final String input : declarations) {
            assertThat(ParserSupport.parseXini(input).diagnostics()).as(input)
                    .flatExtracting(diagnostic -> diagnostic.notes())
                    .extracting(note -> note.message().toPlainString())
                    .contains(help);
        }
        for (final String input : ordinaryItems) {
            assertThat(ParserSupport.parseXini(input).diagnostics()).as(input)
                    .flatExtracting(diagnostic -> diagnostic.notes())
                    .extracting(note -> note.message().toPlainString())
                    .doesNotContain(help);
        }
    }

    @Test
    @DisplayName("a lexer-flagged unit factor makes its entry and declaration malformed")
    void flaggedFactorMakesViewsNotWellFormed() {
        final XiniParse parse = ParserSupport.parseXini("unit T { t = \u0001 }");
        final UnitDeclarationView declaration = root(parse).unitDeclarations().getFirst();

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0011@13..14");
        assertThat(declaration.entries()).singleElement().satisfies(entry ->
                assertThat(entry.isWellFormed()).isFalse());
        assertThat(declaration.isWellFormed()).isFalse();
    }

    @Test
    @DisplayName("a declaration closes the header before a following directive")
    void declarationEndsTheHeader() {
        final XiniParse parse = ParserSupport.parseXini("#xini 1\nunit T { t = 1 }\n#include 'x'\n");

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0210@25..33");
        assertThat(parse.diagnostics().get(0).labels().get(1).span().start()).isEqualTo(8);
        assertThat(parse.diagnostics().get(0).labels().get(1).span().end()).isEqualTo(12);
    }

    @Test
    @DisplayName("INI profiles read declaration-shaped text as an ordinary entry")
    void iniProfilesReadAKey() {
        final String input = "unit Ticks: long { t = 1 }\n";

        for (final XiniProfile profile : List.of(XiniProfile.INI_1, XiniProfile.WINDOWS, XiniProfile.CONFIGPARSER)) {
            final SectionView section = root(ParserSupport.parse(profile, input));
            assertThat(section.entries()).as(profile.name()).hasSize(1);
            assertThat(section.unitDeclarations()).as(profile.name()).isEmpty();
        }
    }

    @Test
    @DisplayName("script item forms and unit-like values retain their owning grammar")
    void interplayWithScriptItems() {
        final List<String> scriptItems = List.of("unit fn x() = 1", "fn unit(a) = 1", "check unit = true");
        final List<String> declarations = List.of("unit check: int { }", "unit script { }");
        final List<String> values = List.of("k = unit T { t = 1 }", "k: unit T { }");

        for (final String input : scriptItems) {
            assertThat(root(ParserSupport.parseXini(input)).unitDeclarations()).as(input).isEmpty();
        }
        for (final String input : declarations) {
            assertThat(root(ParserSupport.parseXini(input)).unitDeclarations()).as(input).hasSize(1);
        }
        for (final String input : values) {
            assertThat(root(ParserSupport.parseXini(input)).unitDeclarations()).as(input).isEmpty();
        }
        assertThat(ParserSupport.codes(ParserSupport.parseXini("[a] unit T { }"))).contains("XINI0021@4..14");
    }

    @Test
    @DisplayName("body recovery reports the first malformed token and retains later entries")
    void bodyRecoveryReportsFirstMalformedTokenAndRetainsLaterEntries() {
        assertMalformedBody("unit T { = 1, s = 2 }",
                "XINI1120@9..10 this `unit` is not written correctly; expected a unit name");
        assertMalformedBody("unit T { , t = 1 }",
                "XINI1120@9..10 this `unit` is not written correctly; expected a unit name");
        assertMalformedBody("unit T { t = 1,, s = 2 }",
                "XINI1120@15..16 this `unit` is not written correctly; expected a unit name");
        assertMalformedBody("unit T { t = \"1\", s = 2 }",
                "XINI1120@13..16 this `unit` is not written correctly; expected a factor");
        assertMalformedBody("unit T { t = [x], s = 2 }",
                "XINI1120@13..14 this `unit` is not written correctly; expected a factor");
        assertMalformedBody("unit T { t = {x = 1}, s = 2 }",
                "XINI1120@13..14 this `unit` is not written correctly; expected a factor");
        assertMalformedBody("unit T { [x] }",
                "XINI1120@9..10 this `unit` is not written correctly; expected a unit name");

        assertThat(root(ParserSupport.parseXini("unit T { t = [x], s = 2 }")).unitDeclarations().getFirst().entries())
                .extracting(UnitEntryView::name).containsExactly("t", "s");
    }

    @Test
    @DisplayName("placement covers words before the keyword and ignores later section headers")
    void placementCoversDeclarationKeywords() {
        final XiniParse malformedPrefix = ParserSupport.parseXini("[a]\nfoo unit T { }\n");
        final XiniParse afterDeclaration = ParserSupport.parseXini("unit T { }\n[a]\n");

        assertThat(ParserSupport.codes(malformedPrefix)).contains("XINI1120@4..7", "XINI1131@8..12");
        assertThat(afterDeclaration.diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("placement diagnostics survive malformed modifier argument recovery")
    void placementDiagnosticsSurviveModifierArgumentRecovery() {
        final XiniParse open = ParserSupport.parseXini("[a]\nopen( unit T { t = 1 }\n");
        final XiniParse secret = ParserSupport.parseXini("[a]\nsecret( unit T { t = 1 }\n");

        assertThat(ParserSupport.codes(open)).contains("XINI1131@10..14");
        assertThat(ParserSupport.codes(secret)).contains("XINI1131@12..16");
    }

    @Test
    @DisplayName("an ordinary trailing lexer error does not hide an unclosed body")
    void trailingLexerErrorDoesNotHideUnclosedBody() {
        final XiniParse parse = ParserSupport.parseXini("unit T { ${ §");

        assertThat(ParserSupport.codes(parse)).contains("XINI1120@7..8");
    }

    @Test
    @DisplayName("modifier recovery retains a public declaration keyword")
    void modifierRecoveryRetainsPublicDeclarationKeyword() {
        final XiniParse rootParse = ParserSupport.parseXini("open(pub unit T { t = 1 }\n");
        final XiniParse sectionParse = ParserSupport.parseXini("[a]\nopen(pub unit T { t = 1 }\n");

        assertThat(root(rootParse).unitDeclarations().getFirst().isPublic()).isTrue();
        assertThat(ParserSupport.codes(sectionParse)).contains("XINI1131@9..17");
    }

    @Test
    @DisplayName("declaration parsing remains stable at minimum parser fuel and error threshold")
    void minimumFuelAndErrorThreshold() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxParserFuel(16).withMaxRepeatedErrors(2);
        final List<String> inputs = List.of(
                "unit Ticks: long = 5", "unit T:", "unit T: long long { }", "unit T { t2 = 1 }",
                "unit T { t = 1 s = 2 }", "unit T { t = }", "unit T { t = 1 ]");

        for (final String input : inputs) {
            final XiniParse expected = ParserSupport.parseXini(input);
            final XiniParse bounded = ParserSupport.parseXini(input, limits);
            assertThat(ParserSupport.dump(bounded)).as(input).isEqualTo(ParserSupport.dump(expected));
            assertThat(bounded.diagnostics()).as(input).isEqualTo(expected.diagnostics());
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("large closed and unclosed unit bodies scale without recursion")
    void scalesLinearly() {
        final String entries = " u = 1,\n".repeat(100_000);
        final XiniParse closed = ParserSupport.parseXini("unit T {\n" + entries + "}\n");
        final XiniParse unclosed = ParserSupport.parseXini("unit T {\n" + entries);
        final XiniParse misplaced = ParserSupport.parseXini("[s]\n" + "unit T { t = 1 }\n".repeat(50_000));
        final String nested = "[".repeat(200_000) + "]".repeat(200_000);
        final XiniParse nestedRecovery = ParserSupport.parseXini("unit T { " + nested + " }");

        assertThat(closed.diagnostics()).isEmpty();
        assertThat(root(closed).unitDeclarations().getFirst().entries()).hasSize(100_000);
        assertThat(ParserSupport.codes(unclosed)).containsExactly("XINI1120@7..8");
        assertThat(root(unclosed).unitDeclarations().getFirst().entries()).hasSize(100_000);
        assertThat(ParserSupport.codes(misplaced)).filteredOn(code -> code.startsWith("XINI1131@")).hasSize(50_000);
        assertThat(ParserSupport.codes(nestedRecovery)).filteredOn(code -> code.startsWith("XINI1120@")).hasSize(1);
    }

    @Test
    @Timeout(60)
    @DisplayName("the raw unit-body closer scan observes cancellation")
    void cancellationInsideABody() {
        final String input = "unit T {\n" + "t = 1,\n".repeat(10_000);
        final int scanPoll = measuredScanPoll(input, 2);
        final AtomicInteger polls = new AtomicInteger();

        assertThatThrownBy(() -> XiniLanguage.xini().parse(
                ParserSupport.unit(input), () -> polls.incrementAndGet() >= scanPoll))
                .isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(scanPoll);
    }

    @Test
    @Timeout(60)
    @DisplayName("nested group recovery observes a later cancellation poll")
    void cancellationInsideNestedGroupRecovery() {
        final String input = "unit T { " + "[".repeat(1_100) + "]".repeat(1_100) + " }";
        final int junkPoll = measuredJunkPoll(input, 2);
        final AtomicInteger polls = new AtomicInteger();

        assertThatThrownBy(() -> XiniLanguage.xini().parse(
                ParserSupport.unit(input), () -> polls.incrementAndGet() >= junkPoll))
                .isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(junkPoll);
    }

    @Test
    @DisplayName("declarations parse identically under every scripts request")
    void sameTreeInEveryScriptMode() {
        final String declaration = "unit T { t = 1, sec = 20t }\n";

        for (final String mode : List.of("deny", "text", "allow")) {
            final XiniParse parse = ParserSupport.parseXini("#scripts " + mode + "\n" + declaration);
            final UnitDeclarationView unit = root(parse).unitDeclarations().getFirst();
            assertThat(parse.diagnostics()).as(mode).isEmpty();
            assertThat(unit.name()).as(mode).isEqualTo("T");
            assertThat(unit.entries()).as(mode).extracting(UnitEntryView::factor).containsExactly("1", "20t");
        }
    }

    /**
     * Measures a requested cancellation poll made by the raw body-closer scan.
     *
     * @param input complete declaration source
     * @param requested one-based poll ordinal inside the closer scan
     * @return one-based global poll index observed at the requested closer-scan poll
     */
    private static int measuredScanPoll(@NotNull final String input, final int requested) {
        final AtomicInteger polls = new AtomicInteger();
        final AtomicInteger scanPolls = new AtomicInteger();
        final AtomicInteger requestedPoll = new AtomicInteger();
        final XiniParse measured = XiniLanguage.xini().parse(ParserSupport.unit(input), () -> {
            final int poll = polls.incrementAndGet();
            final boolean inScan = StackWalker.getInstance().walk(frames -> frames.anyMatch(frame ->
                    frame.getClassName().endsWith(".parse.LineContext")
                            && frame.getMethodName().equals("compositeCloser")));
            if (inScan && scanPolls.incrementAndGet() == requested) {
                requestedPoll.set(poll);
            }
            return false;
        });
        assertThat(measured.tree().text()).isEqualTo(input);
        assertThat(requestedPoll).hasPositiveValue();
        return requestedPoll.get();
    }

    /**
     * Measures a requested cancellation poll while nested-group recovery is active.
     *
     * @param input complete declaration source
     * @param requested one-based poll ordinal during nested-group recovery
     * @return one-based global poll index observed at the requested recovery poll
     */
    private static int measuredJunkPoll(@NotNull final String input, final int requested) {
        final AtomicInteger polls = new AtomicInteger();
        final AtomicInteger junkPolls = new AtomicInteger();
        final AtomicInteger requestedPoll = new AtomicInteger();
        final XiniParse measured = XiniLanguage.xini().parse(ParserSupport.unit(input), () -> {
            final int poll = polls.incrementAndGet();
            final boolean inJunk = StackWalker.getInstance().walk(frames -> frames.anyMatch(frame ->
                    frame.getClassName().endsWith(".parse.UnitRules") && frame.getMethodName().equals("junk")));
            if (inJunk && junkPolls.incrementAndGet() == requested) {
                requestedPoll.set(poll);
            }
            return false;
        });
        assertThat(measured.tree().text()).isEqualTo(input);
        assertThat(requestedPoll).hasPositiveValue();
        return requestedPoll.get();
    }

    /**
     * Checks that a token limit is the only diagnostic for one incomplete declaration prefix.
     *
     * @param input complete source text
     * @param limit maximum token count
     */
    private static void assertLimitReportsOnlyLimit(@NotNull final String input, final int limit) {
        final XiniParse parse = ParserSupport.parseXini(input, SyntaxLimits.defaults().withMaxTokens(limit));
        assertThat(parse.diagnostics()).as("token limit %s", limit)
                .extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI0040");
        assertThat(parse.diagnostics().get(0).notes()).as("token limit %s", limit)
                .extracting(note -> note.message().toPlainString())
                .containsExactly("framework code: AN0106",
                        "raise the limit with `SyntaxLimits.withMaxTokens(int)` or split the file");
    }

    /**
     * Checks the one body diagnostic and lossless tree required for one malformed declaration.
     *
     * @param input complete malformed declaration
     * @param expected literal diagnostic message and range
     */
    private static void assertMalformedBody(@NotNull final String input, @NotNull final String expected) {
        final XiniParse parse = ParserSupport.parseXini(input);
        assertThat(ParserSupport.messages(parse)).containsExactly(expected);
        assertThat(parse.tree().text()).isEqualTo(input);
    }

    /**
     * Returns the root section of a parse through the public typed view.
     *
     * @param parse completed parse
     * @return root section view
     */
    @NotNull
    private static SectionView root(@NotNull final XiniParse parse) {
        return new FileView(parse.tree().root()).rootSection();
    }
}
