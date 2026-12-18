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

package de.splatgames.aether.xini.model.internal.modifier;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.internal.header.FileGrants;
import de.splatgames.aether.xini.model.internal.merge.LoadPaths;
import de.splatgames.aether.xini.model.internal.merge.ModelQueries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.DeclarationChain;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.support.ProcessorTime;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies override form classification, layer validation, report bounds, and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OverrideRulesTest {

    /**
     * XINI marker shared by matrix fixtures.
     */
    private static final String MARKER = "#xini 1\n";

    @Test
    @DisplayName("current declarations classify as data, computed, or required forms")
    void classifiesCurrentForms() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\ndata = 1\ncomputed = ${ 1 }\nrequired missing: int\n"),
                "input.xini", options -> options);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));

        assertAll(
                () -> assertThat(OverrideRules.Form.values()).containsExactly(
                        OverrideRules.Form.DATA, OverrideRules.Form.COMPUTED, OverrideRules.Form.DECLARATION,
                        OverrideRules.Form.FUNCTION, OverrideRules.Form.WRITING_FUNCTION),
                () -> assertThat(OverrideRules.Form.of(entries.find(XiniPath.of("data")).getFirst()))
                        .isEqualTo(OverrideRules.Form.DATA),
                () -> assertThat(OverrideRules.Form.of(entries.find(XiniPath.of("computed")).getFirst()))
                        .isEqualTo(OverrideRules.Form.COMPUTED),
                () -> assertThat(OverrideRules.Form.of(entries.find(XiniPath.of("missing")).getFirst()))
                        .isEqualTo(OverrideRules.Form.DECLARATION));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("matrixCases")
    @DisplayName("the override permission matrix")
    void appliesEveryPermissionMatrixCell(@NotNull final String name, @NotNull final MatrixRow row,
                                          @NotNull final UpperForm upper,
                                          @NotNull final List<String> expected) {
        final String input = MARKER + "#include 'base.xini'\n" + upper.pattern().formatted(row.path());
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", input,
                "base.xini", MARKER + row.lower(),
                "other.xini", MARKER + "other = 0\n"), "input.xini", options -> options);
        final List<String> actual = load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id())
                .filter(code -> code.startsWith("XINI160"))
                .toList();

        assertThat(actual).as(name).containsExactlyElementsOf(expected);
    }

    /**
     * Enumerates all 15 lower states against the four upper forms in table order.
     *
     * @return sixty literal matrix cases
     */
    @NotNull
    private static Stream<Arguments> matrixCases() {
        final List<UpperForm> upperForms = List.of(
                new UpperForm("data without override", "%s = 2\n"),
                new UpperForm("data with override", "override %s = 2\n"),
                new UpperForm("script without override", "%s = ${ 2 }\n"),
                new UpperForm("script with override", "override %s = ${ 2 }\n"));
        final List<String> none = List.of();
        final List<String> notOpen = List.of("XINI1600");
        final List<String> overrideRequired = List.of("XINI1602");
        final List<String> notOpenAndOverrideRequired = List.of("XINI1600", "XINI1602");
        final List<String> notPermitted = List.of("XINI1603");
        final List<String> sectionFinal = List.of("XINI1604");
        final List<String> overridesNothing = List.of("XINI1601");
        final List<MatrixRow> rows = List.of(
                new MatrixRow("closed data", "value = 1\n", "value",
                        List.of(none, none, notOpenAndOverrideRequired, notOpen)),
                new MatrixRow("open data", "open value = 1\n", "value",
                        List.of(none, none, overrideRequired, none)),
                new MatrixRow("permitted targeted data", "open('input.xini') value = 1\n", "value",
                        List.of(none, none, overrideRequired, none)),
                new MatrixRow("unpermitted targeted data", "open('other.xini') value = 1\n", "value",
                        List.of(notPermitted, notPermitted, notPermitted, notPermitted)),
                new MatrixRow("final data", "final value = 1\n", "value",
                        List.of(notOpen, notOpen, notOpen, notOpen)),
                new MatrixRow("closed script", "value = ${ 1 }\n", "value",
                        List.of(notOpen, notOpen, notOpen, notOpen)),
                new MatrixRow("open script", "open value = ${ 1 }\n", "value",
                        List.of(overrideRequired, none, overrideRequired, none)),
                new MatrixRow("permitted targeted script", "open('input.xini') value = ${ 1 }\n", "value",
                        List.of(overrideRequired, none, overrideRequired, none)),
                new MatrixRow("unpermitted targeted script", "open('other.xini') value = ${ 1 }\n", "value",
                        List.of(notPermitted, notPermitted, notPermitted, notPermitted)),
                new MatrixRow("final script", "final value = ${ 1 }\n", "value",
                        List.of(notOpen, notOpen, notOpen, notOpen)),
                new MatrixRow("required declaration", "required value: int\n", "value",
                        List.of(none, none, notOpen, notOpen)),
                new MatrixRow("open required declaration", "open required value: int\n", "value",
                        List.of(none, none, overrideRequired, none)),
                new MatrixRow("sealed section", "final [s]\n", "s.value",
                        List.of(sectionFinal, sectionFinal, sectionFinal, sectionFinal)),
                new MatrixRow("local in another file", "local value = 1\n", "value",
                        List.of(none, overridesNothing, none, overridesNothing)),
                new MatrixRow("no lower definition", "other = 1\n", "value",
                        List.of(none, overridesNothing, none, overridesNothing)));
        final List<Arguments> cases = new ArrayList<>(rows.size() * upperForms.size());
        for (final MatrixRow row : rows) {
            for (int index = 0; index < upperForms.size(); index++) {
                final UpperForm upper = upperForms.get(index);
                cases.add(Arguments.of(row.name() + " / " + upper.name(), row, upper,
                        row.expected().get(index)));
            }
        }
        return cases.stream();
    }

    @Test
    @DisplayName("a zero report allowance still computes an accepted verdict")
    void zeroReportAllowanceKeepsDecision() {
        final Fixture fixture = fixture("#xini 1\noverride value = 1\n");
        final OverrideRules.Verdict verdict = OverrideRules.decide(Diagnostics.create(),
                List.of(fixture.layer()), fixture.context(), 0);

        assertAll(
                () -> assertThat(verdict.acceptedLayerIndexes()).containsExactly(0),
                () -> assertThat(verdict.refusedRepresentatives()).isEmpty(),
                () -> assertThat(verdict.emittedReportCount()).isZero());
    }

    @Test
    @DisplayName("a one-report allowance retains the first matrix refusal")
    void reportAllowanceRetainsFirstMatrixRefusal() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'middle.xini'\nvalue = ${ 3 }\n",
                "middle.xini", MARKER + "#include 'base.xini'\nvalue = ${ 2 }\n",
                "base.xini", MARKER + "value = 1\n"), "input.xini", options -> options);
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final XiniPath path = XiniPath.of("value");
        final List<OverrideRules.Layer> layers = new ArrayList<>();
        for (int rank = 0; rank < graph.documents().size(); rank++) {
            final XiniDocument document = graph.documents().get(rank);
            final Declaration declaration = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(load.key(), document.image().resource())).find(path).getFirst();
            layers.add(new OverrideRules.Layer(rank, document, List.of(declaration), declaration,
                    OverrideRules.Form.of(declaration)));
        }
        final OverrideRules.Context context = new OverrideRules.Context(graph,
                load.evaluator().get(ModelQueries.LOAD_PATHS, load.key()), ModuleTable::empty,
                ignored -> FileGrants.empty(), de.splatgames.aether.nodes.control.Cancellation.NONE);
        final Diagnostics capped = Diagnostics.create();
        final OverrideRules.Verdict cappedVerdict = OverrideRules.decide(capped, layers, context, 1);
        final Diagnostics unrestricted = Diagnostics.create();
        final OverrideRules.Verdict unrestrictedVerdict = OverrideRules.decide(unrestricted, layers, context, 4);

        assertAll(
                () -> assertThat(cappedVerdict.emittedReportCount()).isEqualTo(1),
                () -> assertThat(cappedVerdict.refusedRepresentatives()).hasSize(2),
                () -> assertThat(capped.finish()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1600"),
                () -> assertThat(unrestrictedVerdict.emittedReportCount()).isEqualTo(4),
                () -> assertThat(unrestricted.finish()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1600", "XINI1602", "XINI1600", "XINI1602"));
    }

    @Test
    @DisplayName("override evaluation observes a cancelled token before the first layer")
    void cancellationStopsEvaluation() {
        final Fixture fixture = fixture("#xini 1\nvalue = 1\n");
        final CancellationSource cancellation = CancellationSource.create();
        cancellation.cancel();
        final OverrideRules.Context cancelled = new OverrideRules.Context(fixture.context().graph(),
                fixture.context().paths(), fixture.context().moduleTable(), fixture.context().grants(),
                cancellation.token());

        assertThatThrownBy(() -> OverrideRules.decide(Diagnostics.create(),
                List.of(fixture.layer()), cancelled, 1))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("layers reject empty occurrence lists and missing representatives")
    void validatesLayerShape() {
        final Fixture fixture = fixture("#xini 1\nvalue = 1\n");
        final Declaration declaration = fixture.layer().representative();

        assertAll(
                () -> assertThatThrownBy(() -> new OverrideRules.Layer(0, fixture.layer().document(),
                        List.of(), declaration, OverrideRules.Form.DATA))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new OverrideRules.Layer(0, fixture.layer().document(),
                        List.of(declaration), fixture.other(), OverrideRules.Form.DATA))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("all default file layers complete a checked open override")
    void checkedOpenOverridesCompleteAtDefaultFileLimit() {
        ProcessorTime.within(Duration.ofSeconds(10), () -> {
            final Map<String, String> files = new LinkedHashMap<>();
            final StringBuilder input = new StringBuilder(MARKER);
            for (int index = 0; index < 255; index++) {
                final String name = "layer" + index + ".xini";
                input.append("#include '").append(name).append("'\n");
                files.put(name, MARKER + (index == 0 ? "open value = ${ 1 }\n"
                        : "open override value = ${ 1 }\n"));
            }
            input.append("open override value = ${ 1 }\n");
            files.put("input.xini", input.toString());

            final ModelLoads.Load load = ModelLoads.files(files, "input.xini", options -> options);
            final List<String> codes = load.evaluator().accumulated(
                    XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                    .map(diagnostic -> diagnostic.code().id()).toList();
            final DeclarationChain chain = load.evaluator().get(XiniModelQueries.DECLARATION_CHAIN,
                    new KeyRef(load.key(), XiniPath.of("value")));

            assertAll(
                    () -> assertThat(codes).noneMatch(code -> code.startsWith("XINI160")),
                    () -> assertThat(chain.winner()).isNotNull()
                            .extracting(declaration -> declaration.resource().toString()).isEqualTo("mem:/input.xini"));
        });
    }

    @Test
    @DisplayName("many unmatched overrides honor the configured diagnostic report cap")
    void unmatchedOverridesHonorDiagnosticCap() {
        ProcessorTime.within(Duration.ofSeconds(60), () -> {
            final int keys = 100_000;
            final int reportCap = 128;
            final StringBuilder input = new StringBuilder(MARKER);
            input.append("#include 'base.xini'\n");
            for (int index = 0; index < keys; index++) {
                input.append("override key").append(index).append(" = 1\n");
            }
            final DiagnosticPolicy policy = DiagnosticPolicy.TESTING;
            final ModelLoads.Load load = ModelLoads.files(Map.of(
                    "input.xini", input.toString(), "base.xini", MARKER + "base = 1\n"), "input.xini",
                    options -> options.withLimits(options.limits().withMaxFileBytes(4_000_000)
                            .withMaxTotalBytes(4_000_100).withMaxKeys(reportCap)), policy);
            final List<String> codes = load.evaluator().accumulated(
                    XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                    .map(diagnostic -> diagnostic.code().id()).toList();

            assertAll(
                    () -> assertThat(codes).contains("XINI0040"),
                    () -> assertThat(codes).filteredOn(code -> code.equals("XINI1601")).hasSize(reportCap));
        });
    }

    /**
     * Builds a one-layer decision fixture.
     *
     * @param text complete root text
     * @return layer and context
     */
    @NotNull
    private static Fixture fixture(@NotNull final String text) {
        final ModelLoads.Load load = ModelLoads.files(Map.of("input.xini", text),
                "input.xini", options -> options);
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final XiniDocument document = graph.documents().getFirst();
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final Declaration declaration = entries.declarations().getFirst();
        final Declaration other = declaration.withValue(XiniValue.of("different"));
        final LoadPaths paths = new LoadPaths(List.of(declaration.path()),
                Map.of(declaration.path(), new int[]{0}), false);
        final OverrideRules.Layer layer = new OverrideRules.Layer(0, document, List.of(declaration), declaration,
                OverrideRules.Form.of(declaration));
        final OverrideRules.Context context = new OverrideRules.Context(graph, paths, ModuleTable::empty,
                ignored -> FileGrants.empty(), de.splatgames.aether.nodes.control.Cancellation.NONE);
        return new Fixture(layer, other, context);
    }

    /**
     * Describes one lower-state row and its four literal expected code lists.
     *
     * @param name display name
     * @param lower lower file body
     * @param path overridden path text
     * @param expected expected codes by upper form
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record MatrixRow(@NotNull String name, @NotNull String lower, @NotNull String path,
                     @NotNull List<List<String>> expected) {
    }

    /**
     * Describes one upper form as a path-formatting source pattern.
     *
     * @param name display name
     * @param pattern source pattern with one path placeholder
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record UpperForm(@NotNull String name, @NotNull String pattern) {
    }

    /**
     * Holds one decision layer, a structurally separate declaration, and its context.
     *
     * @param layer decision layer
     * @param other declaration not in the layer list
     * @param context decision context
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull OverrideRules.Layer layer, @NotNull Declaration other,
                           @NotNull OverrideRules.Context context) {
    }
}
