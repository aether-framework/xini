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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.structure.FoldingKind;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies every structural fold and physical-line edge case.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniFoldingTest {

    /**
     * Verifies section ranges exclude BOM, trailing comments and one-line following sections.
     */
    @Test
    @DisplayName("sections fold semantic multiline spans without attached trivia")
    void sectionsFoldSemanticMultilineSpansWithoutAttachedTrivia() {
        final String text = "﻿#xini 1\n[a]\nx = 1\ny = 2\n# trailing\n[b]";
        final int start = text.indexOf("[a]");
        final int end = text.indexOf("y = 2") + "y = 2".length();

        assertThat(folds("file:///sections.xini", text))
                .containsExactly(new FoldingRange(start, end, FoldingKind.OTHER, null));
    }

    /**
     * Verifies groups and every branch receive independent folds.
     */
    @Test
    @DisplayName("conditionals fold their group and each multiline branch")
    void conditionalsFoldTheirGroupAndEachMultilineBranch() {
        final String text = "#xini 1\n#if A\na = 1\n#elif B\nb = 2\n#else\nc = 3\n#endif\n";
        final List<FoldingRange> ranges = folds("file:///conditionals.xini", text);

        assertFoldStartsAt(ranges, text.indexOf("#if"), FoldingKind.OTHER);
        assertFoldStartsAt(ranges, text.indexOf("#elif"), FoldingKind.OTHER);
        assertFoldStartsAt(ranges, text.indexOf("#else"), FoldingKind.OTHER);
        assertThat(ranges).hasSize(4);
        assertNoCollapsedText(ranges);
    }

    /**
     * Verifies that the branches of language version 1.1 fold like an {@code #elif}.
     */
    @Test
    @DisplayName("elifdef and elifndef branches fold like an elif")
    void elifdefBranchesFold() {
        final String text = "#xini 1.1\n#ifdef A\na = 1\n#elifdef B\nb = 2\n#elifndef C\nc = 3\n#else\nd = 4\n#endif\n";
        final List<FoldingRange> ranges = folds("file:///elifdef.xini", text);

        assertFoldStartsAt(ranges, text.indexOf("#ifdef"), FoldingKind.OTHER);
        assertFoldStartsAt(ranges, text.indexOf("#elifdef"), FoldingKind.OTHER);
        assertFoldStartsAt(ranges, text.indexOf("#elifndef"), FoldingKind.OTHER);
        assertFoldStartsAt(ranges, text.indexOf("#else"), FoldingKind.OTHER);
        assertThat(ranges).hasSize(5);
        assertNoCollapsedText(ranges);
    }

    /**
     * Verifies global nested region pairing while stray and unclosed boundaries produce no fold.
     */
    @Test
    @DisplayName("regions pair across sections and ignore unmatched boundaries")
    void regionsPairAcrossSectionsAndIgnoreUnmatchedBoundaries() {
        final String text = """
                #xini 1
                [a]
                #region Net
                x = 1
                [b]
                y = 2
                #endregion
                #endregion
                #region open
                """;
        final int start = text.indexOf("#region Net");
        final int end = text.indexOf("#endregion") + "#endregion".length();

        assertThat(folds("file:///regions.xini", text))
                .filteredOn(range -> range.kind().equals(FoldingKind.REGION))
                .containsExactly(new FoldingRange(start, end, FoldingKind.REGION, null));
    }

    /**
     * Verifies comment trivia does not split includes while another header node does.
     */
    @Test
    @DisplayName("header and include runs use direct syntax nodes")
    void headerAndIncludeRunsUseDirectSyntaxNodes() {
        final String run = "#xini 1\n#include 'a.xini'\n# comment\n#include 'b.xini'\n";
        final int includeStart = run.indexOf("#include");
        final int includeEnd = run.lastIndexOf("'b.xini'") + "'b.xini'".length();
        final List<FoldingRange> ranges = folds("file:///imports.xini", run);

        assertThat(ranges).containsExactly(
                new FoldingRange(0, includeEnd, FoldingKind.OTHER, null),
                new FoldingRange(includeStart, includeEnd, FoldingKind.IMPORTS, null));

        final String split = "#xini 1\n#include 'a.xini'\n#define X\n#include 'b.xini'\n";
        assertThat(folds("file:///split.xini", split))
                .noneMatch(range -> range.kind().equals(FoldingKind.IMPORTS));
    }

    /**
     * Verifies only headers whose semantic span covers more than three lines fold.
     */
    @Test
    @DisplayName("header folding starts at four physical lines")
    void headerFoldingStartsAtFourPhysicalLines() {
        final String three = "#xini 1\n#define A\n#define B\n";
        final String four = three + "#define C\n";

        assertThat(folds("file:///three.xini", three)).isEmpty();
        assertThat(folds("file:///four.xini", four))
                .containsExactly(new FoldingRange(0, four.lastIndexOf("#define C") + "#define C".length(),
                        FoldingKind.OTHER, null));
    }

    /**
     * Verifies CRLF and lone CR are physical breaks while U+2028 is not.
     */
    @Test
    @DisplayName("only CR and LF make a fold multiline")
    void onlyCrAndLfMakeAFoldMultiline() {
        final String crlf = "#xini 1\r\n[a]\r\nx = 1";
        final String cr = "#xini 1\r[a]\rx = 1";
        final String unicode = "#xini 1\n[a] x = 1";
        assertThat(folds("file:///crlf.xini", crlf))
                .contains(new FoldingRange(crlf.indexOf("[a]"), crlf.length(), FoldingKind.OTHER, null));
        assertThat(folds("file:///cr.xini", cr))
                .contains(new FoldingRange(cr.indexOf("[a]"), cr.length(), FoldingKind.OTHER, null));
        assertThat(folds("file:///unicode.xini", unicode))
                .noneMatch(range -> range.start() == unicode.indexOf("[a]"));
    }

    /**
     * Verifies units and all opaque top-level script forms fold only when multiline.
     */
    @Test
    @DisplayName("unit and opaque script forms fold their semantic ranges")
    void unitAndOpaqueScriptFormsFoldTheirSemanticRanges() {
        assertSingleConstructFold("pub unit T: long {\n t = 1,\n s = 2\n}", "pub");
        assertThat(folds("file:///unit-one.xini", "#xini 1\nunit T: long { t = 1 }\n")).isEmpty();
        assertSingleConstructFold("script {\nlet x = 1;\n}", "script");
        assertSingleConstructFold("fn f() {\n1\n}", "fn");
        assertSingleConstructFold("check valid = (true\n && true)", "check");
        assertSingleConstructFold("x = ${\n1\n}", "${");
    }

    /**
     * Verifies structured script declarations receive their own nested folds.
     */
    @Test
    @DisplayName("structured script declarations receive nested folds")
    void structuredScriptDeclarationsReceiveNestedFolds() {
        final String text = """
                #xini 1
                script {
                fn f() {
                1
                }
                struct S {
                x: int
                }
                enum E {
                A
                }
                impl S {
                fn g() { 1 }
                }
                }
                """;
        final LanguageFeatures features = XiniLanguageFeatures.create(
                XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED));
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///structured.xini", text, features)) {
            final List<FoldingRange> ranges = fixture.analysis().folding(fixture.file(), Cancellation.NONE);
            assertFoldStartsAt(ranges, text.indexOf("script"), FoldingKind.OTHER);
            assertFoldStartsAt(ranges, text.indexOf("fn f"), FoldingKind.OTHER);
            assertFoldStartsAt(ranges, text.indexOf("struct"), FoldingKind.OTHER);
            assertFoldStartsAt(ranges, text.indexOf("enum"), FoldingKind.OTHER);
            assertFoldStartsAt(ranges, text.indexOf("impl"), FoldingKind.OTHER);
            assertNoCollapsedText(ranges);
        }
    }

    /**
     * Parses one standalone construct after a level marker and verifies one fold begins at its keyword.
     *
     * @param construct complete construct without a trailing newline
     * @param beginning unique text at the expected range start
     */
    private static void assertSingleConstructFold(@NotNull final String construct,
                                                  @NotNull final String beginning) {
        final String text = "#xini 1\n" + construct + '\n';
        final List<FoldingRange> ranges = folds("file:///construct.xini", text);
        assertFoldStartsAt(ranges, text.indexOf(beginning), FoldingKind.OTHER);
        assertNoCollapsedText(ranges);
    }

    /**
     * Computes normalized folds for one default-options document.
     *
     * @param uri document URI
     * @param text complete source text
     * @return immutable normalized folds
     */
    @NotNull
    private static List<FoldingRange> folds(@NotNull final String uri, @NotNull final String text) {
        try (XiniAnalysis fixture = XiniAnalysis.open(uri, text)) {
            return fixture.analysis().folding(fixture.file(), Cancellation.NONE);
        }
    }

    /**
     * Asserts at least one fold has the literal start and category.
     *
     * @param ranges actual folds
     * @param start expected start offset
     * @param kind expected category
     */
    private static void assertFoldStartsAt(@NotNull final List<FoldingRange> ranges,
                                           final int start,
                                           @NotNull final FoldingKind kind) {
        assertThat(ranges).anyMatch(range -> range.start() == start && range.kind().equals(kind));
    }

    /**
     * Asserts no fold exposes replacement source text.
     *
     * @param ranges actual folds
     */
    private static void assertNoCollapsedText(@NotNull final List<FoldingRange> ranges) {
        assertThat(ranges).allMatch(range -> range.collapsedText() == null);
    }
}
