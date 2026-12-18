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

package de.splatgames.aether.xini.format;

import de.splatgames.aether.nodes.format.cst.TextDiff;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies formatter result invariants, immutability and source-safe summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniFormatResultTest {

    @Test
    @DisplayName("status determines changed and succeeded exactly")
    void statusDeterminesFlags() {
        for (final XiniFormatResult.Status status : XiniFormatResult.Status.values()) {
            final XiniFormatResult result = new XiniFormatResult("text", status, XiniLevel.XINI,
                    List.of(), List.of());
            assertThat(result.changed()).isEqualTo(status == XiniFormatResult.Status.FORMATTED);
            assertThat(result.succeeded()).isEqualTo(status != XiniFormatResult.Status.REFUSED);
            assertThat(result.level()).isEqualTo(XiniLevel.XINI);
        }
    }

    @Test
    @DisplayName("only formatted status may carry source edits")
    void validatesEditInvariant() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("test.xini", "a\n"));
        final List<?> edits = TextDiff.minimalEdits(unit.id(), "a\n", "b\n");

        assertThat(new XiniFormatResult("b\n", XiniFormatResult.Status.FORMATTED, XiniLevel.XINI,
                TextDiff.minimalEdits(unit.id(), "a\n", "b\n"), List.of()).edits()).hasSize(1);
        assertThatIllegalArgumentException().isThrownBy(() -> new XiniFormatResult(
                "a\n", XiniFormatResult.Status.UNCHANGED, XiniLevel.XINI,
                TextDiff.minimalEdits(unit.id(), "a\n", "b\n"), List.of()));
        assertThat(edits).hasSize(1);
    }

    @Test
    @DisplayName("lists are defensively copied and exposed as unmodifiable")
    void freezesLists() {
        final ArrayList<de.splatgames.aether.nodes.diagnostic.suggest.TextEdit> edits = new ArrayList<>();
        final XiniFormatResult result = new XiniFormatResult("", XiniFormatResult.Status.UNCHANGED,
                XiniLevel.XINI, edits, List.of());
        edits.clear();

        assertThat(result.edits()).isEmpty();
        assertThatThrownBy(() -> result.edits().add(null)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> result.diagnostics().add(null)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("summary excludes source text and diagnostic messages")
    void summaryDoesNotExposeText() {
        final String secret = "QZXJWVQ";
        final String input = "\n#xini 1\nsecret k = \"" + secret + "\"\n";
        final XiniFormatResult result = XiniFormatter.create().format(SourceUnit.standalone(
                SourceText.of("secret.xini", input)));

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.REFUSED);
        assertThat(result.toString()).doesNotContain(secret, input, "marker position");
        assertThat(result.toString()).contains("status=REFUSED", "changed=false", "length=" + input.length());
    }

    @Test
    @DisplayName("constructor rejects null components")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> new XiniFormatResult(
                null, XiniFormatResult.Status.UNCHANGED, XiniLevel.XINI, List.of(), List.of()));
        assertThatNullPointerException().isThrownBy(() -> new XiniFormatResult(
                "", null, XiniLevel.XINI, List.of(), List.of()));
        assertThatNullPointerException().isThrownBy(() -> new XiniFormatResult(
                "", XiniFormatResult.Status.UNCHANGED, null, List.of(), List.of()));
        assertThatNullPointerException().isThrownBy(() -> new XiniFormatResult(
                "", XiniFormatResult.Status.UNCHANGED, XiniLevel.XINI, null, List.of()));
        assertThatNullPointerException().isThrownBy(() -> new XiniFormatResult(
                "", XiniFormatResult.Status.UNCHANGED, XiniLevel.XINI, List.of(), null));
    }
}
