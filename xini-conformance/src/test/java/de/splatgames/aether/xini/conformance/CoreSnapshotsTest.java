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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the literal core snapshot formats and their security-sensitive edge cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CoreSnapshotsTest {

    @Test
    @DisplayName("entries list a resolved integer")
    void entriesListAResolvedInteger() {
        assertThat(CoreSnapshots.entries("#xini 1\nk = 1"))
                .isEqualTo("k = int 1\n");
    }

    @Test
    @DisplayName("entries mask a secret value")
    void entriesMaskASecretValue() {
        assertThat(CoreSnapshots.entries("#xini 1\nsecret k = \"not-for-output\""))
                .isEqualTo("k {secret} = ***\n");
    }

    @Test
    @DisplayName("value and access listings do not expose a secret")
    void valueAndAccessListingsMaskASecret() {
        final String input = "#xini 1\nsecret k = \"not-for-output\"";

        assertThat(CoreSnapshots.values(input))
                .isEqualTo("k = ***\n")
                .doesNotContain("not-for-output");
        assertThat(CoreSnapshots.access(input))
                .isEmpty();
    }

    @Test
    @DisplayName("the complete value listing appends diagnostics after literal value lines")
    void valuesOfListsValuesBeforeDiagnostics() {
        final XiniLoad load = XiniModel.load("#xini 1\nk = 1\nbroken = \"\\q\"");

        assertThat(CoreSnapshots.valuesOf(load)).isEqualTo("""
                k = integer adaptable int 1 | 1
                error XINI1001 3:11
                """);
    }

    @Test
    @DisplayName("an empty string view leaves no trailing blank")
    void emptyViewLeavesNoTrailingBlank() {
        assertThat(CoreSnapshots.entries("#xini 1\nk ="))
                .isEqualTo("k = string\n");
        assertThat(CoreSnapshots.values("#xini 1\nk ="))
                .isEqualTo("k = text fixed string - |\n");
    }

    @Test
    @DisplayName("value listings distinguish bare text from quoted strings")
    void valueListingsDistinguishBareTextFromQuotedStrings() {
        assertThat(CoreSnapshots.values("#xini 1\na = hello\nb = \"hello\"\nc = 'hello'"))
                .isEqualTo("a = text fixed string - | hello\n"
                        + "b = string fixed string - | hello\n"
                        + "c = string fixed string - | hello\n");
    }

    @Test
    @DisplayName("value listings render declared text-like values")
    void valueListingsRenderDeclaredTextLikeValues() {
        assertThat(CoreSnapshots.values("#xini 1\np: path = /tmp"))
                .isEqualTo("p = typed fixed path /tmp | /tmp\n");
    }

    @Test
    @DisplayName("a binary32 carrier is not rendered as a widened double")
    void floatCarrierUsesBinary32Text() {
        assertThat(CoreSnapshots.values("#xini 1\nr = 0.1F"))
                .isEqualTo("r = float fixed float 0.1 | 0.1F\n");
    }

    @Test
    @DisplayName("a list element containing a comma stays quoted")
    void listElementContainingACommaStaysQuoted() {
        assertThat(CoreSnapshots.values("#xini 1\nl = [\"a, b\"]"))
                .isEqualTo("l = list fixed List<string> [\"a, b\"] | [\"a, b\"]\n");
    }

    @Test
    @DisplayName("diagnostics at one position are sorted by code")
    void diagnosticsAtOnePositionAreSortedByCode() {
        assertThat(CoreSnapshots.diagnostics("#xini 1\nx = ${x"))
                .isEqualTo("error XINI2001 2:5\nwarning XINI2015 2:5\n");
    }

    @Test
    @DisplayName("conversion listings distinguish an unrepresentable double")
    void conversionListingsDistinguishAnUnrepresentableDouble() {
        assertThat(CoreSnapshots.access("#xini 1\nn = 9007199254740993"))
                .contains("n double unrepresentable | unrepresentable\n");
    }

    @Test
    @DisplayName("converted map keys are quoted and escaped")
    void convertedMapKeysAreQuotedAndEscaped() {
        assertThat(CoreSnapshots.access("#xini 1\nm = { \"a\\rb\" = 1, \"c = 1, d\" = 2 }"))
                .contains("Map {\"a\\u{000D}b\" = 1, \"c = 1, d\" = 2}")
                .doesNotContain("\r");
    }

    @Test
    @DisplayName("value listings distinguish adaptable and fixed literals")
    void valueListingsDistinguishAdaptableAndFixedLiterals() {
        final String values = CoreSnapshots.values("#xini 1\ntimeout = 30L\nbig = 3000000000\nkeep = 30d\nscale = 1e3");

        assertThat(values)
                .contains("timeout = integer fixed long 30 | 30L\n")
                .contains("big = integer adaptable long 3000000000 | 3000000000\n")
                .contains("keep = float fixed double 30.0 | 30d\n")
                .contains("scale = float adaptable double 1000.0 | 1e3\n");
    }

    @Test
    @DisplayName("access listings add every declared quantity type behind the fixed types")
    void accessListingsAddDeclaredQuantityTypes() {
        assertThat(CoreSnapshots.access("#xini 1\nunit T { t = 1 }\nunit S { r = 1, rr = 2r }\nx: T = 5t"))
                .endsWith("""
                        x List<string> mismatch | mismatch
                        x Map<string, int> mismatch | mismatch
                        x T XiniQuantity 5t | XiniQuantity 5t
                        x List<T> mismatch | mismatch
                        x Map<string, T> mismatch | mismatch
                        x S mismatch | unparsable
                        x List<S> mismatch | mismatch
                        x Map<string, S> mismatch | mismatch
                        """);
        assertThat(CoreSnapshots.access("#xini 1\nx = 5").lines()).hasSize(25);
    }

    @Test
    @DisplayName("a load in a script mode the file does not request is rejected")
    void loadRejectsAnUnrequestedScriptMode() {
        assertThat(XiniModel.load("#xini 1\n#scripts allow\nk = 1", ScriptMode.ALLOW).hasErrors()).isFalse();
        assertThatThrownBy(() -> XiniModel.load("#xini 1\nk = 1", ScriptMode.ALLOW))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("the in-memory root is read in script mode");
    }

    @Test
    @DisplayName("a locationless diagnostic uses a dash position")
    void locationlessDiagnosticUsesADashPosition() {
        final XiniLoad loaded = XiniModel.load("#xini 1\nk = 1");
        final Diagnostic diagnostic = Diagnostic.builder(
                XiniSyntaxCodes.MALFORMED_MARKER,
                XiniSyntaxCodes.MALFORMED_MARKER.message(Arg.text("problem", "no version"))).build();
        final XiniLoad locationless = new XiniLoad(
                loaded.snapshot(), loaded.graph(), DiagnosticList.of(List.of(diagnostic)), List.of());

        assertThat(CoreSnapshots.diagnosticsOf(locationless))
                .isEqualTo("error XINI0002 -\n");
    }

    @Test
    @DisplayName("diagnostic columns count Unicode code points")
    void diagnosticColumnsCountCodePoints() {
        assertThat(CoreSnapshots.diagnostics("#xini 1\n\"😀\" = \"\\q\""))
                .isEqualTo("error XINI1001 2:8\n");
    }

    @Test
    @DisplayName("XINI snapshots require the marker on line one")
    void xiniSnapshotsRequireTheMarker() {
        assertThatThrownBy(() -> CoreSnapshots.entries("k = 1"))
                .isInstanceOf(AssertionError.class)
                .hasMessage("a core input starts with the marker");
    }

    @Test
    @DisplayName("INI snapshots reject a first-line XINI marker")
    void iniSnapshotsRejectTheMarker() {
        assertThatThrownBy(() -> CoreSnapshots.ini("#xini 1\nk = 1"))
                .isInstanceOf(AssertionError.class)
                .hasMessage("a core INI input has no XINI marker on line 1");
    }

    @Test
    @DisplayName("text loading rejects an unpaired surrogate")
    void textLoadingRejectsAnUnpairedSurrogate() {
        assertThatThrownBy(() -> XiniModel.load("#xini 1\nk = \uD800"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("offset 12");
    }
}
