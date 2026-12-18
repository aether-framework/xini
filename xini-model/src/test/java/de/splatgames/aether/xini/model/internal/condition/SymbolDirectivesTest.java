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

package de.splatgames.aether.xini.model.internal.condition;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies file symbol directives, validation order, override grants, placement, and limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SymbolDirectivesTest {

    @ParameterizedTest(name = "{0} reports {1}")
    @CsvSource(delimiter = '|', textBlock = """
            '#define 1X' | XINI1700
            '#define os.x 1' | XINI1701
            '#define F(x) x' | XINI1705
            '#define A B C' | XINI1704
            '#define A B' | XINI1704
            '#define A TRUE' | XINI1704
            '#define A 1.5' | XINI1704
            '#define A 017' | XINI1704
            '#define A 9223372036854775808' | XINI1724
            '#define A "a\\qb"' | XINI1001
            '#undef 1X' | XINI1700
            '#undef java.version' | XINI1703
            '#undef NOPE' | XINI1706
            """)
    @DisplayName("one invalid directive reports its first dedicated problem")
    void invalidDirectivesReportOnePrimaryCode(@NotNull final String directive, @NotNull final String code) {
        final ModelLoads.Load load = load("#xini 1\n" + directive + '\n',
                XiniSymbols.of("Linux", "amd64", 25));

        assertThat(codes(load)).containsExactly(code);
    }

    @Test
    @DisplayName("redefinition is an error even when the payload is identical")
    void identicalRedefinitionIsRejected() {
        final ModelLoads.Load load = load("#xini 1\n#define P \"a\"\n#define P \"a\"\n",
                XiniSymbols.of("Linux", "amd64", 25));

        assertAll(
                () -> assertThat(codes(load)).containsExactly("XINI1702"),
                () -> assertThat(active(load).symbols().find("P")).isEqualTo(SymbolValue.ofString("a")));
    }

    @Test
    @DisplayName("undefinition permits a later definition of another type")
    void undefinitionPermitsLaterDefinition() {
        final ModelLoads.Load load = load("#xini 1\n#define P \"a\"\n#undef P\n#define P 2\n",
                XiniSymbols.of("Linux", "amd64", 25));

        assertAll(
                () -> assertThat(codes(load)).isEmpty(),
                () -> assertThat(active(load).symbols().find("P")).isEqualTo(SymbolValue.ofLong(2)));
    }

    @Test
    @DisplayName("protected and overridable host symbols follow distinct mutation rules")
    void hostOverrideGrantControlsFileMutation() {
        final XiniSymbols protectedSymbols = XiniSymbols.of("Linux", "amd64", 25).toBuilder()
                .define("MODE", "a").build();
        final XiniSymbols overridable = protectedSymbols.toBuilder().overridable("MODE").build();
        final ModelLoads.Load protectedDefine = load("#xini 1\n#define MODE 1\n", protectedSymbols);
        final ModelLoads.Load protectedUndef = load("#xini 1\n#undef MODE\n", protectedSymbols);
        final ModelLoads.Load changed = load("""
                #xini 1
                #undef MODE
                #ifdef MODE
                #define HIDDEN
                #endif
                #define MODE 2
                #define MODE 3
                """, overridable);

        assertAll(
                () -> assertThat(codes(protectedDefine)).containsExactly("XINI1703"),
                () -> assertThat(codes(protectedUndef)).containsExactly("XINI1703"),
                () -> assertThat(codes(changed)).containsExactly("XINI1702"),
                () -> assertThat(active(changed).symbols().find("HIDDEN")).isNull(),
                () -> assertThat(active(changed).symbols().find("MODE")).isEqualTo(SymbolValue.ofLong(2)));
    }

    @Test
    @DisplayName("reserved namespaces win over host override grants")
    void reservedNamespaceCheckPrecedesOverrideGrant() {
        final XiniSymbols symbols = XiniSymbols.of("Linux", "amd64", 25).toBuilder()
                .overridable("os.name").build();
        final ModelLoads.Load load = load("#xini 1\n#define os.name \"other\"\n", symbols);

        assertThat(codes(load)).containsExactly("XINI1701");
    }

    @Test
    @DisplayName("inactive definitions have neither effects nor model diagnostics")
    void inactiveDefinitionsDoNothing() {
        final ModelLoads.Load load = load("""
                #xini 1
                #if false
                #define F(x) x
                #define HIDDEN 1
                #undef NOPE
                #endif
                """, XiniSymbols.of("Linux", "amd64", 25));

        assertAll(
                () -> assertThat(codes(load)).isEmpty(),
                () -> assertThat(active(load).symbols().find("HIDDEN")).isNull());
    }

    @Test
    @DisplayName("definitions before content take effect and misplaced definitions do not")
    void parserPlacementVerdictControlsEffects() {
        final ModelLoads.Load early = load("""
                #xini 1
                #if true
                #define EARLY
                #endif
                #ifdef EARLY
                chosen = 1
                #endif
                """, XiniSymbols.of("Linux", "amd64", 25));
        final ModelLoads.Load late = load("""
                #xini 1
                first = 1
                #define LATE
                #ifdef LATE
                wrong = 1
                #else
                right = 1
                #endif
                """, XiniSymbols.of("Linux", "amd64", 25));

        assertAll(
                () -> assertThat(snapshotPaths(early)).containsExactly(XiniPath.of("chosen")),
                () -> assertThat(active(early).symbols().find("EARLY")).isEqualTo(SymbolValue.ofBool(true)),
                () -> assertThat(snapshotPaths(late)).containsExactly(XiniPath.of("first"), XiniPath.of("right")),
                () -> assertThat(active(late).symbols().find("LATE")).isNull(),
                () -> assertThat(modelCodes(late)).contains("XINI0210"));
    }

    @Test
    @DisplayName("header symbol exhaustion reports once and ignores every later definition")
    void headerSymbolLimitReportsOnce() {
        final XiniSymbols symbols = XiniSymbols.of("Linux", "amd64", 25);
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #define A 1
                #define B 2
                #define C 3
                #define D 4
                """, options -> options.withSymbols(symbols)
                .withLimits(options.limits().withMaxHeaderSymbols(2)));

        assertAll(
                () -> assertThat(codes(load)).containsExactly("XINI0040"),
                () -> assertThat(active(load).symbols().find("A")).isEqualTo(SymbolValue.ofLong(1)),
                () -> assertThat(active(load).symbols().find("B")).isEqualTo(SymbolValue.ofLong(2)),
                () -> assertThat(active(load).symbols().find("C")).isNull(),
                () -> assertThat(active(load).symbols().find("D")).isNull());
    }

    /**
     * Creates one pinned-symbol load.
     *
     * @param source complete source text
     * @param symbols host table
     * @return prepared load
     */
    @NotNull
    private static ModelLoads.Load load(@NotNull final String source, @NotNull final XiniSymbols symbols) {
        return ModelLoads.load("app.xini", source, options -> options.withSymbols(symbols));
    }

    /**
     * Demands and returns one load's active items.
     *
     * @param load prepared load
     * @return active-item result
     */
    @NotNull
    private static de.splatgames.aether.xini.model.condition.ActiveItems active(
            @NotNull final ModelLoads.Load load) {
        final FileKey file = new FileKey(load.key(), load.key().root());
        return load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
    }

    /**
     * Returns diagnostics raised directly by conditional evaluation.
     *
     * @param load prepared load
     * @return diagnostic identifiers in accumulation order
     */
    @NotNull
    private static List<String> codes(@NotNull final ModelLoads.Load load) {
        final FileKey file = new FileKey(load.key(), load.key().root());
        load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
        return load.evaluator().accumulated(XiniModelQueries.ACTIVE_ITEMS, file, Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();
    }

    /**
     * Returns complete model diagnostics.
     *
     * @param load prepared load
     * @return diagnostic identifiers in accumulation order
     */
    @NotNull
    private static List<String> modelCodes(@NotNull final ModelLoads.Load load) {
        load.evaluator().get(XiniModelQueries.MODEL_CHECK, load.key());
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();
    }

    /**
     * Returns active snapshot paths.
     *
     * @param load prepared load
     * @return active paths in source order
     */
    @NotNull
    private static List<XiniPath> snapshotPaths(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()).entries().stream()
                .map(ResolvedEntry::path).toList();
    }
}
