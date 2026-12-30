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

package de.splatgames.aether.xini.model.entry;

import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.internal.merge.ModelProviders;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies declared types through the complete model query graph.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeclaredTypesTest {

    /**
     * A valid annotation fixes the stored winner to its declared type.
     */
    @Test
    void resolvesAndConformsDeclaredType() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "port: u16 = 8080\n");
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final ResolvedEntry entry = snapshot.find(XiniPath.of("port"));
        assertThat(entry).isNotNull();
        assertThat(entry.declaredType()).isEqualTo(XiniType.sized(16, false));
        assertThat(entry.value().type()).isEqualTo(XiniType.sized(16, false));
    }

    /**
     * A mismatch keeps its inferred value and reports the type error.
     */
    @Test
    void reportsMismatchWithoutDroppingValue() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "port: int = 80a\n");
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final ResolvedEntry entry = snapshot.find(XiniPath.of("port"));
        final List<String> codes = load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();
        assertThat(entry.value().type()).isEqualTo(XiniType.STRING);
        assertThat(codes).contains("XINI1102");
    }

    /**
     * Bare text remains visible to the configured lint unless the declared type is string.
     */
    @Test
    void reportsBareTextForNonStringDeclaredTypes() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder().level("bare-text", LintLevel.WARN).build();
        final ModelLoads.Load load = ModelLoads.load("app.xini", "sep: char = x\nhome: path = abc\n", policy);
        final List<String> codes = load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();

        assertThat(codes).contains("XINI1031", "XINI1031");
    }

    /**
     * A message names a type as the file writes it, also where the type has a second name.
     *
     * @param text the file
     * @param message the only message
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            open: bool = "ja" ~ `ja` is a string, but `market.open` needs `bool`
            open: boolean = "ja" ~ `ja` is a string, but `market.open` needs `boolean`
            open: bool? = "ja" ~ `ja` is a string, but `market.open` needs `bool`
            open: List<bool> = "ja" ~ `ja` is a string, but `market.open` needs `List<bool>`
            open: List<bool> = ["ja"] ~ `ja` is a string, but `market.open` needs `bool`
            open: Map<string, i64> = "ja" ~ `ja` is a string, but `market.open` needs `Map<string, i64>`
            size: i32 = "ja" ~ `ja` is a string, but `market.size` needs `i32`
            size: int = "ja" ~ `ja` is a string, but `market.size` needs `int`
            size: i32 = 3000000000 ~ `3000000000` is out of range for `i32`
            size: i64 = "ja" ~ `ja` is a string, but `market.size` needs `i64`
            size: f32 = "ja" ~ `ja` is a string, but `market.size` needs `f32`
            size: f64 = "ja" ~ `ja` is a string, but `market.size` needs `f64`
            open: bool = ~ `market.open` has no value, but needs `bool`
            """)
    @DisplayName("a message names a declared type as the file writes it")
    void namesTypesAsWritten(@NotNull final String text, @NotNull final String message) {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1.1\n[market]\n" + text + "\n");
        assertThat(load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS))
                .extracting(diagnostic -> diagnostic.message().toPlainString()).containsExactly(message);
    }

    /**
     * Two files that declare a key differently are quoted with the names that each of them writes.
     */
    @Test
    @DisplayName("a message about two declarations names both types as their files write them")
    void namesBothTypesAsWritten() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\noverride open: i64 = 1\n",
                "base.xini", "#xini 1\nopen: bool = true\n"), "input.xini", options -> options);
        assertThat(load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS))
                .filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1108"))
                .extracting(diagnostic -> diagnostic.message().toPlainString())
                .singleElement().asString().startsWith("`open` is declared `bool` in ").endsWith(" and `i64` here");
    }

    /**
     * Text declarations retain their literal spelling without numeric lints.
     */
    @Test
    void doesNotApplyNumericSuffixLintToTextDeclarations() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .level("lowercase-long-suffix", LintLevel.WARN).build();
        final ModelLoads.Load load = ModelLoads.load("app.xini", "x: string = 1l\np: path = 10l\n", policy);
        final List<String> codes = load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();

        assertThat(codes).doesNotContain("XINI1022");
    }

    /**
     * A rejected value does not retain the annotation of the rejected occurrence.
     */
    @Test
    void rejectedValueDoesNotDeclareItsPath() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "k: int = [1, a]\nk = 5L\n");
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final ResolvedEntry entry = snapshot.find(XiniPath.of("k"));
        final List<String> codes = load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();

        assertThat(entry.declaredType()).isNull();
        assertThat(entry.value().type()).isEqualTo(XiniType.LONG);
        assertThat(codes).contains("XINI1011").doesNotContain("XINI1102");
    }

    /**
     * Computed values retain script-mode source while bypassing declared-type conformance and every value lint.
     */
    @Test
    void computedValuesBypassTypeConformanceInEveryScriptMode() {
        final ModelLoads.Load denied = scriptLoad(ScriptMode.DENY);
        final ModelLoads.Load text = scriptLoad(ScriptMode.TEXT);
        final ModelLoads.Load allowed = scriptLoad(ScriptMode.ALLOW);

        assertComputedValue(denied, "", List.of("XINI2015"));
        assertComputedValue(text, " 1 ", List.of("XINI2015"));
        assertComputedValue(allowed, " 1 ", List.of());
    }

    /**
     * Optional no-value declarations remain present without a value.
     */
    @Test
    void retainsOptionalDeclarationWithoutValue() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "log: path?\n");
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final ResolvedEntry entry = snapshot.find(XiniPath.of("log"));
        assertThat(entry).isNotNull();
        assertThat(entry.declaredType()).isEqualTo(XiniType.PATH.optional());
        assertThat(entry.value()).isNull();
    }

    @Test
    @DisplayName("INI text conforms against a XINI declaration after section splitting")
    void conformsIniOccurrencesThroughTheSectionSeparator() {
        final ModelLoads.Load conforming = ModelLoads.files(java.util.Map.of(
                "input.xini", "#xini 1\n#include 'local.ini'\n[server.http]\nport: int = 8080\n",
                "local.ini", "[server.http]\nport = 9090\n"), "input.xini",
                options -> options.withIniSectionSeparator('.'));
        final ModelLoads.Load quoted = ModelLoads.files(java.util.Map.of(
                "input.xini", "#xini 1\n#include 'local.ini'\n[server.http]\nport: int = 8080\n",
                "local.ini", "[server.http]\nport = \"9090\"\n"), "input.xini",
                options -> options.withIniSectionSeparator('.'));
        final ModelLoads.Load empty = ModelLoads.files(java.util.Map.of(
                "input.xini", "#xini 1\n#include 'local.ini'\n[server.http]\nport: int = 8080\n",
                "local.ini", "[server.http]\nport =\n"), "input.xini",
                options -> options.withIniSectionSeparator('.'));
        final XiniPath path = XiniPath.of("server", "http", "port");
        final var chain = conforming.evaluator().get(
                XiniModelQueries.DECLARATION_CHAIN, new KeyRef(conforming.key(), path));

        assertThat(chain.occurrences()).hasSize(2);
        assertThat(chain.occurrences().getFirst().value().type()).isEqualTo(XiniType.INT);
        assertThat(conforming.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, conforming.key(), Accumulator.DIAGNOSTICS))
                .noneMatch(diagnostic -> diagnostic.code().id().equals("XINI1102")
                        || diagnostic.code().id().equals("XINI1107"));
        assertThat(quoted.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, quoted.key(), Accumulator.DIAGNOSTICS))
                .filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1102")).hasSize(1);
        assertThat(empty.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, empty.key(), Accumulator.DIAGNOSTICS))
                .filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1107")).hasSize(1);
    }

    @Test
    @DisplayName("different cross-file type annotations report at the higher annotation")
    void reportsCrossFileTypeRedeclaration() {
        final ModelLoads.Load load = ModelLoads.files(java.util.Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\nport: long = 81\n",
                "base.xini", "#xini 1\nport: int = 80\n"), "input.xini", options -> options);
        final var graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1108"))
                .singleElement().satisfies(diagnostic ->
                        assertThat(graph.sources().unit(diagnostic.anchorSpan().unit()).text().name())
                                .isEqualTo("mem:/input.xini"));
    }

    @Test
    @DisplayName("a higher-file declaration governs occurrences already visited in lower files")
    void conformsLowerFileAgainstHigherDeclaration() {
        final ModelLoads.Load load = ModelLoads.files(java.util.Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\nport: int = 80\n",
                "base.xini", "#xini 1\nport = 80a\n"), "input.xini", options -> options);
        final var graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1102"))
                .singleElement().satisfies(diagnostic ->
                        assertThat(graph.sources().unit(diagnostic.anchorSpan().unit()).text().name())
                                .isEqualTo("mem:/base.xini"));
    }

    /**
     * Limits annotation diagnostics before a query result exceeds the framework accumulation ceiling.
     */
    @Test
    void capsDeclaredTypeReportsBeforeTheQueryAccumulationCeiling() {
        final int occurrences = ModelProviders.MAX_FORWARDED + 48_577;
        final StringBuilder source = new StringBuilder(occurrences * 15);
        for (int index = 0; index < occurrences; index++) {
            source.append("k: Unknown = 1\n");
        }
        final ModelLoads.Load load = ModelLoads.load("app.xini", source.toString(), options -> options
                .withLimits(options.limits().withMaxFileBytes(source.length()).withMaxTotalBytes(source.length())
                        .withMaxLoadSteps(occurrences * 2L))
                .withSyntaxLimits(options.syntaxLimits().withMaxTokens(occurrences * 16)
                        .withMaxParserFuel(occurrences * 16)));
        final KeyRef reference = new KeyRef(load.key(), XiniPath.of("k"));
        final FileEntries entries = load.evaluator().get(
                XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), load.key().root()));

        assertThat(entries.declarations()).hasSize(occurrences);
        final DeclaredType declared = load.evaluator().get(XiniModelQueries.DECLARED_TYPE, reference);
        final List<String> codes = load.evaluator().accumulated(
                        XiniModelQueries.DECLARED_TYPE, reference, Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();

        assertThat(declared.status()).isEqualTo(DeclaredType.Status.INVALID);
        assertThat(codes).filteredOn("XINI1100"::equals).hasSize(ModelProviders.MAX_FORWARDED);
        assertThat(codes).filteredOn("XINI0040"::equals).hasSize(1);
    }

    /**
     * A local entry and a public entry of one path in another file are unrelated.
     *
     * @param below lines of the included file, separated by a semicolon
     * @param above lines of the including file, separated by a semicolon
     * @param declared type that the public path declares, or {@code none}
     * @param expected expected codes of the complete load, separated by a space
     */
    @ParameterizedTest(name = "below: {0}, above: {1}")
    @DisplayName("a local entry neither gives the public entry of its path a type nor takes one")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            local k: int = 4            | k = "txt"                        | none   | ^^
            local k: int = 4            | k: string = "x"                  | string | ^^
            local k = 4                 | k: string = "x"                  | string | ^^
            local k = "txt"             | k: int = 4                       | int    | ^^
            local k: int = "txt"        | k: string = "x"                  | string | XINI1102
            local k: Nope = 1           | k: string = "x"                  | string | XINI1100
            local k: Nope = 1           | k = "x"                          | none   | XINI1100
            local k: int = 4            | k = 4;[a];b = 1                  | none   | ^^
            k: int = 4                  | k = "txt"                        | int    | XINI1102
            k: int = 4                  | k: string = "x"                  | int    | XINI1108
            local k: List<int> = [1]    | k: string = "x"                  | string | ^^
            local k: List<int> = ["a"]    | k: string = "x"                  | string | XINI1102
            local k = 4                 | secret k: string = "x"           | string | ^^
            """)
    void localEntriesAreUnrelated(@NotNull final String below, @NotNull final String above,
                                  @NotNull final String declared, @NotNull final String expected) {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "root.xini", "#xini 1\n#include 'base.xini'\n" + above.replace(';', '\n') + '\n',
                "base.xini", "#xini 1\n" + below.replace(';', '\n') + '\n'), "root.xini", options -> options);
        final DeclaredType type = load.evaluator().get(XiniModelQueries.DECLARED_TYPE,
                new KeyRef(load.key(), XiniPath.of("k")));
        final List<String> codes = load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).sorted().toList();

        assertThat(type.type() == null ? "none" : type.type().toString()).isEqualTo(declared);
        assertThat(String.join(" ", codes)).isEqualTo(expected);
    }

    /**
     * Loads a typed computed value under one requested script mode.
     *
     * @param mode requested script mode
     * @return load with an allowing host ceiling
     */
    @NotNull
    private static ModelLoads.Load scriptLoad(@NotNull final ScriptMode mode) {
        return ModelLoads.load("app.xini", "#xini 1\n#scripts " + mode.keyword() + "\nx: int = ${ 1 }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));
    }

    /**
     * Verifies that one computed value preserves its path type without entering literal checks.
     *
     * @param load completed load
     * @param scriptText source retained by its effective script mode
     * @param expectedCodes complete diagnostics for the file
     */
    private static void assertComputedValue(@NotNull final ModelLoads.Load load, @NotNull final String scriptText,
                                            @NotNull final List<String> expectedCodes) {
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final ResolvedEntry entry = snapshot.find(XiniPath.of("x"));
        final List<String> codes = load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();

        assertThat(entry).isNotNull();
        assertThat(entry.declaredType()).isEqualTo(XiniType.INT);
        assertThat(entry.value()).isInstanceOf(XiniValue.Script.class);
        assertThat(entry.value().text()).isEqualTo(scriptText);
        assertThat(codes).containsExactlyElementsOf(expectedCodes);
    }
}
