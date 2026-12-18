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

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the export cases: the JSON and flattened XINI text of each case under the options of its manifest.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportConformanceTest {

    /**
     * Committed lower bound of export cases, so an empty or misplaced directory cannot pass.
     */
    private static final long MINIMUM_CASES = 10L;

    /**
     * Root of the export cases.
     */
    @NotNull
    private static final Path EXPORT = ConformanceLayout.resolved().resolve("export");

    @TestFactory
    @DisplayName("every export case writes its expected JSON and flattened XINI")
    @NotNull
    Stream<DynamicNode> exportCases() {
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(EXPORT, ExportCaseSubject.create()));
    }

    @Test
    @DisplayName("the export group keeps its committed number of cases")
    void caseCount() throws IOException {
        try (Stream<Path> files = Files.walk(EXPORT)) {
            assertThat(files.filter(file -> file.getFileName().toString().equals(ConformanceLayout.MANIFEST))
                    .count()).isGreaterThanOrEqualTo(MINIMUM_CASES);
        }
    }

    @Test
    @DisplayName("script text cannot be asked of a JSON export")
    void computedSourceIsRefusedForJson() {
        assertThatThrownBy(() -> ExportCaseSubject.options(XiniExport.json(), Map.of("computed", "source")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Computed.SOURCE exists for flattened XINI only");
    }

    @Test
    @DisplayName("each manifest option reaches the export options, and format-only options skip the other format")
    void optionsMapOneToOne() {
        final Map<String, String> options = Map.of("secrets", "omit", "computed", "omit", "order", "sorted",
                "volatile", "current", "indent", "0", "origins", "true");

        final XiniExport json = ExportCaseSubject.options(XiniExport.json(), options);
        final XiniExport flat = ExportCaseSubject.options(XiniExport.flatXini(), options);

        assertThat(json).isEqualTo(XiniExport.json().withSecrets(XiniExport.Secrets.OMIT)
                .withComputed(XiniExport.Computed.OMIT).withOrder(XiniExport.Order.SORTED)
                .withVolatileValues(XiniExport.VolatileValues.CURRENT).withIndent(0));
        assertThat(flat).isEqualTo(XiniExport.flatXini().withSecrets(XiniExport.Secrets.OMIT)
                .withComputed(XiniExport.Computed.OMIT).withOrder(XiniExport.Order.SORTED)
                .withVolatileValues(XiniExport.VolatileValues.CURRENT).withOrigins(true));
    }

    @Test
    @DisplayName("the flattened export of the case's own options reloads, and a changed value is caught")
    void reloadUsesTheCaseOptions() {
        final Map<String, byte[]> files = Map.of("input.xini",
                "#xini 1\nr: int = 1\nb: int = 2\n".getBytes(StandardCharsets.UTF_8));
        final XiniMemoryFiles memory = XiniMemoryFiles.create();
        memory.putBytes("input.xini", files.get("input.xini"));
        final XiniExport reload = ExportCaseSubject.reloadable(Map.of("origins", "true", "order", "sorted",
                "volatile", "current", "secrets", "omit", "computed", "source"));
        final String flat = ExportCaseSubject.export(Xini.loader().build()
                .tryLoad(XiniSource.memory(memory, "input.xini")).config().snapshot(), reload);

        assertThat(flat).contains("# mem:/input.xini");
        ExportCaseSubject.assertReloads("control", files, "input.xini", flat);
        assertThatThrownBy(() -> ExportCaseSubject.assertReloads("control", files, "input.xini",
                flat.replace("b: int = 2", "b: int = 3")))
                .isInstanceOf(AssertionError.class).hasMessageContaining("key b");
    }

    @Test
    @DisplayName("a computed key reloads from the evaluated flattened text as its value, and a changed value is caught")
    void evaluatedComputedKeysReload() {
        final XiniMemoryFiles memory = XiniMemoryFiles.create().putBytes("input.xini",
                "#xini 1\n#scripts allow\nn: int = 5\nsum: int = ${ 1 + 2 }\nd: int = ${ self.n * 2 }\n"
                        .getBytes(StandardCharsets.UTF_8));
        final XiniSnapshot snapshot = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.memory(memory, "input.xini")).configOrThrow().snapshot();
        final String flat = ExportCaseSubject.export(snapshot, XiniExport.flatXini()
                .withComputed(XiniExport.Computed.EVALUATE).withSecrets(XiniExport.Secrets.REVEAL));
        final String source = ExportCaseSubject.export(snapshot, XiniExport.flatXini()
                .withComputed(XiniExport.Computed.SOURCE));

        assertThat(ExportCaseSubject.assertEvaluatedReloads("control", snapshot, flat)).isEqualTo(2);
        assertThatThrownBy(() -> ExportCaseSubject.assertEvaluatedReloads("control", snapshot,
                flat.replace("= 10", "= 11")))
                .isInstanceOf(AssertionError.class).hasMessageContaining("computed key d");
        assertThatThrownBy(() -> ExportCaseSubject.assertEvaluatedReloads("control", snapshot, source))
                .isInstanceOf(AssertionError.class).hasMessageContaining("computed key sum");
    }

    @Test
    @DisplayName("a host that sets more than the script ceiling is refused")
    void hostOtherThanCeilingIsRefused(@NotNull @TempDir final Path root) throws IOException {
        Files.writeString(root.resolve("input.xini"), "#xini 1\nk = 1\n", StandardCharsets.UTF_8);
        final CaseManifest manifest = CaseManifest.parse("""
                {"level": "xini", "expect": "ok", "host": {"ceiling": "allow", "markerRequired": true},
                 "snapshots": ["json"]}""", "host-control");
        final ConformanceCase subject = new ConformanceCase("host-control", root, manifest);

        assertThatThrownBy(() -> ExportCaseSubject.create().snapshot(subject, "json"))
                .isInstanceOf(AssertionError.class)
                .hasMessage("host-control: an export case's host sets only 'ceiling'");
    }
}
