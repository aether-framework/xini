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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the semantic tokens of quantity types, units, keys, sections and script items.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class XiniSemanticTokensTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * One quantity type in all its places: the name at {@code [28,33)}, the units {@code t} at {@code [36,37)},
     * {@code sec} at {@code [43,46)} and {@code [51,52)}, {@code [68,71)}, {@code [87,90)}, the duration units at
     * {@code [108,111)} and {@code [113,114)}, and the annotations at {@code [58,63)}, {@code [75,80)},
     * {@code [132,137)} and {@code [142,147)}.
     */
    private static final String QUANTITY = "#xini 1\n#scripts allow\nunit Ticks { t = 1, sec = 20t }\n"
            + "a: Ticks = 40sec\nb: Ticks = ${ 2sec }\nd: duration = 1min30s\n"
            + "script { fn f(v: Ticks) -> Ticks = v; }\n";

    /**
     * Keys, modifiers, a key read at {@code [53,59)} whose {@code root} keyword ends at {@code 57}, a function
     * declared at {@code [74,75)} and called at {@code [105,106)}, a parameter at {@code [76,77)} read at
     * {@code [93,94)}, and the built-in {@code int} at {@code [79,82)} and {@code [87,90)}.
     */
    private static final String SCRIPT = "#xini 1\n#scripts allow\nsecret read-only k = 1\nr = ${ root.k }\n"
            + "script { fn g(x: int) -> int = x; }\nc = ${ g(2) }\n";

    /**
     * A unit is a {@code unit} token in its declaration, in a factor, in a literal on a key and in a script, for
     * declared and built-in types alike, and a quantity type's name is a {@code type} token everywhere; the built-in
     * {@code duration} is one of the default library.
     */
    @Test
    @DisplayName("units and quantity names are tokens in all their places")
    void unitsAndQuantityNames() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, QUANTITY)) {
            final List<HighlightToken> tokens = highlights(fixture, null);
            assertThat(ranges(tokens, "unit")).containsExactly(TextRange.of(36, 37), TextRange.of(43, 46),
                    TextRange.of(51, 52), TextRange.of(68, 71), TextRange.of(87, 90), TextRange.of(108, 111),
                    TextRange.of(113, 114));
            assertThat(ranges(tokens, "type")).containsExactly(TextRange.of(28, 33), TextRange.of(58, 63),
                    TextRange.of(75, 80), TextRange.of(96, 104), TextRange.of(132, 137), TextRange.of(142, 147));
            assertThat(token(tokens, 96).has(HighlightModifier.DEFAULT_LIBRARY)).isTrue();
            assertThat(token(tokens, 75).has(HighlightModifier.DEFAULT_LIBRARY)).isFalse();
            assertThat(token(tokens, 28).has(HighlightModifier.DECLARATION)).isTrue();
            assertThat(token(tokens, 58).has(HighlightModifier.DECLARATION)).isFalse();
            assertThat(token(tokens, 36).has(HighlightModifier.DECLARATION)).isTrue();
            assertThat(token(tokens, 68).has(HighlightModifier.DECLARATION)).isFalse();
            assertThat(token(tokens, 108).has(HighlightModifier.DEFAULT_LIBRARY)).isTrue();
            assertThat(token(tokens, 36).kind().superType()).isEqualTo(HighlightKind.ENUM_MEMBER);
        }
    }

    /**
     * Keys and key reads are properties, modifiers keep their kind, and a function is a {@code function} token where
     * it is declared and where it is called. The shorter syntactic {@code root} keyword stays inside a key read.
     */
    @Test
    @DisplayName("keys, modifiers and functions")
    void keysModifiersAndFunctions() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, SCRIPT)) {
            final List<HighlightToken> tokens = highlights(fixture, null);
            assertThat(token(tokens, 23).kind()).isEqualTo(HighlightKind.MODIFIER);
            assertThat(token(tokens, 30).kind()).isEqualTo(HighlightKind.MODIFIER);
            assertThat(token(tokens, 40).kind()).isEqualTo(HighlightKind.PROPERTY);
            assertThat(token(tokens, 53).kind()).isEqualTo(HighlightKind.KEYWORD);
            assertThat(tokens).filteredOn(token -> token.start() <= 58 && 58 < token.end())
                    .extracting(HighlightToken::kind).containsExactly(HighlightKind.PROPERTY);
            assertThat(ranges(tokens, "function")).containsExactly(TextRange.of(74, 75), TextRange.of(105, 106));
            assertThat(token(tokens, 74).has(HighlightModifier.DECLARATION)).isTrue();
            assertThat(token(tokens, 105).has(HighlightModifier.DECLARATION)).isFalse();
            assertThat(ranges(tokens, "type")).containsExactly(TextRange.of(79, 82), TextRange.of(87, 90));
            assertThat(ranges(tokens, "parameter")).containsExactly(TextRange.of(76, 77), TextRange.of(93, 94));
        }
    }

    /**
     * The names that a documentation line refers to have no token, so that an editor keeps the colour it gives them;
     * the rest of the line is a documentation comment.
     */
    @Test
    @DisplayName("the names in a documentation line are left to the editor")
    void namesInDocumentation() {
        // "/// Joins [a] and `[b]`." is [10,34), the name a at [21,22); "//! See [k]." is [35,47), k at [44,45).
        final String text = "#xini 1.1\n/// Joins [a] and `[b]`.\n//! See [k].\na = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture, null);
            assertThat(ranges(tokens, "comment")).containsExactly(TextRange.of(10, 21), TextRange.of(22, 34),
                    TextRange.of(35, 44), TextRange.of(45, 47));
            assertThat(tokens).filteredOn(token -> token.kind() == HighlightKind.COMMENT)
                    .allSatisfy(token -> assertThat(token.has(HighlightModifier.DOCUMENTATION)).isTrue());
        }
    }

    /**
     * A range request returns the tokens inside the range only.
     */
    @Test
    @DisplayName("a range request returns only the tokens in the range")
    void rangeRequest() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, QUANTITY)) {
            final List<HighlightToken> tokens = highlights(fixture, TextRange.of(56, 72));
            assertThat(tokens).isNotEmpty().allSatisfy(token -> {
                assertThat(token.start()).isGreaterThanOrEqualTo(56);
                assertThat(token.end()).isLessThanOrEqualTo(72);
            });
            assertThat(ranges(tokens, "unit")).containsExactly(TextRange.of(68, 71));
            assertThat(ranges(tokens, "type")).containsExactly(TextRange.of(58, 63));
        }
    }

    /**
     * The amount of a unit literal is a number token in key values, in scripts and in a unit's factor.
     */
    @Test
    @DisplayName("the amount of a unit literal is a number token")
    void amountsAreNumbers() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, QUANTITY)) {
            final List<HighlightToken> tokens = highlights(fixture, null);
            assertThat(ranges(tokens, "number")).contains(TextRange.of(66, 68), TextRange.of(86, 87),
                    TextRange.of(107, 108), TextRange.of(111, 113), TextRange.of(49, 51));
            assertThat(ranges(tokens, "string")).doesNotContain(TextRange.of(66, 68));
        }
    }

    /**
     * A secret value and the script of a secret key have the tokens of any other value.
     */
    @Test
    @DisplayName("a secret value and a secret script have semantic tokens")
    void secretValues() {
        final String text = "#xini 1\n#scripts allow\nunit Ticks { t = 1, sec = 20t }\nsecret s: Ticks = ${ 40sec }\n"
                + "secret p: Ticks = 40t\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture, null);
            assertThat(ranges(tokens, "unit")).containsExactly(TextRange.of(36, 37), TextRange.of(43, 46),
                    TextRange.of(51, 52), TextRange.of(78, 81), TextRange.of(104, 105));
            assertThat(ranges(tokens, "type")).containsExactly(TextRange.of(28, 33), TextRange.of(65, 70),
                    TextRange.of(94, 99));
        }
    }

    /**
     * An inactive branch yields no semantic token; the active key after it does.
     */
    @Test
    @DisplayName("no semantic token in an inactive branch")
    void inactiveBranch() {
        final String text = "#xini 1\nunit Ticks { t = 1 }\n#if false\nx: Ticks = 3t\n#endif\ny: Ticks = 4t\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture, null);
            assertThat(ranges(tokens, "unit")).containsExactly(TextRange.of(21, 22), TextRange.of(72, 73));
            assertThat(ranges(tokens, "type")).containsExactly(TextRange.of(13, 18), TextRange.of(63, 68));
        }
    }

    /**
     * Token ranges count UTF-16 units, so a key with an astral character shifts the tokens after it by two.
     */
    @Test
    @DisplayName("tokens after an astral character are placed in UTF-16 units")
    void astralCharacter() {
        final String text = "#xini 1\nunit Ticks { t = 1, sec = 20t }\nk𝔁: Ticks = 40sec\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture, null);
            assertThat(ranges(tokens, "type")).containsExactly(TextRange.of(13, 18), TextRange.of(45, 50));
            assertThat(ranges(tokens, "unit")).containsExactly(TextRange.of(21, 22), TextRange.of(28, 31),
                    TextRange.of(36, 37), TextRange.of(55, 58));
        }
    }

    /**
     * A postfix unit, the unit of a constructor and a built-in postfix unit are {@code unit} tokens; the constructor's
     * qualifier and the built-in {@code duration} are {@code type} tokens.
     */
    @Test
    @DisplayName("postfix units and constructors are tokens")
    void postfixUnits() {
        final String text = "#xini 1\n#scripts allow\nunit Ticks { t = 1, sec = 20t }\n"
                + "a: Ticks = ${ 30.sec }\nb: Ticks = ${ Ticks::sec(2) }\nd: duration = ${ 2.min }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture, null);
            assertThat(ranges(tokens, "unit")).containsExactly(TextRange.of(36, 37), TextRange.of(43, 46),
                    TextRange.of(51, 52), TextRange.of(72, 75), TextRange.of(99, 102), TextRange.of(127, 130));
            assertThat(ranges(tokens, "type")).containsExactly(TextRange.of(28, 33), TextRange.of(58, 63),
                    TextRange.of(81, 86), TextRange.of(92, 97), TextRange.of(111, 119));
            assertThat(token(tokens, 111).has(HighlightModifier.DEFAULT_LIBRARY)).isTrue();
            assertThat(token(tokens, 72).has(HighlightModifier.DECLARATION)).isFalse();
            assertThat(token(tokens, 127).has(HighlightModifier.DEFAULT_LIBRARY)).isTrue();
        }
    }

    /**
     * A built-in type name is a {@code type} token of the default library in a key declaration and in a script
     * signature, while a qualified name stays plain. Enum variants are enum members where they are declared and where
     * they are used, and parameters and local variables are tokens of their own kind at both places.
     */
    @Test
    @DisplayName("built-in types, enum members, parameters and locals are tokens")
    void builtInTypesMembersAndLocals() {
        final String text = "#xini 1\n#scripts allow\nport: u16 = 25565\nhosts: List<string> = [\"a\"]\nq: m::int = 1\n"
                + "script { enum Mode { Fast, Slow } fn f(name: Mode) -> bool { let x = match name { "
                + "Mode::Fast => true, Mode::Slow => false }; x } }\nc = ${ f(Mode::Slow) }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture, null);
            assertThat(token(tokens, 137)).extracting(HighlightToken::kind, HighlightToken::range)
                    .containsExactly(HighlightKind.TYPE, TextRange.of(137, 141));
            assertThat(ranges(tokens, "type")).containsExactly(TextRange.of(29, 32), TextRange.of(48, 52),
                    TextRange.of(53, 59), TextRange.of(137, 141));
            assertThat(tokens).filteredOn(token -> token.kind().equals(HighlightKind.TYPE))
                    .allMatch(token -> token.has(HighlightModifier.DEFAULT_LIBRARY));
            assertThat(tokens).filteredOn(token -> token.start() == 75).isEmpty();
            assertThat(ranges(tokens, "enum")).contains(TextRange.of(128, 132), TextRange.of(165, 169));
            assertThat(token(tokens, 128).has(HighlightModifier.DEFAULT_LIBRARY)).isFalse();
            assertThat(ranges(tokens, "enumMember")).containsExactly(TextRange.of(104, 108), TextRange.of(110, 114),
                    TextRange.of(171, 175), TextRange.of(191, 195), TextRange.of(229, 233));
            assertThat(token(tokens, 104).has(HighlightModifier.DECLARATION)).isTrue();
            assertThat(token(tokens, 171).has(HighlightModifier.DECLARATION)).isFalse();
            assertThat(ranges(tokens, "parameter")).containsExactly(TextRange.of(122, 126), TextRange.of(158, 162));
            assertThat(token(tokens, 122).has(HighlightModifier.DECLARATION)).isTrue();
            assertThat(token(tokens, 158).has(HighlightModifier.DECLARATION)).isFalse();
            assertThat(ranges(tokens, "variable")).containsExactly(TextRange.of(148, 149), TextRange.of(208, 209));
            assertThat(token(tokens, 148).has(HighlightModifier.DECLARATION)).isTrue();
        }
    }

    /**
     * Requests the semantic tokens of the fixture's document.
     *
     * @param fixture the open fixture
     * @param range the requested range, or {@code null} for the whole document
     * @return the normalized tokens
     */
    @NotNull
    private static List<HighlightToken> highlights(@NotNull final XiniAnalysis fixture,
                                                   @Nullable final TextRange range) {
        return fixture.analysis().highlights(fixture.file(), range, Cancellation.none());
    }

    /**
     * Lists the ranges of the tokens of one kind, in document order.
     *
     * @param tokens the tokens
     * @param kind the kind's name
     * @return the ranges
     */
    @NotNull
    private static List<TextRange> ranges(@NotNull final List<HighlightToken> tokens, @NotNull final String kind) {
        return tokens.stream().filter(token -> token.kind().name().equals(kind)).map(HighlightToken::range).toList();
    }

    /**
     * Finds the token that starts at an offset.
     *
     * @param tokens the tokens
     * @param start the start offset
     * @return the token
     */
    @NotNull
    private static HighlightToken token(@NotNull final List<HighlightToken> tokens, final int start) {
        return tokens.stream().filter(token -> token.start() == start).findFirst()
                .orElseThrow(() -> new AssertionError("no token at " + start + " in " + tokens));
    }
}
