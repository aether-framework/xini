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
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.modifier.DeclarationChain;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies override verdicts through complete loaded-file scenarios.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OverrideScenarioTest {

    /**
     * XINI marker shared by fixtures.
     */
    private static final String MARKER = "#xini 1\n";

    @Test
    @DisplayName("a final lower key refuses the upper layer and preserves the lower winner")
    void finalDefinitionKeepsLowerWinner() {
        final ModelLoads.Load load = load(
                MARKER + "#include 'base.xini'\nport = 9090\n",
                MARKER + "final port = 8080\n");
        final DeclarationChain chain = chain(load, "port");

        assertAll(
                () -> assertThat(chain.winner()).isNotNull()
                        .extracting(declaration -> declaration.resource().toString()).isEqualTo("mem:/base.xini"),
                () -> assertThat(chain.refused()).singleElement()
                        .extracting(declaration -> declaration.resource().toString()).isEqualTo("mem:/input.xini"),
                () -> assertThat(codes(load)).containsExactly("XINI1600"));
    }

    @Test
    @DisplayName("script overriding needs lower open and upper override")
    void scriptDoubleOptIn() {
        final ModelLoads.Load missing = load(
                MARKER + "#include 'base.xini'\nhook = ${ 2 }\n",
                MARKER + "open hook = ${ 1 }\n");
        final ModelLoads.Load accepted = load(
                MARKER + "#include 'base.xini'\noverride hook = ${ 2 }\n",
                MARKER + "open hook = ${ 1 }\n");

        assertAll(
                () -> assertThat(codes(missing)).contains("XINI1602"),
                () -> assertThat(chain(missing, "hook").winner()).isNotNull()
                        .extracting(declaration -> declaration.resource().toString()).isEqualTo("mem:/base.xini"),
                () -> assertThat(codes(accepted)).doesNotContain("XINI1600", "XINI1602", "XINI1603"),
                () -> assertThat(chain(accepted, "hook").winner()).isNotNull()
                        .extracting(declaration -> declaration.resource().toString()).isEqualTo("mem:/input.xini"));
    }

    @Test
    @DisplayName("a required lower declaration is fulfilled but a required upper declaration is refused")
    void requiredDirectionIsChecked() {
        final ModelLoads.Load fulfilled = load(
                MARKER + "#include 'base.xini'\nport = 9090\n",
                MARKER + "required port: int\n");
        final ModelLoads.Load reversed = load(
                MARKER + "#include 'base.xini'\nrequired port: int\n",
                MARKER + "port = 8080\n");
        final ModelLoads.Load unfulfilled = ModelLoads.files(Map.of(
                "input.xini", MARKER + "required port: int\n"), "input.xini", options -> options);

        assertAll(
                () -> assertThat(codes(fulfilled)).doesNotContain("XINI1310", "XINI1606"),
                () -> assertThat(chain(fulfilled, "port").winner()).isNotNull()
                        .extracting(declaration -> declaration.resource().toString()).isEqualTo("mem:/input.xini"),
                () -> assertThat(codes(reversed)).contains("XINI1606"),
                () -> assertThat(chain(reversed, "port").winner()).isNotNull()
                        .extracting(declaration -> declaration.resource().toString()).isEqualTo("mem:/base.xini"),
                () -> assertThat(codes(unfulfilled)).contains("XINI1310"));
    }

    @Test
    @DisplayName("an upper required declaration points to the nearest standing value")
    void requiredAlreadyDefinedUsesNearestLowerFile() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'middle.xini'\nrequired port: int\n",
                "middle.xini", MARKER + "#include 'base.xini'\nport = 9090\n",
                "base.xini", MARKER + "port = 8080\n"), "input.xini", options -> options);

        assertThat(diagnostics(load)).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1606"))
                .singleElement().satisfies(diagnostic ->
                        assertThat(diagnostic.message().toPlainString()).contains("middle.xini"));
    }

    @Test
    @DisplayName("a named overriding file is named in a refused quoted-path grant diagnostic")
    void notPermittedUsesOverridingModuleNameForQuotedGrant() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#module app.prod\n#include 'base.xini'\noverride hook = ${ 2 }\n",
                "base.xini", MARKER + "open('other.xini') hook = ${ 1 }\n"), "input.xini", options -> options);

        final String message = "`app.prod` may not override `hook`";
        assertThat(diagnostics(load)).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1603"))
                .singleElement().satisfies(diagnostic ->
                        assertThat(diagnostic.message().toPlainString()).contains(message));
    }

    @Test
    @DisplayName("an override of a deprecated key uses the lower deprecation message")
    void deprecatedOverrideUsesLowerMessage() {
        final ModelLoads.Load load = load(
                MARKER + "#include 'base.xini'\noverride port = 9090\n",
                MARKER + "deprecated(\"use server.port\") port = 8080\n");

        final String message = "`port` is deprecated: use server.port";
        assertThat(diagnostics(load)).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1312"))
                .singleElement().satisfies(diagnostic ->
                        assertThat(diagnostic.message().toPlainString()).isEqualTo(message));
    }

    @Test
    @DisplayName("the enabled implicit-override lint applies only to data over data")
    void enabledImplicitOverrideLintExcludesScriptsAndDeclarations() {
        final DiagnosticPolicy policy = DiagnosticPolicy.TESTING.toBuilder()
                .level("implicit-override", LintLevel.WARN).build();
        final ModelLoads.Load data = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\nport = 9090\n",
                "base.xini", MARKER + "port = 8080\n"), "input.xini", options -> options, policy);
        final ModelLoads.Load script = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\nhook = ${ 2 }\n",
                "base.xini", MARKER + "open hook = ${ 1 }\n"), "input.xini", options -> options, policy);
        final ModelLoads.Load declaration = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\nport = 9090\n",
                "base.xini", MARKER + "required port: int\n"), "input.xini", options -> options, policy);

        assertAll(
                () -> assertThat(codes(data)).contains("XINI1315"),
                () -> assertThat(codes(script)).doesNotContain("XINI1315"),
                () -> assertThat(codes(declaration)).doesNotContain("XINI1315"));
    }

    @Test
    @DisplayName("an unmatched override suggests a nearby lower sibling name")
    void overrideNothingSuggestsLowerSibling() {
        final ModelLoads.Load load = load(
                MARKER + "#include 'base.xini'\noverride serveer = 9090\n",
                MARKER + "server = 8080\n");

        assertThat(diagnostics(load)).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1601"))
                .singleElement().satisfies(diagnostic -> assertThat(diagnostic.notes())
                        .extracting(note -> note.message().toPlainString())
                        .containsExactly("did you mean `server`?"));
    }

    @Test
    @DisplayName("an unmatched override never suggests its own path segment")
    void overrideNothingDoesNotSuggestOwnSegment() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\n[a]\noverride b = 2\n",
                "base.xini", MARKER + "[a.b]\nc = 1\n"), "input.xini", options -> options);

        assertThat(diagnostics(load)).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1601"))
                .singleElement().satisfies(diagnostic -> assertThat(diagnostic.notes()).isEmpty());
    }

    @Test
    @DisplayName("the shortest lower final section seals descendants but not its own path or local keys")
    void shortestSectionSealWinsWithoutBlockingExceptions() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\nsealed = 1\n[sealed]\nlocal private = 2\n"
                        + "[sealed.nested]\nport = 3\n",
                "base.xini", MARKER + "final [sealed]\nfinal [sealed.nested]\n"),
                "input.xini", options -> options);

        assertThat(diagnostics(load)).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1604"))
                .singleElement().satisfies(diagnostic ->
                        assertThat(diagnostic.message().toPlainString()).contains("section `sealed` is final"));
    }

    @Test
    @DisplayName("a lower final section refuses a descendant without inventing a winner")
    void finalSectionRefusesOnlyLayer() {
        final ModelLoads.Load load = load(
                MARKER + "#include 'base.xini'\n[server]\nport = 9090\n",
                MARKER + "final [server]\n");
        final DeclarationChain chain = chain(load, "server.port");
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertAll(
                () -> assertThat(codes(load)).contains("XINI1604"),
                () -> assertThat(chain.winner()).isNull(),
                () -> assertThat(chain.refused()).hasSize(1),
                () -> assertThat(snapshot.find(XiniPath.of("server", "port"))).isNull());
    }

    @Test
    @DisplayName("a local key that hides an included public key is diagnosed and excluded")
    void localHidingKeepsPublicDefinition() {
        final ModelLoads.Load load = load(
                MARKER + "#include 'base.xini'\nlocal port = 9090\n",
                MARKER + "port = 8080\n");
        final DeclarationChain chain = chain(load, "port");

        assertAll(
                () -> assertThat(codes(load)).contains("XINI1613"),
                () -> assertThat(chain.occurrences()).singleElement()
                        .extracting(declaration -> declaration.resource().toString()).isEqualTo("mem:/base.xini"));
    }

    @Test
    @DisplayName("a local and public duplicate in one file reports only the duplicate rule")
    void sameFileLocalDuplicateIsNotCrossFileHiding() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "local port = 8080\nport = 9090\n"),
                "input.xini", options -> options);

        assertAll(
                () -> assertThat(codes(load)).contains("XINI1201"),
                () -> assertThat(codes(load)).doesNotContain("XINI1613"));
    }

    @Test
    @DisplayName("an explicit sibling override warns only when the overriding file does not include the lower file")
    void siblingOverrideWarning() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'a.xini'\n#include 'b.xini'\n",
                "a.xini", MARKER + "value = 1\n",
                "b.xini", MARKER + "override value = 2\n"), "input.xini", options -> options);

        assertThat(codes(load)).contains("XINI1611");
    }

    @Test
    @DisplayName("override diagnostics neither retain nor label secret value text")
    void secretOverrideDiagnosticsAreRedacted() {
        final String marker = "Q7vxSecretMarker93";
        final ModelLoads.Load load = load(
                MARKER + "#include 'base.xini'\ntoken = \"replacement\"\n",
                MARKER + "secret final token = \"" + marker + "\"\n");
        final List<Diagnostic> diagnostics = diagnostics(load);
        final List<Span> masks = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), de.splatgames.aether.nodes.source.ResourceId.parse("mem:/base.xini")))
                .maskedRanges();

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1600"))
                .singleElement().satisfies(diagnostic -> assertThat(diagnostic.labels()).hasSize(2));
        for (final Diagnostic diagnostic : diagnostics) {
            assertWindowsAbsent(diagnostic.message().toPlainString(), marker);
            diagnostic.notes().forEach(note -> assertWindowsAbsent(note.message().toPlainString(), marker));
            diagnostic.suggestions().forEach(suggestion ->
                    assertWindowsAbsent(suggestion.message().toPlainString(), marker));
            diagnostic.labels().forEach(label -> {
                if (label.message() != null) {
                    assertWindowsAbsent(label.message().toPlainString(), marker);
                }
                for (final Span mask : masks) {
                    if (mask.unit().equals(label.span().unit())) {
                        assertThat(label.span().end() <= mask.start() || label.span().start() >= mask.end()).isTrue();
                    }
                }
            });
        }
    }

    /**
     * Creates a two-file include fixture.
     *
     * @param root root file text
     * @param base included file text
     * @return load fixture
     */
    @NotNull
    private static ModelLoads.Load load(@NotNull final String root, @NotNull final String base) {
        return ModelLoads.files(Map.of("input.xini", root, "base.xini", base),
                "input.xini", options -> options);
    }

    /**
     * Demands one declaration chain.
     *
     * @param load load fixture
     * @param dotted dotted path
     * @return resolved declaration chain
     */
    @NotNull
    private static DeclarationChain chain(@NotNull final ModelLoads.Load load,
                                          @NotNull final String dotted) {
        return load.evaluator().get(XiniModelQueries.DECLARATION_CHAIN,
                new KeyRef(load.key(), XiniPath.parse(dotted)));
    }

    /**
     * Returns complete load diagnostics.
     *
     * @param load load fixture
     * @return accumulated diagnostics
     */
    @NotNull
    private static List<Diagnostic> diagnostics(@NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }

    /**
     * Returns emitted diagnostic identifiers.
     *
     * @param load load fixture
     * @return identifiers in report order
     */
    @NotNull
    private static List<String> codes(@NotNull final ModelLoads.Load load) {
        return diagnostics(load).stream().map(diagnostic -> diagnostic.code().id()).toList();
    }

    /**
     * Rejects every four-character window of a value-only marker from diagnostic text.
     *
     * @param text diagnostic text
     * @param marker value-only marker
     */
    private static void assertWindowsAbsent(@NotNull final String text, @NotNull final String marker) {
        for (int index = 0; index <= marker.length() - 4; index++) {
            assertThat(text).doesNotContain(marker.substring(index, index + 4));
        }
    }
}
