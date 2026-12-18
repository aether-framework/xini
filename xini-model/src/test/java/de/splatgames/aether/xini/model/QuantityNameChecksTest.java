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

package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the name rules a quantity declaration meets in every script mode: the symbol clash, {@code pub}
 * without a module name and a unit named like a reserved word of scripts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityNameChecksTest {

    @Test
    @DisplayName("a quantity type named like a file symbol reports XINI1726 and stays usable")
    void reportsFileSymbolClash() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini",
                "#xini 1\n#define MAX 64\nunit MAX { x = 1 }\nk: MAX = 2x\n");
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1726");
        final QuantityDeclaration declaration = Objects.requireNonNull(load.evaluator()
                .get(XiniModelQueries.QUANTITY_TYPES, QuantityFixtures.file(load, "input.xini")).find("MAX"));

        assertAll(
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("`MAX` is a symbol and cannot be declared as a quantity type"),
                () -> assertThat(diagnostic.labels()).hasSize(2),
                () -> assertThat(diagnostic.labels().get(0).span().range().start()).isEqualTo(28),
                () -> assertThat(diagnostic.labels().get(0).span().range().end()).isEqualTo(31),
                () -> assertThat(diagnostic.labels().get(1).span().range().start()).isEqualTo(16),
                () -> assertThat(diagnostic.labels().get(1).message().toPlainString())
                        .isEqualTo("symbol defined here"),
                () -> assertThat(declaration.type()).isNotNull(),
                () -> assertThat(QuantityFixtures.codes(load)).containsExactly("XINI1726"));
    }

    @Test
    @DisplayName("a host symbol is named by its layer and its value never appears")
    void reportsHostSymbolWithoutItsValue() {
        final XiniSymbols symbols = XiniSymbols.builder().define("PROFILE", "hostValueMarker").build();
        final ModelLoads.Load load = QuantityFixtures.load(options -> options.withSymbols(symbols),
                "input.xini", "#xini 1\nunit PROFILE { x = 1 }\n");
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1726");

        assertAll(
                () -> assertThat(diagnostic.labels()).hasSize(1),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("defined by the host"),
                () -> assertThat(diagnostic.notes().getFirst().kind()).isEqualTo(NoteKind.NOTE),
                () -> assertThat(QuantityFixtures.diagnostics(load).toString()).doesNotContain("hostValueMarker"));
    }

    @Test
    @DisplayName("an undefined symbol leaves the name free")
    void undefinedSymbolIsNoClash() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini",
                "#xini 1\n#define MAX 64\n#undef MAX\nunit MAX { x = 1 }\nunit os { y = 1 }\n");

        assertThat(QuantityFixtures.codes(load)).isEmpty();
    }

    @Test
    @DisplayName("a repeated declaration of a symbol name reports the clash once")
    void duplicateReportsClashOnce() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini",
                "#xini 1\n#define MAX 64\nunit MAX { x = 1 }\nunit MAX { y = 1 }\n");

        assertThat(QuantityFixtures.codes(load)).containsExactlyInAnyOrder("XINI1726", "XINI1123");
    }

    @Test
    @DisplayName("pub unit in a file without a module name warns at pub in deny, text and allow mode")
    void warnsForPubWithoutModuleInEveryMode() {
        final List<String> headers = List.of("", "#scripts text\n", "#scripts allow\n");
        for (final ScriptMode ceiling : ScriptMode.values()) {
            for (final String header : headers) {
                final ModelLoads.Load load = QuantityFixtures.load(
                        options -> options.withScriptCeiling(ScriptCeiling.of(ceiling)),
                        "input.xini", "#xini 1\n" + header + "pub unit Ticks { t = 1 }\n");
                final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI2812");

                assertAll(
                        () -> assertThat(diagnostic.message().toPlainString())
                                .isEqualTo("pub has no effect in a file without #module"),
                        () -> assertThat(diagnostic.labels()).hasSize(1),
                        () -> assertThat(diagnostic.labels().getFirst().span().range().start())
                                .isEqualTo(8 + header.length()),
                        () -> assertThat(diagnostic.labels().getFirst().span().range().end())
                                .isEqualTo(11 + header.length()));
            }
        }
    }

    @Test
    @DisplayName("pub unit in a named file and a private unit in an unnamed file do not warn")
    void doesNotWarnOtherwise() {
        final ModelLoads.Load named = QuantityFixtures.load("input.xini",
                "#xini 1\n#module app.base\npub unit Ticks { t = 1 }\n");
        final ModelLoads.Load unnamed = QuantityFixtures.load("input.xini", "#xini 1\nunit Ticks { t = 1 }\n");

        assertAll(
                () -> assertThat(QuantityFixtures.codes(named)).isEmpty(),
                () -> assertThat(QuantityFixtures.codes(unnamed)).isEmpty());
    }

    @Test
    @DisplayName("a poisoned pub unit in an unnamed file still warns once")
    void warnsForPoisonedPubUnit() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini", "#xini 1\npub unit Bad { }\n");

        assertThat(QuantityFixtures.codes(load)).containsExactlyInAnyOrder("XINI2812", "XINI1126");
    }

    @Test
    @DisplayName("lint-reserved-unit: a unit named like a script word warns once at its name in every mode")
    void warnsForScriptWordUnitInEveryMode() {
        final List<String> headers = List.of("", "#scripts deny\n", "#scripts text\n", "#scripts allow\n");
        for (final ScriptMode ceiling : ScriptMode.values()) {
            for (final String header : headers) {
                final ModelLoads.Load load = QuantityFixtures.load(
                        options -> options.withScriptCeiling(ScriptCeiling.of(ceiling)),
                        "input.xini", "#xini 1\n" + header + "unit Len: long { mm = 1, in = 25mm }\nk: Len = 5in\n");
                final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI2813");
                final int start = "#xini 1\nunit Len: long { mm = 1, ".length() + header.length();

                assertAll(
                        () -> assertThat(diagnostic.message().toPlainString()).isEqualTo("unit `in` of `Len` is a"
                                + " reserved word in scripts and has no postfix form; scripts write `n * 1in`"),
                        () -> assertThat(diagnostic.labels()).hasSize(1),
                        () -> assertThat(diagnostic.labels().getFirst().span().range().start()).isEqualTo(start),
                        () -> assertThat(diagnostic.labels().getFirst().span().range().end()).isEqualTo(start + 2),
                        () -> assertThat(QuantityFixtures.diagnostics(load).stream()
                                .filter(found -> found.severity() != Severity.INFO)
                                .map(found -> found.code().id())).containsExactly("XINI2813"));
            }
        }
    }

    @Test
    @DisplayName("lint-reserved-unit: later and guide words warn too, other names do not")
    void warnsForLaterAndGuideWords() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini",
                "#xini 1\nunit Odd: long { on = 1, try = 2on, null = 3try, unit = 4null, check = 5unit }\n");

        assertThat(QuantityFixtures.codes(load)).containsExactly("XINI2813", "XINI2813", "XINI2813");
    }

    @Test
    @DisplayName("lint-reserved-unit: a poisoned declaration still warns for its reserved unit names")
    void warnsForPoisonedDeclaration() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini",
                "#xini 1\nunit Result: long { as = 1, for = 2as }\n");

        assertThat(QuantityFixtures.codes(load)).containsExactlyInAnyOrder("XINI1122", "XINI2813", "XINI2813");
    }

    @Test
    @DisplayName("lint-reserved-unit: a unit declared twice in one type warns once, not per occurrence")
    void warnsOncePerUnit() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini",
                "#xini 1\nunit Len: long { in = 1, in = 2in, mm = 3in }\n");

        assertThat(QuantityFixtures.diagnostics(load).stream().map(found -> found.code().id())
                .filter("XINI2813"::equals).count()).isEqualTo(1);
    }
}
