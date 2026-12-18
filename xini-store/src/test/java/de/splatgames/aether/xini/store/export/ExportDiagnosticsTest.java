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
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the refusals of an export other than the computed-key ones: values without a form, incomplete snapshots and
 * the output limit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportDiagnosticsTest {

    @NotNull
    private static ExportValues returning(@NotNull final XiniValue value) {
        return new ExportValues() {
            @Nullable
            @Override
            public XiniValue evaluate(@NotNull final ResolvedEntry entry) {
                return value;
            }

            @NotNull
            @Override
            public List<ScriptReference> scriptReferences(@NotNull final ResolvedEntry entry) {
                return List.of();
            }
        };
    }

    @NotNull
    private static String message(@NotNull final ExportResult result) {
        assertThat(result.diagnostics()).hasSize(1);
        return result.diagnostics().getFirst().code().id() + ": "
                + result.diagnostics().getFirst().message().toPlainString();
    }

    @Test
    @DisplayName("a structured value is XINI4103 in JSON")
    void structInJson() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\n#scripts allow\nc = ${ 1 }\n",
                ScriptMode.ALLOW);
        final XiniValue struct = new XiniValue.Struct(XiniType.named("Mode"), "Fast", List.of());
        final ExportResult result = XiniExporter.export(snapshot, returning(struct), XiniExport.json(),
                Cancellation.NONE);
        assertThat(message(result)).isEqualTo("XINI4103: `c` holds a struct value, which JSON export cannot write");
    }

    @Test
    @DisplayName("a structured value is XINI4103 in flattened XINI")
    void structInFlatXini() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\n#scripts allow\nc = ${ 1 }\n",
                ScriptMode.ALLOW);
        final XiniValue struct = new XiniValue.Struct(XiniType.named("Mode"), "Fast", List.of());
        final ExportResult result = XiniExporter.export(snapshot, returning(struct), XiniExport.flatXini(),
                Cancellation.NONE);
        assertThat(message(result)).isEqualTo(
                "XINI4103: `c` holds a struct value, which flattened XINI export cannot write");
    }

    @Test
    @DisplayName("a value of a named type is text in JSON and XINI4103 in flattened XINI")
    void namedTypedValue() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\n#scripts allow\nc = ${ 1 }\n",
                ScriptMode.ALLOW);
        final XiniValue typed = new XiniValue.Typed(XiniType.named("Mode"), "fast", null);
        final ExportValues values = returning(typed);
        assertAll(
                () -> assertThat(XiniExporter.export(snapshot, values, XiniExport.json().withIndent(0),
                        Cancellation.NONE).text()).isEqualTo("{\"c\":\"fast\"}\n"),
                () -> assertThat(message(XiniExporter.export(snapshot, values, XiniExport.flatXini(),
                        Cancellation.NONE))).isEqualTo(
                        "XINI4103: `c` holds a typed value, which flattened XINI export cannot write"));
    }

    @Test
    @DisplayName("a snapshot that failed to load is XINI4104 with the reason not loaded")
    void notLoaded() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(Map.of("app.ini", "a=12345\n"), "app.ini",
                options -> options.withLimits(options.limits().withMaxFileBytes(4)));
        assertAll(
                () -> assertThat(snapshot.isLoaded()).isFalse(),
                () -> assertThat(message(ExportFixtures.export(snapshot, XiniExport.json())))
                        .isEqualTo("XINI4104: the configuration cannot be exported: not loaded"));
    }

    @Test
    @DisplayName("a snapshot cut short by a limit is XINI4104 with the reason truncated")
    void truncated() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(
                Map.of("input.xini", "#xini 1\nr1 = 1\nr2 = 2\nr3 = 3\nr4 = 4\n"), "input.xini",
                options -> options.withLimits(options.limits().withMaxKeys(3)));
        assertAll(
                () -> assertThat(snapshot.isTruncated()).isTrue(),
                () -> assertThat(message(ExportFixtures.export(snapshot, XiniExport.flatXini())))
                        .isEqualTo("XINI4104: the configuration cannot be exported: truncated by a limit"));
    }

    @Test
    @DisplayName("a key without a value is XINI4104 naming the key")
    void keyWithoutValue() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\nk: int?\n");
        assertThat(snapshot.entries()).hasSize(1);
        assertThat(snapshot.entries().getFirst().value()).isNull();
        assertThat(message(ExportFixtures.export(snapshot, XiniExport.json())))
                .isEqualTo("XINI4104: the configuration cannot be exported: `k` has no value");
    }

    @Test
    @DisplayName("an INI-level key without an equals sign is exported with the empty string, never refused")
    void iniKeyWithoutDelimiter() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(Map.of("app.ini", "flag\n[s]\nk = v\n"),
                "app.ini", options -> options);
        assertAll(
                () -> assertThat(snapshot.entries().getFirst().value()).isNull(),
                () -> assertThat(ExportFixtures.export(snapshot, XiniExport.json().withIndent(0)).text())
                        .isEqualTo("{\"flag\":\"\",\"s\":{\"k\":\"v\"}}\n"));
    }

    @Test
    @DisplayName("an export over the limit is XINI4105 in both formats and writes no text")
    void overTheLimit() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\nname = \"abcdefghijklmnop\"\n");
        assertAll(
                () -> assertThat(message(ExportFixtures.export(snapshot, XiniExport.json().withMaxLength(10))))
                        .isEqualTo("XINI4105: the export exceeds the limit of 10 characters"),
                () -> assertThat(message(ExportFixtures.export(snapshot, XiniExport.flatXini().withMaxLength(10))))
                        .isEqualTo("XINI4105: the export exceeds the limit of 10 characters"));
    }

    @Test
    @DisplayName("a JSON export whose text holds short escapes is written at exactly its length")
    void jsonLimitBoundaryWithEscapes() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\nk = \"a\\nb\\tc\"\n");
        for (final int indent : new int[]{0, 2}) {
            final XiniExport options = XiniExport.json().withIndent(indent);
            final String text = ExportFixtures.export(snapshot, options).text();
            assertAll(
                    () -> assertThat(ExportFixtures.export(snapshot, options.withMaxLength(text.length())).text())
                            .isEqualTo(text),
                    () -> assertThat(message(ExportFixtures.export(snapshot,
                            options.withMaxLength(text.length() - 1)))).startsWith("XINI4105"));
        }
    }

    @Test
    @DisplayName("script text under the JSON sink is XINI4103 and does not throw")
    void sourceTextInJson() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\n#scripts text\nc = ${ 1 + 2 }\n",
                ScriptMode.ALLOW);
        final ExportResult result = XiniExporter.export(snapshot, ExportFixtures.SELF_CONTAINED,
                XiniExport.flatXini().withComputed(XiniExport.Computed.SOURCE), ExportSink.json(), Cancellation.NONE);
        assertThat(message(result)).startsWith("XINI4103").contains("`c`");
    }

    @Test
    @DisplayName("the flattened writer refuses a huge value before it spells it")
    void flatRefusesBeforeSpelling() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\nk = \"" + "x".repeat(200_000) + "\"\n");
        final ExportResult result = ExportFixtures.export(snapshot, XiniExport.flatXini().withMaxLength(100));
        assertThat(message(result)).isEqualTo("XINI4105: the export exceeds the limit of 100 characters");
    }

    @Test
    @DisplayName("the JSON limit is exact for plain text: the document fits at its length and not one below")
    void jsonLimitBoundary() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\na = 1\n");
        final XiniExport compact = XiniExport.json().withIndent(0);
        assertAll(
                () -> assertThat(ExportFixtures.export(snapshot, compact).text()).isEqualTo("{\"a\":1}\n"),
                () -> assertThat(ExportFixtures.export(snapshot, compact.withMaxLength(8)).isWritten()).isTrue(),
                () -> assertThat(ExportFixtures.export(snapshot, compact.withMaxLength(7)).isWritten()).isFalse(),
                () -> assertThat(ExportFixtures.export(snapshot, XiniExport.json().withMaxLength(13)).text())
                        .hasSize(13),
                () -> assertThat(ExportFixtures.export(snapshot, XiniExport.json().withMaxLength(12))
                        .isWritten()).isFalse());
    }

    @Test
    @DisplayName("the flattened limit is exact: the text fits at its length and not one character below")
    void flatLimitBoundary() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\na = 1\n");
        final String text = "#xini 1\n\na: int = 1\n";
        final XiniExport flat = XiniExport.flatXini();
        assertAll(
                () -> assertThat(ExportFixtures.export(snapshot, flat).text()).isEqualTo(text),
                () -> assertThat(ExportFixtures.export(snapshot, flat.withMaxLength(text.length())).text())
                        .isEqualTo(text),
                () -> assertThat(ExportFixtures.export(snapshot, flat.withMaxLength(text.length() - 1))
                        .isWritten()).isFalse());
    }

    @Test
    @DisplayName("a path of many segments is refused by the limit before its tree is built")
    void deepPathIsChargedWhileBuilding() {
        final StringBuilder path = new StringBuilder();
        for (int index = 0; index < 500; index++) {
            path.append(index == 0 ? "" : ".").append("s");
        }
        final XiniResolvedSnapshot snapshot = ExportFixtures.loadDeep("#xini 1\n" + path + " = 1\n");
        assertThat(message(ExportFixtures.export(snapshot, XiniExport.json().withMaxLength(100))))
                .isEqualTo("XINI4105: the export exceeds the limit of 100 characters");
    }

    @Test
    @DisplayName("a refused result prints its codes and never a text")
    void refusedResultDescription() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\nname = \"abcdefghijklmnop\"\n");
        final ExportResult result = ExportFixtures.export(snapshot, XiniExport.json().withMaxLength(10));
        assertAll(
                () -> assertThat(result).hasToString("ExportResult[refused, XINI4105]"),
                () -> org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, result::text),
                () -> org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, result::utf8));
    }
}
