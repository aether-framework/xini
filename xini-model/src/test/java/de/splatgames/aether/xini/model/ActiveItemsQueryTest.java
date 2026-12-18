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
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.ConditionResult;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the active-items query and its integration with declaration extraction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ActiveItemsQueryTest {

    @Test
    @DisplayName("nested groups retain directive order and separate inactive declarations")
    void nestedGroupsIntegrateWithEntries() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #define ON
                #define N 2
                #if ON && N >= 2
                active = 1
                #if false
                nested_off = 1
                #else
                nested_on = 1
                #endif
                #else
                outer_off = 1
                #endif
                #undef ON
                #ifdef ON
                gone = 1
                #endif
                """);
        final FileKey file = file(load);
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file);
        final List<ConditionResult.Outcome> outcomes = active.conditions().stream()
                .map(ConditionResult::outcome).toList();

        assertAll(
                () -> assertThat(active.isEvaluated()).isTrue(),
                () -> assertThat(outcomes).containsExactly(ConditionResult.Outcome.TAKEN,
                        ConditionResult.Outcome.NOT_TAKEN, ConditionResult.Outcome.TAKEN,
                        ConditionResult.Outcome.NOT_TAKEN, ConditionResult.Outcome.TAKEN),
                () -> assertThat(active.symbols().find("ON")).isEqualTo(SymbolValue.ofBool(true)),
                () -> assertThat(active.symbols().find("N")).isEqualTo(SymbolValue.ofLong(2L)),
                () -> assertThat(entries.paths()).containsExactly(
                        XiniPath.of("active"), XiniPath.of("nested_on"), XiniPath.of("gone")),
                () -> assertThat(entries.inactive()).extracting(Declaration::path).containsExactly(
                        XiniPath.of("nested_off"), XiniPath.of("outer_off")),
                () -> assertThat(entries.declarations()).allMatch(entries::isConditional),
                () -> assertThat(entries.steps()).isEqualTo(5L));
    }

    @Test
    @DisplayName("short-circuiting suppresses undefined symbols but static checking visits every operand")
    void staticCheckingPrecedesShortCircuitEvaluation() {
        final ModelLoads.Load shortCircuit = ModelLoads.load("app.xini", """
                #xini 1
                #if true || UNKNOWN
                a = 1
                #endif
                #if false && OTHER
                b = 1
                #endif
                """);
        final ModelLoads.Load typeError = ModelLoads.load("app.xini", """
                #xini 1
                #if true || 1
                a = 1
                #endif
                """);

        assertAll(
                () -> assertThat(codes(shortCircuit)).doesNotContain("XINI1721", "XINI1722"),
                () -> assertThat(shortCircuit.evaluator().get(XiniModelQueries.ACTIVE_ITEMS,
                                file(shortCircuit)).conditions()).extracting(ConditionResult::outcome)
                        .containsExactly(ConditionResult.Outcome.TAKEN, ConditionResult.Outcome.NOT_TAKEN),
                () -> assertThat(codes(typeError)).contains("XINI1722"),
                () -> assertThat(typeError.evaluator().get(XiniModelQueries.ACTIVE_ITEMS,
                                file(typeError)).conditions()).extracting(ConditionResult::outcome)
                        .containsExactly(ConditionResult.Outcome.ERROR));
    }

    @Test
    @DisplayName("an evaluated undefined symbol makes every branch of its group inactive")
    void dynamicConditionFailurePoisonsTheWholeGroup() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if UNKNOWN
                first = 1
                #elif true
                fallback = 1
                #endif
                """);
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file(load));
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file(load));

        assertAll(
                () -> assertThat(codes(load)).containsExactly("XINI1721"),
                () -> assertThat(active.conditions()).extracting(ConditionResult::outcome)
                        .containsOnly(ConditionResult.Outcome.ERROR),
                () -> assertThat(entries.declarations()).isEmpty(),
                () -> assertThat(entries.inactive()).extracting(Declaration::path)
                        .containsExactly(XiniPath.of("first"), XiniPath.of("fallback")));
    }

    @Test
    @DisplayName("undefined, non-boolean, mismatched, and out-of-range conditions use dedicated codes")
    void conditionFailuresUseDedicatedCodes() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if UNKNOWN
                a = 1
                #endif
                #if 1
                b = 1
                #endif
                #if "x" == 1
                c = 1
                #endif
                #if 9223372036854775808
                d = 1
                #endif
                """);

        assertThat(codes(load)).contains("XINI1721", "XINI1723", "XINI1722", "XINI1724");
    }

    @Test
    @DisplayName("host symbols select conditions and file directives produce a final layer")
    void hostAndFileSymbolsLayerDeterministically() {
        final XiniSymbols symbols = XiniSymbols.of("Linux", "x", 25).toBuilder()
                .define("PROFILE", "prod").define("DEBUG", false).overridable("DEBUG").build();
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #define DEBUG true
                #if PROFILE == "prod" && DEBUG
                selected = 1
                #endif
                """, options -> options.withSymbols(symbols));
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file(load));

        assertAll(
                () -> assertThat(active.conditions()).extracting(ConditionResult::outcome)
                        .containsExactly(ConditionResult.Outcome.TAKEN),
                () -> assertThat(active.symbols().originOf("DEBUG")).isEqualTo(XiniSymbols.Origin.FILE),
                () -> assertThat(active.symbols().find("DEBUG")).isEqualTo(SymbolValue.ofBool(true)));
    }

    @Test
    @DisplayName("host file-layer symbols remain in the evaluated result")
    void hostFileLayerRemainsVisibleAfterEvaluation() {
        final XiniSymbols symbols = XiniSymbols.of("Linux", "amd64", 25)
                .withFileDefinitions(Map.of("F", SymbolValue.ofBool(true)), Set.of("os.name"));
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #define F
                #ifdef F
                x = 1
                #endif
                #ifndef os.name
                y = 1
                #endif
                """, options -> options.withSymbols(symbols));
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file(load));

        assertAll(
                () -> assertThat(active.conditions()).extracting(ConditionResult::outcome)
                        .containsExactly(ConditionResult.Outcome.TAKEN, ConditionResult.Outcome.TAKEN),
                () -> assertThat(codes(load)).contains("XINI1703"),
                () -> assertThat(active.symbols().isDefined("F")).isTrue(),
                () -> assertThat(active.symbols().isDefined("os.name")).isFalse());
    }

    @Test
    @DisplayName("file-defined symbols do not cross include boundaries")
    void fileDefinedSymbolsRemainLocalToEachIncludedFile() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", """
                        #xini 1
                        #define ROOT
                        #include 'included.xini'
                        #ifdef CHILD
                        root_from_include = 1
                        #endif
                        """,
                "included.xini", """
                        #xini 1
                        #define CHILD
                        #ifdef ROOT
                        include_from_root = 1
                        #endif
                        """), "input.xini", options -> options);
        final FileKey root = file(load);
        final FileKey included = new FileKey(load.key(), ResourceId.parse("mem:/included.xini"));
        final ActiveItems rootActive = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, root);
        final ActiveItems includedActive = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, included);

        assertAll(
                () -> assertThat(rootActive.symbols().isDefined("ROOT")).isTrue(),
                () -> assertThat(rootActive.symbols().isDefined("CHILD")).isFalse(),
                () -> assertThat(includedActive.symbols().isDefined("ROOT")).isFalse(),
                () -> assertThat(includedActive.symbols().isDefined("CHILD")).isTrue(),
                () -> assertThat(load.evaluator().get(XiniModelQueries.FILE_ENTRIES, root).declarations()).isEmpty(),
                () -> assertThat(load.evaluator().get(XiniModelQueries.FILE_ENTRIES, included).declarations())
                        .isEmpty());
    }

    @Test
    @DisplayName("INI files return the exact unevaluated host symbol table")
    void iniFilesAreUnevaluated() {
        final XiniSymbols symbols = XiniSymbols.of("Linux", "x", 25).toBuilder().define("HOST").build();
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a = 1\n",
                options -> options.withSymbols(symbols));
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file(load));

        assertAll(
                () -> assertThat(active.isEvaluated()).isFalse(),
                () -> assertThat(active.symbols()).isSameAs(symbols),
                () -> assertThat(active.conditions()).isEmpty(),
                () -> assertThat(active.isActive(1_000)).isTrue());
    }

    @Test
    @DisplayName("marker-less XINI input reports XINI0005 at offset zero")
    void markerLessXiniReportsMissingMarkerAtStart() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#if true\na = 1\n#endif\n");
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI0005"))
                .singleElement().satisfies(diagnostic -> assertThat(diagnostic.anchorSpan().start()).isZero());
    }

    @NotNull
    private static List<String> codes(@NotNull final ModelLoads.Load load) {
        load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file(load));
        return load.evaluator().accumulated(
                        XiniModelQueries.ACTIVE_ITEMS, file(load), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();
    }

    @NotNull
    private static FileKey file(@NotNull final ModelLoads.Load load) {
        return new FileKey(load.key(), load.key().root());
    }
}
