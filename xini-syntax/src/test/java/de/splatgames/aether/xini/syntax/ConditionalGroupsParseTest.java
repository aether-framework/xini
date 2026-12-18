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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalGroupView;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies conditional-group structure, diagnostics and bounded nesting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionalGroupsParseTest {

    @Test
    @DisplayName("a section group retains every branch and closes cleanly")
    void retainsEveryBranch() {
        final XiniParse parse = ParserSupport.parseXini("""
                [server]
                #if PROFILE == "prod"
                workers = 32
                #elif PROFILE == "test"
                workers = 1
                #else
                workers = 2
                #endif
                """);
        final ConditionalGroupView group = new FileView(parse.tree().root()).sections().getFirst()
                .conditionalGroups().getFirst();

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(group.branches()).hasSize(3);
        assertThat(group.branches()).allSatisfy(branch -> assertThat(branch.entries()).hasSize(1));
        assertThat(group).satisfies(conditional -> {
            assertThat(conditional.isClosed()).isTrue();
            assertThat(conditional.isWellFormed()).isTrue();
        });
    }

    @Test
    @DisplayName("structural recovery uses the dedicated diagnostics")
    void reportsStructuralRecovery() {
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#else\n")))
                .containsExactly("XINI1710@0..5");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if A\n#else\n#elif B\n#else\n#endif\n")))
                .containsExactly("XINI1711@12..17", "XINI1711@20..25");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if A\n")))
                .containsExactly("XINI1712@0..3");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if\n")))
                .containsExactly("XINI1714@0..3", "XINI1712@0..3");
    }

    @Test
    @DisplayName("unconditional directives in a group remain branch children")
    void retainsConditionalDirectivePlacement() {
        final XiniParse parse = ParserSupport.parseXini("""
                #if A
                #module m
                #scripts allow
                #endif
                #module n
                """);
        final FileView file = new FileView(parse.tree().root());

        assertThat(ParserSupport.codes(parse))
                .containsExactly("XINI0211@6..13", "XINI0211@16..24", "XINI0212@38..45");
        assertThat(file.header().conditionalGroups()).hasSize(1);
        assertThat(file.header().directives()).hasSize(1);
        assertThat(file.header().conditionalGroups().getFirst().branches().getFirst().directives()).hasSize(2);
    }

    @Test
    @DisplayName("header groups close before body items and boundary-crossing groups belong to root")
    void placesGroupsAtTheHeaderBoundary() {
        final FileView bodyGroup = new FileView(ParserSupport.parseXini("""
                #if DEBUG
                k = 1
                #endif
                """).tree().root());
        final FileView closedHeaderGroup = new FileView(ParserSupport.parseXini("""
                #if A
                #endif
                #if B
                k = 1
                #endif
                """).tree().root());
        final XiniParse lateInclude = ParserSupport.parseXini("""
                #xini 1
                #if A
                #define B
                k = 1
                #endif
                #include 'late.xini'
                """);

        assertThat(bodyGroup.header()).isNull();
        assertThat(bodyGroup.rootSection().conditionalGroups()).hasSize(1);
        assertThat(closedHeaderGroup.header().conditionalGroups()).hasSize(1);
        assertThat(closedHeaderGroup.rootSection().conditionalGroups()).hasSize(1);
        assertThat(ParserSupport.codes(lateInclude)).containsExactly("XINI0210@37..45");
    }

    @Test
    @DisplayName("condition syntax owns unsupported operators and chained comparisons")
    void reportsInvalidConditions() {
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if A = 1\n#endif\n")))
                .containsExactly("XINI1720@6..7");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if a < b == c\n#endif\n")))
                .containsExactly("XINI1720@10..12");
        final XiniParse chained = ParserSupport.parseXini("#if a < b >= c\n#endif\n");
        final Diagnostic chainedDiagnostic = chained.diagnostics().stream().findFirst().orElseThrow();
        assertThat(ParserSupport.codes(chained)).containsExactly("XINI1720@10..12");
        assertThat(chainedDiagnostic.labels()).satisfiesExactly(
                label -> {
                    assertThat(label.isPrimary()).isTrue();
                    assertThat(label.span().start()).isEqualTo(10);
                    assertThat(label.span().end()).isEqualTo(12);
                },
                label -> {
                    assertThat(label.isPrimary()).isFalse();
                    assertThat(label.span().start()).isEqualTo(6);
                    assertThat(label.span().end()).isEqualTo(7);
                    assertThat(label.message().toPlainString()).isEqualTo("the first comparison");
                });
        assertThat(chainedDiagnostic.notes())
                .extracting(note -> note.message().toPlainString())
                .containsExactly("group one comparison in parentheses or join two with `&&`");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if defined PROFILE\n#endif\n")))
                .containsExactly("XINI1720@4..11");
    }

    @Test
    @DisplayName("conditional directive recovery remains line-local for literal edge cases")
    void recoversLiteralConditionalEdgeCases() {
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#endif\n#elif X\n")))
                .containsExactly("XINI1710@0..6", "XINI1710@7..12");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#elif (\n")))
                .containsExactly("XINI1710@0..5");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if ; comment\n#endif ; comment\n")))
                .containsExactly("XINI1714@0..3");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#ifdef X Y\n#endif z\n")))
                .containsExactly("XINI0220@9..10", "XINI0220@18..19");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if you change this\n#endif\n")))
                .containsExactly("XINI1720@8..14");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if a > = b\n#endif\n")))
                .containsExactly("XINI1720@8..9");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if a >> b\n#endif\n")))
                .containsExactly("XINI1720@7..8");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if A + 1 == 2\n#endif\n")))
                .containsExactly("XINI1720@6..7");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if -X\n#endif\n")))
                .containsExactly("XINI1720@4..5");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if 017\n#endif\n")))
                .containsExactly("XINI2010@4..7");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if \"open\n#endif\n")))
                .containsExactly("XINI1000@4..5");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if (A\n#endif\n")))
                .containsExactly("XINI1720@6..6");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if A)\n#endif\n")))
                .containsExactly("XINI1720@5..6");
        assertThat(ParserSupport.codes(ParserSupport.parseXini("#if ()\n#endif\n")))
                .containsExactly("XINI1720@5..6");
    }

    @Test
    @DisplayName("conditional group nesting is bounded and recovery completes every group")
    void boundsGroupNesting() {
        final StringBuilder input = new StringBuilder();
        for (int depth = 0; depth < 65; depth++) {
            input.append("#if A\n");
        }
        for (int depth = 0; depth < 65; depth++) {
            input.append("#endif\n");
        }
        final XiniParse parse = ParserSupport.parseXini(input.toString());

        assertThat(parse.tree().text()).isEqualTo(input.toString());
        assertThat(parse.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI1713");
    }

    @Test
    @DisplayName("condition nesting accepts its limit and reports one level beyond it")
    void boundsConditionNesting() {
        final XiniParse parenthesesAtLimit = ParserSupport.parseXini("#if " + "(".repeat(64) + "A"
                + ")".repeat(64) + "\n#endif\n");
        final XiniParse parenthesesOverLimit = ParserSupport.parseXini("#if " + "(".repeat(65) + "A"
                + ")".repeat(65) + "\n#endif\n");
        final XiniParse bangsAtLimit = ParserSupport.parseXini("#if " + "!".repeat(64) + "A\n#endif\n");
        final XiniParse bangsOverLimit = ParserSupport.parseXini("#if " + "!".repeat(65) + "A\n#endif\n");
        final XiniParse mixedAtLimit = ParserSupport.parseXini("#if " + "!(".repeat(32) + "A"
                + ")".repeat(32) + "\n#endif\n");
        final XiniParse mixedOverLimit = ParserSupport.parseXini("#if " + "!(".repeat(33) + "A"
                + ")".repeat(33) + "\n#endif\n");

        assertThat(ParserSupport.codes(parenthesesAtLimit)).isEmpty();
        assertThat(ParserSupport.codes(parenthesesOverLimit)).containsExactly("XINI1725@68..69");
        assertThat(ParserSupport.codes(bangsAtLimit)).isEmpty();
        assertThat(ParserSupport.codes(bangsOverLimit)).containsExactly("XINI1725@69..70");
        assertThat(ParserSupport.codes(mixedAtLimit)).isEmpty();
        assertThat(ParserSupport.codes(mixedOverLimit)).extracting(code -> code.substring(0, 8))
                .containsExactly("XINI1725");
    }

    @Test
    @DisplayName("the general parser nesting bound reserves one condition level")
    void appliesTheEffectiveConditionNestingBound() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxNesting(128).withMaxConditionNesting(512);
        final XiniParse atLimit = ParserSupport.parseXini("#if " + "(".repeat(127) + "A"
                + ")".repeat(127) + "\n#endif\n", limits);
        final XiniParse overLimit = ParserSupport.parseXini("#if " + "(".repeat(128) + "A"
                + ")".repeat(128) + "\n#endif\n", limits);

        assertThat(ParserSupport.codes(atLimit)).isEmpty();
        assertThat(ParserSupport.messages(overLimit))
                .containsExactly("XINI1725@131..132 condition nested deeper than 127");
        assertThat(ParserSupport.codes(overLimit)).noneMatch(code -> code.startsWith("AN0202"));
    }

    @Test
    @DisplayName("an inherited undetermined section reports each group end once")
    void reportsInheritedUndeterminedSectionOnce() {
        final XiniParse parse = ParserSupport.parseXini("""
                #if A
                [s]
                #endif
                x = 1
                #if B
                #if C
                [t]
                #endif
                y = 1
                #else
                w = 1
                #endif
                """);

        assertThat(ParserSupport.codes(parse))
                .containsExactly("XINI1715@17..18", "XINI1715@46..47");
    }

    @Test
    @DisplayName("section-changing groups require a repeated section header")
    void reportsUndeterminedSection() {
        final XiniParse parse = ParserSupport.parseXini("""
                [a]
                #if A
                [b]
                #endif
                value = 1
                [a]
                value = 2
                """);

        assertThat(parse.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI1715");
    }
}
