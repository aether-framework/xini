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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the computed-key policies, the script-mode checks and the volatile-value policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportComputedTest {

    private static final String ONE_KEY = "#xini 1\n#scripts allow\nc: int = ${ 1 + 2 }\n";

    /**
     * Supplies fixed answers and records every call.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Stub implements ExportValues {

        private final List<String> calls = new ArrayList<>();

        private final XiniValue evaluated;

        private final XiniValue current;

        private Stub(@Nullable final XiniValue evaluated, @Nullable final XiniValue current) {
            this.evaluated = evaluated;
            this.current = current;
        }

        @Nullable
        @Override
        public XiniValue current(@NotNull final ResolvedEntry entry) {
            this.calls.add("current " + entry.path());
            return this.current;
        }

        @Nullable
        @Override
        public XiniValue evaluate(@NotNull final ResolvedEntry entry) {
            this.calls.add("evaluate " + entry.path());
            return this.evaluated;
        }
    }

    @NotNull
    private static ExportResult export(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final ExportValues values,
                                       @NotNull final XiniExport options) {
        return XiniExporter.export(snapshot, values, options, Cancellation.NONE);
    }

    @Test
    @DisplayName("an evaluated value is written in both formats")
    void evaluatedValueIsWritten() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(ONE_KEY, ScriptMode.ALLOW);
        final Stub stub = new Stub(XiniValue.of(3), null);
        assertAll(
                () -> assertThat(export(snapshot, stub, XiniExport.json().withIndent(0)).text())
                        .isEqualTo("{\"c\":3}\n"),
                () -> assertThat(export(snapshot, stub, XiniExport.flatXini()).text())
                        .isEqualTo("#xini 1\n\nc: int = 3\n"),
                () -> assertThat(stub.calls).containsExactly("evaluate c", "evaluate c"));
    }

    @Test
    @DisplayName("a missing evaluated value is XINI4101 at the key")
    void missingValueIsReported() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(ONE_KEY, ScriptMode.ALLOW);
        final ExportResult result = export(snapshot, ExportValues.NONE, XiniExport.json());
        assertThat(result.isWritten()).isFalse();
        final Diagnostic diagnostic = result.diagnostics().getFirst();
        assertAll(
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(diagnostic.code().id()).isEqualTo("XINI4101"),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("no evaluated value was supplied for the computed key `c`"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(
                        snapshot.find(XiniPath.of("c")).winner().declaration().keySpan()));
    }

    @Test
    @DisplayName("a supplier that returns a script instead of a value is XINI4101")
    void scriptResultIsReported() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(ONE_KEY, ScriptMode.ALLOW);
        final XiniValue script = snapshot.find(XiniPath.of("c")).value();
        final ExportResult result = export(snapshot, new Stub(script, null), XiniExport.json());
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI4101");
    }

    @Test
    @DisplayName("a secret carrier returned by the supplier is unwrapped and masked by the key, not the carrier")
    void secretCarrierIsUnwrapped() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(ONE_KEY, ScriptMode.ALLOW);
        final ExportResult result = export(snapshot, new Stub(XiniValue.secret(XiniValue.of(3)), null),
                XiniExport.json().withIndent(0));
        assertThat(result.text()).isEqualTo("{\"c\":3}\n");
    }

    @Test
    @DisplayName("17 computed keys under script mode text list 16 paths and the rest in one XINI4100")
    void seventeenKeysUnderTextMode() {
        final StringBuilder source = new StringBuilder("#xini 1\n#scripts text\n");
        for (int index = 1; index <= 17; index++) {
            source.append("c").append(index < 10 ? "0" : "").append(index).append(": int = ${ ").append(index)
                    .append(" }\n");
        }
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(source.toString(), ScriptMode.ALLOW);
        final ExportResult result = export(snapshot, ExportValues.NONE, XiniExport.json());
        assertAll(
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().getFirst().code().id()).isEqualTo("XINI4100"),
                () -> assertThat(result.diagnostics().getFirst().message().toPlainString()).isEqualTo(
                        "script mode allow is required to export the evaluated value of 17 computed keys: "
                                + "`c01`, `c02`, `c03`, `c04`, `c05`, `c06`, `c07`, `c08`, `c09`, `c10`, `c11`, "
                                + "`c12`, `c13`, `c14`, `c15`, `c16`, and 1 more"));
    }

    @Test
    @DisplayName("one computed key under script mode deny is XINI4100 with the key listed")
    void oneKeyUnderDeny() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\nc: int = ${ 1 }\n", ScriptMode.ALLOW);
        final ExportResult result = export(snapshot, ExportValues.NONE, XiniExport.flatXini());
        assertThat(result.diagnostics().getFirst().message().toPlainString()).isEqualTo(
                "script mode allow is required to export the evaluated value of 1 computed key: `c`");
    }

    @Test
    @DisplayName("source text of a computed key is written byte for byte, under #scripts text when no script runs")
    void sourceUnderText() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(
                "#xini 1\n#scripts text\nc = ${ 1 +  2 }\n", ScriptMode.ALLOW);
        final ExportResult result = export(snapshot, ExportFixtures.SELF_CONTAINED,
                XiniExport.flatXini().withComputed(XiniExport.Computed.SOURCE));
        assertThat(result.text()).isEqualTo("#xini 1\n#scripts text\n\nc = ${ 1 +  2 }\n");
    }

    @Test
    @DisplayName("source text keeps the declared type of the key")
    void sourceKeepsDeclaredType() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(ONE_KEY, ScriptMode.ALLOW);
        assertThat(export(snapshot, ExportFixtures.SELF_CONTAINED, XiniExport.flatXini()
                .withComputed(XiniExport.Computed.SOURCE)).text())
                .isEqualTo("#xini 1\n#scripts allow\n\nc: int = ${ 1 + 2 }\n");
    }

    @Test
    @DisplayName("source text of a 1.1 file is written under #xini 1.1, its evaluated value under #xini 1")
    void sourceKeepsTheVersion() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(
                "#xini 1.1\n#scripts allow\nc: int = ${ 1 + 2 }\n", ScriptMode.ALLOW);
        assertAll(
                () -> assertThat(export(snapshot, ExportFixtures.SELF_CONTAINED, XiniExport.flatXini()
                        .withComputed(XiniExport.Computed.SOURCE)).text())
                        .isEqualTo("#xini 1.1\n#scripts allow\n\nc: int = ${ 1 + 2 }\n"),
                () -> assertThat(export(snapshot, new Stub(XiniValue.of(3), null), XiniExport.flatXini()).text())
                        .isEqualTo("#xini 1\n\nc: int = 3\n"));
    }

    @Test
    @DisplayName("the newest version among the files of the scripts decides, not the version of the root")
    void sourceTakesTheNewestVersion() {
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("app.xini", "#xini 1\n#scripts allow\n#include \"part.xini\"\na: int = ${ 1 }\n");
        files.put("part.xini", "#xini 1.1\n#scripts allow\nb: int = ${ 2 }\n");
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(files, "app.xini",
                ScriptCeiling.of(ScriptMode.ALLOW));
        assertThat(export(snapshot, ExportFixtures.SELF_CONTAINED, XiniExport.flatXini()
                .withOrder(XiniExport.Order.SORTED).withComputed(XiniExport.Computed.SOURCE)).text())
                .isEqualTo("#xini 1.1\n#scripts allow\n\na: int = ${ 1 }\nb: int = ${ 2 }\n");
    }

    @Test
    @DisplayName("a supplier that does not say what a script needs refuses the source, never writes it")
    void sourceWithoutKnowledgeIsRefused() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(ONE_KEY, ScriptMode.ALLOW);
        final ExportResult result = export(snapshot, ExportValues.NONE,
                XiniExport.flatXini().withComputed(XiniExport.Computed.SOURCE));
        assertAll(
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI4106"),
                () -> assertThat(result.diagnostics().getFirst().message().toPlainString())
                        .startsWith("the script of `c` cannot be written as source: "));
    }

    @Test
    @DisplayName("source text under script mode deny is XINI4102 per key")
    void sourceUnderDeny() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\na = ${ 1 }\nb = ${ 2 }\n",
                ScriptMode.ALLOW);
        final ExportResult result = export(snapshot, ExportValues.NONE,
                XiniExport.flatXini().withComputed(XiniExport.Computed.SOURCE));
        assertAll(
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI4102", "XINI4102"),
                () -> assertThat(result.diagnostics().get(1).message().toPlainString()).isEqualTo(
                        "the script source of `b` is not available: its file runs under script mode deny"),
                () -> assertThat(result.diagnostics().get(1).anchorSpan()).isEqualTo(
                        snapshot.find(XiniPath.of("b")).winner().declaration().keySpan()));
    }

    @Test
    @DisplayName("omitting computed keys leaves them out in both formats, whatever the script mode")
    void omitComputed() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\nk = 1\nc = ${ 1 }\n", ScriptMode.ALLOW);
        assertAll(
                () -> assertThat(export(snapshot, ExportValues.NONE, XiniExport.json().withIndent(0)
                        .withComputed(XiniExport.Computed.OMIT)).text()).isEqualTo("{\"k\":1}\n"),
                () -> assertThat(export(snapshot, ExportValues.NONE, XiniExport.flatXini()
                        .withComputed(XiniExport.Computed.OMIT)).text()).isEqualTo("#xini 1\n\nk: int = 1\n"));
    }

    @Test
    @DisplayName("problems of several keys are reported together in key order, nothing is written")
    void problemsAreReportedTogether() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(
                "#xini 1\n#scripts allow\nb = ${ 1 }\na = ${ 2 }\n", ScriptMode.ALLOW);
        final ExportResult result = export(snapshot, ExportValues.NONE, XiniExport.json());
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsExactly("no evaluated value was supplied for the computed key `b`",
                        "no evaluated value was supplied for the computed key `a`");
    }

    @Test
    @DisplayName("volatile keys contribute the file value by default and the supplied value on request")
    void volatileValues() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\nvolatile v = 1\nn = 2\n");
        final Stub stub = new Stub(null, XiniValue.of(7));
        final XiniExport json = XiniExport.json().withIndent(0);
        assertAll(
                () -> assertThat(export(snapshot, stub, json).text()).isEqualTo("{\"v\":1,\"n\":2}\n"),
                () -> assertThat(stub.calls).isEmpty(),
                () -> assertThat(export(snapshot, stub, json.withVolatileValues(XiniExport.VolatileValues.CURRENT))
                        .text()).isEqualTo("{\"v\":7,\"n\":2}\n"),
                () -> assertThat(stub.calls).containsExactly("current v"));
    }

    @Test
    @DisplayName("a volatile key without a supplied value keeps its file value")
    void volatileWithoutSuppliedValue() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\nvolatile v = 1\n");
        assertThat(export(snapshot, ExportValues.NONE, XiniExport.json().withIndent(0)
                .withVolatileValues(XiniExport.VolatileValues.CURRENT)).text()).isEqualTo("{\"v\":1}\n");
    }

    @Test
    @DisplayName("a supplier that throws leaves the export with its exception")
    void supplierExceptionsPropagate() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\nvolatile v = 1\n");
        final ExportValues failing = new ExportValues() {
            @Nullable
            @Override
            public XiniValue current(@NotNull final ResolvedEntry entry) {
                throw new IllegalStateException("supplier failed");
            }
        };
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> export(snapshot, failing,
                XiniExport.json().withVolatileValues(XiniExport.VolatileValues.CURRENT)));
    }

    @Test
    @DisplayName("the default supplier supplies nothing and prints its name")
    void noneSupplier() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\nv = 1\n");
        final ResolvedEntry entry = snapshot.entries().getFirst();
        assertAll(
                () -> assertThat(ExportValues.NONE.current(entry)).isNull(),
                () -> assertThat(ExportValues.NONE.evaluate(entry)).isNull(),
                () -> assertThat(ExportValues.NONE).hasToString("ExportValues.NONE"),
                () -> org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                        () -> ExportValues.NONE.current(null)),
                () -> org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                        () -> ExportValues.NONE.evaluate(null)));
    }
}
