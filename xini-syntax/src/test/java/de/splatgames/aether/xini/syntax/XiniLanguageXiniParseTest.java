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
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.xini.syntax.internal.MarkerScan;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.value.ComputedValueView;
import de.splatgames.aether.xini.syntax.view.directive.DefineDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.DirectiveView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.HeaderView;
import de.splatgames.aether.xini.syntax.view.directive.IncludeDirectiveView;
import de.splatgames.aether.xini.syntax.view.value.ListValueView;
import de.splatgames.aether.xini.syntax.view.value.MapValueView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBlockView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies XINI-level entry, path, type and composite parsing scenarios.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniLanguageXiniParseTest {

    @Test
    @DisplayName("the header retains leading directives and body directives stay in their section")
    void headerAndBodyRetainDirectiveNodes() {
        final XiniParse parse = ParserSupport.parseXini("""
                #xini 1
                #module app.base
                #include 'base.xini' as base
                #scripts allow
                #define A 1
                #undef B
                #error "bad"
                #warning 'warn'
                #region label
                #endregion
                [server]
                port = 8080
                #include 'late.xini'
                """);
        final FileView file = new FileView(parse.tree().root());
        final HeaderView header = file.header();
        final SectionView section = file.sections().getFirst();

        assertThat(header).isNotNull();
        assertThat(header.directives()).hasSize(10);
        assertThat(header.directives().get(2)).isInstanceOfSatisfying(IncludeDirectiveView.class, include -> {
            assertThat(include.path().text()).isEqualTo("'base.xini'");
            assertThat(include.trailing()).extracting(token -> token.text()).containsExactly("as", "base");
        });
        assertThat(header.directives().get(4)).isInstanceOfSatisfying(DefineDirectiveView.class, define -> {
            assertThat(define.name().text()).isEqualTo("A");
            assertThat(define.body()).extracting(token -> token.text()).containsExactly("1");
        });
        assertThat(section.entries()).hasSize(1);
        assertThat(section.directives()).hasSize(1);
        assertThat(parse.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI0210");
    }

    @Test
    @DisplayName("malformed repeated reserved and conditional directives keep one diagnostic per line")
    void malformedDirectiveLinesKeepOneDiagnostic() {
        final XiniParse parse = ParserSupport.parseXini("""
                #module a
                #module b
                #include base.xini
                #scripts maybe
                #pragma once
                #if DEBUG
                x = 1
                #endif
                """);

        assertThat(parse.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI0212", "XINI0220", "XINI0240", "XINI0242");
        assertThat(parse.tree().text()).isEqualTo("""
                #module a
                #module b
                #include base.xini
                #scripts maybe
                #pragma once
                #if DEBUG
                x = 1
                #endif
                """);
    }

    @Test
    @DisplayName("marker placement follows the first line byte order mark and shebang positions")
    void markerPositionIsSyntactic() {
        assertThat(ParserSupport.parseXini("#xini 1\nx = 1\n").diagnostics()).isEmpty();
        assertThat(ParserSupport.parseXini("﻿#xini 1\nx = 1\n").diagnostics()).isEmpty();
        assertThat(ParserSupport.parseXini("#!/usr/bin/env xini\n#xini 1\nx = 1\n").diagnostics()).isEmpty();
        assertThat(ParserSupport.parseXini(" #xini 1\nx = 1\n").diagnostics())
                .extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI0003");
    }

    @Test
    @DisplayName("marker placement covers byte order marks shebangs repeats and malformed marker arguments")
    void markerPlacementCoversSyntacticPositions() {
        final List<String> validPositions = List.of(
                "﻿#xini 1\n", "#!/usr/bin/env xini\n#xini 1\n", "#!x\r#xini 1\n");
        final List<String> silentMarkerArguments = List.of("#xini one\n", "#xini\n", "#xini 1 ; x\n");

        for (final String input : validPositions) {
            assertThat(MarkerScan.position(input, true)).isEqualTo(input.indexOf("#xini"));
            assertThat(ParserSupport.parseXini(input).diagnostics()).isEmpty();
        }
        for (final String input : silentMarkerArguments) {
            assertThat(ParserSupport.parseXini(input).diagnostics()).isEmpty();
        }
        final DirectiveView trailingComment = new FileView(ParserSupport.parseXini("#xini 1 ; x\n").tree().root())
                .header().directives().getFirst();
        assertThat(trailingComment.isWellFormed()).isTrue();
        assertThat(MarkerScan.position("#!x", true)).isEqualTo(-1);
        assertThat(ParserSupport.codes(ParserSupport.parseXini("; note\n#xini 1\n")))
                .containsExactly("XINI0003@7..12");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#xini 1\n#xini 1\n")))
                .containsExactly("XINI0003@8..13");
        assertThat(ParserSupport.codes(ParserSupport.parseXini(" #xini 1\n")))
                .containsExactly("XINI0003@1..6");
    }

    @Test
    @DisplayName("placement and repetition diagnostics keep their secondary locations")
    void misplacedAndRepeatedDirectivesKeepSecondaryLocations() {
        final XiniParse misplaced = ParserSupport.parseXini("[a]\n#include 'late.xini'\n");
        final XiniParse repeated = ParserSupport.parseXini("#module a\n#module b\n");

        assertAll(
                () -> assertThat(ParserSupport.messages(misplaced)).containsExactly(
                        "XINI0210@4..12 `#include` must stand in the header, before the first section or key"),
                () -> assertThat(misplaced.diagnostics().all().getFirst().labels().get(1).span().start()).isZero(),
                () -> assertThat(misplaced.diagnostics().all().getFirst().labels().get(1).message().toPlainString())
                        .isEqualTo("the header ends here"),
                () -> assertThat(ParserSupport.messages(repeated)).containsExactly(
                        "XINI0212@10..17 `#module` is given twice in this file"),
                () -> assertThat(repeated.diagnostics().all().getFirst().labels().get(1).span().start()).isZero(),
                () -> assertThat(repeated.diagnostics().all().getFirst().labels().get(1).message().toPlainString())
                        .isEqualTo("first given here"),
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini("#module a\nx = 1\n#module b\n")))
                        .containsExactly("XINI0210@16..23"),
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini(
                        "#scripts deny\n#scripts text\n#scripts allow\n")))
                        .containsExactly("XINI0212@14..22", "XINI0212@28..36"),
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini("[a]\n#include base\n")))
                        .containsExactly("XINI0210@4..12"));
    }

    @Test
    @DisplayName("malformed directive reasons spans and recovery help are stable")
    void malformedDirectiveDiagnosticsAreDetailed() {
        assertAll(
                () -> assertThat(ParserSupport.messages(ParserSupport.parseXini("#include base.xini\n")))
                        .containsExactly("XINI0220@9..18 `#include` is not written correctly: expected a quoted path"),
                () -> assertThat(ParserSupport.messages(ParserSupport.parseXini("#define\n")))
                        .containsExactly("XINI0220@0..7 `#define` is not written correctly: expected a symbol name"),
                () -> assertThat(ParserSupport.messages(ParserSupport.parseXini("#error handling\n")))
                        .containsExactly("XINI0220@7..15 `#error` is not written correctly: expected a quoted message"),
                () -> assertThat(ParserSupport.messages(ParserSupport.parseXini("#module a 'b'\n")))
                        .containsExactly("XINI0220@10..13 `#module` is not written correctly: "
                                + "unexpected text after the module name"),
                () -> assertThat(ParserSupport.messages(ParserSupport.parseXini("#scripts allow now\n")))
                        .containsExactly("XINI0220@15..18 `#scripts` is not written correctly: "
                                + "unexpected text after the script mode"),
                () -> assertThat(ParserSupport.messages(ParserSupport.parseXini("#undef A 'b'\n")))
                        .containsExactly("XINI0220@9..12 `#undef` is not written correctly: "
                                + "unexpected text after the symbol name"),
                () -> assertThat(ParserSupport.messages(ParserSupport.parseXini("#error \"a\" b\n")))
                        .containsExactly("XINI0220@11..12 `#error` is not written correctly: unexpected text after the "
                                + "message"),
                () -> assertThat(render(ParserSupport.parseXini("#include base.xini\n"))).contains(
                        "help: to keep this line as a comment, write `# ...` or `; ...`"));
    }

    @Test
    @DisplayName("reserved directives keep their literal help texts")
    void reservedDirectiveHelpTextsAreStable() {
        assertAll(
                () -> assertThat(render(ParserSupport.parseXini("#elifdef X\n")))
                        .contains("write `#elif defined(NAME)`"),
                () -> assertThat(render(ParserSupport.parseXini("#elifndef X\n")))
                        .contains("write `#elif !defined(NAME)`"),
                () -> assertThat(render(ParserSupport.parseXini("#open\n"))).contains(
                        "there is no file-level grant in language version 1; put `open` before a section header"),
                () -> assertThat(render(ParserSupport.parseXini("#pragma\n"))).contains(
                        "every file is loaded once per load graph; no guard is needed"),
                () -> assertThat(render(ParserSupport.parseXini("#once\n"))).contains(
                        "every file is loaded once per load graph; no guard is needed"),
                () -> assertThat(render(ParserSupport.parseXini("#require\n")))
                        .contains("reserved for a later language version"),
                () -> assertThat(render(ParserSupport.parseXini("#schema\n")))
                        .contains("reserved for a later language version"),
                () -> assertThat(render(ParserSupport.parseXini("#strict\n")))
                        .contains("reserved for a later language version"));
    }

    @Test
    @DisplayName("conditional directives build a group branch condition and expression")
    void conditionalDirectivesBuildStructure() {
        final XiniParse parse = ParserSupport.parseXini("#if DEBUG\n");
        final String dump = SyntaxDump.indented(parse.tree().root());

        assertThat(dump).isEqualTo("""
                FILE@0..10
                  HEADER@0..10
                    CONDITIONAL_GROUP@0..10
                      IF_BRANCH@0..10
                        IF_DIRECTIVE@0..10
                          KW_IF@0..3 "#if"
                          WHITESPACE@3..4 " "
                          CONDITION@4..10
                            SYMBOL_REF@4..10
                              IDENT@4..9 "DEBUG"
                              NEWLINE@9..10 "\\n"
                  EOF@10..10 ""
                """);
    }

    @Test
    @DisplayName("one malformed directive never damages the following entry")
    void malformedDirectivesRecoverBeforeTheNextEntry() {
        for (final String malformed : List.of("#include base", "#scripts", "#define", "#error handling", "#pragma")) {
            final XiniParse parse = ParserSupport.parseXini(malformed + "\nk = 1\n");
            final EntryView entry = new FileView(parse.tree().root()).rootSection().entries().getFirst();

            assertThat(entry.keyPath().segments()).extracting(token -> token.text()).containsExactly("k");
            assertThat(entry.value()).isNotNull();
            assertThat(parse.tree().text()).isEqualTo(malformed + "\nk = 1\n");
        }
    }

    @Test
    @DisplayName("directive argument forms retain their parser contracts")
    void directiveArgumentFormsRetainTheirParserContracts() {
        assertAll(
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini("#scripts\n")))
                        .containsExactly("XINI0220@0..8"),
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini("#scripts \"allow\"\n")))
                        .containsExactly("XINI0220@9..16"),
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini("#scripts Allow\n")))
                        .containsExactly("XINI0240@9..14"),
                () -> assertThat(ParserSupport.messages(ParserSupport.parseXini("#scripts maybe\n"))).containsExactly(
                        "XINI0240@9..14 unknown script mode `maybe`; expected `deny`, `text` or `allow`"),
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini("#include ? 'x'\n")))
                        .containsExactly("XINI0220@9..10"),
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini("#include <a.xini>\n")))
                        .containsExactly("XINI0220@9..17"),
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini("#undef\n")))
                        .containsExactly("XINI0220@0..6"),
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini("#undef A B\n")))
                        .containsExactly("XINI0220@9..10"),
                () -> assertThat(ParserSupport.parseXini("#define the port\n").diagnostics()).isEmpty(),
                () -> assertThat(ParserSupport.parseXini("#define NAME(a) x\n").diagnostics()).isEmpty(),
                () -> assertThat(ParserSupport.parseXini("#define \"x\"\n").diagnostics()).isEmpty(),
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini("#include 'a\n")))
                        .containsExactly("XINI1007@9..10"));
    }

    @Test
    @DisplayName("directive placement distinguishes header-only and body directives")
    void directivePlacementDistinguishesHeaderOnlyAndBodyDirectives() {
        final XiniParse headerOnly = ParserSupport.parseXini(
                "[s]\n#scripts deny\n#define A\n#undef A\n#include? 'a'\n");
        final XiniParse bodyAllowed = ParserSupport.parseXini(
                "x = 1\n#error \"x\"\n#warning \"x\"\n#region r\n#endregion\n");

        assertAll(
                () -> assertThat(ParserSupport.codes(headerOnly)).containsExactly(
                        "XINI0210@4..12", "XINI0210@18..25", "XINI0210@28..34", "XINI0210@37..46"),
                () -> assertThat(bodyAllowed.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("reserved and missing directive errors retain their literal tree shapes")
    void directiveErrorTreeShapesAreStable() {
        assertAll(
                () -> assertThat(SyntaxDump.indented(ParserSupport.parseXini("#once\n").tree().root())).isEqualTo("""
                        FILE@0..6
                          HEADER@0..6
                            RESERVED_DIRECTIVE@0..6
                              KW_ONCE@0..5 "#once"
                              NEWLINE@5..6 "\\n"
                              ERROR@6..6
                          EOF@6..6 ""
                        """),
                () -> assertThat(SyntaxDump.indented(ParserSupport.parseXini("#pragma once\n").tree().root()))
                        .isEqualTo("""
                                FILE@0..13
                                  HEADER@0..13
                                    RESERVED_DIRECTIVE@0..13
                                      KW_PRAGMA@0..7 "#pragma"
                                      WHITESPACE@7..8 " "
                                      ERROR@8..13
                                        DIRECTIVE_ARGUMENT@8..12 "once"
                                        NEWLINE@12..13 "\\n"
                                  EOF@13..13 ""
                                """));
    }

    @Test
    @DisplayName("the lifecycle directive names are reserved for a later version and never silent comments")
    void lifecycleDirectiveNamesAreReserved() {
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#feature x\n"))).containsExactly("XINI0220@9..10");
        for (final String name : List.of("preview", "unsafe")) {
            final String help = name.equals("preview")
                    ? "help: write `#feature preview <name> for <release line>`"
                    : "help: remove the line; this XINI version does not support it";
            final XiniParse parse = ParserSupport.parseXini("#" + name + " x\n");
            final String rendered = render(parse);
            assertAll(name,
                    () -> assertThat(ParserSupport.codes(parse)).containsExactly("XINI0221@0.." + (name.length() + 1)),
                    () -> assertThat(rendered).contains("the directive #" + name
                            + " is reserved for a later XINI version"),
                    () -> assertThat(rendered).contains(help),
                    () -> assertThat(SyntaxDump.indented(parse.tree().root())).contains("RESERVED_DIRECTIVE"));
            assertThat(ParserSupport.codes(ParserSupport.parseXini("#xini 1\n[a]\nk = 1\n#" + name + "\n")))
                    .as(name + " in the body").containsExactly("XINI0221@18.." + (19 + name.length()));
        }
        assertAll(
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini("# feature x\n; unsafe\n"))).isEmpty(),
                () -> assertThat(ParserSupport.codes(ParserSupport.parseXini("#feature: x\n#unsafe = 1\n")))
                        .isEmpty());
    }

    @Test
    @DisplayName("late directive reports do not exhaust the bounded parser error budget")
    void lateReportsNeverExhaustTheBound() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxParserFuel(16).withMaxRepeatedErrors(2);

        assertAll(
                () -> assertThat(ParserSupport.strictXini(limits).parse("#module\n@x\n")).isNotNull(),
                () -> assertThat(ParserSupport.strictXini(limits).parse("#module\n#pragma\n")).isNotNull());
    }

    @Test
    @Timeout(60)
    @DisplayName("many misplaced directives retain one placement diagnostic per line")
    void manyMisplacedDirectivesParseLinearly() {
        final String input = "[s]\n" + "#include 'a'\n".repeat(100_000);
        final XiniParse parse = ParserSupport.parseXini(input);

        assertThat(parse.diagnostics()).hasSize(100_000);
        assertThat(parse.tree().text()).isEqualTo(input);
    }

    @Test
    @DisplayName("header boundaries retain only leading directives and reject shallow lexer mode stacks")
    void headerBoundaryAndLimitsAreExplicit() {
        final XiniParse comments = ParserSupport.parseXini("; c\n");
        final XiniParse headerOnly = ParserSupport.parseXini("#define A\n");
        final XiniParse boundary = ParserSupport.parseXini("; c\n#define A\n\n; d\nx = 1\n");
        final XiniParse depthOne = ParserSupport.parseXini("#define X #if\n",
                SyntaxLimits.defaults().withMaxModeDepth(1));

        assertAll(
                () -> assertThat(new FileView(comments.tree().root()).header()).isNull(),
                () -> assertThat(new FileView(headerOnly.tree().root()).header()).isNotNull(),
                () -> assertThat(SyntaxDump.indented(boundary.tree().root())).doesNotContain("HEADER@0..25"),
                () -> assertThat(depthOne.tree().text()).isEqualTo("#define X #if\n"),
                () -> assertThat(ParserSupport.codes(depthOne)).contains("XINI0040@0..7"),
                () -> assertThat(depthOne.diagnostics().get(0).notes())
                        .extracting(note -> note.message().toPlainString())
                        .containsExactly("framework code: AN0107",
                                "raise the limit with `SyntaxLimits.withMaxModeDepth(int)` or split the file"));
    }

    @Test
    @DisplayName("entries retain modifiers, paths, types and values")
    void entriesKeepModifiersPathTypeAndValue() {
        final XiniParse parse = ParserSupport.parseXini(
                "secret read-only token: Map<string, List<u16>> = { cpu = 2, io = [1, 2] }\n");
        final EntryView entry = new FileView(parse.tree().root()).rootSection().entries().getFirst();

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(entry.modifiers()).extracting(modifier -> modifier.name())
                .containsExactly("secret", "read-only");
        assertThat(entry.keyPath().segments()).extracting(token -> token.text()).containsExactly("token");
        assertThat(entry.type().type().name()).isEqualTo("Map");
        assertThat(entry.type().type().arguments()).extracting(type -> type.name())
                .containsExactly("string", "List");
        assertThat(entry.value()).isInstanceOf(MapValueView.class);
    }

    @Test
    @DisplayName("section modifiers and hierarchical paths remain nested in the header")
    void sectionsKeepModifiersAndPaths() {
        final XiniParse parse = ParserSupport.parseXini("secret [server.\"http.api\"]\nport = 8080\n");
        final SectionView section = new FileView(parse.tree().root()).sections().getFirst();

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(section.modifiers()).extracting(modifier -> modifier.name()).containsExactly("secret");
        assertThat(section.path().segments()).extracting(token -> token.text())
                .containsExactly("server", "\"http.api\"");
        assertThat(section.entries()).hasSize(1);
    }

    @Test
    @DisplayName("malformed modifiers, paths, types and reserved forms use their assigned codes")
    void malformedFormsUseAssignedCodes() {
        final XiniParse parse = ParserSupport.parseXini("""
                raed-only x = 1
                secret secret y = 2
                deprecated z = 3
                a..b = 1
                [.sub]
                [[servers]]
                p: int[] = 1
                """);

        assertThat(ParserSupport.codes(parse)).containsExactly(
                "XINI1300@0..9", "XINI1301@23..29", "XINI1305@36..46", "XINI1200@54..55",
                "XINI1210@63..64", "XINI1211@69..71", "XINI1101@87..89");
    }

    @Test
    @DisplayName("lists and maps recover once and retain every source token")
    void malformedCompositesReportOnce() {
        final XiniParse wrongCloser = ParserSupport.parseXini("l = [1}\n");
        final XiniParse open = ParserSupport.parseXini("l = [\nk = 1\n");
        final EntryView entry = new FileView(wrongCloser.tree().root()).rootSection().entries().getFirst();

        assertThat(ParserSupport.codes(wrongCloser)).containsExactly("XINI1010@6..7");
        assertThat(entry.value()).isInstanceOf(ListValueView.class);
        assertThat(((ListValueView) entry.value()).isClosed()).isFalse();
        assertThat(ParserSupport.codes(open)).containsExactly("XINI1010@4..5");
        assertThat(open.tree().root().text()).isEqualTo("l = [\nk = 1\n");
    }

    @Test
    @DisplayName("well-formed list and map views expose children and closing delimiters")
    void listsAndMapsExposeChildren() {
        final XiniParse parse = ParserSupport.parseXini("l = [1, \"two\", { three = 3 }]\n");
        final ListValueView list = (ListValueView) new FileView(parse.tree().root())
                .rootSection().entries().getFirst().value();
        final MapValueView map = (MapValueView) list.elements().get(2);

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(list.elements()).hasSize(3);
        assertThat(list.isClosed()).isTrue();
        assertThat(map.entries()).hasSize(1);
        assertThat(map.isClosed()).isTrue();
    }

    @Test
    @DisplayName("a malformed line never damages the following entry")
    void oneBadLineNeverDamagesTheNext() {
        final List<String> cases = List.of("@x", "port", "p: List<int", "l = [1}");
        for (final String malformed : cases) {
            final XiniParse parse = ParserSupport.parseXini(malformed + "\nk = 1\n");
            final List<EntryView> entries = new FileView(parse.tree().root()).rootSection().entries();
            final EntryView following = entries.getLast();

            assertThat(following.keyPath().segments()).extracting(token -> token.text()).containsExactly("k");
            assertThat(following.hasDelimiter()).isTrue();
            assertThat(following.value()).isNotNull();
            assertThat(parse.diagnostics()).allSatisfy(diagnostic ->
                    assertThat(diagnostic.anchorSpan().start()).isLessThanOrEqualTo(malformed.length()));
        }
    }

    @Test
    @DisplayName("modifier spellings remain ordinary keys when no key follows")
    void modifierWordsAreContextual() {
        final XiniParse parse = ParserSupport.parseXini("""
                volatile = 1
                final: bool = true
                secret
                open = 1
                deprecated: int = 1
                volatile volatile = 1
                secret secret secret = 1
                """);
        final List<EntryView> entries = new FileView(parse.tree().root()).rootSection().entries();

        assertThat(entries).extracting(entry -> entry.keyPath().segments().getFirst().text())
                .containsExactly("volatile", "final", "secret", "open", "deprecated", "volatile", "secret");
        assertThat(entries.get(5).modifiers()).extracting(modifier -> modifier.name()).containsExactly("volatile");
        assertThat(entries.get(6).modifiers()).extracting(modifier -> modifier.name())
                .containsExactly("secret", "secret");
        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0023@32..38", "XINI1301@97..103");
    }

    @Test
    @DisplayName("modifier argument recovery reports one local error per malformed modifier")
    void modifierArgumentRecoveryIsLocal() {
        assertThat(ParserSupport.messages(ParserSupport.parseXini("open() y = 1\n"))).containsExactly(
                "XINI1305@5..6 `open` needs a module name or a quoted file name");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("secret(\"a\") y = 1\n"))).containsExactly(
                "XINI1305@6..7 `secret` needs no argument");
        assertThat(ParserSupport.messages(ParserSupport.parseXini("deprecated(x) y = 1\n"))).containsExactly(
                "XINI1305@11..12 `deprecated` needs one quoted message");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("deprecated(\"a\", \"b\") y = 1\n")))
                .containsExactly("XINI1305@14..15");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("open(a b) y = 1\n")))
                .containsExactly("XINI1305@7..8");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("open(a,) y = 1\n")))
                .containsExactly("XINI1305@7..8");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("open(a")))
                .containsExactly("XINI1305@6..6");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("foo(1) x = 1\n")))
                .containsExactly("XINI1300@0..3");
    }

    @Test
    @DisplayName("reserved and malformed path forms have stable source spans")
    void pathAndReservedFormsHaveStableSpans() {
        final XiniParse parse = ParserSupport.parseXini("""
                "" = 1
                '' = 1
                [.sub]
                [[a]]
                [a] {
                [remote "origin"]
                @secret
                hosts += "c"
                """);

        assertThat(ParserSupport.codes(parse)).containsExactly(
                "XINI1200@0..2", "XINI1200@7..9", "XINI1210@15..16", "XINI1211@21..23",
                "XINI1212@31..32", "XINI1213@41..49", "XINI0050@51..52", "XINI0051@65..67");
    }

    @Test
    @DisplayName("type annotations parse qualifiers, generics and recovered forms")
    void typeAnnotationsRecoverLocally() {
        final XiniParse parse = ParserSupport.parseXini("""
                a: app.base::Ticks = 1
                b: Map<string, List<u16>>? = {}
                c: int[] = 1
                d:
                e: List<int = 1
                """);
        final List<EntryView> entries = new FileView(parse.tree().root()).rootSection().entries();

        assertThat(entries.get(0).type().type().qualifier()).extracting(token -> token.text())
                .containsExactly("app", "base");
        assertThat(entries.get(1).type().type().arguments()).hasSize(2);
        assertThat(entries.get(1).type().type().optionalMarks()).isEqualTo(1);
        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1101@61..63", "XINI1101@70..70", "XINI1101@83..84");
    }

    @Test
    @DisplayName("string trailers are comments only after separating whitespace")
    void stringValuesAndTrailingText() {
        final XiniParse parse = ParserSupport.parseXini("t = \"a\"; note\nu = \"b\" ; note\nv = $\"a\"\n");

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0026@7..13", "XINI1006@33..35");
        assertThat(new FileView(parse.tree().root()).rootSection().entries().get(2).value()).isNull();
    }

    @Test
    @DisplayName("diagnostics never carry text from value positions")
    void noDiagnosticQuotesAValue() {
        final String marker = "QZXCVBNMASDF";
        final XiniParse positive = ParserSupport.parseXini(marker + "\n");
        final XiniParse parse = ParserSupport.parseXini("""
                a = QZXCVBNMASDF extra
                b = [QZXCVBNMASDF QZXCVBNMASDF]
                c = { name = QZXCVBNMASDF other }
                d: QZXCVBNMASDF[] = 1
                'token = QZXCVBNMASDF
                """);

        assertThat(ParserSupport.messages(positive)).containsExactly(
                "XINI0023@0..12 `=` or `:` is missing after `QZXCVBNMASDF`");
        for (final String message : ParserSupport.messages(parse)) {
            for (int index = 0; index <= marker.length() - 4; index++) {
                assertThat(message).doesNotContain(marker.substring(index, index + 4));
            }
        }
    }

    @Test
    @DisplayName("nesting and lexer limits preserve all source text")
    void limitsRemainLossless() {
        final String nested = "x = " + "[".repeat(129) + "1" + "]".repeat(129) + "\nk = 1\n";
        final XiniParse nesting = ParserSupport.parseXini(nested);
        final XiniParse shallowModes = ParserSupport.parseXini("l = [1, 2]\n[s]\n",
                SyntaxLimits.defaults().withMaxModeDepth(2));
        final XiniParse fewTokens = ParserSupport.parseXini("secret port: int = [1, 2]\n",
                SyntaxLimits.defaults().withMaxTokens(7));

        assertThat(nesting.tree().text()).isEqualTo(nested);
        assertThat(ParserSupport.codes(nesting)).anyMatch(code -> code.startsWith("XINI0040@"));
        assertThat(nesting.diagnostics().all()).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI0040"))
                .allSatisfy(diagnostic -> assertThat(diagnostic.notes())
                        .extracting(note -> note.message().toPlainString())
                        .containsExactly("framework code: AN0202",
                                "raise the limit with `SyntaxLimits.withMaxNesting(int)` or split the file"));
        assertThat(SyntaxDump.indented(nesting.tree().root())).contains("KEY_TEXT@264..265 \"k\"");
        assertThat(shallowModes.tree().text()).isEqualTo("l = [1, 2]\n[s]\n");
        assertThat(ParserSupport.codes(shallowModes)).containsExactly("XINI0040@4..5", "XINI1010@4..5");
        assertThat(shallowModes.diagnostics().get(0).notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("framework code: AN0107",
                        "raise the limit with `SyntaxLimits.withMaxModeDepth(int)` or split the file");
        assertThat(fewTokens.tree().text()).isEqualTo("secret port: int = [1, 2]\n");
        assertThat(ParserSupport.codes(fewTokens)).containsExactly("XINI0040@17..26");
        assertThat(fewTokens.diagnostics().get(0).notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("framework code: AN0106",
                        "raise the limit with `SyntaxLimits.withMaxTokens(int)` or split the file");
    }

    @Test
    @Timeout(60)
    @DisplayName("one long line of unknown modifiers reports only the first unknown word")
    void oneUnknownModifierPerLine() {
        final String input = "word ".repeat(149_999) + "key\n";
        final XiniParse parse = ParserSupport.parseXini(input);

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1300@0..4", "XINI0023@749995..749998");
        assertThat(parse.tree().text()).isEqualTo(input);
    }

    @Test
    @Timeout(60)
    @DisplayName("large typed entry files remain lossless")
    void largeTypedEntryFilesRemainLossless() {
        final String input = "secret read-only key: List<int> = [1, 2, 3] ; c\n".repeat(30_000);
        final XiniParse parse = ParserSupport.parseXini(input);

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(parse.tree().text()).isEqualTo(input);
        assertThat(new FileView(parse.tree().root()).rootSection().entries()).hasSize(30_000);
    }

    @Test
    @Timeout(60)
    @DisplayName("large composite values remain lossless")
    void largeCompositeValuesRemainLossless() {
        final String input = "values = [" + "1,".repeat(199_999) + "1]\n";
        final XiniParse parse = ParserSupport.parseXini(input);

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(parse.tree().text()).isEqualTo(input);
        assertThat(((ListValueView) new FileView(parse.tree().root()).rootSection()
                .entries().getFirst().value()).elements()).hasSize(200_000);
    }

    @Test
    @Timeout(60)
    @DisplayName("a long unclosed composite reports once and owns the remaining lines")
    void longUnclosedCompositeReportsOnce() {
        final String input = "values = [\n" + "key = value\n".repeat(150_000);
        final XiniParse parse = ParserSupport.parseXini(input);

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1010@9..10");
        assertThat(parse.tree().text()).isEqualTo(input);
        assertThat(new FileView(parse.tree().root()).rootSection().entries()).hasSize(150_001);
    }

    @Test
    @Timeout(60)
    @DisplayName("a long unclosed composite scan observes cancellation")
    void cancellationInterruptsCompositeScan() {
        final String input = "x = [\n" + "value\n".repeat(10_000);
        final int scanPoll = measuredScanPoll(input, "ValueRules", "composite");
        final AtomicInteger polls = new AtomicInteger();

        assertThatThrownBy(() -> XiniLanguage.xini().parse(ParserSupport.unit(input),
                () -> polls.incrementAndGet() >= scanPoll)).isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(scanPoll);
    }

    @Test
    @Timeout(60)
    @DisplayName("section detection scans long candidate lines with cancellation")
    void cancellationInterruptsSectionDetection() {
        final String input = "word ".repeat(1_024) + "key\n";
        final int scanPoll = measuredScanPoll(input, "LineContext", "sectionLine");
        final AtomicInteger polls = new AtomicInteger();

        assertThatThrownBy(() -> XiniLanguage.xini().parse(ParserSupport.unit(input),
                () -> polls.incrementAndGet() >= scanPoll)).isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(scanPoll);
    }

    @Test
    @DisplayName("headers recover malformed path forms without consuming following entries")
    void malformedHeadersRecoverLocally() {
        final XiniParse separators = ParserSupport.parseXini("[a] x {\nk = 1\n");
        final XiniParse qualified = ParserSupport.parseXini("[remote \"origin\".x]\nk = 1\n");
        final XiniParse joined = ParserSupport.parseXini("[\"a\" \"b\"]\nk = 1\n");

        assertThat(ParserSupport.codes(separators)).containsExactly("XINI0021@4..7");
        assertThat(ParserSupport.codes(qualified)).containsExactly("XINI0031@8..16");
        assertThat(ParserSupport.codes(joined)).containsExactly("XINI0031@5..8");
        assertThat(new FileView(separators.tree().root()).sections().getFirst().entries()).hasSize(1);
        assertThat(new FileView(qualified.tree().root()).sections().getFirst().entries()).hasSize(1);
        assertThat(new FileView(joined.tree().root()).sections().getFirst().entries()).hasSize(1);
    }

    @Test
    @DisplayName("the nesting limit permits exactly 128 collection openers")
    void nestingLimitAllowsOneHundredTwentyEightCollections() {
        final String input = "l = " + "[".repeat(128) + "1" + "]".repeat(128) + "\n";
        final XiniParse parse = ParserSupport.parseXini(input);

        assertThat(ParserSupport.codes(parse)).noneMatch(code -> code.startsWith("XINI0040@"));
        assertThat(parse.tree().text()).isEqualTo(input);
    }

    @Test
    @DisplayName("XINI parsing keeps line endings and later byte order marks lossless")
    void xiniTextBoundariesRemainLossless() {
        final String input = "a = 1\r\nb: int = 2\rc = [\r\n1]\r\n﻿d = 3";
        final XiniParse parse = ParserSupport.parseXini(input);

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0029@29..30");
        assertThat(parse.tree().text()).isEqualTo(input);
    }

    @Test
    @DisplayName("XINI level does not report marker comments as misplaced markers")
    void xiniLevelDoesNotRunTheMarkerCommentPass() {
        final XiniParse parse = ParserSupport.parseXini("#xini 1\na = 1\n");

        assertThat(ParserSupport.codes(parse)).doesNotContain("XINI0004@0..7");
    }

    @Test
    @DisplayName("unterminated quoted keys do not create parser diagnostics or reveal value text")
    void unterminatedQuotedKeysDoNotReportMissingDelimiters() {
        final XiniParse parse = ParserSupport.parseXini("secret \"db pass = marker-value\n");

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1000@7..8");
        assertThat(ParserSupport.messages(parse)).noneMatch(message -> message.contains("marker-value"));
    }

    @Test
    @DisplayName("collections and text blocks are not accepted as map keys")
    void invalidMapKeyFormsReportAnExpectedKey() {
        final XiniParse list = ParserSupport.parseXini("m = { [1] }\n");
        final XiniParse textBlock = ParserSupport.parseXini("m = { \"\"\"\nx\n\"\"\" }\n");

        assertThat(ParserSupport.codes(list)).containsExactly("XINI0031@6..7");
        assertThat(ParserSupport.codes(textBlock)).containsExactly("XINI0031@6..15");
    }

    @Test
    @DisplayName("type nesting overflow leaves the following entry intact")
    void typeNestingOverflowDoesNotConsumeTheNextLine() {
        final String input = "p: " + "L<".repeat(128) + "\nk = 1\n";
        final XiniParse parse = ParserSupport.parseXini(input);
        final List<EntryView> entries = new FileView(parse.tree().root()).rootSection().entries();

        assertThat(entries).hasSize(2);
        assertThat(entries.get(1).keyPath().segments()).extracting(token -> token.text()).containsExactly("k");
        assertThat(entries.get(1).value()).isNotNull();
    }

    @Test
    @DisplayName("unterminated header recovery leaves the lexer diagnostic as the only report")
    void unterminatedHeaderRecoveryDoesNotReportAnUnclosedHeader() {
        final XiniParse parse = ParserSupport.parseXini("[a \"b\n");

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1000@3..4");
    }

    @Test
    @DisplayName("reserved annotations recover through bracketed values without line cascades")
    void reservedAnnotationCompositeRecoveryOwnsTheComposite() {
        final XiniParse parse = ParserSupport.parseXini("@x = [\n 1,\n 2\n]\nk = 1\n");

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0050@0..1");
        assertThat(new FileView(parse.tree().root()).rootSection().entries()).hasSize(1);
    }

    @Test
    @DisplayName("malformed deep types remain parseable with the minimum parser fuel")
    void malformedDeepTypesRemainParseableWithMinimumFuel() {
        final String input = "p: " + "A<".repeat(9) + "int x = 1\nk = 1\n";
        final XiniParse parse = ParserSupport.parseXini(input, SyntaxLimits.defaults().withMaxParserFuel(16));

        assertThat(ParserSupport.codes(parse)).contains("XINI1101@" + (input.indexOf(" x") + 1) + ".."
                + (input.indexOf(" x") + 2));
        assertThat(ParserSupport.codes(parse)).noneMatch(code -> code.startsWith("XINI0040@"));
        assertThat(parse.tree().text()).isEqualTo(input);
        assertThat(new FileView(parse.tree().root()).rootSection().entries()).hasSize(2);
    }

    @Test
    @DisplayName("type nesting overflow at an opening parenthesis preserves following entries")
    void typeNestingOverflowAtParenthesisPreservesFollowingEntries() {
        final String input = "p: " + "A<".repeat(128) + "( = 1\nk = 2\nz = 3\n";
        final XiniParse parse = ParserSupport.parseXini(input);
        final List<EntryView> entries = new FileView(parse.tree().root()).rootSection().entries();

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1101@259..260");
        assertThat(entries).extracting(entry -> entry.keyPath().segments().getFirst().text())
                .containsExactly("p", "k", "z");
    }

    @Test
    @DisplayName("attribute lines are reserved only when the line starts with a number sign and a bracket")
    void attributeLinesAreReserved() {
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#[x]\n#![y]\n[a]\n  #[z]\nk = 1\n")))
                .containsExactly("XINI0052@0..2", "XINI0052@5..8", "XINI0052@17..19");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("# [x]\n;[x]\nk = #[x]\n[a]\n")))
                .isEmpty();
    }

    @Test
    @DisplayName("a file-level attribute on line one reports only the reserved attribute, the marker stays valid")
    void fileAttributeOnLineOneIsOneError() {
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#![x]\n#xini 1\nk = 1\n")))
                .containsExactly("XINI0052@0..3");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#![x]\nk = 1\n")))
                .containsExactly("XINI0052@0..3");
    }

    @Test
    @DisplayName("a kept byte-order mark does not hide an attribute line")
    void attributeLineBehindKeptByteOrderMark() {
        assertThat(ParserSupport.codes(ParserSupport.parseXini("\uFEFF#![x]\nk = 1\n")))
                .containsExactly("XINI0052@1..4");
    }

    @Test
    @DisplayName("attribute lines are found behind CRLF, a bare CR and a tab indent")
    void attributeLinesAcrossLineEnds() {
        assertThat(ParserSupport.codes(ParserSupport.parseXini("k = 1\r\n#[x]\r\nj = 2\r\n")))
                .containsExactly("XINI0052@7..9");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("k = 1\r#[x]\rj = 2\r")))
                .containsExactly("XINI0052@6..8");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("k = 1\n\t#[x]\nj = 2\n")))
                .containsExactly("XINI0052@7..9");
    }

    @Test
    @DisplayName("reserved annotations before section headers use the reserved-annotation diagnostic")
    void reservedAnnotationsBeforeSectionsUseTheReservedAnnotationDiagnostic() {
        final XiniParse parse = ParserSupport.parseXini("@secret [credentials]\nuser = name\n");

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0050@0..1");
    }

    @Test
    @DisplayName("unterminated modifier arguments retain only their lexer diagnostic")
    void unterminatedModifierArgumentsRetainOnlyTheirLexerDiagnostic() {
        final XiniParse deprecated = ParserSupport.parseXini("deprecated(\"abc x = 1");
        final XiniParse open = ParserSupport.parseXini("open(\"abc");

        assertThat(ParserSupport.codes(deprecated)).containsExactly("XINI1000@11..12");
        assertThat(ParserSupport.codes(open)).containsExactly("XINI1000@5..6");
    }

    @Test
    @DisplayName("rejected bare map keys do not appear as accepted keys")
    void rejectedBareMapKeysDoNotAppearAsAcceptedKeys() {
        final XiniParse parse = ParserSupport.parseXini("m = { a.b = 1 }\n");
        final MapValueView map = (MapValueView) new FileView(parse.tree().root()).rootSection()
                .entries().getFirst().value();

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0031@6..9");
        assertThat(map.entries().getFirst().keyToken()).isNull();
        assertThat(map.entries().getFirst().hasDelimiter()).isTrue();
        assertThat(map.entries().getFirst().value()).isNotNull();
    }

    @Test
    @DisplayName("only an opener-line comment can label a hidden composite closer")
    void laterCommentsDoNotLabelAnUnclosedComposite() {
        final XiniParse parse = ParserSupport.parseXini("l = [1, 2\nk = 3\n; see [docs]\nz = 1\n");

        assertThat(parse.diagnostics().all().getFirst().labels()).hasSize(1);
    }

    @Test
    @DisplayName("unknown modifiers suggest the closest spelling in the rendered diagnostic")
    void unknownModifierSuggestionsAreRendered() {
        final XiniParse parse = ParserSupport.parseXini("raed-only key = value\n");
        final var diagnostic = parse.diagnostics().all().getFirst();

        assertThat(diagnostic.suggestions()).hasSize(1);
        assertThat(diagnostic.suggestions().getFirst().message().toPlainString())
                .isEqualTo("a modifier with a similar name exists");
        assertThat(diagnostic.suggestions().getFirst().edits().getFirst().replacement()).isEqualTo("read-only");
        assertThat(render(parse)).isEqualTo("""
                error[XINI1300]: unknown modifier raed-only
                 --> test.ini:1:1
                  |
                1 | raed-only key = value
                  | ^^^^^^^^^ help: a modifier with a similar name exists: `read-only`
                  |
                  | = help: did you mean `read-only`?

                error: aborting due to 1 previous error
                """);
    }

    @Test
    @DisplayName("an opener-line comment labels the closer it hides in the rendered diagnostic")
    void openerLineCommentLabelsTheHiddenCloser() {
        final XiniParse parse = ParserSupport.parseXini("l = [ #ff0000 ]\n");
        final var diagnostic = parse.diagnostics().all().getFirst();

        assertThat(diagnostic.labels()).hasSize(2);
        assertThat(diagnostic.labels().get(1).span().start()).isEqualTo(6);
        assertThat(diagnostic.labels().get(1).span().end()).isEqualTo(15);
        assertThat(diagnostic.labels().get(1).message().toPlainString())
                .isEqualTo("this comment runs to the end of its line");
        assertThat(render(parse)).isEqualTo("""
                error[XINI1010]: list is not closed; expected ]
                 --> test.ini:1:5
                  |
                1 | l = [ #ff0000 ]
                  |     ^ --------- this comment runs to the end of its line

                error: aborting due to 1 previous error
                """);
    }

    @Test
    @DisplayName("script forms become opaque syntax nodes without losing source")
    void scriptFormsBecomeOpaqueNodes() {
        final String input = """
                a = ${ 1 + 2 }
                open mut fn area() = 1 + 2
                check valid = true
                script {
                let x = 1;
                }
                """;
        final XiniParse parse = ParserSupport.parseXini(input);
        final SectionView root = new FileView(parse.tree().root()).rootSection();
        final ComputedValueView computed = (ComputedValueView) root.entries().getFirst().value();
        final FunctionItemView function = root.functions().getFirst();
        final CheckItemView check = root.checks().getFirst();
        final ScriptBlockView block = root.scriptBlocks().getFirst();

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(parse.tree().text()).isEqualTo(input);
        assertThat(computed.body().sourceText()).isEqualTo("1 + 2");
        assertThat(function.modifiers()).extracting(modifier -> modifier.name()).containsExactly("open");
        assertThat(function.isWriting()).isTrue();
        assertThat(function.name()).isEqualTo("area");
        assertThat(function.body().sourceText()).isEqualTo("() = 1 + 2");
        assertThat(check.name()).isEqualTo("valid");
        assertThat(check.body().sourceText()).isEqualTo("= true");
        assertThat(block.isClosed()).isTrue();
        assertThat(block.body().sourceText()).isEqualTo("let x = 1;");
    }

    @Test
    @DisplayName("script parser diagnostics cover empty trailing and unterminated forms")
    void scriptParserDiagnosticsAreStable() {
        assertThat(ParserSupport.codes(ParserSupport.parseXini("a = ${ }\n")))
                .containsExactly("XINI2006@4..8");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("a = ${ 1 } + 2\n")))
                .containsExactly("XINI2002@11..14");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("a = ${ 1\n[server]\n")))
                .containsExactly("XINI2001@4..6");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("fn = 1\ncheck: int = 3\nscript = on\n")))
                .isEmpty();
    }

    @Test
    @Timeout(60)
    @DisplayName("a long unterminated script block reports once and retains its source")
    void longUnterminatedScriptBlockReportsOnce() {
        final String input = "script {\n" + "let value = 1;\n".repeat(150_000);
        final XiniParse parse = ParserSupport.parseXini(input, SyntaxLimits.defaults().withMaxTokens(2_000_000));

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI2001@0..6");
        assertThat(parse.tree().text()).isEqualTo(input);
        assertThat(new FileView(parse.tree().root()).rootSection().scriptBlocks()).singleElement().satisfies(block ->
                assertThat(block.isClosed()).isFalse());
    }

    @Test
    @DisplayName("an unterminated region labels the first later section header")
    void unterminatedRegionLabelsLaterSectionHeader() {
        final XiniParse parse = ParserSupport.parseXini("a = ${\nx\n[server]\nb = 1");

        assertThat(parse.diagnostics().all().getFirst().labels()).hasSize(2);
        assertThat(parse.diagnostics().all().getFirst().labels().get(1).span().start()).isEqualTo(9);
        assertThat(parse.diagnostics().all().getFirst().labels().get(1).span().end()).isEqualTo(17);
        assertThat(parse.diagnostics().all().getFirst().labels().get(1).message().toPlainString())
                .isEqualTo("the region probably ends before here");
    }

    @Test
    @DisplayName("an ordinary bracket expression does not become an unterminated-region hint")
    void headerHintUsesTheLastSignificantTokenOnTheLine() {
        final XiniParse parse = ParserSupport.parseXini("fn f() = (\n[a].len()\n");

        assertThat(parse.diagnostics().all().getFirst().labels()).hasSize(1);
    }

    @Test
    @DisplayName("recovery before a function keyword retains that keyword and its name")
    void malformedModifierArgumentsStopBeforeFunctionKeyword() {
        final XiniParse parse = ParserSupport.parseXini("deprecated(\"x\" fn f() = 1\nb = 2\n");
        final SectionView root = new FileView(parse.tree().root()).rootSection();

        assertThat(root.functions()).singleElement().extracting(FunctionItemView::name).isEqualTo("f");
        assertThat(SyntaxDump.indented(parse.tree().root())).contains("KW_FN");
        assertThat(root.entries()).extracting(entry -> entry.keyPath().segments().getFirst().text())
                .containsExactly("b");
    }

    @Test
    @DisplayName("slash comments outside scripts explain the supported comment spellings")
    void slashCommentOutsideScriptHasConfigurationCommentHelp() {
        final XiniParse parse = ParserSupport.parseXini("// c\nb = 1\n");

        assertThat(parse.diagnostics().all().getFirst().notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("comments outside scripts start with `#` or `;`");
    }

    /**
     * Renders the parse diagnostics against the exact source unit they annotate.
     *
     * @param parse completed parse to render
     * @return deterministic human diagnostic text
     */
    @org.jetbrains.annotations.NotNull
    private static String render(@org.jetbrains.annotations.NotNull final XiniParse parse) {
        return HumanRenderer.forTesting().renderToString(parse.diagnostics(), parse.unit().map());
    }

    /**
     * Measures a cancellation poll made by one named proportional scan.
     *
     * <p>The first complete parse records the poll while the target scan is on the stack. The caller then cancels at
     * that recorded index, so a passing test cannot be satisfied by an earlier lexer poll.
     *
     * @param input complete source text
     * @param className simple parser-rule class name
     * @param methodName target scan method name
     * @return the first cancellation poll observed inside the named scan
     */
    private static int measuredScanPoll(@org.jetbrains.annotations.NotNull final String input,
                                       @org.jetbrains.annotations.NotNull final String className,
                                       @org.jetbrains.annotations.NotNull final String methodName) {
        final AtomicInteger polls = new AtomicInteger();
        final AtomicInteger scanPoll = new AtomicInteger();

        final XiniParse measured = XiniLanguage.xini().parse(ParserSupport.unit(input), () -> {
            final int poll = polls.incrementAndGet();
            final boolean inScan = StackWalker.getInstance().walk(frames -> frames.anyMatch(frame ->
                    frame.getClassName().endsWith(".parse." + className) && frame.getMethodName().equals(methodName)));
            if (inScan) {
                scanPoll.compareAndSet(0, poll);
            }
            return false;
        });
        assertThat(measured.tree().text()).isEqualTo(input);
        assertThat(scanPoll).hasPositiveValue();
        return scanPoll.get();
    }
}
