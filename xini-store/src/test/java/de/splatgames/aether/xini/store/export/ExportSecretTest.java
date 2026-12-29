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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that no view of an export leaks the value of a secret key unless the caller asks for it.
 *
 * <p>The markers are drawn from the Greek alphabet, which no fixture text uses, and every window of four characters of
 * a marker is searched, so a leak of a cut-off piece is found as well as a leak of the whole value. Each negative
 * check has its positive control: the marker is present under {@code REVEAL}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportSecretTest {

    private static final String DATA = "ΩΞΨΣΦΛΜΠΓΔ";

    private static final String SECTION = "θλψωξζηχβν";

    private static final String COMPUTED = "αβγδεζηθικ";

    private static final String VOLATILE = "ΠΡΣΤΥΦΧΨΩΑ";

    private static final String SOURCE = "#xini 1\n#scripts allow\n"
            + "secret pw = \"" + DATA + "\"\n"
            + "secret vol = \"" + VOLATILE + "\"\n"
            + "secret sc: string = ${ \"" + COMPUTED + "\" }\n"
            + "plain = \"visible\"\n"
            + "secret [db]\n"
            + "pass = \"" + SECTION + "\"\n";

    private static final List<String> MARKERS = List.of(DATA, SECTION, COMPUTED, VOLATILE);

    @NotNull
    private static XiniResolvedSnapshot snapshot() {
        return ExportFixtures.load(SOURCE, ScriptMode.ALLOW);
    }

    private static void assertNoWindow(@NotNull final String haystack, @NotNull final String where) {
        for (final String marker : MARKERS) {
            for (int start = 0; start + 4 <= marker.length(); start++) {
                final String window = marker.substring(start, start + 4);
                assertThat(haystack).as(where + " must not hold a window of a secret").doesNotContain(window);
            }
        }
    }

    private static void assertAllWindows(@NotNull final String haystack, @NotNull final String where) {
        for (final String marker : MARKERS) {
            assertThat(haystack).as(where + " positive control").contains(marker);
        }
    }

    /**
     * Supplies a secret value for the computed key and records every call.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Supplier implements ExportValues {

        private final List<String> calls = new ArrayList<>();

        @Nullable
        @Override
        public XiniValue current(@NotNull final ResolvedEntry entry) {
            this.calls.add(entry.path().toString());
            return XiniValue.of(VOLATILE);
        }

        @Nullable
        @Override
        public XiniValue evaluate(@NotNull final ResolvedEntry entry) {
            this.calls.add(entry.path().toString());
            return XiniValue.of(COMPUTED);
        }
    }

    @Test
    @DisplayName("by default no secret reaches JSON or flattened XINI, and the masked keys are present")
    void redactedByDefault() {
        final Supplier supplier = new Supplier();
        final XiniResolvedSnapshot snapshot = snapshot();
        for (final XiniExport options : List.of(XiniExport.json(), XiniExport.flatXini(),
                XiniExport.json().withVolatileValues(XiniExport.VolatileValues.CURRENT),
                XiniExport.flatXini().withVolatileValues(XiniExport.VolatileValues.CURRENT)
                        .withComputed(XiniExport.Computed.SOURCE))) {
            final String text = XiniExporter.export(snapshot, supplier, options, Cancellation.NONE).text();
            assertAll(options.toString(),
                    () -> assertNoWindow(text, options.format() + " text"),
                    () -> assertThat(text).contains("visible")
                            .contains(options.format() == XiniExport.Format.JSON ? "***" : "<redacted>"));
        }
        assertThat(supplier.calls).as("masked keys are never evaluated or read from memory").isEmpty();
    }

    @Test
    @DisplayName("omitting secrets leaves no trace of the keys' values and no mask")
    void omitted() {
        final XiniResolvedSnapshot snapshot = snapshot();
        for (final XiniExport options : List.of(XiniExport.json().withSecrets(XiniExport.Secrets.OMIT),
                XiniExport.flatXini().withSecrets(XiniExport.Secrets.OMIT))) {
            final String text = ExportFixtures.export(snapshot, options).text();
            assertAll(options.toString(),
                    () -> assertNoWindow(text, "text"),
                    () -> assertThat(text).doesNotContain("***").contains("visible"));
        }
    }

    @Test
    @DisplayName("revealing secrets writes every value, with a positive control for each marker")
    void revealed() {
        final XiniResolvedSnapshot snapshot = snapshot();
        final XiniExport json = XiniExport.json().withSecrets(XiniExport.Secrets.REVEAL);
        final XiniExport flat = XiniExport.flatXini().withSecrets(XiniExport.Secrets.REVEAL)
                .withComputed(XiniExport.Computed.SOURCE);
        assertAll(
                () -> assertAllWindows(XiniExporter.export(snapshot, new Supplier(), json,
                        Cancellation.NONE).text(), "JSON"),
                () -> assertAllWindows(ExportFixtures.export(snapshot, flat).text(), "flattened XINI"),
                () -> assertThat(ExportFixtures.export(snapshot, flat).text()).contains("secret pw: string = \""
                        + DATA + "\""));
    }

    @Test
    @DisplayName("a masked key keeps its secret flag and its declared type and is written as the placeholder")
    void maskedKeyFlagAndAnnotation() {
        assertThat(ExportFixtures.export(snapshot(), XiniExport.flatXini()).text()).isEqualTo(
                "#xini 1\n\nsecret pw = <redacted>\nsecret vol = <redacted>\nsecret sc: string = <redacted>\n"
                        + "plain: string = \"visible\"\n\n[db]\nsecret pass = <redacted>\n");
    }

    @Test
    @DisplayName("a flattened export with masked keys does not load, and reports the placeholder once per key")
    void maskedExportDoesNotLoad() {
        final String text = ExportFixtures.export(snapshot(), XiniExport.flatXini()).text();
        assertThat(ExportFixtures.codes(text)).containsExactly("XINI1033", "XINI1033", "XINI1033", "XINI1033");
    }

    @Test
    @DisplayName("masked lists, maps and quantities keep their declared types and do not load")
    void maskedCompositesKeepTheirTypes() {
        final String text = ExportFixtures.text("#xini 1\n"
                + "unit Ticks: long { t = 1, sec = 20t }\n"
                + "secret names: List<string> = [\"" + DATA + "\"]\n"
                + "secret pairs: Map<string, int> = {" + "k" + " = 1}\n"
                + "secret delay: Ticks = 3sec\n"
                + "secret untyped = {" + "k" + " = [1, 2]}\n", XiniExport.flatXini());
        assertAll(
                () -> assertThat(text).isEqualTo("#xini 1\n\nunit Ticks: long { t = 1, sec = 20 }\n\n"
                        + "secret names: List<string> = <redacted>\n"
                        + "secret pairs: Map<string, int> = <redacted>\n"
                        + "secret delay: Ticks = <redacted>\n"
                        + "secret untyped = <redacted>\n"),
                () -> assertNoWindow(text, "text"),
                () -> assertThat(ExportFixtures.codes(text))
                        .containsExactly("XINI1033", "XINI1033", "XINI1033", "XINI1033"));
    }

    @Test
    @DisplayName("a secret computed key in a file that denies scripts is masked and raises no error")
    void secretComputedKeyUnderDeny() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(
                "#xini 1\nsecret sc = ${ \"" + COMPUTED + "\" }\n", ScriptMode.ALLOW);
        final ExportResult result = ExportFixtures.export(snapshot, XiniExport.json().withIndent(0));
        assertAll(
                () -> assertThat(result.text()).isEqualTo("{\"sc\":\"***\"}\n"),
                () -> assertNoWindow(result.text(), "text"));
    }

    @Test
    @DisplayName("no diagnostic of a refused export holds a window of a secret")
    void diagnosticsAreFreeOfSecrets() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(
                SOURCE.replace("plain = \"visible\"\n", "plain = \"visible\"\nc = ${ 1 }\nd: int = ${ 2 }\n"),
                ScriptMode.ALLOW);
        final List<ExportResult> refusals = List.of(
                XiniExporter.export(snapshot, ExportValues.NONE, XiniExport.json(), Cancellation.NONE),
                ExportFixtures.export(snapshot, XiniExport.json().withSecrets(XiniExport.Secrets.REVEAL)),
                ExportFixtures.export(snapshot, XiniExport.flatXini().withMaxLength(30)),
                ExportFixtures.export(snapshot, XiniExport.json().withMaxLength(30)
                        .withSecrets(XiniExport.Secrets.REVEAL)));
        for (final ExportResult refusal : refusals) {
            assertThat(refusal.isWritten()).isFalse();
            final StringBuilder all = new StringBuilder(refusal.toString());
            refusal.diagnostics().forEach(diagnostic -> all.append(diagnostic.message().toPlainString())
                    .append(diagnostic).append(diagnostic.labels()));
            assertNoWindow(all.toString(), "diagnostics");
        }
    }

    @Test
    @DisplayName("no toString of an export type holds a window of a secret, even when the values are revealed")
    void toStringsAreFreeOfSecrets() {
        final XiniResolvedSnapshot snapshot = snapshot();
        final AtomicReference<ExportDocument> captured = new AtomicReference<>();
        final ExportSink recording = (document, cancellation) -> {
            captured.set(document);
            return ExportResult.written("recorded");
        };
        final XiniExport options = XiniExport.flatXini().withSecrets(XiniExport.Secrets.REVEAL)
                .withComputed(XiniExport.Computed.SOURCE);
        final ExportResult result = XiniExporter.export(snapshot, ExportFixtures.SELF_CONTAINED, options, recording,
                Cancellation.NONE);
        final ExportDocument document = captured.get();
        final StringBuilder all = new StringBuilder(result.toString()).append(document).append(options);
        for (final ExportEntry entry : document.entries()) {
            all.append(entry).append(entry.content()).append(entry.modifiers());
        }
        final String revealedJson = ExportFixtures.export(snapshot, XiniExport.json()
                .withSecrets(XiniExport.Secrets.REVEAL).withComputed(XiniExport.Computed.OMIT)).toString();
        all.append(revealedJson);
        assertAll(
                () -> assertThat(document.entries()).hasSize(5),
                () -> assertNoWindow(all.toString(), "toString"),
                () -> assertThat(all.toString()).contains("Value[text]").contains("Source[length="));
    }

    @Test
    @DisplayName("content records print the kind of their value, never the value")
    void contentToString() {
        assertAll(
                () -> assertThat(new ExportContent.Value(XiniValue.of(DATA))).hasToString("Value[text]"),
                () -> assertThat(new ExportContent.Source(COMPUTED)).hasToString("Source[length=10]"),
                () -> assertThat(new ExportContent.Redacted()).hasToString("Redacted"));
    }

    @Test
    @DisplayName("the revealed payload of a secret is exported, not its carrier")
    void revealedCarrierIsUnwrapped() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\nsecret k: int = 5\n");
        assertThat(snapshot.entries().getFirst().value()).isInstanceOf(XiniValue.Secret.class);
        assertThat(ExportFixtures.export(snapshot,
                XiniExport.json().withIndent(0).withSecrets(XiniExport.Secrets.REVEAL)).text())
                .isEqualTo("{\"k\":5}\n");
    }
}
