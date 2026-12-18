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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.support.ProcessorTime;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies scalar and iterative composite inference from parsed value views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueInferenceTest {

    @Test
    @DisplayName("the language inference table remains executable data")
    void inferenceTable() throws IOException {
        final Path table = Path.of("src/test/resources/de/splatgames/aether/xini/model/value/inference/table.tsv");
        final List<String> lines = Files.readAllLines(table);
        assertThat(lines).hasSize(60);
        for (int index = 1; index < lines.size(); index++) {
            final String[] columns = lines.get(index).split("\\t", -1);
            if (columns[2].equals("-")) {
                continue;
            }
            final InferredValue inferred = columns[0].equals("32")
                    ? ValueInference.inferBare("", "empty =".length()) : infer(columns[1]);
            assertAll(columns[0],
                    () -> assertThat(inferred.form().name()).isEqualTo(columns[2]),
                    () -> assertThat(inferred.status().name()).isEqualTo(columns[3]),
                    () -> assertThat(inferred.value() == null ? "-" : inferred.value().kind().name())
                            .isEqualTo(columns[4]),
                    () -> assertThat(inferred.value() == null ? "-" : inferred.value().type().name())
                            .isEqualTo(columns[5]),
                    () -> assertThat(inferred.value() == null ? "-" : String.valueOf(inferred.value().toJava()))
                            .isEqualTo(columns[6]),
                    () -> assertThat(inferred.value() == null ? "-" : inferred.value().text())
                            .isEqualTo(columns[7]),
                    () -> assertThat(inferred.findings().isEmpty() ? "-" : inferred.findings().stream()
                            .map(finding -> finding.literal() == null ? finding.kind().name()
                                    : finding.literal().kind().name())
                            .collect(Collectors.joining(","))).isEqualTo(columns[8]));
        }
    }

    @Test
    @DisplayName("list inference table remains executable data")
    void listTable() throws IOException {
        assertCompositeTable("composites/lists.tsv");
    }

    @Test
    @DisplayName("map inference table remains executable data")
    void mapTable() throws IOException {
        assertCompositeTable("composites/maps.tsv");
    }

    @Test
    @DisplayName("bare and string roots retain exact source coordinates")
    void infersScalars() {
        final InferredValue integer = infer("answer = 42");
        final InferredValue string = infer("name = \"a\\tb\"");

        assertAll(
                () -> assertThat(integer.value()).isNotNull().extracting(XiniValue::toJava).isEqualTo(42),
                () -> assertThat(integer.literal()).isNotNull(),
                () -> assertThat(string.status()).isEqualTo(InferredValue.Status.VALUE),
                () -> assertThat(string.value()).isNotNull().extracting(XiniValue::toJava).isEqualTo("a\tb"));
    }

    @Test
    @DisplayName("lists infer one common numeric type and retain source only at their root")
    void infersLists() {
        final InferredValue inferred = infer("ports = [80, 443, 8080L]");
        final XiniValue.ListValue list = (XiniValue.ListValue) inferred.value();

        assertAll(
                () -> assertThat(list.type()).isEqualTo(XiniType.listOf(XiniType.LONG)),
                () -> assertThat(list.toJava()).isEqualTo(List.of(80L, 443L, 8080L)),
                () -> assertThat(list.sourceText()).isEqualTo("[80, 443, 8080L]"),
                () -> assertThat(inferred.steps()).isEqualTo(4));
    }

    @Test
    @DisplayName("nested composites are homogeneous and do not retain nested source text")
    void infersNestedComposites() {
        final InferredValue inferred = infer("matrix = [[1], []]");
        final XiniValue.ListValue root = (XiniValue.ListValue) inferred.value();
        final XiniValue.ListValue nested = (XiniValue.ListValue) root.elements().getFirst();

        assertAll(
                () -> assertThat(root.type()).isEqualTo(XiniType.listOf(XiniType.listOf(XiniType.INT))),
                () -> assertThat(root.sourceText()).isEqualTo("[[1], []]"),
                () -> assertThat(nested.sourceText()).isNull());
    }

    @Test
    @DisplayName("maps decode keys preserve insertion order and adapt values")
    void infersMaps() {
        final InferredValue inferred = infer("m = { \"a\\tb\" = 1, raw = 2L }");
        final XiniValue.MapValue map = (XiniValue.MapValue) inferred.value();

        assertAll(
                () -> assertThat(map.type()).isEqualTo(XiniType.mapOf(XiniType.LONG)),
                () -> assertThat(map.toJava()).isEqualTo(Map.of("a\tb", 1L, "raw", 2L)),
                () -> assertThat(map.entries().keySet()).containsExactly("a\tb", "raw"));
    }

    @Test
    @DisplayName("bare composite elements are rejected at their exact range")
    void rejectsBareElements() {
        final InferredValue inferred = infer("tags = [alpha, \"b\"]");
        final ValueFinding finding = inferred.findings().getFirst();

        assertAll(
                () -> assertThat(inferred.status()).isEqualTo(InferredValue.Status.REJECTED),
                () -> assertThat(inferred.value()).isNull(),
                () -> assertThat(finding.kind()).isEqualTo(ValueFinding.Kind.BARE_ELEMENT),
                () -> assertThat(finding).extracting(ValueFinding::start, ValueFinding::end)
                        .containsExactly(8, 13));
    }

    @Test
    @DisplayName("context-free composite inference defers complete unit-shaped elements")
    void defersUnitShapedElements() {
        final InferredValue units = infer("x = [20t, 2sec]");
        final InferredValue mixed = infer("x = [a, 20t]");
        final InferredValue nonShape = infer("x = [2u8]");

        assertAll(
                () -> assertThat(units.status()).isEqualTo(InferredValue.Status.REJECTED),
                () -> assertThat(units.hasDeferredUnits()).isTrue(),
                () -> assertThat(units.findings()).extracting(ValueFinding::kind)
                        .containsExactly(ValueFinding.Kind.UNIT_ELEMENT, ValueFinding.Kind.UNIT_ELEMENT),
                () -> assertThat(mixed.findings()).extracting(ValueFinding::kind)
                        .containsExactly(ValueFinding.Kind.BARE_ELEMENT, ValueFinding.Kind.UNIT_ELEMENT),
                () -> assertThat(nonShape.hasDeferredUnits()).isFalse(),
                () -> assertThat(nonShape.findings()).extracting(ValueFinding::kind)
                        .containsExactly(ValueFinding.Kind.BARE_ELEMENT));
    }

    @Test
    @DisplayName("declared composite inference reads quantity leaves and retains source text")
    void infersDeclaredQuantityElements() {
        final XiniType ticks = ticks();
        final InferredValue inferred = ValueInference.infer(value("x = [20t, 2sec]"),
                XiniType.listOf(ticks), Cancellation.NONE);
        final XiniValue.ListValue list = (XiniValue.ListValue) inferred.value();

        assertAll(
                () -> assertThat(inferred.status()).isEqualTo(InferredValue.Status.VALUE),
                () -> assertThat(inferred.hasDeferredUnits()).isTrue(),
                () -> assertThat(inferred.elementFailures()).isEmpty(),
                () -> assertThat(list.type()).isEqualTo(XiniType.listOf(ticks)),
                () -> assertThat(list.elements()).extracting(element ->
                        ((XiniValue.Quantity) element).value().count()).containsExactly(20L, 40L),
                () -> assertThat(list.elements()).extracting(XiniValue::sourceText)
                        .containsExactly("20t", "2sec"));
    }

    @Test
    @DisplayName("declared nested composites join empty and populated quantity children")
    void joinsEmptyNestedQuantityComposites() {
        final XiniType ticks = ticks();
        final InferredValue lists = ValueInference.infer(value("x = [[1t], []]"),
                XiniType.listOf(XiniType.listOf(ticks)), Cancellation.NONE);
        final InferredValue maps = ValueInference.infer(value("x = { a = [1t], b = [] }"),
                XiniType.mapOf(XiniType.listOf(ticks)), Cancellation.NONE);
        final InferredValue mapElements = ValueInference.infer(value("x = [{}, { a = 1t }]"),
                XiniType.listOf(XiniType.mapOf(ticks)), Cancellation.NONE);

        assertAll(
                () -> assertThat(lists.status()).isEqualTo(InferredValue.Status.VALUE),
                () -> assertThat(maps.status()).isEqualTo(InferredValue.Status.VALUE),
                () -> assertThat(mapElements.status()).isEqualTo(InferredValue.Status.VALUE));
    }

    @Test
    @DisplayName("declared composite inference retains ordinary mismatch findings without unit elements")
    void rejectsOrdinaryMismatchInDeclaredPass() {
        final InferredValue inferred = ValueInference.infer(value("x = [1, true]"),
                XiniType.listOf(ticks()), Cancellation.NONE);

        assertAll(
                () -> assertThat(inferred.status()).isEqualTo(InferredValue.Status.REJECTED),
                () -> assertThat(inferred.hasDeferredUnits()).isFalse(),
                () -> assertThat(inferred.findings()).extracting(ValueFinding::kind)
                        .containsExactly(ValueFinding.Kind.ELEMENT_TYPE_MISMATCH));
    }

    @Test
    @DisplayName("declared composite inference retains deferred and positioned failures")
    void rejectsDeclaredQuantityElements() {
        final XiniType ticks = ticks();
        final InferredValue underInt = ValueInference.infer(value("x = [20t]"),
                XiniType.listOf(XiniType.INT), Cancellation.NONE);
        final String unknownLine = "x = [20t, 5hp]";
        final InferredValue unknown = ValueInference.infer(value(unknownLine),
                XiniType.listOf(ticks), Cancellation.NONE);
        final InferredValue mismatch = ValueInference.infer(value("x = [20t, 1]"),
                XiniType.listOf(ticks), Cancellation.NONE);
        final ElementConformance failure = unknown.elementFailures().getFirst();

        assertAll(
                () -> assertThat(underInt.findings()).extracting(ValueFinding::kind)
                        .containsExactly(ValueFinding.Kind.UNIT_ELEMENT),
                () -> assertThat(unknown.findings()).isEmpty(),
                () -> assertThat(unknown.elementFailures()).hasSize(1),
                () -> assertThat(failure.start()).isEqualTo(unknownLine.indexOf("5hp")),
                () -> assertThat(failure.end()).isEqualTo(unknownLine.indexOf("5hp") + 3),
                () -> assertThat(failure.conformance().outcome()).isEqualTo(Conformance.Outcome.UNKNOWN_UNIT),
                () -> assertThat(mismatch.findings()).extracting(ValueFinding::kind)
                        .containsExactly(ValueFinding.Kind.ELEMENT_TYPE_MISMATCH));
    }

    @Test
    @DisplayName("deferred-unit marker survives finding truncation")
    void retainsDeferredMarkerAfterFindingCap() {
        final StringBuilder line = new StringBuilder("x = [");
        for (int index = 0; index < 300; index++) {
            if (index != 0) {
                line.append(',');
            }
            line.append("1t");
        }
        line.append(']');
        final InferredValue inferred = infer(line.toString());

        assertAll(
                () -> assertThat(inferred.findings()).hasSize(ValueInference.MAX_FINDINGS),
                () -> assertThat(inferred.findingsTruncated()).isTrue(),
                () -> assertThat(inferred.hasDeferredUnits()).isTrue());
    }

    @Test
    @DisplayName("integer ranges without a common integer type reject at the later integer")
    void rejectsIncompatibleIntegerRanges() {
        final InferredValue flat = infer("x = [-1, 18446744073709551615]");
        final InferredValue nested = infer("x = [[-1, 18446744073709551615]]");
        final InferredValue withReal = infer("x = [-1, 18446744073709551615, 2.5]");
        final InferredValue withLong = infer("x = [-1, 9223372036854775808, 1L]");
        final List<InferredValue> rejecting = List.of(flat, nested, withReal, withLong);
        final ValueFinding flatFinding = flat.findings().getFirst();
        final ValueFinding nestedFinding = nested.findings().getFirst();

        assertAll(
                () -> assertThat(rejecting).allSatisfy(value -> assertThat(value.status())
                        .isEqualTo(InferredValue.Status.REJECTED)),
                () -> assertThat(flatFinding).extracting(ValueFinding::kind, ValueFinding::first, ValueFinding::second)
                        .containsExactly(ValueFinding.Kind.ELEMENT_TYPE_MISMATCH, "int", "u64"),
                () -> assertThat(flatFinding).extracting(ValueFinding::start, ValueFinding::end,
                        ValueFinding::relatedStart, ValueFinding::relatedEnd).containsExactly(9, 29, 5, 7),
                () -> assertThat(nestedFinding).extracting(ValueFinding::kind, ValueFinding::first,
                        ValueFinding::second).containsExactly(ValueFinding.Kind.ELEMENT_TYPE_MISMATCH, "int", "u64"),
                () -> assertThat(nestedFinding).extracting(ValueFinding::start, ValueFinding::end,
                        ValueFinding::relatedStart, ValueFinding::relatedEnd).containsExactly(10, 30, 6, 8));
    }

    @Test
    @DisplayName("mismatched element types report the first and conflicting elements")
    void rejectsTypeMismatch() {
        final InferredValue inferred = infer("items = [1, true]");
        final ValueFinding finding = inferred.findings().getFirst();

        assertAll(
                () -> assertThat(finding.kind()).isEqualTo(ValueFinding.Kind.ELEMENT_TYPE_MISMATCH),
                () -> assertThat(finding.first()).isEqualTo("int"),
                () -> assertThat(finding.second()).isEqualTo("boolean"),
                () -> assertThat(finding.hasRelated()).isTrue());
    }

    @Test
    @DisplayName("duplicate map keys compare exact decoded UTF-16 text")
    void rejectsDuplicateKeys() {
        final InferredValue inferred = infer("m = { \"a\" = 1, 'a' = 2 }");
        final ValueFinding finding = inferred.findings().getFirst();

        assertAll(
                () -> assertThat(inferred.status()).isEqualTo(InferredValue.Status.REJECTED),
                () -> assertThat(finding.kind()).isEqualTo(ValueFinding.Kind.DUPLICATE_MAP_KEY),
                () -> assertThat(finding.first()).isEqualTo("a"),
                () -> assertThat(finding.hasRelated()).isTrue());
    }

    @Test
    @DisplayName("empty composites use string defaults")
    void infersEmptyDefaults() {
        final InferredValue list = infer("x = []");
        final InferredValue map = infer("x = {}");

        assertAll(
                () -> assertThat(list.value()).isNotNull().extracting(XiniValue::type)
                        .isEqualTo(XiniType.listOf(XiniType.STRING)),
                () -> assertThat(map.value()).isNotNull().extracting(XiniValue::type)
                        .isEqualTo(XiniType.mapOf(XiniType.STRING)));
    }

    @Test
    @DisplayName("damaged composite syntax returns syntax status instead of throwing")
    void handlesDamagedSyntax() {
        final InferredValue inferred = infer("x = [1, 2");

        assertAll(
                () -> assertThat(inferred.status()).isEqualTo(InferredValue.Status.SYNTAX),
                () -> assertThat(inferred.value()).isNull());
    }

    @Test
    @DisplayName("numeric adaptation boundaries retain their classified meanings")
    void preservesNumericBoundaryMeanings() {
        final List<InferredValue> inferred = List.of(
                infer("x = [0x10, 1F]"),
                infer("x = [0.1, 1F]"),
                infer("x = [NaN, 1F]"),
                infer("x = [16777216, 1F]"),
                infer("x = [2026-10-06, 12:30]"));

        assertAll(
                () -> assertThat(inferred.subList(0, 4)).allSatisfy(value -> assertThat(value.status())
                        .isEqualTo(InferredValue.Status.VALUE)),
                () -> assertThat(inferred.get(0).value()).isNotNull().extracting(XiniValue::toJava)
                        .isEqualTo(List.of(16.0F, 1.0F)),
                () -> assertThat(inferred.get(4).status()).isEqualTo(InferredValue.Status.REJECTED),
                () -> assertThat(inferred.get(4).findings()).extracting(ValueFinding::kind)
                        .containsExactly(ValueFinding.Kind.ELEMENT_TYPE_MISMATCH));
    }

    @Test
    @DisplayName("recovered composite syntax remains silent in the model")
    void leavesDamagedCompositeDiagnosticsToTheParser() {
        final List<String> sources = List.of("x = [\"a\" \"b\"]", "x = [1}", "x = [,]", "x = [1,,2]",
                "x = { a: 1 }");

        for (final String source : sources) {
            final InferredValue inferred = infer(source);
            assertAll(source,
                    () -> assertThat(inferred.status()).isEqualTo(InferredValue.Status.SYNTAX),
                    () -> assertThat(inferred.findings()).isEmpty());
        }
    }

    @Test
    @DisplayName("finding retention is capped at 256 observations")
    void capsFindings() {
        final StringBuilder line = new StringBuilder("x = [");
        for (int index = 0; index < 100_000; index++) {
            if (index != 0) {
                line.append(',');
            }
            line.append('a');
        }
        line.append(']');
        final InferredValue inferred = infer(line.toString());

        assertAll(
                () -> assertThat(inferred.status()).isEqualTo(InferredValue.Status.REJECTED),
                () -> assertThat(inferred.findings()).hasSize(ValueInference.MAX_FINDINGS),
                () -> assertThat(inferred.findingsTruncated()).isTrue(),
                () -> assertThat(inferred.steps()).isEqualTo(100_001L));
    }

    @Test
    @DisplayName("retained findings include an error when truncation drops later findings")
    void retainsErrorFindingAfterLints() {
        final StringBuilder line = new StringBuilder("x = [");
        for (int index = 0; index < 300; index++) {
            if (index != 0) {
                line.append(',');
            }
            line.append("5l");
        }
        line.append(",alpha]");

        final InferredValue inferred = infer(line.toString());

        assertAll(
                () -> assertThat(inferred.status()).isEqualTo(InferredValue.Status.REJECTED),
                () -> assertThat(inferred.findingsTruncated()).isTrue(),
                () -> assertThat(inferred.findings()).anyMatch(ValueFinding::isError));
    }

    @Test
    @DisplayName("a truncated interpolation prefix does not hide an escape error")
    void rejectsEscapeErrorAfterInterpolationFindings() {
        final InferredValue inferred = infer("x = \"\\{\\{\\{\\{\\{\\{\\{\\{\\q\"");

        assertAll(
                () -> assertThat(inferred.status()).isEqualTo(InferredValue.Status.REJECTED),
                () -> assertThat(inferred.findingsTruncated()).isTrue(),
                () -> assertThat(inferred.findings()).anyMatch(ValueFinding::isError));
    }

    @Test
    @DisplayName("maximum-depth inference runs on a 256 KiB stack")
    void handlesDeepNesting() {
        final StringBuilder line = new StringBuilder("x = ");
        line.append("[".repeat(512)).append('1').append("]".repeat(512));
        final XiniLanguage language = XiniLanguage.xini(XiniParseOptions.defaults().withLimits(
                SyntaxLimits.defaults().withMaxNesting(512)));
        final AtomicReference<InferredValue> result = new AtomicReference<>();
        // only the inference is bound to the small stack; parsing to the ceiling needs a larger one
        final AtomicReference<ValueView> parsed = new AtomicReference<>();
        ProcessorTime.within(Duration.ofSeconds(10), 16L * 1_024L * 1_024L,
                () -> parsed.set(value(line.toString(), language)));

        ProcessorTime.within(Duration.ofSeconds(10), 256 * 1_024L,
                () -> result.set(ValueInference.infer(parsed.get())));

        assertThat(result.get()).isNotNull().extracting(InferredValue::status)
                .isEqualTo(InferredValue.Status.VALUE);
    }

    @Test
    @DisplayName("composite inference observes immediate and periodic cancellation")
    void observesCancellation() {
        final ValueView small = value("x = [1]");
        final StringBuilder line = new StringBuilder("x = [");
        for (int index = 0; index < 10_000; index++) {
            if (index != 0) {
                line.append(',');
            }
            line.append(index);
        }
        line.append(']');
        final ValueView large = value(line.toString());
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation thirdPoll = () -> polls.incrementAndGet() >= 3;

        assertAll(
                () -> assertThatThrownBy(() -> ValueInference.infer(small, () -> true))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> ValueInference.infer(large, thirdPoll))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(polls.get()).isEqualTo(3));
    }

    @Test
    @DisplayName("composite shape and value passes observe cancellation after source scanning")
    void observesCancellationDuringCompositePasses() {
        final StringBuilder line = new StringBuilder("x = [");
        for (int index = 0; index < 1_024; index++) {
            if (index != 0) {
                line.append(',');
            }
            line.append('1');
        }
        line.append(']');
        final ValueView value = value(line.toString());
        final int sourcePolls = 1 + (value.syntax().text().length() - 1) / 1_024;
        final AtomicInteger shapePolls = new AtomicInteger();
        final AtomicInteger valuePolls = new AtomicInteger();
        final Cancellation shapeCancellation = () -> shapePolls.incrementAndGet() >= sourcePolls + 2;
        final Cancellation valueCancellation = () -> valuePolls.incrementAndGet() >= sourcePolls + 3;

        assertAll(
                () -> assertThatThrownBy(() -> ValueInference.infer(value, shapeCancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(shapePolls.get()).isEqualTo(sourcePolls + 2),
                () -> assertThatThrownBy(() -> ValueInference.infer(value, valueCancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(valuePolls.get()).isEqualTo(sourcePolls + 3));
    }

    @Test
    @DisplayName("surrogate-pair scans observe cancellation at each bounded interval")
    void observesCancellationDuringSurrogateScan() {
        final ValueView value = value("x = [\"a" + "😀".repeat(2_000) + "\"]");
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation fourthPoll = () -> polls.incrementAndGet() >= 4;

        assertAll(
                () -> assertThatThrownBy(() -> ValueInference.infer(value, fourthPoll))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(polls.get()).isEqualTo(4));
    }

    /**
     * Executes one composite corpus with literal expected type, Java value and finding columns.
     *
     * @param resource resource path below the value-test resource directory
     * @throws IOException if the committed corpus cannot be read
     */
    private static void assertCompositeTable(@NotNull final String resource) throws IOException {
        final Path table = Path.of("src/test/resources/de/splatgames/aether/xini/model/value/" + resource);
        final List<String> lines = Files.readAllLines(table);
        for (int index = 1; index < lines.size(); index++) {
            final String[] columns = lines.get(index).split("\\t", -1);
            assertThat(columns).as("row " + index).hasSize(5);
            final InferredValue inferred = infer(columns[0]);
            final String findings = inferred.findings().isEmpty() ? "-" : inferred.findings().stream()
                    .map(finding -> finding.kind().name()).collect(Collectors.joining(","));
            assertAll(columns[0],
                    () -> assertThat(inferred.status().name()).isEqualTo(columns[1]),
                    () -> assertThat(inferred.value() == null ? "-" : inferred.value().type().name())
                            .isEqualTo(columns[2]),
                    () -> assertThat(inferred.value() == null ? "-" : String.valueOf(inferred.value().toJava()))
                            .isEqualTo(columns[3]),
                    () -> assertThat(findings).isEqualTo(columns[4]));
        }
    }

    @NotNull
    private static InferredValue infer(@NotNull final String line) {
        final ValueView value = value(line);
        return ValueInference.infer(value);
    }

    @NotNull
    private static ValueView value(@NotNull final String line) {
        return value(line, XiniLanguage.xini());
    }

    /**
     * Creates the quantity type used by declared inference cases.
     *
     * @return Ticks quantity type
     */
    @NotNull
    private static XiniType ticks() {
        return XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200)));
    }

    @NotNull
    private static ValueView value(@NotNull final String line, @NotNull final XiniLanguage language) {
        final FileView file = new FileView(language.parse(
                SourceUnit.standalone(SourceText.of("test.xini", line + "\n"))).tree().root());
        final ValueView value = file.rootSection().entries().getFirst().value();
        if (value == null) {
            throw new AssertionError("test entry has no value");
        }
        return value;
    }
}
