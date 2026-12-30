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
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies hover, definition and references of quantity types and their units: the declaration, key annotations,
 * script annotations, unit literals on keys and in scripts, and the built-in duration units.
 *
 * <p>Offsets are written out as literals, counted by hand in the fixture text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class QuantityNavigationTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Included document of the fixtures.
     */
    private static final String INCLUDED = "file:///w/b.xini";

    /**
     * One quantity type in all its places: the name at {@code [28,33)}, the unit entries {@code t} at {@code [36,37)}
     * and {@code sec} at {@code [43,46)}, the factor's unit {@code t} at {@code [51,52)}, key annotations at
     * {@code [58,63)} and {@code [75,80)}, the key literal's {@code sec} at {@code [68,71)}, the script literal's
     * {@code sec} at {@code [87,90)}, the duration units {@code min} at {@code [108,111)} and {@code s} at
     * {@code [113,114)}, and the script annotations at {@code [132,137)} and {@code [142,147)}.
     */
    private static final String QUANTITY = "#xini 1\n#scripts allow\nunit Ticks { t = 1, sec = 20t }\n"
            + "a: Ticks = 40sec\nb: Ticks = ${ 2sec }\nd: duration = 1min30s\n"
            + "script { fn f(v: Ticks) -> Ticks = v; }\n";

    @Test
    @DisplayName("the quantity type shows its base type, units and place at the declaration and every annotation")
    void quantityNameHover() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, QUANTITY)) {
            final String expected = "```xini\nunit Ticks: long\n```\n\n---\n\n**Units:**\n\n- `t = 1`\n"
                    + "- `sec = 20 t`\n\n*a.xini, line 3*";
            for (final int[] place : new int[][] {{30, 28}, {60, 58}, {77, 75}, {134, 132}, {144, 142}}) {
                final Hover hover = hover(fixture, place[0]);
                assertThat(hover).as("offset %d", place[0]).isNotNull();
                assertThat(hover.range()).isEqualTo(TextRange.of(place[1], place[1] + 5));
                assertThat(hover.contents().value()).isEqualTo(expected);
            }
        }
    }

    @Test
    @DisplayName("a unit shows its factor at the declaration and the literal's count where a literal uses it")
    void unitHover() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, QUANTITY)) {
            assertHover(fixture, 44, TextRange.of(43, 46),
                    "Ticks\n\n```xini\nsec = 20 t\n```\n\n*a.xini, line 3*");
            assertHover(fixture, 36, TextRange.of(36, 37),
                    "Ticks\n\n```xini\nt = 1\n```\n\n*a.xini, line 3*");
            assertHover(fixture, 51, TextRange.of(51, 52),
                    "Ticks\n\n```xini\nt = 1\n```\n\n*a.xini, line 3*");
            assertHover(fixture, 69, TextRange.of(68, 71),
                    "Ticks\n\n```xini\nsec = 20 t\n```\n\n---\n\n"
                            + "**Value:** `40sec = 800 t`\n\n*a.xini, line 3*");
            assertHover(fixture, 88, TextRange.of(87, 90),
                    "Ticks\n\n```xini\nsec = 20 t\n```\n\n---\n\n"
                            + "**Value:** `2sec = 40 t`\n\n*a.xini, line 3*");
        }
    }

    @Test
    @DisplayName("a size unit is worth its amount in the next smaller unit that divides it, with kB as the kilobyte")
    void sizeUnits() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\na: size = 10MB\nb: size = 2kB\n")) {
            assertHover(fixture, 21, TextRange.of(20, 22),
                    "xini:prelude › quantity › size › size\n\n```xini\nMB = 1000 kB\n```");
            assertHover(fixture, 35, TextRange.of(34, 36),
                    "xini:prelude › quantity › size › size\n\n```xini\nkB = 1000 B\n```");
        }
    }

    @Test
    @DisplayName("a compound duration literal gives one built-in unit per part")
    void builtInUnits() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, QUANTITY)) {
            assertHover(fixture, 109, TextRange.of(108, 111),
                    "xini:prelude › quantity › duration › duration\n\n```xini\nmin = 60 s\n```");
            assertHover(fixture, 113, TextRange.of(113, 114),
                    "xini:prelude › quantity › duration › duration\n\n```xini\ns = 1000 ms\n```");
            assertThat(definition(fixture, 109)).isEmpty();
            assertThat(references(fixture, 109, true)).isEmpty();
        }
    }

    @Test
    @DisplayName("the value line of a quantity key shows the spelling and its count in base units")
    void quantityValueLine() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, QUANTITY)) {
            final Hover hover = hover(fixture, 66);
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).contains("\n**Value:** `40sec = 800 t`\n");
        }
    }

    @Test
    @DisplayName("units and annotations go to the declaration; declarations and built-in units go nowhere")
    void definitions() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, QUANTITY)) {
            for (final int offset : new int[] {69, 88}) {
                assertThat(definition(fixture, offset)).as("offset %d", offset)
                        .extracting(NavigationTarget::focusRange).containsExactly(TextRange.of(43, 46));
            }
            assertThat(definition(fixture, 51)).extracting(NavigationTarget::focusRange)
                    .containsExactly(TextRange.of(36, 37));
            for (final int offset : new int[] {60, 77, 134, 144}) {
                assertThat(definition(fixture, offset)).as("offset %d", offset)
                        .extracting(NavigationTarget::focusRange).containsExactly(TextRange.of(28, 33));
            }
            assertThat(definition(fixture, 30)).isEmpty();
            assertThat(definition(fixture, 44)).isEmpty();
        }
    }

    @Test
    @DisplayName("references of a unit and of a quantity type list every place of the same declaration")
    void references() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, QUANTITY)) {
            assertThat(references(fixture, 69, true)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(43, 46), TextRange.of(68, 71), TextRange.of(87, 90));
            assertThat(references(fixture, 44, false)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(68, 71), TextRange.of(87, 90));
            assertThat(references(fixture, 30, false)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(58, 63), TextRange.of(75, 80), TextRange.of(132, 137),
                            TextRange.of(142, 147));
        }
    }

    @Test
    @DisplayName("two types of one name in two files are two types: references never cross")
    void identityIsNominal() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, "#xini 1\nunit Ticks { t = 1 }\ny: Ticks = 2t\n");
        final String root = "#xini 1\n#include 'b.xini'\nunit Ticks { t = 1 }\nx: Ticks = 3t\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, root, XiniLanguageFeatures.create(), disk)) {
            final List<FileRange> units = references(fixture, 59, true);
            assertThat(units).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(39, 40), TextRange.of(59, 60));
            assertThat(units).extracting(FileRange::file).containsOnly(fixture.file());
            final List<FileRange> types = references(fixture, 52, true);
            assertThat(types).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(31, 36), TextRange.of(50, 55));
            assertThat(types).extracting(FileRange::file).containsOnly(fixture.file());
            assertThat(definition(fixture, 59)).extracting(NavigationTarget::focusRange)
                    .containsExactly(TextRange.of(39, 40));
        }
    }

    @Test
    @DisplayName("a qualified annotation and its literal go to the public type of the named file")
    void qualifiedNameGoesToNamedFile() {
        final MapFileLoader disk = new MapFileLoader()
                .put(INCLUDED, "#xini 1\n#module base\npub unit Ticks { t = 1 }\n");
        final String root = "#xini 1\n#include 'b.xini'\nx: base::Ticks = 3t\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, root, XiniLanguageFeatures.create(), disk)) {
            final Hover hover = hover(fixture, 37);
            assertThat(hover).isNotNull();
            assertThat(hover.range()).isEqualTo(TextRange.of(35, 40));
            final List<NavigationTarget> type = definition(fixture, 37);
            assertThat(type).hasSize(1);
            assertThat(type.getFirst().file()).isEqualTo(fixture.file(INCLUDED));
            assertThat(type.getFirst().focusRange()).isEqualTo(TextRange.of(30, 35));
            final List<NavigationTarget> unit = definition(fixture, 44);
            assertThat(unit).hasSize(1);
            assertThat(unit.getFirst().file()).isEqualTo(fixture.file(INCLUDED));
            assertThat(unit.getFirst().focusRange()).isEqualTo(TextRange.of(38, 39));
        }
    }

    @Test
    @DisplayName("a secret quantity key shows its value and its unit answers")
    void secretQuantityKey() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\nunit Ticks { t = 1 }\nsecret p: Ticks = 40t\n")) {
            final Hover key = hover(fixture, 36);
            assertThat(key).isNotNull();
            assertThat(key.contents().value()).contains("**Value:** `40t`");
            assertThat(hover(fixture, 49)).isNotNull();
            assertThat(definition(fixture, 49)).hasSize(1);
            assertThat(references(fixture, 21, true)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(21, 22), TextRange.of(49, 50));
        }
    }

    @Test
    @DisplayName("a literal in the script of a secret key answers")
    void secretScriptLiteral() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT,
                "#xini 1\n#scripts allow\nunit Ticks { t = 1, sec = 20t }\nsecret s: Ticks = ${ 40sec }\n")) {
            final Hover literal = hover(fixture, 79);
            assertThat(literal).isNotNull();
            assertThat(literal.contents().value()).isEqualTo(
                    "Ticks\n\n```xini\nsec = 20 t\n```\n\n---\n\n"
                            + "**Value:** `40sec = 800 t`\n\n*a.xini, line 3*");
            assertThat(definition(fixture, 79)).hasSize(1);
            assertThat(references(fixture, 44, false)).extracting(FileRange::range)
                    .containsExactly(TextRange.of(78, 81));
        }
    }

    @Test
    @DisplayName("a unit after an astral character on the same line has an exact UTF-16 range")
    void astralCharacterBeforeUnit() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT,
                "#xini 1\nunit Ticks { t = 1, sec = 20t }\nk𝔁: Ticks = 40sec\n")) {
            assertHover(fixture, 56, TextRange.of(55, 58),
                    "Ticks\n\n```xini\nsec = 20 t\n```\n\n---\n\n"
                            + "**Value:** `40sec = 800 t`\n\n*a.xini, line 2*");
            assertThat(definition(fixture, 56)).extracting(NavigationTarget::focusRange)
                    .containsExactly(TextRange.of(28, 31));
        }
    }

    /**
     * Postfix units and the constructor form: the type at {@code [28,33)}, the unit entry {@code sec} at
     * {@code [43,46)}, the annotations at {@code [58,63)} and {@code [81,86)}, the postfix {@code sec} at
     * {@code [72,75)}, the constructor's qualifier at {@code [92,97)} and its unit at {@code [99,102)}, and the postfix
     * duration unit {@code min} at {@code [127,130)}.
     */
    private static final String POSTFIX = "#xini 1\n#scripts allow\nunit Ticks { t = 1, sec = 20t }\n"
            + "a: Ticks = ${ 30.sec }\nb: Ticks = ${ Ticks::sec(2) }\nd: duration = ${ 2.min }\n";

    @Test
    @DisplayName("a postfix unit and a constructor's unit show the unit's factor like its declaration entry")
    void postfixUnitHover() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, POSTFIX)) {
            assertHover(fixture, 73, TextRange.of(72, 75),
                    "Ticks\n\n```xini\nsec = 20 t\n```\n\n*a.xini, line 3*");
            assertHover(fixture, 72, TextRange.of(72, 75),
                    "Ticks\n\n```xini\nsec = 20 t\n```\n\n*a.xini, line 3*");
            assertHover(fixture, 100, TextRange.of(99, 102),
                    "Ticks\n\n```xini\nsec = 20 t\n```\n\n*a.xini, line 3*");
            assertHover(fixture, 128, TextRange.of(127, 130),
                    "xini:prelude › quantity › duration › duration\n\n```xini\nmin = 60 s\n```");
            assertHover(fixture, 94, TextRange.of(92, 97),
                    "```xini\nunit Ticks: long\n```\n\n---\n\n**Units:**\n\n- `t = 1`\n"
                    + "- `sec = 20 t`\n\n*a.xini, line 3*");
            assertThat(hover(fixture, 70)).as("the key around a script says nothing about a number in it").isNull();
            final Hover around = hover(fixture, 66);
            assertThat(around).isNotNull();
            assertThat(around.range()).isEqualTo(TextRange.of(66, 77));
            assertThat(around.contents().value()).startsWith("```xini\na: Ticks\n```\n");
        }
    }

    @Test
    @DisplayName("a postfix unit and a constructor go to the unit entry and the type; a built-in postfix unit nowhere")
    void postfixUnitDefinition() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, POSTFIX)) {
            for (final int offset : new int[] {73, 100}) {
                assertThat(definition(fixture, offset)).as("offset %d", offset)
                        .extracting(NavigationTarget::focusRange).containsExactly(TextRange.of(43, 46));
            }
            assertThat(definition(fixture, 94)).extracting(NavigationTarget::focusRange)
                    .containsExactly(TextRange.of(28, 33));
            assertThat(definition(fixture, 128)).isEmpty();
            assertThat(references(fixture, 128, true)).isEmpty();
        }
    }

    @Test
    @DisplayName("references of a unit and its type include the postfix and constructor places")
    void postfixUnitReferences() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, POSTFIX)) {
            assertThat(references(fixture, 44, false)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(72, 75), TextRange.of(99, 102));
            assertThat(references(fixture, 73, true)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(43, 46), TextRange.of(72, 75), TextRange.of(99, 102));
            assertThat(references(fixture, 30, false)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(58, 63), TextRange.of(81, 86), TextRange.of(92, 97));
        }
    }

    @Test
    @DisplayName("a qualified constructor and a postfix unit go to the public type of the named file")
    void qualifiedConstructorGoesToNamedFile() {
        final MapFileLoader disk = new MapFileLoader()
                .put(INCLUDED, "#xini 1\n#module base\npub unit Ticks { t = 1, sec = 20t }\n");
        final String root = "#xini 1\n#scripts allow\n#include 'b.xini'\n"
                + "x: base::Ticks = ${ base::Ticks::sec(2) + 3.sec }\n"
                + "script { use base::Ticks; }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, root, XiniLanguageFeatures.create(), disk)) {
            final List<NavigationTarget> type = definition(fixture, 69);
            assertThat(type).hasSize(1);
            assertThat(type.getFirst().file()).isEqualTo(fixture.file(INCLUDED));
            assertThat(type.getFirst().focusRange()).isEqualTo(TextRange.of(30, 35));
            for (final int offset : new int[] {75, 86}) {
                final List<NavigationTarget> unit = definition(fixture, offset);
                assertThat(unit).as("offset %d", offset).hasSize(1);
                assertThat(unit.getFirst().file()).isEqualTo(fixture.file(INCLUDED));
                assertThat(unit.getFirst().focusRange()).isEqualTo(TextRange.of(45, 48));
            }
            assertThat(references(fixture, 75, false)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(74, 77), TextRange.of(85, 88));
        }
    }

    @Test
    @DisplayName("a constructor through a type alias names the alias and the unit of the aliased type")
    void constructorThroughAlias() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\n#scripts allow\nunit Ticks { t = 1, sec = 20t }\n"
                + "script { type Tk = Ticks; }\nc: Ticks = ${ Tk::sec(2) }\n")) {
            assertThat(definition(fixture, 98)).extracting(NavigationTarget::focusRange)
                    .containsExactly(TextRange.of(69, 71));
            assertThat(definition(fixture, 102)).extracting(NavigationTarget::focusRange)
                    .containsExactly(TextRange.of(43, 46));
        }
    }

    @Test
    @DisplayName("a postfix unit in the script of a secret key answers")
    void secretPostfixUnit() {
        final String text = "#xini 1\n#scripts allow\nunit Ticks { t = 1, sec = 20t }\n"
                + "secret s: Ticks = ${ Ticks::sec(30) + 30.sec }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final int postfix = text.indexOf("30.sec") + 3;
            assertThat(hover(fixture, postfix)).isNotNull();
            assertThat(definition(fixture, postfix)).hasSize(1);
            assertThat(references(fixture, 44, false)).extracting(FileRange::range)
                    .contains(TextRange.of(postfix, postfix + 3));
        }
    }

    @Test
    @DisplayName("a postfix unit after an astral character on the same line has an exact UTF-16 range")
    void astralCharacterBeforePostfixUnit() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT,
                "#xini 1\n#scripts allow\nunit Ticks { t = 1, sec = 20t }\nk𝔁: Ticks = ${ 30.sec }\n")) {
            assertHover(fixture, 75, TextRange.of(74, 77),
                    "Ticks\n\n```xini\nsec = 20 t\n```\n\n*a.xini, line 3*");
            assertThat(definition(fixture, 75)).extracting(NavigationTarget::focusRange)
                    .containsExactly(TextRange.of(43, 46));
        }
    }

    @Test
    @DisplayName("a second identical request gives an equal result")
    void requestsAreDeterministic() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, QUANTITY)) {
            final List<FileRange> first = references(fixture, 69, true);
            assertThat(first).isNotEmpty();
            assertThat(references(fixture, 69, true)).isEqualTo(first);
            assertThat(hover(fixture, 69)).isEqualTo(hover(fixture, 69));
        }
    }

    /**
     * Asserts the range and text of a hover.
     *
     * @param fixture the open fixture
     * @param offset the caret offset
     * @param range the expected range
     * @param text the expected text
     */
    private static void assertHover(@NotNull final XiniAnalysis fixture, final int offset,
                                    @NotNull final TextRange range, @NotNull final String text) {
        final Hover hover = hover(fixture, offset);
        assertThat(hover).as("offset %d", offset).isNotNull();
        assertThat(hover.range()).as("offset %d", offset).isEqualTo(range);
        assertThat(hover.contents().value()).as("offset %d", offset).isEqualTo(text);
    }

    /**
     * Requests a hover.
     *
     * @param fixture the open fixture
     * @param offset the caret offset
     * @return the hover, or {@code null}
     */
    @Nullable
    private static Hover hover(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().hover(new FilePosition(fixture.file(), offset), Cancellation.none());
    }

    /**
     * Requests the definition targets.
     *
     * @param fixture the open fixture
     * @param offset the caret offset
     * @return the targets
     */
    @NotNull
    private static List<NavigationTarget> definition(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().definition(new FilePosition(fixture.file(), offset), Cancellation.none());
    }

    /**
     * Requests the references.
     *
     * @param fixture the open fixture
     * @param offset the caret offset
     * @param includeDeclaration whether declarations are listed
     * @return the references
     */
    @NotNull
    private static List<FileRange> references(@NotNull final XiniAnalysis fixture, final int offset,
                                              final boolean includeDeclaration) {
        return fixture.analysis().references(new FilePosition(fixture.file(), offset), includeDeclaration,
                Cancellation.none());
    }
}
