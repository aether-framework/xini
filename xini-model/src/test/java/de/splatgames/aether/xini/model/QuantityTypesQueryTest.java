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
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.support.ProcessorTime;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the quantity-declaration query, factor resolution and bounded recovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityTypesQueryTest {

    @Test
    @DisplayName("valid declaration tables retain bases, source order and exact factors")
    void readsValidDeclarationTables() {
        final Query query = query("""
                #xini 1
                unit Ticks { t = 1, sec = 20t, minute = 60sec }
                unit Reverse { sec = 20, t = 1 }
                unit Px: u16 { px = 1 }
                unit Money { cent = 1, dollar = 100cent, grand = 1000dollar }
                """);

        assertAll(
                () -> assertThat(units(query.types(), "Ticks"))
                        .containsExactly("t=1", "sec=20", "minute=1200"),
                () -> assertThat(units(query.types(), "Reverse")).containsExactly("sec=20", "t=1"),
                () -> assertThat(required(query.types(), "Ticks").type().baseType()).isEqualTo(XiniType.LONG),
                () -> assertThat(required(query.types(), "Px").type().baseType()).isEqualTo(XiniType.builtIn("u16")),
                () -> assertThat(units(query.types(), "Money"))
                        .containsExactly("cent=1", "dollar=100", "grand=100000"),
                () -> assertThat(quantityDiagnostics(query)).isEmpty());
    }

    @ParameterizedTest(name = "{0} is an accepted quantity base")
    @ValueSource(strings = {"i8", "i16", "i32", "i64", "u8", "u16", "u32", "u64", "int", "long"})
    @DisplayName("every sized integer base is accepted")
    void acceptsEveryIntegerBase(@NotNull final String base) {
        final Query query = query("#xini 1\nunit Count: " + base + " { u = 1 }\n");

        assertAll(
                () -> assertThat(required(query.types(), "Count").type()).isNotNull(),
                () -> assertThat(required(query.types(), "Count").baseType()).isEqualTo(XiniType.builtIn(base)),
                () -> assertThat(quantityDiagnostics(query)).isEmpty());
    }

    @ParameterizedTest(name = "{0} is rejected as a quantity base")
    @ValueSource(strings = {"bigint", "float", "double", "f32", "f64", "bool", "string", "duration", "size",
            "List<int>", "int?", "app::long", "Foo"})
    @DisplayName("non-sized-integer bases are rejected without stopping factor checks")
    void rejectsEveryOtherBase(@NotNull final String base) {
        final Query query = query("#xini 1\nunit Count: " + base + " { u = 1 }\n");

        assertAll(
                () -> assertThat(required(query.types(), "Count").baseType()).isNull(),
                () -> assertThat(codes(query)).containsExactly("XINI1121"),
                () -> assertThat(quantityDiagnostics(query).getFirst().message().toPlainString())
                        .contains("found `" + base + "`"));
    }

    @ParameterizedTest(name = "unit name {0} is reserved")
    @ValueSource(strings = {"h", "min", "s", "ms", "us", "ns", "B", "kB", "KB", "MB", "GB", "TB", "PB", "KiB",
            "MiB", "GiB", "TiB", "PiB", "L", "l", "F", "f", "D", "d", "e", "E"})
    @DisplayName("every built-in unit, suffix and exponent letter is reserved")
    void rejectsEveryReservedUnitName(@NotNull final String unit) {
        final Query query = query("#xini 1\nunit Count { " + unit + " = 1 }\n");

        assertThat(codes(query)).containsExactly("XINI1124");
    }

    @ParameterizedTest(name = "{0} reports {1} at {2}:{3}")
    @MethodSource("diagnosticRows")
    @DisplayName("each declaration rule reports its allocated code at the precise token")
    void reportsDeclarationRulesAtTheirToken(@NotNull final String source, @NotNull final String code,
                                              final int line, final int column) {
        final Query query = query(source);
        final List<Diagnostic> diagnostics = quantityDiagnostics(query);

        assertAll(
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly(code),
                () -> assertThat(position(source, diagnostics.getFirst())).isEqualTo(line + ":" + column));
    }

    @Test
    @DisplayName("a base unit may appear first, in the middle or last")
    void acceptsBaseUnitAtEveryPosition() {
        final Query query = query("""
                #xini 1
                unit First { t = 1, sec = 20 }
                unit Middle { sec = 20, t = 1, minute = 1200 }
                unit Last { sec = 20, minute = 1200, t = 1 }
                """);

        assertAll(
                () -> assertThat(required(query.types(), "First").isPoisoned()).isFalse(),
                () -> assertThat(required(query.types(), "Middle").isPoisoned()).isFalse(),
                () -> assertThat(required(query.types(), "Last").isPoisoned()).isFalse(),
                () -> assertThat(quantityDiagnostics(query)).isEmpty());
    }

    @ParameterizedTest(name = "factor {0}: {1}")
    @MethodSource("malformedFactors")
    @DisplayName("malformed and non-positive factors get stable reasons")
    void reportsMalformedFactorReasons(@NotNull final String factor, @NotNull final String reason) {
        final Query query = query("#xini 1\nunit Count { t = 1, bad = " + factor + " }\n");
        final List<Diagnostic> diagnostics = quantityDiagnostics(query);

        assertAll(
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1128"),
                () -> assertThat(diagnostics.getFirst().message().toPlainString()).contains(reason));
    }

    @Test
    @DisplayName("fractional earlier units resolve exactly and non-whole factors fail")
    void resolvesFractionalFactorsExactly() {
        final Query valid = query("#xini 1\nunit T { t = 1, sec = 20t, half = 0.5sec }\n");
        final Query invalid = query("#xini 1\nunit T { t = 1, odd = 0.3t }\n");

        assertAll(
                () -> assertThat(units(valid.types(), "T")).containsExactly("t=1", "sec=20", "half=10"),
                () -> assertThat(quantityDiagnostics(valid)).isEmpty(),
                () -> assertThat(codes(invalid)).containsExactly("XINI1128"),
                () -> assertThat(quantityDiagnostics(invalid).getFirst().message().toPlainString())
                        .contains("is not a whole number of base units"));
    }

    @ParameterizedTest(name = "base {0} accepts {1} and rejects {2}")
    @MethodSource("rangeRows")
    @DisplayName("base maxima are inclusive and the next value is out of range")
    void enforcesInclusiveBaseRange(@NotNull final String base, @NotNull final String maximum,
                                    @NotNull final String above) {
        final Query valid = query("#xini 1\nunit T: " + base + " { u = 1, max = " + maximum + " }\n");
        final Query invalid = query("#xini 1\nunit T: " + base + " { u = 1, over = " + above + " }\n");

        assertAll(
                () -> assertThat(required(valid.types(), "T").isPoisoned()).isFalse(),
                () -> assertThat(quantityDiagnostics(valid)).isEmpty(),
                () -> assertThat(codes(invalid)).containsExactly("XINI1128"),
                () -> assertThat(quantityDiagnostics(invalid).getFirst().message().toPlainString())
                        .contains("out of range for `" + base + "`"));
    }

    @Test
    @DisplayName("factors of an invalid-base declaration use the unsigned 64-bit fallback")
    void checksInvalidBaseFactorsAgainstU64() {
        final Query query = query("""
                #xini 1
                unit T: double { u = 1, max = 18446744073709551615, over = 18446744073709551616 }
                """);
        final List<Diagnostic> diagnostics = quantityDiagnostics(query);

        assertAll(
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1121", "XINI1128"),
                () -> assertThat(required(query.types(), "T").units())
                        .extracting(QuantityDeclaration.UnitSite::factor)
                        .containsExactly(BigInteger.ONE, new BigInteger("18446744073709551615"), null));
    }

    @ParameterizedTest(name = "quantity name {0}: {1}")
    @MethodSource("reservedNames")
    @DisplayName("quantity names follow script reservation and identifier rules")
    void reportsReservedQuantityNames(@NotNull final String name, @NotNull final String reason) {
        final Query query = query("#xini 1\nunit " + name + " { t = 1 }\n");
        final List<Diagnostic> diagnostics = quantityDiagnostics(query);

        assertAll(
                () -> assertThat(codes(query)).containsExactly("XINI1122"),
                () -> assertThat(diagnostics.getFirst().message().toPlainString()).contains(reason));
    }

    @Test
    @DisplayName("NFD quantity names normalize to NFC and the word unit remains available")
    void normalizesNamesAndAcceptsUnit() {
        final String decomposed = "Café";
        final Query query = query("#xini 1\nunit " + decomposed + " { t = 1 }\nunit unit { u = 1 }\n");

        assertAll(
                () -> assertThat(query.types().find("Café")).isSameAs(query.types().find(decomposed)),
                () -> assertThat(required(query.types(), "Café").name()).isEqualTo("Café"),
                () -> assertThat(required(query.types(), "unit").isPoisoned()).isFalse(),
                () -> assertThat(quantityDiagnostics(query)).isEmpty());
    }

    @Test
    @DisplayName("reserved case-equivalent units report both independent rules")
    void reportsReservedAndCaseEquivalentUnit() {
        final Query query = query("#xini 1\nunit Mem { b = 1, kb = 1000b, KB = 1024b }\n");
        final List<Diagnostic> diagnostics = quantityDiagnostics(query);

        assertAll(
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1124", "XINI1125"),
                () -> assertThat(diagnostics.get(1).notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("unit names must differ in more than ASCII case"));
    }

    @Test
    @DisplayName("exact duplicates skip equal-factor checks while distinct names do not")
    void distinguishesDuplicateNamesFromEqualFactors() {
        final Query duplicate = query("#xini 1\nunit T { t = 1, t = 2 }\n");
        final Query equal = query("#xini 1\nunit T { t = 1, tick = 1t }\n");

        assertAll(
                () -> assertThat(codes(duplicate)).containsExactly("XINI1125"),
                () -> assertThat(codes(equal)).containsExactly("XINI1127"));
    }

    @Test
    @DisplayName("a duplicate quantity declaration is listed but no other rule is checked on it")
    void duplicateQuantitySkipsItsContents() {
        final Query query = query("""
                #xini 1
                unit T { t = 1 }
                unit T: double { min = 0, min = 2 }
                """);

        assertAll(
                () -> assertThat(codes(query)).containsExactly("XINI1123"),
                () -> assertThat(query.types().declarations()).hasSize(2),
                () -> assertThat(query.types().declarations().get(1).isPoisoned()).isTrue(),
                () -> assertThat(query.types().find("T")).isSameAs(query.types().declarations().getFirst()));
    }

    @Test
    @DisplayName("unknown, self, later and failed-unit references recover separately")
    void recoversFromReferenceFailures() {
        final Query unknown = query("#xini 1\nunit T { t = 1, x = 2y }\n");
        final Query self = query("#xini 1\nunit T { x = 2x, t = 1 }\n");
        final Query later = query("#xini 1\nunit T { sec = 20t, t = 1 }\n");
        final Query dependent = query("#xini 1\nunit T { a = 0, b = 2a, t = 1 }\n");

        assertAll(
                () -> assertThat(message(unknown)).contains("`y` is not a unit of `T` defined above"),
                () -> assertThat(message(self)).contains("`x` cannot be defined by itself"),
                () -> assertThat(message(later)).contains("`t` is defined below `sec`"),
                () -> assertThat(codes(dependent)).containsExactly("XINI1128"),
                () -> assertThat(message(dependent)).contains("not positive"));
    }

    @Test
    @DisplayName("compound factor order and fractional placement are checked by the shared evaluator")
    void reportsCompoundFactorRules() {
        final Query order = query("#xini 1\nunit T { t = 1, s = 1t1t }\n");
        final Query fraction = query("#xini 1\nunit T { t = 1, s = 20t, m = 1.5s10t }\n");

        assertAll(
                () -> assertThat(quantityDiagnostics(order)).anySatisfy(diagnostic ->
                        assertThat(diagnostic.message().toPlainString()).contains("units of a factor must descend")),
                () -> assertThat(quantityDiagnostics(fraction)).anySatisfy(diagnostic -> assertThat(
                                diagnostic.message().toPlainString())
                        .contains("only the last amount of a factor may have a fraction")));
    }

    @Test
    @DisplayName("active branches alone contribute declarations and duplicates")
    void readsOnlyActiveConditionalDeclarations() {
        final Query selected = query("""
                #xini 1
                #if true
                unit A { t = 1 }
                #else
                unit A { u = 1 }
                #endif
                """);
        final Query absent = query("""
                #xini 1
                #if false
                unit A { t = 1 }
                #endif
                x: A?
                """);

        assertAll(
                () -> assertThat(units(selected.types(), "A")).containsExactly("t=1"),
                () -> assertThat(codes(selected)).doesNotContain("XINI1123"),
                () -> assertThat(absent.types().find("A")).isNull());
    }

    @Test
    @DisplayName("a declaration after a section remains usable despite the placement diagnostic")
    void readsDeclarationAfterSection() {
        final Query query = query("#xini 1\n[s]\nunit B { t = 1 }\nx: B?\n");
        query.load().evaluator().get(XiniModelQueries.MODEL_CHECK, query.load().key());
        final List<Diagnostic> diagnostics = query.load().evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, query.load().key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(required(query.types(), "B").isPoisoned()).isFalse(),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id()).contains("XINI1131"),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1100"));
    }

    @Test
    @DisplayName("malformed declarations are listed without secondary semantic reports")
    void listsMalformedDeclarationAsPoisoned() {
        final Query query = query("#xini 1\nunit T { t = 1, k = 20 t }\nx: T?\n");
        query.load().evaluator().get(XiniModelQueries.MODEL_CHECK, query.load().key());
        final List<Diagnostic> diagnostics = query.load().evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, query.load().key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(required(query.types(), "T").isPoisoned()).isTrue(),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id()).contains("XINI1120"),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1100", "XINI1121", "XINI1122", "XINI1124", "XINI1125", "XINI1126",
                                "XINI1127", "XINI1128"));
    }

    @Test
    @DisplayName("script requests do not alter quantity tables or diagnostics")
    void ignoresEveryScriptMode() {
        final String declaration = "\nunit T { t = 1, sec = 20t }\n";
        final Query denied = query("#xini 1\n#scripts deny" + declaration);
        final Query text = query("#xini 1\n#scripts text" + declaration);
        final ModelLoads.Load allowedLoad = ModelLoads.load("app.xini", "#xini 1\n#scripts allow" + declaration,
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));
        final Query allowed = query(allowedLoad);

        assertAll(
                () -> assertThat(units(denied.types(), "T")).isEqualTo(units(text.types(), "T"))
                        .isEqualTo(units(allowed.types(), "T")),
                () -> assertThat(required(denied.types(), "T").type())
                        .isEqualTo(required(text.types(), "T").type())
                        .isEqualTo(required(allowed.types(), "T").type()),
                () -> assertThat(codes(denied)).isEqualTo(codes(text)).isEqualTo(codes(allowed)));
    }

    @Test
    @DisplayName("INI-level unit-looking text does not declare a quantity")
    void ignoresIniLevelFiles() {
        final Query query = query("app.ini", "unit Ticks { t = 1 }\n");

        assertAll(
                () -> assertThat(query.types().isEmpty()).isTrue(),
                () -> assertThat(quantityDiagnostics(query)).isEmpty());
    }

    @Test
    @DisplayName("unsupported and unknown files return resource-specific empty tables")
    void returnsEmptyTablesForUnavailableDeclarations() {
        final Query unsupported = query("#xini 2\nunit T { t = 1 }\n");
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\n");
        final ResourceId unknown = ResourceId.parse("mem:/unknown.xini");
        final QuantityTypes missing = load.evaluator().get(
                XiniModelQueries.QUANTITY_TYPES, new FileKey(load.key(), unknown));

        assertAll(
                () -> assertThat(unsupported.types().isEmpty()).isTrue(),
                () -> assertThat(missing.isEmpty()).isTrue(),
                () -> assertThat(missing.resource()).isEqualTo(unknown));
    }

    @Test
    @DisplayName("model checking demands quantity diagnostics from every loaded file")
    void modelCheckDemandsIncludedQuantityTables() {
        final ModelLoads.Load load = ModelLoads.files(java.util.Map.of(
                "input.xini", "#xini 1\n#include 'units.xini'\n",
                "units.xini", "#xini 1\nunit T { t = 2 }\n"), "input.xini", options -> options);

        load.evaluator().get(XiniModelQueries.MODEL_CHECK, load.key());
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1126"))
                .hasSize(1);
    }

    @Test
    @DisplayName("equal source and resource identities produce equal results in separate evaluators")
    void isDeterministicAcrossEvaluators() {
        final String source = "#xini 1\nunit T { t = 1, sec = 20t }\n";
        final Query first = query(source);
        final Query second = query(source);

        assertAll(
                () -> assertThat(first.types()).isEqualTo(second.types()),
                () -> assertThat(quantityDiagnostics(first)).isEqualTo(quantityDiagnostics(second)));
    }

    @Test
    @DisplayName("a large declaration resolves its source-ordered factor prefixes within a bounded execution")
    void resolvesLargeDeclarationInOneSourceOrderedPass() {
        ProcessorTime.within(Duration.ofSeconds(3), () -> {
            final StringBuilder source = new StringBuilder("#xini 1\nunit Measures { base = 1");
            for (int index = 2; index <= 16_000; index++) {
                final String unit = unitName(index);
                source.append(", ").append(unit).append(" = ").append(index).append("base");
            }
            source.append(" }\n");

            final Query query = query(source.toString());

            assertAll(
                    () -> assertThat(required(query.types(), "Measures").type()).isNotNull(),
                    () -> assertThat(required(query.types(), "Measures").units()).hasSize(16_000),
                    () -> assertThat(quantityDiagnostics(query)).isEmpty());
        });
    }

    @Test
    @DisplayName("two thousand generated declaration bodies recover without throwing and preserve complete types")
    void generatedBodiesRecoverToConsistentResults() {
        final Random random = new Random(0x51A17E5L);
        final List<String> alphabet = List.of("t", "sec", "x", "=", "1", "0", "20", ".", "5", "_", "-", "L",
                "\"", " ");
        final StringBuilder source = new StringBuilder("#xini 1\n");
        for (int declaration = 0; declaration < 2_000; declaration++) {
            final String body = switch (declaration % 16) {
                case 0 -> "t = 1";
                case 1 -> "t = 0";
                default -> generatedBody(random, alphabet);
            };
            source.append("unit T").append(declaration).append(" { ").append(body).append(" }\n");
        }

        final Query query = query(source.toString());
        final List<QuantityDeclaration> complete = query.types().declarations().stream()
                .filter(declaration -> declaration.type() != null).toList();
        assertAll(
                () -> assertThat(complete).isNotEmpty(),
                () -> assertThat(query.types().declarations()).anyMatch(QuantityDeclaration::isPoisoned));
        for (final QuantityDeclaration declaration : complete) {
            assertAll(
                    () -> assertThat(declaration.isPoisoned()).isFalse(),
                    () -> assertThat(declaration.type().units()).extracting(XiniUnit::name)
                            .containsExactlyElementsOf(declaration.units().stream()
                                    .map(QuantityDeclaration.UnitSite::name).toList()),
                    () -> assertThat(declaration.type().units()).extracting(XiniUnit::factor)
                            .containsExactlyElementsOf(declaration.units().stream()
                                    .map(QuantityDeclaration.UnitSite::factor).toList()));
        }
    }

    /**
     * Produces one bounded body from the declaration-factor vocabulary without preserving grammar validity.
     *
     * @param random deterministic source of selections
     * @param alphabet permitted body fragments
     * @return one non-empty generated body
     */
    @NotNull
    private static String generatedBody(@NotNull final Random random, @NotNull final List<String> alphabet) {
        final StringBuilder body = new StringBuilder();
        final int fragments = random.nextInt(24) + 1;
        for (int fragment = 0; fragment < fragments; fragment++) {
            body.append(alphabet.get(random.nextInt(alphabet.size())));
        }
        return body.toString();
    }

    @NotNull
    private static Stream<Arguments> diagnosticRows() {
        return Stream.of(
                Arguments.of("#xini 1\nunit Ratio: double { pct = 1 }\n", "XINI1121", 2, 13),
                Arguments.of("#xini 1\nunit int { x = 1 }\n", "XINI1122", 2, 6),
                Arguments.of("#xini 1\nunit Result { x = 1 }\n", "XINI1122", 2, 6),
                Arguments.of("#xini 1\nunit match { x = 1 }\n", "XINI1122", 2, 6),
                Arguments.of("#xini 1\nunit T { t = 1 }\nunit T { u = 1 }\n", "XINI1123", 3, 6),
                Arguments.of("#xini 1\nunit Ticks: long { t = 1, sec = 20t, min = 60sec }\n", "XINI1124", 2, 38),
                Arguments.of("#xini 1\nunit Age { d = 1 }\n", "XINI1124", 2, 12),
                Arguments.of("#xini 1\nunit Ticks { t = 1, t = 2 }\n", "XINI1125", 2, 21),
                Arguments.of("#xini 1\nunit Ticks { t = 2, sec = 20t }\n", "XINI1126", 2, 6),
                Arguments.of("#xini 1\nunit Ticks { }\n", "XINI1126", 2, 6),
                Arguments.of("#xini 1\nunit Ticks { t = 1, tick = 1t }\n", "XINI1127", 2, 21),
                Arguments.of("#xini 1\nunit Ticks { sec = 20t, t = 1 }\n", "XINI1128", 2, 20),
                Arguments.of("#xini 1\nunit Ticks { t = 1, none = 0 }\n", "XINI1128", 2, 28),
                Arguments.of("#xini 1\nunit Ticks { t = 1, odd = 0.3t }\n", "XINI1128", 2, 27),
                Arguments.of("#xini 1\nunit Small: i8 { u = 1, big = 200u }\n", "XINI1128", 2, 31));
    }

    @NotNull
    private static Stream<Arguments> malformedFactors() {
        final String malformed = "expected a decimal integer or an amount in units defined above";
        return Stream.of(
                Arguments.of("0", "not positive"),
                Arguments.of("0t", "not positive"),
                Arguments.of("0.0t", "not positive"),
                Arguments.of("-1", "a factor has no sign"),
                Arguments.of("+2", "a factor has no sign"),
                Arguments.of("1L", "a factor has no literal suffix"),
                Arguments.of("0x10", malformed),
                Arguments.of("1e3", malformed),
                Arguments.of("007", malformed),
                Arguments.of("1__0", malformed),
                Arguments.of("1.5", malformed),
                Arguments.of(".5t", malformed),
                Arguments.of("1.t", malformed),
                Arguments.of("5_t", malformed),
                Arguments.of("99999999999999999999999", "out of range"));
    }

    @NotNull
    private static Stream<Arguments> rangeRows() {
        return Stream.of(
                Arguments.of("i8", "127", "128"),
                Arguments.of("u8", "255", "256"),
                Arguments.of("u64", "18446744073709551615", "18446744073709551616"));
    }

    @NotNull
    private static Stream<Arguments> reservedNames() {
        return Stream.of(
                Arguments.of("_", "the wildcard of scripts"),
                Arguments.of("int", "a built-in type"),
                Arguments.of("List", "a built-in type"),
                Arguments.of("Result", "a prelude type of scripts"),
                Arguments.of("never", "a prelude type of scripts"),
                Arguments.of("match", "a reserved word of scripts"),
                Arguments.of("trait", "a reserved word of scripts"),
                Arguments.of("nil", "a reserved word of scripts"),
                Arguments.of("byte", "a reserved word of scripts"));
    }

    @NotNull
    private static Query query(@NotNull final String source) {
        return query("app.xini", source);
    }

    @NotNull
    private static Query query(@NotNull final String name, @NotNull final String source) {
        return query(ModelLoads.load(name, source));
    }

    @NotNull
    private static Query query(@NotNull final ModelLoads.Load load) {
        final FileKey file = new FileKey(load.key(), load.key().root());
        return new Query(load, load.evaluator().get(XiniModelQueries.QUANTITY_TYPES, file));
    }

    @NotNull
    private static List<Diagnostic> quantityDiagnostics(@NotNull final Query query) {
        final FileKey file = new FileKey(query.load().key(), query.load().key().root());
        return query.load().evaluator().accumulated(
                        XiniModelQueries.QUANTITY_TYPES, file, Accumulator.DIAGNOSTICS).stream()
                .filter(diagnostic -> {
                    final String id = diagnostic.code().id();
                    return id.compareTo("XINI1121") >= 0 && id.compareTo("XINI1128") <= 0;
                })
                .toList();
    }

    @NotNull
    private static List<String> codes(@NotNull final Query query) {
        return quantityDiagnostics(query).stream().map(diagnostic -> diagnostic.code().id()).toList();
    }

    @NotNull
    private static String message(@NotNull final Query query) {
        return quantityDiagnostics(query).getFirst().message().toPlainString();
    }

    @NotNull
    private static QuantityDeclaration required(@NotNull final QuantityTypes types, @NotNull final String name) {
        return Objects.requireNonNull(types.find(name), name);
    }

    @NotNull
    private static List<String> units(@NotNull final QuantityTypes types, @NotNull final String name) {
        final XiniType type = Objects.requireNonNull(required(types, name).type(), "quantity type");
        final List<String> result = new ArrayList<>();
        for (final XiniUnit unit : type.units()) {
            result.add(unit.name() + "=" + unit.factor());
        }
        return List.copyOf(result);
    }

    @NotNull
    private static String position(@NotNull final String source, @NotNull final Diagnostic diagnostic) {
        final int offset = Objects.requireNonNull(diagnostic.anchorSpan(), "anchor span").range().start();
        int line = 1;
        int column = 1;
        for (int index = 0; index < offset; index++) {
            if (source.charAt(index) == '\n') {
                line++;
                column = 1;
            } else {
                column++;
            }
        }
        return line + ":" + column;
    }

    /**
     * Converts a positive index to an ASCII-letter unit name.
     *
     * @param index positive source-order index
     * @return distinct lower-case ASCII identifier outside the reserved-unit set
     */
    @NotNull
    private static String unitName(final int index) {
        int remaining = index;
        final StringBuilder result = new StringBuilder();
        do {
            remaining--;
            result.append((char) ('a' + remaining % 26));
            remaining /= 26;
        } while (remaining > 0);
        return "q" + result.reverse();
    }

    /**
     * Retains one query fixture and result.
     *
     * @param load load fixture
     * @param types quantity query result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Query(@NotNull ModelLoads.Load load, @NotNull QuantityTypes types) {
    }
}
