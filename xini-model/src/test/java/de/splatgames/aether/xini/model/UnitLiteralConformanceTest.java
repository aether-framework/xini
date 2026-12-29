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
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.DeclarationChain;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.support.ProcessorTime;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies declared unit literals through complete file, chain, and snapshot queries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitLiteralConformanceTest {

    /**
     * Shared quantity declarations whose entry begins on line four.
     */
    @NotNull
    private static final String HEADER = """
            #xini 1
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Health: int { hp = 1, heart = 2hp }
            """;

    @Test
    @DisplayName("scalar unit literals become exact quantities and retain source spelling")
    void conformsScalarUnitLiterals() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder().level("bare-text", LintLevel.WARN).build();
        final ModelLoads.Load load = ModelLoads.load("app.xini", HEADER + """
                respawn: Ticks = 60t
                grace: Ticks = 1minute30sec
                debt: Ticks = -1_000t
                none: Ticks = 0t
                half: Ticks = 0.5sec
                shield: Health = 2.5heart
                spare: Ticks?
                """, policy);
        final XiniResolvedSnapshot snapshot = snapshot(load);
        final XiniValue.Quantity respawn = quantity(snapshot, "respawn");
        final XiniValue.Quantity grace = quantity(snapshot, "grace");
        final XiniValue.Quantity debt = quantity(snapshot, "debt");
        final XiniValue.Quantity none = quantity(snapshot, "none");
        final XiniValue.Quantity half = quantity(snapshot, "half");
        final XiniValue.Quantity shield = quantity(snapshot, "shield");
        final ResolvedEntry spare = Objects.requireNonNull(snapshot.find(XiniPath.of("spare")), "spare");

        assertAll(
                () -> assertQuantity(respawn, 60, "60t"),
                () -> assertQuantity(grace, 1_800, "1minute30sec"),
                () -> assertThat(grace.value().text()).isEqualTo("1minute30sec"),
                () -> assertQuantity(debt, -1_000, "-1_000t"),
                () -> assertQuantity(none, 0, "0t"),
                () -> assertQuantity(half, 10, "0.5sec"),
                () -> assertQuantity(shield, 5, "2.5heart"),
                () -> assertThat(spare.declaredType()).isEqualTo(respawn.type().optional()),
                () -> assertThat(spare.value()).isNull(),
                () -> assertThat(codes(load)).doesNotContain("XINI1031"));
    }

    @Test
    @DisplayName("quantity mismatches distinguish integers, fixed literals, built-ins, strings, and blanks")
    void reportsScalarKindMismatches() {
        final ModelLoads.Load integer = load("x: Ticks = 60\n");
        final ModelLoads.Load fixed = load("x: Ticks = 60L\n");
        final ModelLoads.Load duration = load("x: Ticks = 30s\n");
        final ModelLoads.Load size = load("x: Ticks = 5KB\n");
        final ModelLoads.Load string = load("x: Ticks = \"60t\"\n");
        final ModelLoads.Load raw = load("x: Ticks = '60t'\n");
        final ModelLoads.Load blank = load("x: Ticks = 60 t\n");
        final Diagnostic integerDiagnostic = diagnostic(integer, "XINI1102");
        final Diagnostic fixedDiagnostic = diagnostic(fixed, "XINI1102");

        assertAll(
                () -> assertPosition(integer, integerDiagnostic, 4, 12),
                () -> assertThat(integerDiagnostic.message().toPlainString()).contains("is an integer", "`60`")
                        .doesNotContain("***"),
                () -> assertThat(noteTexts(integerDiagnostic)).contains("write `60t`"),
                () -> assertThat(fixedDiagnostic.message().toPlainString()).contains("is of type `long`", "`60L`"),
                () -> assertThat(noteTexts(fixedDiagnostic)).doesNotContain("write `60t`",
                        "a fixed literal must have the declared type; remove the suffix"),
                () -> assertThat(diagnostic(duration, "XINI1102").message().toPlainString())
                        .contains("is of type `duration`"),
                () -> assertThat(diagnostic(size, "XINI1102").message().toPlainString()).contains("is of type `size`"),
                () -> assertThat(diagnostic(string, "XINI1102").message().toPlainString()).contains("is a string"),
                () -> assertThat(diagnostic(raw, "XINI1102").message().toPlainString()).contains("is a string"),
                () -> assertThat(diagnostic(blank, "XINI1102").message().toPlainString()).contains("is text"));
    }

    @Test
    @DisplayName("a misspelled size near KB suggests the spelling kB, which does not warn")
    void suggestsSiKilobyte() {
        final ModelLoads.Load near = load("x: size = 10KBs\n");
        final ModelLoads.Load binary = load("x: size = 10MiBs\n");

        assertAll(
                () -> assertThat(noteTexts(diagnostic(near, "XINI1102"))).contains("did you mean `10kB`?"),
                () -> assertThat(noteTexts(diagnostic(binary, "XINI1102"))).contains("did you mean `10MiB`?"));
    }

    @Test
    @DisplayName("unknown and malformed units carry deterministic local guidance")
    void reportsUnitGrammarFailures() {
        final ModelLoads.Load wrongCase = load("x: Ticks = 60T\n");
        final ModelLoads.Load otherType = load("x: Ticks = 5hp\n");
        final ModelLoads.Load firstUnknown = load("x: Ticks = 1h30x\n");
        final ModelLoads.Load descending = load("x: Ticks = 30sec1minute\n");
        final ModelLoads.Load repeated = load("x: Ticks = 1t1t\n");
        final ModelLoads.Load fraction = load("x: Ticks = 1.5minute10sec\n");
        final Diagnostic caseDiagnostic = diagnostic(wrongCase, "XINI1129");
        final Diagnostic otherDiagnostic = diagnostic(otherType, "XINI1129");

        assertAll(
                () -> assertPosition(wrongCase, caseDiagnostic, 4, 12),
                () -> assertThat(caseDiagnostic.message().toPlainString()).isEqualTo("`T` is not a unit of `Ticks`"),
                () -> assertThat(noteTexts(caseDiagnostic)).containsExactly(
                        "did you mean `t`?", "the units of `Ticks` are `t`, `sec`, `minute`"),
                () -> assertThat(otherDiagnostic.message().toPlainString()).isEqualTo("`hp` is not a unit of `Ticks`"),
                () -> assertThat(noteTexts(otherDiagnostic)).containsExactly(
                        "`hp` is a unit of `Health`, not of `Ticks`",
                        "the units of `Ticks` are `t`, `sec`, `minute`"),
                () -> assertThat(diagnostic(firstUnknown, "XINI1129").message().toPlainString())
                        .isEqualTo("`h` is not a unit of `Ticks`"),
                () -> assertMalformed(descending, "units must descend"),
                () -> assertMalformed(repeated, "units must descend"),
                () -> assertMalformed(fraction, "only the last amount may have a fraction"));
    }

    @Test
    @DisplayName("quantity exactness and range diagnostics explain their integer carrier")
    void reportsExactnessAndRangeFailures() {
        final ModelLoads.Load halfBase = load("x: Ticks = 0.5t\n");
        final ModelLoads.Load quarterHeart = load("x: Health = 0.25heart\n");
        final ModelLoads.Load healthRange = load("x: Health = 2000000000heart\n");
        final ModelLoads.Load huge = load("x: Ticks = 99999999999999999999999t\n");
        final ModelLoads.Load unsigned = ModelLoads.load("app.xini", """
                #xini 1
                unit P: u8 { p = 1 }
                x: P = -1p
                """);
        final Diagnostic exact = diagnostic(halfBase, "XINI1105");
        final Diagnostic range = diagnostic(healthRange, "XINI1104");

        assertAll(
                () -> assertPosition(halfBase, exact, 4, 12),
                () -> assertThat(exact.message().toPlainString()).contains("`0.5t`", "Ticks"),
                () -> assertThat(noteTexts(exact))
                        .contains("a value of `Ticks` is a whole number of `t`"),
                () -> assertThat(diagnostic(quarterHeart, "XINI1105").message().toPlainString())
                        .contains("`0.25heart`"),
                () -> assertThat(range.message().toPlainString()).contains("`2000000000heart`", "Health"),
                () -> assertThat(noteTexts(range)).contains("the base type of `Health` is `int`"),
                () -> assertThat(diagnostic(huge, "XINI1104").message().toPlainString())
                        .contains("99999999999999999999999t"),
                () -> assertThat(diagnostic(unsigned, "XINI1104").message().toPlainString()).contains("`-1p`"));
    }

    @Test
    @DisplayName("empty quantity entries retain optional omission semantics")
    void reportsEmptyQuantityValues() {
        final ModelLoads.Load required = load("x: Ticks =\n");
        final ModelLoads.Load optionalWithEquals = load("x: Ticks? =\n");
        final ModelLoads.Load optionalWithoutEquals = load("x: Ticks?\n");
        final Diagnostic requiredDiagnostic = diagnostic(required, "XINI1107");
        final Diagnostic optionalDiagnostic = diagnostic(optionalWithEquals, "XINI1107");

        assertAll(
                () -> assertPosition(required, requiredDiagnostic, 4, 1),
                () -> assertThat(noteTexts(requiredDiagnostic))
                        .doesNotContain("to leave the key unset, omit `=`"),
                () -> assertThat(noteTexts(optionalDiagnostic))
                        .contains("to leave the key unset, omit `=`"),
                () -> assertThat(codes(optionalWithoutEquals)).doesNotContain("XINI1107"),
                () -> assertThat(snapshot(optionalWithoutEquals).find(XiniPath.of("x")).value()).isNull());
    }

    @Test
    @DisplayName("symbol references conform without turning exact substitutions into unit text")
    void reportsSymbolReferenceMismatches() {
        final ModelLoads.Load fileSymbol = ModelLoads.load("app.xini", """
                #xini 1
                #define MAX 64
                unit Ticks { t = 1 }
                x: Ticks = ${MAX}
                """);
        final XiniSymbols symbols = XiniSymbols.platform().toBuilder().define("MAX", 64L).build();
        final ModelLoads.Load hostSymbol = ModelLoads.load("app.xini", """
                #xini 1
                unit Ticks { t = 1 }
                x: Ticks = ${MAX}
                """, options -> options.withSymbols(symbols));
        final Diagnostic fileDiagnostic = diagnostic(fileSymbol, "XINI1102");
        final Diagnostic hostDiagnostic = diagnostic(hostSymbol, "XINI1102");

        assertAll(
                () -> assertPosition(fileSymbol, fileDiagnostic, 4, 12),
                () -> assertThat(fileDiagnostic.message().toPlainString()).contains("is an integer", "`64`")
                        .doesNotContain("***"),
                () -> assertThat(noteTexts(fileDiagnostic)).contains("the value is the symbol `MAX`"),
                () -> assertThat(hostDiagnostic.message().toPlainString()).contains("***").doesNotContain("64"),
                () -> assertThat(noteTexts(hostDiagnostic)).contains("the value is the symbol `MAX`"));
    }

    @Test
    @DisplayName("secret scalar and composite failures expose neither spelling nor value positions")
    void masksSecretQuantityFailures() {
        final ModelLoads.Load scalar = load("secret s: Ticks = 60q\n");
        final ModelLoads.Load composite = load("secret waves: List<Ticks> = [20t, 5hp, 6hp]\n");
        final ModelLoads.Load malformed = load("secret malformed: Ticks = 30sec1minute\n");
        final ModelLoads.Load range = load("secret range: Health = 2000000000heart\n");
        final ModelLoads.Load exact = load("secret exact: Ticks = 0.5t\n");
        final Diagnostic scalarDiagnostic = diagnostic(scalar, "XINI1129");
        final List<Diagnostic> compositeDiagnostics = diagnostics(composite).stream()
                .filter(item -> item.code().id().equals("XINI1129")).toList();

        assertAll(
                () -> assertPosition(scalar, scalarDiagnostic, 4, 8),
                () -> assertThat(scalarDiagnostic.message().toPlainString())
                        .isEqualTo("`***` is not a unit of `Ticks`").doesNotContain("60q", "q"),
                () -> assertThat(scalarDiagnostic.notes()).isEmpty(),
                () -> assertThat(compositeDiagnostics).singleElement()
                        .satisfies(item -> assertPosition(composite, item, 4, 8)),
                () -> assertSecretHidden(scalar, "60q", "60", "0q", "q"),
                () -> assertSecretHidden(composite, "[20t, 5hp, 6hp]", "20t", "5hp", "6hp", "hp"),
                () -> assertSecretHidden(malformed, "30sec1minute", "30sec", "minute"),
                () -> assertSecretHidden(range, "2000000000heart", "heart"),
                () -> assertSecretHidden(exact, "0.5t", "0.5"));
    }

    @Test
    @DisplayName("declared lists defer unit leaves and preserve exact element positions")
    void conformsAndRejectsQuantityLists() {
        final ModelLoads.Load success = load("waves: List<Ticks> = [20t, 2sec]\n");
        final XiniValue.ListValue list = (XiniValue.ListValue) snapshot(success)
                .find(XiniPath.of("waves")).value();
        final XiniValue.Quantity first = (XiniValue.Quantity) list.elements().getFirst();
        final XiniValue.Quantity second = (XiniValue.Quantity) list.elements().getLast();
        final ModelLoads.Load unknown = load("waves: List<Ticks> = [20t, 5hp]\n");
        final ModelLoads.Load untyped = load("waves = [20t, 2sec]\n");
        final ModelLoads.Load integer = load("n: List<int> = [20t]\n");
        final ModelLoads.Load mixedInteger = load("waves: List<Ticks> = [20t, 1]\n");
        final ModelLoads.Load mixedString = load("waves: List<Ticks> = [20t, \"x\"]\n");
        final ModelLoads.Load earlyBare = load("waves: List<Ticks> = [a, 20t]\n");
        final Diagnostic mixed = diagnostic(mixedInteger, "XINI1012");

        assertAll(
                () -> assertThat(list.type().name()).isEqualTo("List<Ticks>"),
                () -> assertQuantity(first, 20, "20t"),
                () -> assertQuantity(second, 40, "2sec"),
                () -> assertThat(codes(success)).doesNotContain("XINI1011"),
                () -> assertPosition(unknown, diagnostic(unknown, "XINI1129"), 4, 28),
                () -> assertThat(snapshot(unknown).find(XiniPath.of("waves"))).isNull(),
                () -> assertThat(diagnostics(untyped)).filteredOn(item -> item.code().id().equals("XINI1011"))
                        .extracting(item -> position(untyped, item)).containsExactly("4:10", "4:15"),
                () -> assertPosition(integer, diagnostic(integer, "XINI1011"), 4, 17),
                () -> assertPosition(mixedInteger, mixed, 4, 28),
                () -> assertThat(mixed.labels()).hasSize(2),
                () -> assertThat(codes(mixedInteger)).doesNotContain("XINI1011"),
                () -> assertPosition(mixedString, diagnostic(mixedString, "XINI1012"), 4, 28),
                () -> assertThat(diagnostics(earlyBare)).filteredOn(item -> item.code().id().equals("XINI1011"))
                        .singleElement().satisfies(item -> assertPosition(earlyBare, item, 4, 23)));
    }

    @Test
    @DisplayName("conformed deferred composites retain source order and declaration semantics")
    void retainsConformedDeferredCompositeOccurrences() {
        final ModelLoads.Load load = load("""
                x: List<Ticks> = [20t]
                x = [40t]
                """);
        final DeclarationChain chain = load.evaluator().get(
                XiniModelQueries.DECLARATION_CHAIN, new KeyRef(load.key(), XiniPath.of("x")));
        final XiniValue.ListValue winner = (XiniValue.ListValue) snapshot(load).find(XiniPath.of("x")).value();

        assertAll(
                () -> assertThat(codes(load)).contains("XINI1201"),
                () -> assertThat(chain.occurrences()).hasSize(2),
                () -> assertThat(chain.occurrences()).extracting(Declaration::ordinal).containsExactly(0, 1),
                () -> assertThat(((XiniValue.ListValue) chain.occurrences().getFirst().value()).elements())
                        .extracting(item -> ((XiniValue.Quantity) item).value().count()).containsExactly(20L),
                () -> assertThat(winner.elements()).extracting(item -> ((XiniValue.Quantity) item).value().count())
                        .containsExactly(40L));
    }

    @Test
    @DisplayName("conformed deferred composites obey cross-file protection and required rules")
    void appliesDeferredCompositeDeclarationRules() {
        final ModelLoads.Load finalKey = ModelLoads.files(Map.of(
                "a.xini", """
                        #xini 1
                        #include 'b.xini'
                        unit Ticks { t = 1 }
                        x = [2t]
                        """,
                "b.xini", "#xini 1\nunit Ticks { t = 1 }\nfinal x: List<Ticks> = [1t]\n"),
                "a.xini", options -> options);
        final ModelLoads.Load override = load("override x: List<Ticks> = [1t]\n");
        final ModelLoads.Load required = load("""
                required x: List<Ticks>
                x = [1t]
                """);
        final ModelLoads.Load finalSection = ModelLoads.files(Map.of(
                "a.xini", """
                        #xini 1
                        #include 'b.xini'
                        unit Ticks { t = 1 }
                        [s]
                        x: List<Ticks> = [1t]
                        """,
                "b.xini", "#xini 1\nfinal [s]\n"), "a.xini", options -> options);

        assertAll(
                () -> assertThat(codes(finalKey)).contains("XINI1600"),
                () -> assertThat(codes(override)).contains("XINI1601"),
                () -> assertThat(codes(required)).doesNotContain("XINI1310", "XINI1311"),
                () -> assertThat(snapshot(required).find(XiniPath.of("x")).value())
                        .isInstanceOf(XiniValue.ListValue.class),
                () -> assertThat(codes(finalSection)).contains("XINI1604"));
    }

    @Test
    @DisplayName("deferred unit composites do not become file entries before conformance")
    @SuppressWarnings("removal")
    void keepsRejectedDeferredCompositesOutOfFileEntries() {
        final ModelLoads.Load deferred = load("waves = [20t, 2sec]\n");
        final ModelLoads.Load ordinary = load("waves = [a]\n");
        final ModelLoads.Load rejectedTyped = load("waves: List<Ticks> = [20t, 5hp]\n");
        final ModelLoads.Load duplicate = load("x = 1\nx = [20t]\n");
        final ModelLoads.Load required = load("required x: List<Ticks> = [a, 5hp]\n");
        final FileKey file = new FileKey(deferred.key(), deferred.key().root());
        final FileEntries entries = deferred.evaluator().get(XiniModelQueries.FILE_ENTRIES, file);

        assertAll(
                () -> assertThat(entries.find(XiniPath.of("waves"))).isEmpty(),
                () -> assertThat(entries.chainFind(XiniPath.of("waves"))).isEmpty(),
                () -> assertThat(snapshot(deferred).find(XiniPath.of("waves"))).isNull(),
                () -> assertThat(snapshot(ordinary).find(XiniPath.of("waves"))).isNull(),
                () -> assertThat(snapshot(rejectedTyped).find(XiniPath.of("waves"))).isNull(),
                () -> assertThat(codes(deferred)).filteredOn(code -> code.equals("XINI1011")).hasSize(2),
                () -> assertThat(codes(duplicate)).doesNotContain("XINI1201"),
                () -> assertThat(snapshot(duplicate).find(XiniPath.of("x")).value()).isInstanceOf(XiniValue.Int.class),
                () -> assertThat(codes(required)).doesNotContain("XINI1310", "XINI1311"));
    }

    @Test
    @DisplayName("deferred inference retains a later bare element after finding truncation")
    void retainsBareElementsAfterDeferredFindingTruncation() {
        final StringBuilder source = new StringBuilder("x: List<Ticks> = [");
        for (int index = 0; index < 300; index++) {
            if (index != 0) {
                source.append(',');
            }
            source.append("1t");
        }
        source.append(",a]\n");
        final ModelLoads.Load load = load(source.toString());

        assertThat(diagnostics(load)).filteredOn(item -> item.code().id().equals("XINI1011"))
                .singleElement().satisfies(item -> assertThat(item.message().toPlainString()).contains("`a`"));
    }

    @Test
    @DisplayName("secret deferred composites report each code once")
    void reportsSecretDeferredCodesOnce() {
        final ModelLoads.Load untyped = load("secret s = [a, 20t]\n");
        final ModelLoads.Load declared = load("secret s: List<int> = [a, 5hp]\n");

        assertAll(
                () -> assertThat(diagnostics(untyped)).filteredOn(item -> item.code().id().equals("XINI1011"))
                        .singleElement(),
                () -> assertThat(diagnostics(declared)).filteredOn(item -> item.code().id().equals("XINI1011"))
                        .singleElement());
    }

    @Test
    @DisplayName("a deferred typed pass does not add a second composite mismatch")
    void doesNotDuplicateDeferredCompositeMismatch() {
        final ModelLoads.Load leadingUnit = load("waves: List<Ticks> = [20t, 1, \"x\"]\n");
        final ModelLoads.Load trailingUnit = load("waves: List<Ticks> = [1, \"x\", 20t]\n");

        assertAll(
                () -> assertThat(diagnostics(leadingUnit)).filteredOn(item -> item.code().id().equals("XINI1012"))
                        .singleElement(),
                () -> assertThat(diagnostics(trailingUnit)).filteredOn(item -> item.code().id().equals("XINI1012"))
                        .singleElement());
    }

    @Test
    @DisplayName("quantity spelling guidance contains only a valid decimal unit literal")
    void omitsInvalidRadixQuantityGuidance() {
        final ModelLoads.Load hexadecimal = load("x: Ticks = 0x3C\n");
        final ModelLoads.Load binary = load("x: Ticks = 0b11\n");

        assertAll(
                () -> assertThat(noteTexts(diagnostic(hexadecimal, "XINI1102"))).doesNotContain("write `0x3Ct`"),
                () -> assertThat(noteTexts(diagnostic(binary, "XINI1102"))).doesNotContain("write `0b11t`"));
    }

    @Test
    @DisplayName("an untyped deferred pass does not replay an ordinary element mismatch")
    void doesNotDuplicateUntypedMismatch() {
        final ModelLoads.Load load = load("x = [1, true, 20t]\n");
        final List<Diagnostic> diagnostics = diagnostics(load);

        assertAll(
                () -> assertThat(diagnostics).filteredOn(item -> item.code().id().equals("XINI1012"))
                        .singleElement().satisfies(item -> assertPosition(load, item, 4, 9)),
                () -> assertThat(diagnostics).filteredOn(item -> item.code().id().equals("XINI1011"))
                        .singleElement().satisfies(item -> assertPosition(load, item, 4, 15)));
    }

    @Test
    @DisplayName("ordinary composites still fail through whole-value conformance")
    void preservesOrdinaryCompositeConformance() {
        final ModelLoads.Load load = load("waves: List<Ticks> = [1, 2]\n");
        final Diagnostic diagnostic = diagnostic(load, "XINI1102");

        assertAll(
                () -> assertPosition(load, diagnostic, 4, 22),
                () -> assertThat(noteTexts(diagnostic)).contains("in element `[0]`"),
                () -> assertThat(codes(load)).doesNotContain("XINI1011", "XINI1012"));
    }

    @Test
    @DisplayName("empty, optional, nested, and mapped quantity composites retain their shape")
    void conformsCompositeShapes() {
        final ModelLoads.Load load = load("""
                empty: List<Ticks> = []
                optional: List<Ticks?> = [20t]
                costs: Map<string, Health> = { hit = 1heart, fall = 3hp }
                grid: List<List<Ticks>> = [[20t], [1sec]]
                m: Map<string, List<Ticks>> = { a = [1t] }
                """);
        final XiniResolvedSnapshot snapshot = snapshot(load);
        final XiniValue.ListValue empty = (XiniValue.ListValue) snapshot.find(XiniPath.of("empty")).value();
        final XiniValue.ListValue optional = (XiniValue.ListValue) snapshot.find(XiniPath.of("optional")).value();
        final XiniValue.MapValue costs = (XiniValue.MapValue) snapshot.find(XiniPath.of("costs")).value();
        final XiniValue.ListValue grid = (XiniValue.ListValue) snapshot.find(XiniPath.of("grid")).value();
        final XiniValue.MapValue map = (XiniValue.MapValue) snapshot.find(XiniPath.of("m")).value();

        assertAll(
                () -> assertThat(empty.elements()).isEmpty(),
                () -> assertThat(empty.type().name()).isEqualTo("List<Ticks>"),
                () -> assertThat(optional.type().name()).isEqualTo("List<Ticks?>"),
                () -> assertQuantity((XiniValue.Quantity) optional.elements().getFirst(), 20, "20t"),
                () -> assertQuantity((XiniValue.Quantity) costs.entries().get("hit"), 2, "1heart"),
                () -> assertQuantity((XiniValue.Quantity) costs.entries().get("fall"), 3, "3hp"),
                () -> assertQuantity((XiniValue.Quantity) ((XiniValue.ListValue) grid.elements().getFirst())
                        .elements().getFirst(), 20, "20t"),
                () -> assertQuantity((XiniValue.Quantity) ((XiniValue.ListValue) grid.elements().getLast())
                        .elements().getFirst(), 20, "1sec"),
                () -> assertQuantity((XiniValue.Quantity) ((XiniValue.ListValue) map.entries().get("a"))
                        .elements().getFirst(), 1, "1t"),
                () -> assertThat(codes(load)).doesNotContain("XINI1011", "XINI1012", "XINI1102"));
    }

    @Test
    @DisplayName("map quantity failures use the exact value element")
    void reportsMapElementFailure() {
        final ModelLoads.Load load = load(
                "costs: Map<string, Health> = { hit = 1heart, fall = 3t }\n");

        assertAll(
                () -> assertPosition(load, diagnostic(load, "XINI1129"), 4, 53),
                () -> assertThat(codes(load)).doesNotContain("XINI1011"),
                () -> assertThat(snapshot(load).find(XiniPath.of("costs"))).isNull());
    }

    @Test
    @DisplayName("invalid quantity declarations suppress dependent deferred-element diagnostics")
    void suppressesDeferredFailuresForInvalidTypes() {
        final ModelLoads.Load poisoned = ModelLoads.load("app.xini", """
                #xini 1
                unit Bad { t = 2 }
                x: List<Bad> = [20t]
                """);
        final ModelLoads.Load unknown = ModelLoads.load("app.xini", """
                #xini 1
                x: List<Nope> = [20t]
                """);

        assertAll(
                () -> assertThat(codes(poisoned)).containsExactly("XINI1126"),
                () -> assertThat(codes(unknown)).containsExactly("XINI1100"));
    }

    @Test
    @DisplayName("cross-file XINI occurrences conform against the path declaration")
    void conformsCrossFileXiniOccurrences() {
        final ModelLoads.Load scalar = ModelLoads.files(Map.of(
                "a.xini", """
                        #xini 1
                        #include 'b.xini'
                        unit Ticks { t = 1, sec = 20t }
                        open x: Ticks = 60t
                        """,
                "b.xini", "#xini 1\nx = 80t\n"), "a.xini", options -> options);
        final Declaration scalarOccurrence = occurrence(scalar, "x", "b.xini");
        final ModelLoads.Load composite = ModelLoads.files(Map.of(
                "a.xini", """
                        #xini 1
                        #include 'b.xini'
                        unit Ticks { t = 1, sec = 20t }
                        open x: Ticks = 60t
                        """,
                "b.xini", "#xini 1\nx = [80t]\n"), "a.xini", options -> options);
        final DeclarationChain compositeChain = composite.evaluator().get(
                XiniModelQueries.DECLARATION_CHAIN, new KeyRef(composite.key(), XiniPath.of("x")));

        assertAll(
                () -> assertQuantity((XiniValue.Quantity) scalarOccurrence.value(), 80, "80t"),
                () -> assertThat(compositeChain.occurrences()).singleElement().satisfies(item ->
                        assertQuantity((XiniValue.Quantity) item.value(), 60, "60t")),
                () -> assertThat(diagnostics(composite)).filteredOn(item -> item.code().id().equals("XINI1011"))
                        .singleElement().satisfies(item -> assertThat(position(composite, item)).isEqualTo("2:6")));
    }

    @Test
    @DisplayName("included INI text conforms case-exactly against a XINI quantity declaration")
    void conformsIncludedIniOccurrences() {
        final String root = """
                #xini 1
                #include 'b.ini'
                unit Ticks { t = 1, sec = 20t }
                open x: Ticks = 60t
                """;
        final ModelLoads.Load valid = ModelLoads.files(Map.of(
                "a.xini", root, "b.ini", "x = 80t\n"), "a.xini", options -> options);
        final ModelLoads.Load invalid = ModelLoads.files(Map.of(
                "a.xini", root, "b.ini", "x = 80T\n"), "a.xini", options -> options);

        assertAll(
                () -> assertQuantity((XiniValue.Quantity) occurrence(valid, "x", "b.ini").value(), 80, "80t"),
                () -> assertThat(diagnostics(invalid)).filteredOn(item -> item.code().id().equals("XINI1129"))
                        .singleElement().satisfies(item -> assertThat(position(invalid, item)).isEqualTo("1:5")));
    }

    @Test
    @DisplayName("untyped unit-looking text is unchanged in every script mode")
    void leavesUntypedValuesUnchangedAcrossScriptModes() {
        final ModelLoads.Load denied = scriptModeLoad(ScriptMode.DENY);
        final ModelLoads.Load text = scriptModeLoad(ScriptMode.TEXT);
        final ModelLoads.Load allowed = scriptModeLoad(ScriptMode.ALLOW);
        final XiniValue deniedValue = snapshot(denied).find(XiniPath.of("delay")).value();
        final XiniValue textValue = snapshot(text).find(XiniPath.of("delay")).value();
        final XiniValue allowedValue = snapshot(allowed).find(XiniPath.of("delay")).value();

        assertAll(
                () -> assertUntypedUnitText(deniedValue),
                () -> assertUntypedUnitText(textValue),
                () -> assertUntypedUnitText(allowedValue),
                () -> assertThat(textValue).isEqualTo(deniedValue),
                () -> assertThat(allowedValue).isEqualTo(deniedValue));
    }

    @Test
    @DisplayName("loaded quantity values obey strict and lenient conversion boundaries")
    void convertsLoadedQuantityValues() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
                unit Other: long { sec = 1, minute = 30sec }
                grace: Ticks = 1minute30sec
                large: Ticks = 3000000000t
                other: Other = 1sec
                raw = 40t
                upper = 2SEC
                digits = 40
                spaced = " 2sec "
                """);
        final XiniResolvedSnapshot snapshot = snapshot(load);
        final XiniValue grace = snapshot.find(XiniPath.of("grace")).value();
        final XiniValue large = snapshot.find(XiniPath.of("large")).value();
        final XiniType ticks = snapshot.find(XiniPath.of("grace")).declaredType();
        final XiniType other = snapshot.find(XiniPath.of("other")).declaredType();

        assertAll(
                () -> assertConverted(XiniConversion.convert(grace, ticks), XiniQuantity.parse(ticks,
                        "1minute30sec")),
                () -> assertThat(XiniConversion.convert(grace, XiniType.LONG))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConverted(XiniConversion.convert(grace, XiniType.STRING), "1minute30sec"),
                () -> assertConverted(XiniConversion.convertLenient(grace, XiniType.LONG), 1_800L),
                () -> assertThat(XiniConversion.convertLenient(large, XiniType.INT))
                        .isInstanceOf(XiniConversion.OutOfRange.class),
                () -> assertThat(XiniConversion.convertLenient(grace, XiniType.DOUBLE))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertConverted(XiniConversion.convertLenient(grace, other), XiniQuantity.of(other, 60)),
                () -> assertConverted(XiniConversion.convertLenient(
                        snapshot.find(XiniPath.of("raw")).value(), ticks), XiniQuantity.of(ticks, 40)),
                () -> assertConverted(XiniConversion.convertLenient(
                        snapshot.find(XiniPath.of("upper")).value(), ticks), XiniQuantity.of(ticks, 40)),
                () -> assertThat(XiniConversion.convertLenient(snapshot.find(XiniPath.of("digits")).value(), ticks))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertConverted(XiniConversion.convertLenient(
                        snapshot.find(XiniPath.of("spaced")).value(), ticks), XiniQuantity.of(ticks, 40)));
    }

    @Test
    @DisplayName("unknown-unit notes bound long quantity unit lists")
    void boundsUnitListGuidance() {
        final StringBuilder source = new StringBuilder("#xini 1\nunit Many: long { xaa = 1");
        for (int index = 1; index < 20; index++) {
            source.append(", xa").append((char) ('a' + index)).append(" = 2xa")
                    .append((char) ('a' + index - 1));
        }
        source.append(" }\nx: Many = 1missing\n");
        final ModelLoads.Load load = ModelLoads.load("app.xini", source.toString());
        final Diagnostic diagnostic = diagnostic(load, "XINI1129");
        final String list = noteTexts(diagnostic).stream()
                .filter(text -> text.startsWith("the units of `Many` are ")).findFirst().orElseThrow();

        assertAll(
                () -> assertThat(list).contains("`xaa`", "`xap`", ", and 4 more"),
                () -> assertThat(list).doesNotContain("`xaq`", "`xat`"));
    }

    @Test
    @DisplayName("ten thousand declared quantity elements conform within the model test budget")
    void conformsTenThousandElements() {
        ProcessorTime.within(Duration.ofSeconds(20), () -> {
            final StringBuilder source = new StringBuilder(40_100);
            source.append("#xini 1\nunit Ticks { t = 1 }\nxs: List<Ticks> = [");
            for (int index = 0; index < 10_000; index++) {
                if (index != 0) {
                    source.append(',');
                }
                source.append("1t");
            }
            source.append("]\n");
            final ModelLoads.Load load = ModelLoads.load("app.xini", source.toString());
            final XiniValue.ListValue value = (XiniValue.ListValue) snapshot(load).find(XiniPath.of("xs")).value();

            assertAll(
                    () -> assertThat(value.elements()).hasSize(10_000),
                    () -> assertQuantity((XiniValue.Quantity) value.elements().getFirst(), 1, "1t"),
                    () -> assertQuantity((XiniValue.Quantity) value.elements().getLast(), 1, "1t"),
                    () -> assertThat(codes(load)).doesNotContain("XINI1011", "XINI1102"));
        });
    }

    @Test
    @DisplayName("twenty thousand deferred quantity keys resolve within the model test budget")
    void resolvesManyDeferredQuantityKeys() {
        ProcessorTime.within(Duration.ofSeconds(10), () -> {
            final StringBuilder source = new StringBuilder(800_000);
            source.append("#xini 1\nunit Ticks { t = 1 }\n");
            for (int index = 0; index < 20_000; index++) {
                source.append("k").append(index).append(": List<Ticks> = [1t]\n");
            }
            final XiniResolvedSnapshot snapshot = snapshot(ModelLoads.load("app.xini", source.toString()));

            assertAll(
                    () -> assertThat(snapshot.find(XiniPath.of("k0")).value()).isInstanceOf(XiniValue.ListValue.class),
                    () -> assertThat(snapshot.find(XiniPath.of("k19999")).value())
                            .isInstanceOf(XiniValue.ListValue.class));
        });
    }

    @Test
    @DisplayName("marker-less XINI input keeps the missing-version diagnostic at the origin")
    void preservesMarkerlessInputDiagnostic() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "unit Ticks { t = 1 }\nx: Ticks = 60t\n");

        assertAll(
                () -> assertThat(codes(load)).contains("XINI0005"),
                () -> assertPosition(load, diagnostic(load, "XINI0005"), 1, 1));
    }

    /**
     * Loads one entry after the shared quantity header.
     *
     * @param entry source entry text
     * @return model load
     */
    @NotNull
    private static ModelLoads.Load load(@NotNull final String entry) {
        return ModelLoads.load("app.xini", HEADER + entry);
    }

    /**
     * Loads the untyped unit-looking entry under one requested script mode and an allowing host ceiling.
     *
     * @param mode requested mode
     * @return model load
     */
    @NotNull
    private static ModelLoads.Load scriptModeLoad(@NotNull final ScriptMode mode) {
        return ModelLoads.load("app.xini", "#xini 1\n#scripts " + mode.keyword()
                + "\nunit Ticks { t = 1, sec = 20t }\ndelay = 40t\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));
    }

    /**
     * Evaluates and returns a complete resolved snapshot.
     *
     * @param load model load
     * @return resolved snapshot
     */
    @NotNull
    private static XiniResolvedSnapshot snapshot(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
    }

    /**
     * Returns all model-check diagnostics.
     *
     * @param load model load
     * @return diagnostics in source order
     */
    @NotNull
    private static List<Diagnostic> diagnostics(@NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }

    /**
     * Returns model-check code identifiers.
     *
     * @param load model load
     * @return identifiers in report order
     */
    @NotNull
    private static List<String> codes(@NotNull final ModelLoads.Load load) {
        return diagnostics(load).stream().map(item -> item.code().id()).toList();
    }

    /**
     * Finds exactly one diagnostic with an identifier.
     *
     * @param load model load
     * @param code identifier
     * @return unique matching diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final ModelLoads.Load load, @NotNull final String code) {
        final List<Diagnostic> matches = diagnostics(load).stream()
                .filter(item -> item.code().id().equals(code)).toList();
        assertThat(matches).as(code).hasSize(1);
        return matches.getFirst();
    }

    /**
     * Returns one diagnostic's one-based code-point position in its own source unit.
     *
     * @param load owning load
     * @param diagnostic diagnostic to locate
     * @return {@code line:column}
     */
    @NotNull
    private static String position(@NotNull final ModelLoads.Load load, @NotNull final Diagnostic diagnostic) {
        final Span span = Objects.requireNonNull(diagnostic.anchorSpan(), "diagnostic.anchorSpan");
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final var text = graph.sources().unit(span.unit()).text();
        return (text.lines().lineOf(span.start()) + 1) + ":"
                + (text.lines().column(span.start(), ColumnUnit.CODE_POINT) + 1);
    }

    /**
     * Asserts one diagnostic position.
     *
     * @param load owning load
     * @param diagnostic diagnostic to locate
     * @param line expected one-based line
     * @param column expected one-based column
     */
    private static void assertPosition(@NotNull final ModelLoads.Load load, @NotNull final Diagnostic diagnostic,
                                       final int line, final int column) {
        assertThat(position(load, diagnostic)).isEqualTo(line + ":" + column);
    }

    /**
     * Returns flat note and help text in diagnostic order.
     *
     * @param diagnostic diagnostic to inspect
     * @return plain child text
     */
    @NotNull
    private static List<String> noteTexts(@NotNull final Diagnostic diagnostic) {
        return diagnostic.notes().stream().map(note -> note.message().toPlainString()).toList();
    }

    /**
     * Asserts the malformed-unit code and fixed grammar reason.
     *
     * @param load model load
     * @param reason expected reason
     */
    private static void assertMalformed(@NotNull final ModelLoads.Load load, @NotNull final String reason) {
        assertThat(diagnostic(load, "XINI1130").message().toPlainString()).endsWith(": " + reason);
    }

    /**
     * Finds one resolved quantity by path.
     *
     * @param snapshot resolved snapshot
     * @param path single-segment path
     * @return quantity value
     */
    @NotNull
    private static XiniValue.Quantity quantity(@NotNull final XiniResolvedSnapshot snapshot,
                                               @NotNull final String path) {
        return (XiniValue.Quantity) Objects.requireNonNull(snapshot.find(XiniPath.of(path)), path).value();
    }

    /**
     * Asserts exact count and retained source spelling.
     *
     * @param value quantity value
     * @param count expected base-unit count
     * @param source expected retained source text
     */
    private static void assertQuantity(@NotNull final XiniValue.Quantity value, final long count,
                                       @NotNull final String source) {
        assertAll(
                () -> assertThat(value.value().toBigInteger()).isEqualTo(BigInteger.valueOf(count)),
                () -> assertThat(value.sourceText()).isEqualTo(source),
                () -> assertThat(value.text()).isEqualTo(source));
    }

    /**
     * Asserts an unchanged untyped unit-looking text value.
     *
     * @param value resolved value
     */
    private static void assertUntypedUnitText(@NotNull final XiniValue value) {
        assertAll(
                () -> assertThat(value).isInstanceOf(XiniValue.Text.class),
                () -> assertThat(value.type()).isEqualTo(XiniType.STRING),
                () -> assertThat(value.text()).isEqualTo("40t"));
    }

    /**
     * Finds one occurrence by the source resource's file-name suffix.
     *
     * @param load model load
     * @param path single-segment path
     * @param suffix expected source-name suffix
     * @return matching declaration
     */
    @NotNull
    private static Declaration occurrence(@NotNull final ModelLoads.Load load, @NotNull final String path,
                                          @NotNull final String suffix) {
        final DeclarationChain chain = load.evaluator().get(
                XiniModelQueries.DECLARATION_CHAIN, new KeyRef(load.key(), XiniPath.of(path)));
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        return chain.occurrences().stream().filter(declaration -> graph.sources()
                .unit(declaration.keySpan().unit()).text().name().endsWith(suffix)).findFirst().orElseThrow();
    }

    /**
     * Asserts the payload of one successful conversion.
     *
     * @param outcome conversion outcome
     * @param expected expected payload
     */
    private static void assertConverted(@NotNull final XiniConversion.Outcome outcome,
                                        @NotNull final Object expected) {
        assertThat(outcome).isInstanceOf(XiniConversion.Converted.class);
        assertThat(((XiniConversion.Converted) outcome).value()).isEqualTo(expected);
    }

    /**
     * Verifies every textual diagnostic channel and label against one source secret.
     *
     * @param load secret-bearing load
     * @param forbidden source spellings and distinct fragments that must remain hidden
     */
    private static void assertSecretHidden(@NotNull final ModelLoads.Load load,
                                           @NotNull final String @NotNull... forbidden) {
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final List<Span> masks = entries.maskedRanges();
        assertThat(masks).isNotEmpty();
        for (final Diagnostic diagnostic : diagnostics(load)) {
            final List<String> rendered = new ArrayList<>();
            rendered.add(diagnostic.message().toPlainString());
            for (final var label : diagnostic.labels()) {
                if (label.message() != null) {
                    rendered.add(label.message().toPlainString());
                }
                assertOutsideMasks(masks, label.span());
            }
            for (final Note note : diagnostic.notes()) {
                rendered.add(note.message().toPlainString());
                for (final var label : note.labels()) {
                    if (label.message() != null) {
                        rendered.add(label.message().toPlainString());
                    }
                    assertOutsideMasks(masks, label.span());
                }
            }
            for (final String spelling : forbidden) {
                assertThat(rendered).allSatisfy(text -> assertThat(text).doesNotContain(spelling));
            }
        }
    }

    /**
     * Asserts that one label does not intersect any mask in its source unit.
     *
     * @param masks secret source masks
     * @param label diagnostic label span
     */
    private static void assertOutsideMasks(@NotNull final List<Span> masks, @NotNull final Span label) {
        for (final Span mask : masks) {
            if (!mask.unit().equals(label.unit())) {
                continue;
            }
            assertThat(label.end() <= mask.start() || label.start() >= mask.end()).isTrue();
        }
    }
}
