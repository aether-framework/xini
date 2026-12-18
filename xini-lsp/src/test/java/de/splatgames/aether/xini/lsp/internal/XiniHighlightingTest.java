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
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the complete exact-kind highlighting table and its analysis output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniHighlightingTest {

    /**
     * The custom token kind of a unit, spelled as a client sees it in the legend.
     */
    private static final HighlightKind UNIT = HighlightKind.custom("unit", HighlightKind.ENUM_MEMBER);

    /**
     * Verifies every listed category is disjoint and every unlisted XINI kind remains unclassified.
     */
    @Test
    @DisplayName("classifier table maps every kind exactly once or not at all")
    void classifierTableMapsEveryKindExactlyOnceOrNotAtAll() {
        final Map<XiniKind, HighlightKind> expected = expectedTable();

        for (final XiniKind kind : XiniKind.values()) {
            assertThat(XiniHighlighting.CLASSIFIER.classify(kind.kind()))
                    .as(kind.name())
                    .isEqualTo(expected.get(kind));
        }
    }

    /**
     * Verifies syntax highlighting returns the literal expected categories and offsets, with identifier roles only
     * where the language or the semantic layer knows them: the quantity type, its unit and the built-in types.
     */
    @Test
    @DisplayName("analysis highlights XINI syntax and gives roles only to quantity types, units and built-in types")
    void analysisHighlightsXiniSyntaxAndGivesRolesOnlyToQuantityTypesUnitsAndBuiltIns() {
        final String text = """
                #xini 1
                #include 'a.ini'
                ; c
                pub unit T: long { t = 1 }
                [s]
                read-only k: int = 1
                """;
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///highlight.xini", text)) {
            final Analysis analysis = fixture.analysis();
            final List<HighlightToken> actual = analysis.highlights(fixture.file(), null, Cancellation.NONE);

            assertThat(actual).containsExactly(
                    token(text, "#xini", HighlightKind.MACRO),
                    token(text, "#include", HighlightKind.MACRO),
                    token(text, "'a.ini'", HighlightKind.STRING),
                    token(text, "; c", HighlightKind.COMMENT),
                    token(text, "pub", HighlightKind.KEYWORD),
                    token(text, "unit", HighlightKind.KEYWORD),
                    new HighlightToken(text.indexOf("T:"), text.indexOf("T:") + 1, HighlightKind.TYPE,
                            HighlightModifier.DECLARATION.mask()),
                    tokenAt(text.indexOf(':'), 1, HighlightKind.OPERATOR),
                    new HighlightToken(41, 45, HighlightKind.TYPE, HighlightModifier.DEFAULT_LIBRARY.mask()),
                    new HighlightToken(text.indexOf("t ="), text.indexOf("t =") + 1, UNIT,
                            HighlightModifier.DECLARATION.mask()),
                    tokenAt(text.indexOf('='), 1, HighlightKind.OPERATOR),
                    tokenAt(text.indexOf("1 }"), 1, HighlightKind.STRING),
                    tokenAt(text.indexOf("[s]") + 1, 1, HighlightKind.NAMESPACE),
                    token(text, "read-only", HighlightKind.MODIFIER),
                    tokenAt(text.indexOf("k:"), 1, HighlightKind.PROPERTY),
                    tokenAt(text.lastIndexOf(':'), 1, HighlightKind.OPERATOR),
                    new HighlightToken(73, 76, HighlightKind.TYPE, HighlightModifier.DEFAULT_LIBRARY.mask()),
                    tokenAt(text.lastIndexOf('='), 1, HighlightKind.OPERATOR),
                    tokenAt(text.lastIndexOf('1'), 1, HighlightKind.STRING));
        }
    }

    /**
     * Verifies INI comments, sections, spaced keys and a delimiter-free key retain their syntax categories.
     */
    @Test
    @DisplayName("analysis highlights INI comments and keys without XINI roles")
    void analysisHighlightsIniCommentsAndKeysWithoutXiniRoles() {
        final String text = "; c\n# h\n[s]\nmy key = some value\nflag\n";
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///highlight.ini", text)) {
            final Analysis analysis = fixture.analysis();
            final List<HighlightToken> actual = analysis.highlights(fixture.file(), null, Cancellation.NONE);

            assertThat(actual).containsExactly(
                    token(text, "; c", HighlightKind.COMMENT),
                    token(text, "# h", HighlightKind.COMMENT),
                    tokenAt(text.indexOf("[s]") + 1, 1, HighlightKind.NAMESPACE),
                    token(text, "my key", HighlightKind.PROPERTY),
                    tokenAt(text.indexOf('='), 1, HighlightKind.OPERATOR),
                    token(text, "some value", HighlightKind.STRING),
                    token(text, "flag", HighlightKind.PROPERTY));
            assertThat(analysis.diagnostics(fixture.file(), Cancellation.NONE))
                    .extracting(diagnostic -> diagnostic.diagnostic().code().id())
                    .containsExactly("XINI0022");
        }
    }

    /**
     * Verifies configuration text remains a string, apart from the amount and the unit of a duration literal,
     * while script literals receive their literal category.
     */
    @Test
    @DisplayName("bare configuration values remain strings while script literals are numbers")
    void bareConfigurationValuesRemainStringsWhileScriptLiteralsAreNumbers() {
        final String text = "#xini 1\nport: int = 8080\nt = 2s\nb = true\nx = ${ 1 + 2 }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///values.xini", text)) {
            final List<HighlightToken> actual = fixture.analysis().highlights(fixture.file(), null, Cancellation.NONE);

            assertThat(actual).contains(
                    token(text, "8080", HighlightKind.STRING),
                    tokenAt(text.indexOf("2s"), 1, HighlightKind.NUMBER),
                    new HighlightToken(text.indexOf("2s") + 1, text.indexOf("2s") + 2, UNIT,
                            HighlightModifier.DEFAULT_LIBRARY.mask()),
                    token(text, "true", HighlightKind.STRING),
                    tokenAt(text.indexOf("1 + 2"), 1, HighlightKind.NUMBER),
                    tokenAt(text.indexOf("1 + 2") + 4, 1, HighlightKind.NUMBER));
        }
    }

    /**
     * Constructs the expected table while asserting that category sources never overlap.
     *
     * @return complete expected mapping
     */
    @NotNull
    private static Map<XiniKind, HighlightKind> expectedTable() {
        final Map<XiniKind, HighlightKind> expected = new EnumMap<>(XiniKind.class);
        add(expected, XiniKindSets.COMMENTS, HighlightKind.COMMENT);
        add(expected, XiniKindSets.DIRECTIVE_KEYWORDS, HighlightKind.MACRO);
        add(expected, XiniKindSets.MODIFIERS, HighlightKind.MODIFIER);
        add(expected, HighlightKind.KEYWORD,
                XiniKind.KW_UNIT, XiniKind.KW_PUB, XiniKind.KW_FN,
                XiniKind.KW_CHECK, XiniKind.KW_SCRIPT, XiniKind.KW_MUT);
        add(expected, XiniKindSets.SCRIPT_KEYWORDS, HighlightKind.KEYWORD);
        add(expected, XiniKindSets.STRINGS, HighlightKind.STRING);
        add(expected, HighlightKind.STRING,
                XiniKind.TEMPLATE_START, XiniKind.TEMPLATE_TEXT, XiniKind.TEMPLATE_END, XiniKind.BARE_VALUE);
        add(expected, XiniKindSets.NUMBER_LITERALS, HighlightKind.NUMBER);
        add(expected, HighlightKind.NAMESPACE, XiniKind.SECTION_TEXT);
        add(expected, HighlightKind.PROPERTY, XiniKind.KEY_TEXT);
        add(expected, HighlightKind.DECORATOR, XiniKind.AT);
        add(expected, HighlightKind.OPERATOR,
                XiniKind.EQUALS, XiniKind.COLON, XiniKind.LT, XiniKind.GT, XiniKind.QUESTION,
                XiniKind.ARROW, XiniKind.COLON_COLON, XiniKind.DOT_DOT, XiniKind.DOT_DOT_EQ,
                XiniKind.FAT_ARROW, XiniKind.EQ_EQ, XiniKind.BANG_EQ, XiniKind.LT_EQ,
                XiniKind.PLUS, XiniKind.MINUS, XiniKind.STAR, XiniKind.SLASH, XiniKind.PERCENT,
                XiniKind.PLUS_PERCENT, XiniKind.MINUS_PERCENT, XiniKind.STAR_PERCENT,
                XiniKind.PLUS_PIPE, XiniKind.MINUS_PIPE, XiniKind.STAR_PIPE,
                XiniKind.AMP, XiniKind.PIPE, XiniKind.CARET, XiniKind.BANG, XiniKind.SHL,
                XiniKind.AMP_AMP, XiniKind.PIPE_PIPE, XiniKind.QUESTION_QUESTION,
                XiniKind.PLUS_EQ, XiniKind.MINUS_EQ, XiniKind.STAR_EQ, XiniKind.SLASH_EQ,
                XiniKind.PERCENT_EQ, XiniKind.AMP_EQ, XiniKind.PIPE_EQ, XiniKind.CARET_EQ,
                XiniKind.SHL_EQ, XiniKind.GT_EQ, XiniKind.SHR, XiniKind.SHR_EQ);
        return expected;
    }

    /**
     * Adds one kind set and asserts no member already belongs to a category.
     *
     * @param expected mutable expected table
     * @param kinds source kind set
     * @param highlight assigned category
     */
    private static void add(@NotNull final Map<XiniKind, HighlightKind> expected,
                            @NotNull final KindSet kinds,
                            @NotNull final HighlightKind highlight) {
        for (final SyntaxKind kind : kinds.toList()) {
            add(expected, highlight, java.util.Objects.requireNonNull(XiniKind.of(kind), "XINI kind"));
        }
    }

    /**
     * Adds explicit kinds and asserts no member already belongs to a category.
     *
     * @param expected mutable expected table
     * @param highlight assigned category
     * @param kinds explicit kinds
     */
    private static void add(@NotNull final Map<XiniKind, HighlightKind> expected,
                            @NotNull final HighlightKind highlight,
                            @NotNull final XiniKind @NotNull ... kinds) {
        for (final XiniKind kind : kinds) {
            assertThat(expected.put(kind, highlight)).as(kind.name()).isNull();
        }
    }

    /**
     * Creates a token for the first exact text occurrence.
     *
     * @param text complete source text
     * @param fragment expected token text
     * @param kind expected highlight category
     * @return expected token
     */
    @NotNull
    private static HighlightToken token(@NotNull final String text,
                                        @NotNull final String fragment,
                                        @NotNull final HighlightKind kind) {
        return tokenAt(text.indexOf(fragment), fragment.length(), kind);
    }

    /**
     * Creates a token from one literal range.
     *
     * @param start inclusive start offset
     * @param length token length
     * @param kind expected highlight category
     * @return expected token
     */
    @NotNull
    private static HighlightToken tokenAt(final int start, final int length, @NotNull final HighlightKind kind) {
        return new HighlightToken(start, start + length, kind, 0);
    }
}
