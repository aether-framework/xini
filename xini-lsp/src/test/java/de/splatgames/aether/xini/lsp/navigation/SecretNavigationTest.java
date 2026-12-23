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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.XiniServer;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that no navigation response carries a secret value or comes from inside a masked range.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class SecretNavigationTest {

    /**
     * Value text that must never appear in a response.
     */
    private static final String MARKER = "MARKERq7";

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * A secret key at 15 beside a plain key at 30 as positive control.
     */
    private static final String SECRET_AND_PLAIN = "#xini 1\nsecret p = \"" + MARKER + "\"\nq = \"VISIBLEq7\"\n";

    /**
     * Documents that hold the marker as or inside a secret value, or as a recovered secret key.
     */
    private static final List<String> SECRET_TEXTS = List.of(
            SECRET_AND_PLAIN,
            "#xini 1\nsecret [db]\npw = \"" + MARKER + "\"\n",
            "#xini 1\n#scripts allow\nsecret k = ${ \"" + MARKER + "\" }\n",
            "#xini 1\nsecret password " + MARKER + "\n",
            "#xini 1\nsecret p = [\"a\", \"" + MARKER + "\"]\nsecret q = p\n",
            "#xini 1.1\n//! Never " + MARKER + ".\n#module 'shop.main'\n/// Not " + MARKER + " or *" + MARKER + "*.\n"
                    + "///\n/// @author " + MARKER + " <https://example.org/" + MARKER + ">\nsecret p = \"" + MARKER
                    + "\"\n/// As " + MARKER + ".\nq = 1\n");

    @Test
    @DisplayName("a secret key shows a mask as value, a plain key its value")
    void secretKeyShowsMask() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, SECRET_AND_PLAIN)) {
            final Hover secret = hover(fixture.analysis(), fixture.file(), 15);
            assertThat(secret).isNotNull();
            assertThat(secret.contents().value()).isEqualTo(
                    "key p\nvalue: ***\nmodifiers: secret\ndefined in a.xini, line 2");
            final Hover plain = hover(fixture.analysis(), fixture.file(), 30);
            assertThat(plain).isNotNull();
            assertThat(plain.contents().value())
                    .isEqualTo("key q: string\nvalue: \"VISIBLEq7\"\ndefined in a.xini, line 3");
        }
    }

    @Test
    @DisplayName("a secret quantity value is masked and its digits never appear")
    void secretQuantityIsMasked() {
        final String text = "#xini 1\nunit Ticks { t = 1 }\nsecret p: Ticks = 40t\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final Hover hover = hover(fixture.analysis(), fixture.file(), 36);
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).contains("value: ***").doesNotContain("40");
            assertThat(hover(fixture.analysis(), fixture.file(), 48)).isNull();
        }
    }

    @Test
    @DisplayName("a secret key typed with a type that the file names like one of the prelude stays masked")
    void secretKeyOfAnOwnTypeIsMasked() {
        final String head = "#xini 1.1\n#scripts allow\nscript { enum List { " + MARKER + ", B } }\nsecret ";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, head + "p: List = " + MARKER + "\n")) {
            final Hover hover = hover(fixture.analysis(), fixture.file(), head.length());
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).contains("value: ***").doesNotContain(MARKER);
            assertThat(hover(fixture.analysis(), fixture.file(), head.length() + 11)).isNull();
        }
    }

    @ParameterizedTest
    @DisplayName("a built-in name inside a secret value or body answers nothing")
    @ValueSource(strings = {
            "secret a: int = ${ max(1, 2) }\n",
            "[s]\nsecret fn f() -> int = max(1, 2)\n",
            "[s]\nsecret check c = max(1, 2) > 0\n",
            "secret [s]\na: int = ${ max(1, 2) }\n",
            "[s]\nsecret t: int = 1\nmut fn f() { self.t = max(1, 2); }\n"})
    void builtInNameInSecret(@NotNull final String lines) {
        final String text = "#xini 1\n#scripts allow\n" + lines;
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final int caret = text.indexOf("max") + 1;
            assertThat(hover(fixture.analysis(), fixture.file(), caret)).isNull();
            assertThat(fixture.analysis().definition(new FilePosition(fixture.file(), caret), Cancellation.none()))
                    .isEmpty();
            assertThat(fixture.analysis().highlights(fixture.file(), null, Cancellation.none()))
                    .noneMatch(token -> token.start() == text.indexOf("max")
                            && token.has(HighlightModifier.DEFAULT_LIBRARY));
        }
    }

    @Test
    @DisplayName("no response at any offset carries the marker or overlaps the masked value")
    void noResponseLeaks() {
        for (final String text : SECRET_TEXTS) {
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
                sweep(fixture.analysis(), fixture.file(), text);
            }
        }
    }

    @Test
    @DisplayName("a secret in an included file leaks through no response of the including document")
    void includedSecretDoesNotLeak() {
        final MapFileLoader disk = new MapFileLoader()
                .put("file:///w/b.xini", "#xini 1\nsecret p = \"" + MARKER + "\"\n");
        final String text = "#xini 1\n#include 'b.xini'\np = 2\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            sweep(fixture.analysis(), fixture.file(), text);
            final FileId included = fixture.file("file:///w/b.xini");
            assertThat(included).isNotNull();
            final List<FileRange> references = fixture.analysis().references(
                    new FilePosition(fixture.file(), 26), true, Cancellation.none());
            assertThat(references).anySatisfy(reference -> {
                assertThat(reference.file()).isEqualTo(included);
                assertThat(reference.range()).isEqualTo(TextRange.of(15, 16));
            });
            for (final FileRange reference : references) {
                if (reference.file().equals(included)) {
                    assertThat(reference.range()).isEqualTo(TextRange.of(15, 16));
                }
            }
        }
    }

    @Test
    @DisplayName("the body of a duplicate or unplaced secret item yields no site, token, hover or reference")
    void duplicateSecretBodyHasNoSite() {
        final String units = "#xini 1\n#scripts allow\nunit Ticks { t = 1, sec = 20t }\n";
        final String fn = "secret fn k() { let x: Ticks = 40sec; }\n";
        final String key = "secret c: Ticks = ${ let x: Ticks = 40sec; x }\n";
        final String[] texts = {units + "[p]\n" + fn + fn, units + fn + fn, units + fn, units + key + key,
                units + "[p]\nsecret fn () { let x: Ticks = 40sec; }\n"};
        for (final String text : texts) {
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
                final Analysis analysis = fixture.analysis();
                for (final TextRange secret : bodies(text)) {
                    for (final HighlightToken token : navigationTokens(analysis, fixture.file())) {
                        assertThat(overlaps(token.range(), secret)).as("%s token %s", text, token.range()).isFalse();
                    }
                    for (int offset = secret.start() + 1; offset < secret.end(); offset++) {
                        final FilePosition position = new FilePosition(fixture.file(), offset);
                        assertThat(hover(analysis, fixture.file(), offset)).as("%s offset %d", text, offset)
                                .isNull();
                        assertThat(analysis.definition(position, Cancellation.none()))
                                .as("%s offset %d", text, offset).isEmpty();
                    }
                    for (final FileRange reference : references(analysis, fixture.file(), 30)) {
                        assertThat(overlaps(reference.range(), secret)).as("%s reference %s", text, reference.range())
                                .isFalse();
                    }
                }
            }
        }
    }

    /**
     * Finds the written secret bodies of a fixture: from the opening brace of a body to the end of its line.
     *
     * @param text fixture text
     * @return the body ranges
     */
    @NotNull
    private static List<TextRange> bodies(@NotNull final String text) {
        final List<TextRange> found = new java.util.ArrayList<>();
        int lineStart = 0;
        while (lineStart < text.length()) {
            int lineEnd = text.indexOf('\n', lineStart);
            lineEnd = lineEnd < 0 ? text.length() : lineEnd;
            final String line = text.substring(lineStart, lineEnd);
            final int open = Math.max(line.indexOf("{ let"), line.indexOf("${"));
            if (line.startsWith("secret") && open >= 0) {
                found.add(TextRange.of(lineStart + open, lineEnd));
            }
            lineStart = lineEnd + 1;
        }
        return found;
    }

    @Test
    @DisplayName("a plain override of a secret key shows a mask, as the key's facts say")
    void overrideOfSecretKeyIsMasked() {
        final MapFileLoader disk = new MapFileLoader()
                .put("file:///w/b.xini", "#xini 1\nsecret k = \"" + MARKER + "\"\n");
        final String text = "#xini 1\n#include 'b.xini'\nk = \"VISIBLEq7\"\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            final Hover name = hover(fixture.analysis(), fixture.file(), text.indexOf("k =") + 1);
            assertThat(name).isNotNull();
            assertThat(name.contents().value()).contains("value: ***").doesNotContain("VISIBLEq7")
                    .doesNotContain(MARKER);
            final Hover value = hover(fixture.analysis(), fixture.file(), text.indexOf("VISIBLEq7") + 1);
            if (value != null) {
                assertThat(value.contents().value()).contains("value: ***").doesNotContain("VISIBLEq7");
            }
        }
    }

    @Test
    @DisplayName("a plain key whose path another definition makes secret shows a mask")
    void plainKeyOfSecretPathIsMasked() {
        final String[] texts = {
            "#xini 1\n#scripts allow\n[p]\nsecret fn k() -> int = 1\nk = \"VISIBLEq7\"\n",
            "#xini 1\nk = \"VISIBLEq7\"\nsecret k = \"" + MARKER + "\"\n",
            "#xini 1\nsecret k = \"" + MARKER + "\"\nk = \"VISIBLEq7\"\n"};
        for (final String text : texts) {
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
                for (int offset = 0; offset <= text.length(); offset++) {
                    final Hover hover = hover(fixture.analysis(), fixture.file(), offset);
                    if (hover != null && hover.contents().value().startsWith("key ")) {
                        assertThat(hover.contents().value()).as("%s offset %d", text, offset).contains("value: ***")
                                .doesNotContain("VISIBLEq7").doesNotContain(MARKER);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("the malformed secret entry yields no hover and no site")
    void recoveredSecretKeyHasNoSite() {
        final String text = "#xini 1\nsecret password " + MARKER + "\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            for (int offset = 8; offset <= text.length(); offset++) {
                assertThat(hover(fixture.analysis(), fixture.file(), offset)).isNull();
            }
        }
    }

    @Test
    @DisplayName("hover through the server carries the mask, never the marker")
    void hoverThroughServerIsMasked() {
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(ROOT, "xini", SECRET_AND_PLAIN);
            final String secret = serverHover(client, 1, 7);
            assertThat(secret).contains("value: ***").doesNotContain(MARKER);
            final String value = serverHover(client, 1, 14);
            assertThat(value).doesNotContain(MARKER);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("incomplete masked ranges with a secret token make every value of the file opaque")
    void incompleteMaskingMakesValuesOpaque() {
        final SourceId unit = SourceId.of(0);
        final ResourceId file = ResourceId.parse(ROOT);
        final String text = "#xini 1\nk = 1\n";
        final Declaration declaration = Declaration.of(XiniPath.of("k"), file, 0, Span.of(unit, 8, 13),
                Span.of(unit, 8, 9), Span.of(unit, 12, 13), 2, 1, XiniValue.of(1));
        final SecretView incomplete = new SecretView(List.of(), false, true);
        final SecretView complete = new SecretView(List.of(), true, true);

        final SiteIndex opaque = SiteIndex.build(file, unit, text.length(), List.of(declaration), List.of(),
                List.of(), Set.of(), incomplete, Cancellation.none());
        assertThat(opaque.all()).extracting(site -> site.getClass().getSimpleName()).containsExactly("KeyName");
        assertThat(HoverText.valueLine(declaration, text, incomplete, null)).isEqualTo("value: ***");

        final SiteIndex visible = SiteIndex.build(file, unit, text.length(), List.of(declaration), List.of(),
                List.of(), Set.of(), complete, Cancellation.none());
        assertThat(visible.all()).extracting(site -> site.getClass().getSimpleName())
                .containsExactly("KeyName", "KeyValue");
        assertThat(HoverText.valueLine(declaration, text, complete, null)).isEqualTo("value: 1");
    }

    @Test
    @DisplayName("the script of a secret key yields no site: no hover, no definition, no reference from inside it")
    void secretKeyScriptHasNoSite() {
        final String text = "#xini 1\n#scripts allow\nscript { fn f() -> int = 1; }\na = 1\n"
                + "secret s = ${ f() + root.a }\nb = ${ f() + root.a }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final Analysis analysis = fixture.analysis();
            final TextRange body = TextRange.of(70, 87);
            for (int offset = body.start() + 1; offset < body.end(); offset++) {
                final FilePosition position = new FilePosition(fixture.file(), offset);
                assertThat(hover(analysis, fixture.file(), offset)).as("offset %d", offset).isNull();
                assertThat(analysis.definition(position, Cancellation.none())).as("offset %d", offset).isEmpty();
                assertThat(analysis.references(position, true, Cancellation.none())).as("offset %d", offset)
                        .isEmpty();
            }
            assertThat(references(analysis, fixture.file(), 35)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(35, 36), TextRange.of(95, 96));
            assertThat(references(analysis, fixture.file(), 53)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(53, 54), TextRange.of(101, 107));
        }
    }

    @Test
    @DisplayName("the body of a secret section function yields no site, the body of a plain one does")
    void secretFunctionBodyHasNoSite() {
        final String text = "#xini 1\n#scripts allow\nscript { fn f() -> int = 1; }\n[p]\n"
                + "secret fn k() -> int = f()\nfn m() -> int = f()\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            assertThat(hover(fixture.analysis(), fixture.file(), 80)).isNull();
            assertThat(hover(fixture.analysis(), fixture.file(), 100)).isNotNull();
            assertThat(references(fixture.analysis(), fixture.file(), 35)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(35, 36), TextRange.of(100, 101));
        }
    }

    @Test
    @DisplayName("a masked range hides the sites it overlaps")
    void maskedRangeHidesSites() {
        final SourceId unit = SourceId.of(0);
        final ResourceId file = ResourceId.parse(ROOT);
        final String text = "#xini 1\nk = 1\n";
        final Declaration declaration = Declaration.of(XiniPath.of("k"), file, 0, Span.of(unit, 8, 13),
                Span.of(unit, 8, 9), Span.of(unit, 12, 13), 2, 1, XiniValue.of(1));
        final SecretView masked = new SecretView(List.of(Span.of(unit, 12, 13)), true, true);

        assertThat(masked.opaque(12, 13)).isTrue();
        assertThat(masked.opaque(8, 9)).isFalse();
        assertThat(masked.opaque(11, 12)).isFalse();
        assertThat(masked.opaque(13, 14)).isFalse();
        final SiteIndex index = SiteIndex.build(file, unit, text.length(), List.of(declaration), List.of(),
                List.of(), Set.of(), masked, Cancellation.none());
        assertThat(index.all()).extracting(site -> site.getClass().getSimpleName()).containsExactly("KeyName");
        assertThat(index.at(12)).isNull();
        assertThat(HoverText.valueLine(declaration, text, masked, null)).isEqualTo("value: ***");
        final SiteIndex recovered = SiteIndex.build(file, unit, text.length(), List.of(declaration), List.of(),
                List.of(), Set.of(8), masked, Cancellation.none());
        assertThat(recovered.all()).isEmpty();
    }

    /**
     * Requests hover through the server and returns the response as JSON text.
     *
     * @param client started and initialised client
     * @param line zero-based line
     * @param character UTF-16 column
     * @return the JSON text of the response
     */
    @NotNull
    private static String serverHover(@NotNull final LspTestClient client, final int line, final int character) {
        return String.valueOf(client.request("textDocument/hover", LspTextDocumentPositionParams.CODEC.encode(
                new LspTextDocumentPositionParams(new LspTextDocumentIdentifier(ROOT),
                        new LspPosition(line, character)))));
    }

    @ParameterizedTest
    @DisplayName("a symbol that a secret uses shows where it comes from but not its value")
    @ValueSource(strings = {"secret p = ${KEY}\n", "secret p = \"a ${KEY}\"\n",
            "#scripts allow\nsecret p = ${ KEY }\n", "secret [db]\np = ${KEY}\n",
            "secret p = \"" + MARKER + "\"\n", "p = 1\nsecret p = ${KEY}\n"})
    void symbolOfSecretIsMasked(@NotNull final String lines) {
        final String text = "#xini 1\n#define KEY \"" + MARKER + "\"\n#ifdef KEY\n#endif\n" + lines;
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final Hover hover = hover(fixture.analysis(), fixture.file(), text.indexOf("#ifdef KEY") + 7);
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).isEqualTo(
                    "symbol KEY\nvalue: hidden, a secret key uses it\ndefined in a.xini, line 2");
            assertThat(hover(fixture.analysis(), fixture.file(), text.lastIndexOf("KEY}") + 1))
                    .satisfiesAnyOf(masked -> assertThat(masked).isNull(),
                            masked -> assertThat(masked.contents().value()).doesNotContain(MARKER));
            sweepText(fixture.analysis(), fixture.file(), text);
        }
    }

    @Test
    @DisplayName("a symbol that is defined again hides the earlier value too when a secret uses the name")
    void redefinedSymbolOfSecretIsMasked() {
        final String text = "#xini 1\n#define KEY \"" + MARKER + "\"\n#ifdef KEY\n#endif\n#undef KEY\n"
                + "#define KEY \"x\"\nsecret p = ${KEY}\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final Hover hover = hover(fixture.analysis(), fixture.file(), text.indexOf("#ifdef KEY") + 7);
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).isEqualTo(
                    "symbol KEY\nvalue: hidden, a secret key uses it\ndefined in a.xini, line 2");
            sweepText(fixture.analysis(), fixture.file(), text);
        }
    }

    @Test
    @DisplayName("a symbol of the host that a secret of an included file uses shows no value")
    void hostSymbolOfIncludedSecretIsMasked() {
        final String text = "#xini 1\n#include 'b.xini'\n#ifdef KEY\n#endif\nq = ${KEY}\n";
        final MapFileLoader files = new MapFileLoader().put("file:///w/b.xini", "#xini 1\nsecret p = ${KEY}\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), files)) {
            fixture.settings(Map.of("xini.symbols.KEY", MARKER));
            for (final int offset : new int[] {text.indexOf("#ifdef KEY") + 7, text.indexOf("${KEY") + 2}) {
                final Hover hover = hover(fixture.analysis(), fixture.file(), offset);
                assertThat(hover).isNotNull();
                assertThat(hover.contents().value())
                        .isEqualTo("symbol KEY\nvalue: hidden, a secret key uses it\nset by the host");
            }
            sweepText(fixture.analysis(), fixture.file(), text);
        }
    }

    @ParameterizedTest
    @DisplayName("override, units, modules and attributes beside a secret never show its value")
    @ValueSource(strings = {
            "#xini 1\nsecret p = \"" + MARKER + "\"\noverride secret p = \"" + MARKER + "\"\n",
            "#xini 1\n#scripts allow\nsecret p = ${ let _ = 5.min; \"" + MARKER + "\" }\n",
            "#xini 1.1\n#module a.b\nunit T { t = 1 }\nsecret p: a.b::T = " + MARKER + "\n",
            "#xini 1.1\n#scripts allow\nsecret p = \"" + MARKER + "\"\nscript {\n@allow(\"" + MARKER
                    + "\")\nfn f() -> int = 1\n}\n"})
    void newSitesDoNotLeak(@NotNull final String text) {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            sweepText(fixture.analysis(), fixture.file(), text);
        }
    }

    @ParameterizedTest
    @DisplayName("a symbol beside a secret that a misspelled load may hold shows no value")
    @ValueSource(strings = {"secrte k = ${A}\n", "secrte k = \"" + MARKER + "\"\n"})
    void symbolBesideMisspelledSecretIsMasked(@NotNull final String entry) {
        final String text = "#xini 1\n#define A \"" + MARKER + "\"\n#ifdef A\n#endif\n" + entry;
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final Hover hover = hover(fixture.analysis(), fixture.file(), text.indexOf("#ifdef A") + 7);
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).startsWith("symbol A").doesNotContain(MARKER);
        }
    }

    /**
     * Requests the hover at every offset and checks that none shows the marker.
     *
     * @param analysis current analysis
     * @param file open document
     * @param text document text
     */
    private static void sweepText(@NotNull final Analysis analysis, @NotNull final FileId file,
                                  @NotNull final String text) {
        for (int offset = 0; offset <= text.length(); offset++) {
            final Hover hover = hover(analysis, file, offset);
            if (hover != null) {
                assertThat(hover.contents().value()).as("offset %d", offset).doesNotContain(MARKER);
            }
        }
    }

    /**
     * Requests every navigation feature at every offset and checks the typed fields of every response.
     *
     * @param analysis current analysis
     * @param file open document
     * @param text document text
     */
    private static void sweep(@NotNull final Analysis analysis, @NotNull final FileId file,
                              @NotNull final String text) {
        final int markerStart = text.indexOf(MARKER);
        final TextRange masked;
        if (markerStart < 0) {
            masked = TextRange.of(0, 0);
        } else {
            final int lineStart = text.lastIndexOf('\n', markerStart) + 1;
            int lineEnd = text.indexOf('\n', markerStart);
            lineEnd = lineEnd < 0 ? text.length() : lineEnd;
            final int equals = text.indexOf("= ", lineStart);
            final int valueStart = equals >= 0 && equals < markerStart ? equals + 2 : markerStart;
            masked = TextRange.of(valueStart, lineEnd);
        }
        for (final HighlightToken token : navigationTokens(analysis, file)) {
            assertThat(overlaps(token.range(), masked)).as("token %s %s", token.range(), token.kind().name()).isFalse();
        }
        for (final DocumentLink link : analysis.links(file, Cancellation.none())) {
            assertThat(link.target() == null ? "" : link.target().value()).doesNotContain(MARKER);
            assertThat(link.tooltip()).isNull();
        }
        for (int offset = 0; offset <= text.length(); offset++) {
            final FilePosition position = new FilePosition(file, offset);
            final Hover hover = analysis.hover(position, Cancellation.none());
            if (hover != null) {
                assertThat(hover.contents().value()).as("offset %d", offset).doesNotContain(MARKER);
                assertThat(overlaps(hover.range(), masked)).as("offset %d", offset).isFalse();
            }
            for (final NavigationTarget target : analysis.definition(position, Cancellation.none())) {
                if (target.file().equals(file)) {
                    assertThat(overlaps(target.focusRange(), masked)).as("offset %d", offset).isFalse();
                }
            }
            for (final FileRange reference : analysis.references(position, true, Cancellation.none())) {
                if (reference.file().equals(file)) {
                    assertThat(overlaps(reference.range(), masked)).as("offset %d", offset).isFalse();
                }
            }
        }
    }

    /**
     * Lists the tokens this provider emits, leaving out those of the syntax highlighter.
     *
     * @param analysis current analysis
     * @param file open document
     * @return the semantic tokens of keys, types, units, items and sections
     */
    @NotNull
    private static List<HighlightToken> navigationTokens(@NotNull final Analysis analysis,
                                                         @NotNull final FileId file) {
        final Set<String> own = Set.of("unit", "function", "variable", "struct", "enum");
        return analysis.highlights(file, null, Cancellation.none()).stream()
                .filter(token -> own.contains(token.kind().name())).toList();
    }

    /**
     * Returns whether two half-open ranges share a position.
     *
     * @param first first range
     * @param second second range
     * @return whether they overlap
     */
    private static boolean overlaps(@NotNull final TextRange first, @NotNull final TextRange second) {
        return first.start() < second.end() && second.start() < first.end();
    }

    /**
     * Requests references with declarations in a document.
     *
     * @param analysis current analysis
     * @param file open document
     * @param offset UTF-16 caret offset
     * @return the host's references
     */
    @NotNull
    private static List<FileRange> references(@NotNull final Analysis analysis, @NotNull final FileId file,
                                              final int offset) {
        return analysis.references(new FilePosition(file, offset), true, Cancellation.none());
    }

    /**
     * Requests hover in a document.
     *
     * @param analysis current analysis
     * @param file open document
     * @param offset UTF-16 caret offset
     * @return the host's hover, or {@code null}
     */
    @Nullable
    private static Hover hover(@NotNull final Analysis analysis, @NotNull final FileId file, final int offset) {
        return analysis.hover(new FilePosition(file, offset), Cancellation.none());
    }
}
