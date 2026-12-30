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

package de.splatgames.aether.xini;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests that every facade rendering path respects the secret-aware load plan.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SecretRenderingTest {

    @Test
    @DisplayName("malformed secret residue uses summary-only output everywhere")
    void malformedSecretResidueUsesSummaryOnlyEverywhere() {
        final String marker = "hunter2";
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text(
                "residue.xini", "#xini 1\nsecret k \"" + marker + "\"\n"));
        assertThat(result.hasErrors()).isTrue();
        assertNoMarker(result, marker);
        assertRealMapPositiveControl(marker);
    }

    @Test
    @DisplayName("a doc comment that repeats a secret value is reported without its source line")
    void docCommentRepeatingASecretShowsNoSourceLine() {
        final String marker = "hunter22";
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text(
                "doc.xini", "#xini 1.1\n/// pw " + marker + "\n\nsecret token = " + marker + "\n"));

        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI0100"),
                () -> assertThat(result.diagnostics().getFirst().sourceLine()).isNull());
        assertNoMarker(result, marker);
    }

    @Test
    @DisplayName("a doc comment in an included file that repeats a secret of the root is reported without a line")
    void docCommentInAnIncludedFileShowsNoSourceLine() {
        final String marker = "hunter33";
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "root.xini", "#xini 1.1\n#include 'child.xini'\nsecret password = \"root\"\n",
                "child.xini", "#xini 1.1\n/// pw " + marker + "\n\npassword = \"" + marker + "\"\n"));
        final XiniLoadResult result = Xini.tryLoad(XiniSource.memory(files, "root.xini"));

        assertAll(
                () -> assertThat(result.codes()).contains("XINI0100"),
                () -> assertThat(result.render()).doesNotContain("|"));
        assertNoMarker(result, marker);
    }

    @Test
    @DisplayName("quoted secrets split by line terminators use summary-only output everywhere")
    void quotedSecretSplitByLineTerminatorUsesSummaryOnlyEverywhere() {
        final String marker = "hunter2";
        final XiniLoadResult lineFeed = Xini.tryLoad(XiniSource.text(
                "lf.xini", "#xini 1\nsecret k = \"hun\nter2\"\n"));
        final XiniLoadResult carriageReturn = Xini.tryLoad(XiniSource.text(
                "cr.xini", "#xini 1\nsecret k = \"hun\rter2\"\n"));
        assertAll(
                () -> assertThat(lineFeed.hasErrors()).isTrue(),
                () -> assertThat(carriageReturn.hasErrors()).isTrue());
        assertNoMarker(lineFeed, marker);
        assertNoMarker(carriageReturn, marker);
    }

    @Test
    @DisplayName("the warning about open keys below a secret key shows their lines without the values")
    void openKeysBelowASecretKeyShowNoValue() {
        final String marker = "wT8yB4nQ6xJ1";
        for (final String body : List.of(
                "secret db = 1\ndb.k = \"" + marker + "\"\n",
                "db.j = \"" + marker + "\"\ndb.k = \"" + marker + "\"\nsecret db = 1\n",
                "secret db = \"" + marker + "\"\n[db]\nk = \"" + marker + "\"\n",
                "secret db = 1\ndb.k = [\"" + marker + "\",\n  \"" + marker + "\"]\n")) {
            final XiniLoadResult result = Xini.tryLoad(XiniSource.text("open.xini", "#xini 1\n" + body));
            assertAll(
                    () -> assertThat(result.hasErrors()).isFalse(),
                    () -> assertThat(result.codes()).containsExactly("XINI1306"),
                    () -> assertThat(result.render()).contains("only this key is secret").contains("db"));
            assertNoDiagnosticMarker(result, marker);
            assertNoWindow(result.render(XiniRender.terminal()), marker);
        }
    }

    @Test
    @DisplayName("lists of units count as keys on both sides of the warning, and no value of them is shown")
    void unitListsAroundASecretKeyShowNoValue() {
        final String unit = "#xini 1\nunit Ticks: long { t = 1 }\n";
        for (final String body : List.of(
                "secret db = 1\ndb.k : List<Ticks> = [77777t]\n",
                "secret db : List<Ticks> = [77777t, 2t]\ndb.k = 77777\n",
                "secret db : List<Ticks> = [77777t, 2t]\n[db]\nk : List<Ticks> = [1t,\n  77777t]\n")) {
            final XiniLoadResult result = Xini.tryLoad(XiniSource.text("units.xini", unit + body));
            assertAll(
                    () -> assertThat(result.hasErrors()).isFalse(),
                    () -> assertThat(result.codes()).containsExactly("XINI1306"),
                    () -> assertThat(result.render()).contains("|"));
            assertNoDiagnosticMarker(result, "77777");
        }
    }

    @Test
    @DisplayName("the warning shows no value when the secret key and the open key stand in different files")
    void openKeysOfAnotherFileShowNoValue() {
        final String marker = "wT8yB4nQ6xJ1";
        final String secret = "secret db = 1\n";
        final String open = "db.k = \"" + marker + "\"\n";
        for (final Map<String, String> files : List.of(
                Map.of("root.xini", "#xini 1\n#include 'child.xini'\n" + secret, "child.xini", "#xini 1\n" + open),
                Map.of("root.xini", "#xini 1\n#include 'child.xini'\n" + open, "child.xini", "#xini 1\n" + secret),
                Map.of("root.xini", "#xini 1\n#include 'child.ini'\n" + secret, "child.ini",
                        "[db]\nk = " + marker + '\n'))) {
            final XiniLoadResult result = Xini.tryLoad(XiniSource.memory(XiniMemoryFiles.of(files), "root.xini"));
            assertAll(
                    () -> assertThat(result.hasErrors()).isFalse(),
                    () -> assertThat(result.codes()).containsExactly("XINI1306"));
            assertNoDiagnosticMarker(result, marker);
        }
    }

    @Test
    @DisplayName("a frontend limit after a secret omits source lines")
    void frontendLimitAfterSecretOmitsSourceLines() {
        final String marker = "qZ7vK9mR2pL4";
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text("limited.xini",
                "#xini 1\nsecret password = \"" + marker + "\"\nk = " + "[".repeat(300)));

        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.render()).doesNotContain("|"));
        assertNoMarker(result, marker);
    }

    @Test
    @DisplayName("successful secret loads mask warning source lines without moving columns")
    void successfulSecretLoadMasksWarningSourceLinesAndKeepsColumns() {
        final String marker = "zQ7vK9mR2pL4";
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text(
                "secret.xini", "secret password = \"zQ7vK9mR2pL4\"\n"));
        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.codes()).containsExactly("XINI0005"),
                () -> assertThat(result.diagnostics().getFirst().line()).isEqualTo(1),
                () -> assertThat(result.diagnostics().getFirst().column()).isEqualTo(1),
                () -> assertThat(result.render()).contains("*").doesNotContain(marker),
                () -> assertThat(result.config().snapshot().renderWarnings()).isEqualTo(result.render()),
                () -> assertThat(result.config().snapshot().warnings()).isEqualTo(result.diagnostics()));
        assertNoDiagnosticMarker(result, marker);
    }

    @Test
    @DisplayName("astral secrets remain masked in every warning view")
    void astralSecretsRemainMaskedInEveryWarningView() {
        final String marker = "aB3dE5fG7hJ9";
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text(
                "astral.xini", "secret password = \"😀aB3dE5fG7hJ9\"\n"));
        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.codes()).containsExactly("XINI0005"));
        assertNoDiagnosticMarker(result, marker);
    }

    @Test
    @DisplayName("a secret definition in one file makes another file render without source lines")
    void crossFileSecretDefinitionUsesShortRenderingWithoutSourceLines() {
        final String marker = "hunter3";
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "root.xini", "#xini 1\n#include 'child.xini'\nsecret password = \"root\"\n",
                "child.xini", "password = \"hunter3\"\n"));
        final XiniLoadResult result = Xini.tryLoad(XiniSource.memory(files, "root.xini"));
        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.render()).doesNotContain("|"));
        assertNoDiagnosticMarker(result, marker);
    }

    @Test
    @DisplayName("unknown modifiers matched to secret mask values in every failed-load view")
    void unknownModifiersMatchedToSecretMaskValuesInEveryFailedLoadView() {
        final String marker = "hunter2";
        final XiniLoadResult upper = Xini.tryLoad(XiniSource.text(
                "upper.xini", "#xini 1\nSECRET k \"" + marker + "\"\n"));
        final XiniLoadResult title = Xini.tryLoad(XiniSource.text(
                "title.xini", "#xini 1\nSecret k = \"" + marker + "\"\n"));

        assertAll(
                () -> assertThat(upper.hasErrors()).isTrue(),
                () -> assertThat(title.hasErrors()).isTrue(),
                () -> assertThat(upper.render()).doesNotContain("|"),
                () -> assertThat(title.render()).doesNotContain("|"));
        assertNoMarker(upper, marker);
        assertNoMarker(title, marker);
    }

    @Test
    @DisplayName("ordinary client_secret keys do not select summary-only output")
    void ordinaryClientSecretKeyDoesNotSelectSummaryOnly() {
        final String marker = "visible-data";
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text("ordinary.xini",
                "#xini 1\nclient_secret: int = " + marker + "\n"));
        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.render()).contains(marker),
                () -> assertThat(result.diagnostics()).extracting(XiniDiagnostic::message)
                        .doesNotContain("diagnostics left out after the report limit"));
    }

    /**
     * Checks every public diagnostic view with a four-unit sliding marker oracle.
     *
     * @param result load result
     * @param marker secret marker
     */
    private static void assertNoDiagnosticMarker(@NotNull final XiniLoadResult result,
                                                 @NotNull final String marker) {
        final List<String> rendered = new ArrayList<>();
        rendered.add(result.render());
        rendered.add(result.render(XiniRender.terminal()));
        rendered.add(result.toString());
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            rendered.add(diagnostic.message());
            rendered.add(diagnostic.render());
            rendered.add(diagnostic.toString());
            rendered.add(String.valueOf(diagnostic.sourceLine()));
        }
        if (!result.hasErrors()) {
            final XiniConfig config = result.config();
            final XiniSnapshot snapshot = config.snapshot();
            rendered.add(config.toString());
            rendered.add(snapshot.renderWarnings());
            rendered.add(snapshot.toString());
            for (final XiniDiagnostic warning : snapshot.warnings()) {
                rendered.add(warning.message());
                rendered.add(warning.render());
                rendered.add(warning.toString());
                rendered.add(String.valueOf(warning.sourceLine()));
            }
        }
        for (final String text : rendered) {
            assertNoWindow(text, marker);
        }
    }

    /**
     * Checks every public view of a failed load with a four-unit sliding marker oracle.
     *
     * @param result failed result
     * @param marker secret marker
     */
    private static void assertNoMarker(@NotNull final XiniLoadResult result, @NotNull final String marker) {
        assertNoDiagnosticMarker(result, marker);
        final List<String> rendered = new ArrayList<>();
        final XiniLoadException exception = assertThrows(XiniLoadException.class, result::configOrThrow);
        assertNoDiagnosticMarker(exception.result(), marker);
        rendered.add(exception.getMessage());
        rendered.add(exception.summary());
        rendered.add(exception.render());
        rendered.add(exception.render(XiniRender.terminal()));
        rendered.add(exception.toString());
        for (final String text : rendered) {
            assertNoWindow(text, marker);
        }
    }

    /**
     * Verifies that the marker oracle detects an ordinary human-rendered source line.
     *
     * @param marker marker embedded in source text
     */
    private static void assertRealMapPositiveControl(@NotNull final String marker) {
        final String text = "#xini 1\nsecret k \"" + marker + "\"\n";
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("control.xini", text));
        final int key = text.indexOf("k ");
        final Diagnostic diagnostic = Diagnostic.builder(XiniModifierSyntaxCodes.UNKNOWN_MODIFIER,
                        XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.message(Arg.code("word", "k")))
                .primary(unit.span(key, key + 1), "unknown modifier").build();
        final String rendered = HumanRenderer.forTesting().renderToString(
                DiagnosticList.of(List.of(diagnostic)), sources);
        assertThat(hasWindow(rendered, marker)).isTrue();
    }

    /**
     * Asserts that no four-unit marker window occurs after terminal control sequences are removed.
     *
     * @param rendered candidate rendered text
     * @param marker secret marker
     */
    private static void assertNoWindow(@NotNull final String rendered, @NotNull final String marker) {
        assertThat(hasWindow(rendered, marker)).as("secret marker window").isFalse();
    }

    /**
     * Tests the four-unit marker oracle after removing SGR and OSC terminal sequences.
     *
     * @param rendered candidate rendered text
     * @param marker secret marker
     * @return whether any marker window occurs
     */
    private static boolean hasWindow(@NotNull final String rendered, @NotNull final String marker) {
        final String plain = rendered
                .replaceAll("\\u001B\\[[0-?]*[ -/]*[@-~]", "")
                .replaceAll("\\u001B\\][^\\u0007]*(?:\\u0007|\\u001B\\\\)", "");
        if (marker.length() < 4) {
            return plain.contains(marker);
        }
        for (int offset = 0; offset <= marker.length() - 4; offset++) {
            if (plain.contains(marker.substring(offset, offset + 4))) {
                return true;
            }
        }
        return false;
    }
}
