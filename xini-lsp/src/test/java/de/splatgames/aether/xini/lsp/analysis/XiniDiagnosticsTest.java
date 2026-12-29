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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.diagnostics.DiagnosticsProvider;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.diagnostics.RelatedLocation;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.XiniServer;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that editor diagnostics come from the XINI model, read unsaved buffers first and land in the right file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class XiniDiagnosticsTest {

    /**
     * Root document of the workspace fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Included document of the workspace fixtures.
     */
    private static final String INCLUDED = "file:///w/b.xini";

    /**
     * Root text that includes {@link #INCLUDED}.
     */
    private static final String INCLUDING = "#xini 1\n#include 'b.xini'\n";

    /**
     * Valid text of the included document.
     */
    private static final String VALID = "#xini 1\nk = 1\n";

    /**
     * Included text with an unterminated string on line 3.
     */
    private static final String BROKEN = "#xini 1\n\nk = \"open\n";

    @Test
    @DisplayName("an unsaved included buffer wins over disk and disk changes are read again")
    void unsavedIncludedBufferWinsOverDisk() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, VALID);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, INCLUDING, XiniLanguageFeatures.create(), disk)) {
            assertThat(diagnostics(fixture)).isEmpty();

            fixture.overlay(INCLUDED, BROKEN);
            final List<FileDiagnostic> unsaved = diagnostics(fixture);
            assertThat(unsaved).extracting(XiniDiagnosticsTest::code).containsExactly("XINI1000");
            assertThat(unsaved.getFirst().file()).isEqualTo(fixture.file(INCLUDED));

            fixture.removeOverlay(INCLUDED);
            assertThat(diagnostics(fixture)).isEmpty();

            disk.put(INCLUDED, BROKEN);
            fixture.diskChanged(INCLUDED);
            assertThat(diagnostics(fixture)).extracting(XiniDiagnosticsTest::code).containsExactly("XINI1000");
        }
    }

    @Test
    @DisplayName("a library text has no findings and including one reports what a load would report")
    void libraryTextsHaveNoFindings() {
        final FileLoader loader = LibraryDocuments.over(new MapFileLoader());
        try (XiniAnalysis fixture = XiniAnalysis.open("xini:clock/time", BROKEN,
                XiniLanguageFeatures.create(), loader)) {
            assertThat(diagnostics(fixture)).isEmpty();
        }
        for (final FileLoader each : List.of(loader, new MapFileLoader())) {
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\n#include 'xini:clock'\n",
                    XiniLanguageFeatures.create(), each)) {
                assertThat(diagnostics(fixture)).extracting(XiniDiagnosticsTest::code).containsExactly("XINI1417");
            }
        }
    }

    @Test
    @DisplayName("the placeholder of a redacted value is reported at the placeholder")
    void redactedPlaceholderAtItsValue() {
        final String text = "#xini 1\nsecret password: string = <redacted>\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(),
                new MapFileLoader())) {
            final FileDiagnostic item = only(diagnostics(fixture));
            assertThat(code(item)).isEqualTo("XINI1033");
            assertThat(item.diagnostic().severity()).isEqualTo(Severity.ERROR);
            assertThat(item.diagnostic().anchorSpan().start()).isEqualTo(34);
            assertThat(item.diagnostic().anchorSpan().end()).isEqualTo(44);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '#', ignoreLeadingAndTrailingWhitespace = false, value = {
            "8080 |`8080 ` is a string, but `sp` needs `int`",
            "a`b|`a`\u2060b` is a string, but `sp` needs `int`",
            "a ` b|`a `\u2060 b` is a string, but `sp` needs `int`",
            "`|``\u2060` is a string, but `sp` needs `int`",
            "0123456789012345678901234567890123456789012345678901234567`8`0|"
                    + "`0123456789012345678901234567890123456789012345678901234567`\u20608...` is a string, "
                    + "but `sp` needs `int`"})
    @DisplayName("a backquote inside a value is told from one that ends it for a client that asks for it only")
    void backquotesInValues(@NotNull final String value, @NotNull final String message) {
        final String text = "#xini 1\nsp: int = \"" + value + "\"\n";
        final LanguageFeatures asking = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .diagnostics(XiniDiagnostics.marking(() -> true))
                .build();
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, asking, new MapFileLoader())) {
            assertThat(only(diagnostics(fixture)).diagnostic().message().toPlainString()).isEqualTo(message);
        }
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(),
                new MapFileLoader())) {
            assertThat(only(diagnostics(fixture)).diagnostic().message().toPlainString())
                    .isEqualTo(message.replace("\u2060", ""));
        }
    }

    @Test
    @DisplayName("a backquote inside a key is marked in a note as well")
    void backquotesInNotes() {
        final String text = "#xini 1\nunit Ticks { t = 1 }\n\"a`b\" = 40t\n";
        final LanguageFeatures asking = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .diagnostics(XiniDiagnostics.marking(() -> true))
                .build();
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, asking, new MapFileLoader())) {
            assertThat(only(diagnostics(fixture)).diagnostic().notes()).extracting(note -> note.message()
                    .toPlainString()).containsExactly("declare `a`\u2060b: Ticks`");
        }
    }

    @Test
    @DisplayName("identical text and unrelated files do not run the check again, an edit of an included file does")
    void unchangedInputsReuseTheCheck() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, VALID).put("file:///w/c.xini", VALID);
        final Counting counting = new Counting();
        final LanguageFeatures features = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .diagnostics(counting)
                .build();
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, INCLUDING, features, disk)) {
            fixture.overlay(INCLUDED, VALID);
            assertThat(diagnostics(fixture)).isEmpty();
            assertThat(counting.calls.get()).isEqualTo(1);

            fixture.overlay(INCLUDED, VALID);
            diagnostics(fixture);
            fixture.overlay("file:///w/c.xini", "#xini 1\nother = 2\n");
            diagnostics(fixture);
            disk.put("file:///w/c.xini", "#xini 1\nother = 3\n");
            fixture.diskChanged("file:///w/c.xini");
            diagnostics(fixture);
            assertThat(counting.calls.get()).isEqualTo(1);

            fixture.overlay(INCLUDED, "#xini 1\nk = 2\n");
            diagnostics(fixture);
            assertThat(counting.calls.get()).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("an error in an included file maps to its exact range, also with a byte-order mark and CRLF")
    void includedErrorMapsToItsExactRange() {
        final MapFileLoader disk = new MapFileLoader()
                .put(INCLUDED, BROKEN)
                .putWithBom("file:///w/bom.xini", "#xini 1\r\n\r\nk = \"open\r\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, INCLUDING, XiniLanguageFeatures.create(), disk)) {
            final FileDiagnostic plain = only(diagnostics(fixture));
            assertThat(plain.file()).isEqualTo(fixture.file(INCLUDED));
            assertThat(plain.range()).isEqualTo(TextRange.of(13, 14));

            fixture.update("#xini 1\n#include 'bom.xini'\n", List.of());
            final FileDiagnostic crlf = only(diagnostics(fixture));
            assertThat(crlf.file()).isEqualTo(fixture.file("file:///w/bom.xini"));
            assertThat(crlf.range()).isEqualTo(TextRange.of(15, 16));
        }
    }

    @Test
    @DisplayName("an included file above the host limit is located from XINI's own text and never turns into AN0950")
    void oversizedIncludedFileIsNotAHostError() {
        final String included = "#xini 1\n" + "# ".repeat(25) + "\nbad = \"open\n";
        assertThat(included.length()).isGreaterThan(40);
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, included);
        final String root = INCLUDING + "r = \"o\n";
        assertThat(root.length()).isLessThanOrEqualTo(40);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, root, XiniLanguageFeatures.create(), disk,
                IdeLimits.defaults().withMaxDocumentLength(40))) {
            final List<FileDiagnostic> published = diagnostics(fixture);
            assertThat(published).extracting(XiniDiagnosticsTest::code).noneMatch(code -> code.startsWith("AN"));
            assertThat(published).extracting(XiniDiagnosticsTest::code).contains("XINI1000");
            final int quote = included.indexOf('"');
            assertThat(published).filteredOn(item -> item.file().equals(fixture.file(INCLUDED)))
                    .singleElement()
                    .satisfies(item -> assertThat(item.range()).isEqualTo(TextRange.of(quote, quote + 1)));
            assertThat(published).filteredOn(item -> item.file().equals(fixture.file()))
                    .extracting(XiniDiagnosticsTest::code).contains("XINI1000");
        }
    }

    @Test
    @DisplayName("a range in an included file stays exact after an astral character and CRLF line ends")
    void includedRangeAfterAstralCharacterAndCrlfIsExact() {
        final String included = "#xini 1\r\n# \uD83D\uDE00 note\r\n\r\nk = \"open\r\n";
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, included);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, INCLUDING, XiniLanguageFeatures.create(), disk)) {
            final FileDiagnostic error = only(diagnostics(fixture));
            final int quote = included.indexOf('"');
            assertThat(error.file()).isEqualTo(fixture.file(INCLUDED));
            assertThat(error.range()).isEqualTo(TextRange.of(quote, quote + 1));
        }
    }

    @Test
    @DisplayName("an error at the end of a sixteen-deep include chain lands in the last file")
    void errorAtTheEndOfADeepChainLandsInTheLastFile() {
        final MapFileLoader disk = new MapFileLoader();
        for (int depth = 1; depth < 16; depth++) {
            disk.put("file:///w/f" + depth + ".xini", "#xini 1\n#include 'f" + (depth + 1) + ".xini'\n");
        }
        disk.put("file:///w/f16.xini", BROKEN);
        try (XiniAnalysis fixture = XiniAnalysis.open(
                ROOT, "#xini 1\n#include 'f1.xini'\n", XiniLanguageFeatures.create(), disk)) {
            final FileDiagnostic last = only(diagnostics(fixture));
            assertThat(code(last)).isEqualTo("XINI1000");
            assertThat(last.file()).isEqualTo(fixture.file("file:///w/f16.xini"));
            assertThat(last.range()).isEqualTo(TextRange.of(13, 14));
        }
    }

    @Test
    @DisplayName("a syntax error in the root is reported once")
    void syntaxErrorIsReportedOnce() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\nk = \"open")) {
            final FileDiagnostic error = only(diagnostics(fixture));
            assertThat(code(error)).isEqualTo("XINI1000");
            assertThat(error.file()).isEqualTo(fixture.file());
            assertThat(error.range()).isEqualTo(TextRange.of(12, 13));
        }
    }

    @Test
    @DisplayName("a syntax error in an inactive branch is the model's demoted warning")
    void inactiveSyntaxErrorIsDemoted() {
        final String text = "#xini 1\n#if false\ny = [1,, 2]\n#endif\nx = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<FileDiagnostic> diagnostics = diagnostics(fixture);
            assertThat(diagnostics).extracting(XiniDiagnosticsTest::code)
                    .contains("XINI1716")
                    .doesNotContain("XINI0031");
            assertThat(diagnostics).filteredOn(item -> code(item).equals("XINI1716"))
                    .singleElement()
                    .satisfies(item -> assertThat(item.diagnostic().severity()).isEqualTo(Severity.WARNING));
        }
    }

    @Test
    @DisplayName("quantity types of an included named file resolve, and its declaration errors land there")
    void quantityTypesResolveAcrossFiles() {
        final MapFileLoader disk = new MapFileLoader()
                .put(INCLUDED, "#xini 1\n#module app.base\npub unit Ticks { t = 1, sec = 20t }\n");
        final String root = "#xini 1\n#include 'b.xini'\nunit Beats { b = 1 }\nx: app.base::Ticks = 3sec\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, root, XiniLanguageFeatures.create(), disk)) {
            assertThat(diagnostics(fixture)).isEmpty();

            fixture.overlay(INCLUDED, "#xini 1\n#module app.base\npub unit Bad { }\n");
            fixture.update("#xini 1\n#include 'b.xini'\nx: app.base::Bad = 1t\n", List.of());
            final FileDiagnostic bad = only(diagnostics(fixture));
            assertThat(code(bad)).isEqualTo("XINI1126");
            assertThat(bad.file()).isEqualTo(fixture.file(INCLUDED));
        }

        final AtomicReference<QuantityTypes> seen = new AtomicReference<>();
        final LanguageFeatures probing = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .diagnostics((context, diagnostics) -> {
                    final XiniEditorLoad load = XiniEditorLoad.open(context);
                    seen.set(load.evaluator().get(XiniModelQueries.QUANTITY_TYPES, load.rootFile()));
                })
                .build();
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, root, probing, disk)) {
            assertThat(diagnostics(fixture)).isEmpty();
            assertThat(Objects.requireNonNull(seen.get(), "quantity types").find("Beats")).isNotNull();
        }
    }

    /**
     * Verifies that a feature request reaches the editor with its code, range and message.
     *
     * @since 0.2.0
     */
    @Test
    @DisplayName("a feature request for an unknown feature is an error in the editor")
    void featureRequestReachesTheEditor() {
        final String text = "#xini 1\n#feature preview units.nautical for 0.2\nx = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final FileDiagnostic error = only(diagnostics(fixture));
            assertThat(code(error)).isEqualTo("XINI0223");
            assertThat(error.diagnostic().severity()).isEqualTo(Severity.ERROR);
            assertThat(error.range()).isEqualTo(TextRange.of(8, 47));
            assertThat(error.diagnostic().message().toPlainString()).isEqualTo("unknown feature `units.nautical`");
        }
    }

    @Test
    @DisplayName("an empty document only lacks its marker and a plain INI file has no diagnostics")
    void emptyAndPlainIniFiles() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "")) {
            assertThat(diagnostics(fixture)).extracting(XiniDiagnosticsTest::code).containsExactly("XINI0005");
        }
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/plain.ini", "[server]\nhost = example\n; c\n")) {
            assertThat(diagnostics(fixture)).isEmpty();
        }
    }

    @Test
    @DisplayName("a missing include is the model's error at the directive")
    void missingIncludeIsReportedAtTheDirective() {
        final String text = "#xini 1\n#include 'missing.xini'\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(
                ROOT, text, XiniLanguageFeatures.create(), new MapFileLoader())) {
            final FileDiagnostic missing = only(diagnostics(fixture));
            assertThat(code(missing)).isEqualTo("XINI1403");
            assertThat(missing.file()).isEqualTo(fixture.file());
            assertThat(missing.range().start()).isGreaterThanOrEqualTo(8);
            assertThat(missing.range().end()).isLessThanOrEqualTo(text.length() - 1);
        }
    }

    @Test
    @DisplayName("a document above the host limit gets the host code and no XINI check")
    void oversizedDocumentIsNotChecked() {
        final Counting counting = new Counting();
        final LanguageFeatures features = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .diagnostics(counting)
                .build();
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\nk = \"open\n", features,
                new MapFileLoader(), IdeLimits.defaults().withMaxDocumentLength(8))) {
            assertThat(diagnostics(fixture)).extracting(XiniDiagnosticsTest::code).containsExactly("AN0951");
        }
        assertThat(counting.calls.get()).isZero();
    }

    @Test
    @DisplayName("a cancelled request throws and the next request returns the full list")
    void cancelledRequestThrowsAndTheNextOneIsComplete() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\nk = \"open")) {
            final CancellationSource source = CancellationSource.create();
            source.cancel();
            assertThatThrownBy(() -> fixture.analysis().diagnostics(fixture.file(), source.token()))
                    .isInstanceOf(CancelledException.class);
            assertThat(diagnostics(fixture)).extracting(XiniDiagnosticsTest::code).containsExactly("XINI1000");
        }
    }

    @Test
    @DisplayName("after twenty rapid edits of a large document the last publication matches the last text")
    void rapidEditsEndWithTheLastText() {
        final StringBuilder keys = new StringBuilder("#xini 1\n");
        for (int index = 0; index < 20_000; index++) {
            keys.append("k").append(index).append(" = ").append(index).append('\n');
        }
        final String body = keys.toString();
        final String uri = "file:///workspace/large.xini";
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(uri, "xini", body);
            for (int edit = 1; edit <= 20; edit++) {
                client.change(uri, List.of(new LspContentChange(null, body + "broken" + edit + " = \"" + edit)));
            }
            LspPublishDiagnosticsParams last = client.awaitDiagnostics(uri);
            for (int round = 0; round < 21 && !Objects.equals(last.version(), 21); round++) {
                last = client.awaitDiagnostics(uri);
            }
            assertThat(last.version()).isEqualTo(21);
            final LspDiagnostic error = last.diagnostics().getFirst();
            assertThat(last.diagnostics()).hasSize(1);
            assertThat(error.code()).isEqualTo("XINI1000");
            assertThat(error.range().start().line()).isEqualTo(20_001);
            assertThat(error.range().start().character()).isEqualTo(11);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Verifies that a mistake of an included file reads the same from the including file as from the file itself, so
     * that the host shows it once.
     */
    @Test
    @DisplayName("an included file's mistake reads the same from the including file as from the file itself")
    void includedMistakeReadsTheSame() {
        final String below = "#xini 1.1\n#scripts allow\nopen x = ${ 1 }\n";
        final String middle = "#xini 1.1\n#include 'c.xini'\nx = 2\n";
        final MapFileLoader disk = new MapFileLoader().put("file:///w/b.xini", middle)
                .put("file:///w/c.xini", below);
        try (XiniAnalysis above = XiniAnalysis.open(ROOT, "#xini 1.1\n#include 'b.xini'\n",
                XiniLanguageFeatures.create(), disk);
             XiniAnalysis itself = XiniAnalysis.open("file:///w/b.xini", middle, XiniLanguageFeatures.create(),
                     disk)) {
            final FileDiagnostic seen = only(diagnostics(above));
            final FileDiagnostic own = only(diagnostics(itself));

            assertThat(code(seen)).isEqualTo(code(own)).isEqualTo("XINI1602");
            assertThat(seen.range()).isEqualTo(own.range());
            assertThat(shown(seen)).isEqualTo(shown(own)).contains("note: file:///w/c.xini is included from here");
        }
    }

    /**
     * Verifies that a mistake that only the including file causes is still reported, with what leads to it.
     */
    @Test
    @DisplayName("a mistake that only the including file causes stays in the file it shows in")
    void includingFileIsTheCause() {
        final MapFileLoader disk = new MapFileLoader()
                .put("file:///w/b.xini", "#xini 1.1\nx = 2\n")
                .put("file:///w/c.xini", "#xini 1.1\n#scripts allow\nopen x = ${ 1 }\n");
        try (XiniAnalysis above = XiniAnalysis.open(ROOT, "#xini 1.1\n#include 'c.xini'\n#include 'b.xini'\n",
                XiniLanguageFeatures.create(), disk)) {
            final FileDiagnostic seen = only(diagnostics(above));

            assertThat(code(seen)).isEqualTo("XINI1602");
            assertThat(shown(seen)).contains("note: file:///w/c.xini is included from here")
                    .noneMatch(text -> text.endsWith("b.xini is included from here"));
        }
    }

    /**
     * Verifies that includes nested too deeply say how they were entered, also from an included file.
     */
    @Test
    @DisplayName("includes nested too deeply name every include that leads to them")
    void includeDepthKeepsItsChain() {
        final MapFileLoader disk = new MapFileLoader();
        for (int index = 1; index <= 20; index++) {
            disk.put("file:///w/f" + index + ".xini", "#xini 1.1\n#include 'f" + (index + 1) + ".xini'\n");
        }
        try (XiniAnalysis above = XiniAnalysis.open(ROOT, "#xini 1.1\n#include 'f1.xini'\n",
                XiniLanguageFeatures.create(), disk)) {
            final List<FileDiagnostic> deep = diagnostics(above).stream()
                    .filter(item -> "XINI1407".equals(code(item))).toList();

            assertThat(deep).hasSize(1);
            assertThat(shown(deep.getFirst())).contains("note: file:///w/f1.xini is included from here",
                    "note: file:///w/f16.xini is included from here");
        }
    }

    /**
     * Returns the texts a client shows beside a diagnostic.
     *
     * @param item mapped diagnostic
     * @return the messages of the related places
     */
    @NotNull
    private static List<String> shown(@NotNull final FileDiagnostic item) {
        return item.related().stream().map(RelatedLocation::message).toList();
    }

    /**
     * Returns the current diagnostics of the fixture's open document.
     *
     * @param fixture open analysis fixture
     * @return the host's mapped diagnostics
     */
    @NotNull
    private static List<FileDiagnostic> diagnostics(@NotNull final XiniAnalysis fixture) {
        return fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE);
    }

    /**
     * Returns the only diagnostic of a list.
     *
     * @param diagnostics mapped diagnostics
     * @return the single element
     */
    @NotNull
    private static FileDiagnostic only(@NotNull final List<FileDiagnostic> diagnostics) {
        assertThat(diagnostics).hasSize(1);
        return diagnostics.getFirst();
    }

    /**
     * Returns the code identifier of a mapped diagnostic.
     *
     * @param item mapped diagnostic
     * @return code identifier, or an empty string for an uncoded diagnostic
     */
    @NotNull
    private static String code(@NotNull final FileDiagnostic item) {
        return item.diagnostic().code() == null ? "" : Objects.requireNonNull(item.diagnostic().code()).id();
    }

    /**
     * Counts provider calls and delegates to the XINI provider.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Counting implements DiagnosticsProvider {

        /**
         * Number of calls so far.
         */
        @NotNull
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * Counts the call and runs the XINI provider.
         *
         * @param context active feature context
         * @param diagnostics open host collector
         */
        @Override
        public void diagnostics(@NotNull final FeatureContext context, @NotNull final Diagnostics diagnostics) {
            this.calls.incrementAndGet();
            XiniDiagnostics.INSTANCE.diagnostics(context, diagnostics);
        }
    }

}
