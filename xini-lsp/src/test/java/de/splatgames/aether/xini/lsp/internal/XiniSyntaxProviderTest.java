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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies per-document level selection and diagnostic forwarding by the IDE syntax provider.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniSyntaxProviderTest {

    /**
     * Shared immutable provider under test.
     */
    @NotNull
    private static final XiniSyntaxProvider PROVIDER = new XiniSyntaxProvider(XiniParseOptions.defaults());

    /**
     * Verifies marker and URI precedence, including case and query suffix handling.
     */
    @Test
    @DisplayName("marker and exact URI suffix select the document language level")
    void markerAndExactUriSuffixSelectTheDocumentLanguageLevel() {
        assertXiniLevel("file:///plain.ini", "#xini 1\nunit T: long { tick = 1 }\n", true);
        assertXiniLevel("file:///plain.xini", "unit T: long { tick = 1 }\n", true);
        assertXiniLevel("untitled:Untitled-1", "unit T: long { tick = 1 }\n", false);
        assertXiniLevel("file:///A.XINI", "unit T: long { tick = 1 }\n", true);
        assertXiniLevel("file:///a.xini?x=1", "unit T: long { tick = 1 }\n", false);
    }

    @Test
    @DisplayName("only a library address may declare without a body")
    void onlyALibraryAddressMayDeclareWithoutABody() {
        final String text = "#xini 1.1\n#module xini.clock\n\nscript {\n    #[intrinsic]\n"
                + "    pub fn now() -> long;\n}\n";

        assertThat(codeIds(parseDiagnostics("xini:clock", text))).isEmpty();
        assertThat(codeIds(parseDiagnostics("xini:unknown", text))).isEmpty();
        assertThat(codeIds(parseDiagnostics("file:///clock.xini", text))).isNotEmpty();
        assertThat(codeIds(parseDiagnostics("file:///xini:clock", text))).isNotEmpty();
    }

    @Test
    @DisplayName("documentation comments follow the version the marker names")
    void documentationCommentsFollowTheVersionTheMarkerNames() {
        assertThat(codeIds(parseDiagnostics("file:///docs.xini", "#xini 1.1\n//! The file.\n/// The key.\nk = 1\n")))
                .isEmpty();
        assertThat(codeIds(parseDiagnostics("file:///docs.xini", "#xini 1.1\n/// The key.\n\nk = 1\n")))
                .containsExactly("XINI0100");
        assertThat(codeIds(parseDiagnostics("file:///docs.xini", "#xini 1.0\n/// The key.\nk = 1\n")))
                .contains("XINI0029")
                .doesNotContain("XINI0100");
    }

    /**
     * Verifies the returned syntax tree belongs to the exact host source unit.
     */
    @Test
    @DisplayName("parse attaches the returned tree to the supplied unit")
    void parseAttachesTheReturnedTreeToTheSuppliedUnit() {
        final SourceMap sources = SourceMap.create();
        final SourceText text = SourceText.of("file:///given.xini", "x = 1\n");
        final SourceUnit unit = sources.addRoot(text);
        final ParsedFile result = PROVIDER.parse(text, sources, unit, Diagnostics.create(), Cancellation.NONE);

        assertThat(result.text()).isSameAs(text);
        assertThat(result.tree().unit()).isEqualTo(unit.id());
    }

    /**
     * Verifies ordinary parse errors are forwarded without remapping.
     */
    @Test
    @DisplayName("parse diagnostics retain their XINI codes")
    void parseDiagnosticsRetainTheirXiniCodes() {
        final Diagnostics diagnostics = parseDiagnostics(
                "file:///broken.xini", "#xini 1\n[a]\nx = \"open");

        assertThat(codeIds(diagnostics)).contains("XINI1000");
    }

    /**
     * Verifies malformed marker diagnostics are emitted after parsing.
     */
    @Test
    @DisplayName("malformed markers retain the level detection code")
    void malformedMarkersRetainTheLevelDetectionCode() {
        final Diagnostics diagnostics = parseDiagnostics("file:///marker.xini", "#xini x\nx = 1\n");

        assertThat(codeIds(diagnostics)).contains("XINI0002");
    }

    /**
     * Verifies recovery never exposes an ambiguous secret key through a missing-delimiter diagnostic.
     */
    @Test
    @DisplayName("ambiguous secret key diagnostics use the secret mask")
    void ambiguousSecretKeyDiagnosticsUseTheSecretMask() {
        final String marker = "MARKER_7f3a";
        final Diagnostics diagnostics = parseDiagnostics(
                "file:///secret.xini", "#xini 1\n[secret]\nsecret password " + marker + "\n");
        final Diagnostic diagnostic = diagnostics.snapshot().stream()
                .filter(candidate -> candidate.code() == XiniSyntaxCodes.MISSING_DELIMITER)
                .findFirst()
                .orElseThrow();

        assertThat(diagnostic.message().toRawString()).isEqualTo("{key=\"<secret>\"}");
        assertThat(diagnostic.message().toPlainString())
                .isEqualTo("expected `=` or `:` after key `<secret>`")
                .doesNotContain(marker);
    }

    /**
     * Verifies cancellation is checked before level detection or parsing.
     */
    @Test
    @DisplayName("pre-cancelled parsing aborts without a partial result")
    void preCancelledParsingAbortsWithoutAPartialResult() {
        final SourceMap sources = SourceMap.create();
        final SourceText text = SourceText.of("file:///cancelled.xini", "x = 1\n");
        final SourceUnit unit = sources.addRoot(text);

        assertThatThrownBy(() -> PROVIDER.parse(text, sources, unit, Diagnostics.create(), () -> true))
                .isInstanceOf(CancelledException.class);
    }

    /**
     * Parses one unit declaration and verifies whether the effective level recognizes its XINI node.
     *
     * @param uri document URI
     * @param text complete source text
     * @param expectedXini whether XINI level is expected
     */
    private static void assertXiniLevel(@NotNull final String uri,
                                        @NotNull final String text,
                                        final boolean expectedXini) {
        final ParsedFile parsed = parse(uri, text, Diagnostics.create());
        if (expectedXini) {
            assertThat(parsed.tree().root().descendants())
                    .extracting(SyntaxNode::kind)
                    .contains(XiniKind.UNIT_DECLARATION.kind());
        } else {
            assertThat(parsed.tree().root().descendants())
                    .extracting(SyntaxNode::kind)
                    .doesNotContain(XiniKind.UNIT_DECLARATION.kind());
        }
    }

    /**
     * Parses one source and returns its diagnostic collector.
     *
     * @param uri document URI
     * @param text complete source text
     * @return populated collector
     */
    @NotNull
    private static Diagnostics parseDiagnostics(@NotNull final String uri, @NotNull final String text) {
        final Diagnostics diagnostics = Diagnostics.create();
        parse(uri, text, diagnostics);
        return diagnostics;
    }

    /**
     * Parses one standalone root with the shared provider.
     *
     * @param uri document URI
     * @param text complete source text
     * @param diagnostics destination diagnostic collector
     * @return parsed file
     */
    @NotNull
    private static ParsedFile parse(@NotNull final String uri,
                                    @NotNull final String text,
                                    @NotNull final Diagnostics diagnostics) {
        final SourceMap sources = SourceMap.create();
        final SourceText source = SourceText.of(uri, text);
        final SourceUnit unit = sources.addRoot(source);
        return PROVIDER.parse(source, sources, unit, diagnostics, Cancellation.NONE);
    }

    /**
     * Extracts all non-null diagnostic identifiers.
     *
     * @param diagnostics populated collector
     * @return identifiers in emission order
     */
    @NotNull
    private static List<String> codeIds(@NotNull final Diagnostics diagnostics) {
        return diagnostics.snapshot().stream()
                .map(Diagnostic::code)
                .filter(java.util.Objects::nonNull)
                .map(code -> code.id())
                .toList();
    }
}
