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

import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that an export is a deterministic function of its inputs, also across threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportDeterminismTest {

    private static final String SOURCE = "#xini 1\nunit Ticks: long { t = 1, sec = 20t }\n"
            + "a = 1\nsecret b = \"x\"\nd: Ticks = 3sec\n[s]\nl: List<Ticks> = [20t]\nm = {k = [1, 2]}\n[t]\nz = 0.5\n";

    @Test
    @DisplayName("two exports of one snapshot are byte-equal in both formats")
    void twoExportsAreEqual() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(SOURCE, ScriptMode.ALLOW);
        for (final XiniExport options : List.of(XiniExport.json(), XiniExport.flatXini(),
                XiniExport.flatXini().withOrder(XiniExport.Order.SORTED).withOrigins(true))) {
            assertThat(ExportFixtures.export(snapshot, options).utf8())
                    .isEqualTo(ExportFixtures.export(snapshot, options).utf8());
        }
    }

    @Test
    @DisplayName("two loads of the same text export the same bytes")
    void twoLoadsAreEqual() {
        assertThat(ExportFixtures.export(ExportFixtures.load(SOURCE), XiniExport.flatXini()).text())
                .isEqualTo(ExportFixtures.export(ExportFixtures.load(SOURCE), XiniExport.flatXini()).text());
    }

    @Test
    @Timeout(120)
    @DisplayName("four threads exporting one snapshot produce identical bytes")
    void fourThreadsAgree() throws Exception {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(SOURCE, ScriptMode.ALLOW);
        final String expectedJson = ExportFixtures.export(snapshot, XiniExport.json()).text();
        final String expectedFlat = ExportFixtures.export(snapshot, XiniExport.flatXini()).text();
        final ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            final List<Future<String>> futures = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                final boolean json = index % 2 == 0;
                futures.add(executor.submit(() -> ExportFixtures.export(snapshot,
                        json ? XiniExport.json() : XiniExport.flatXini()).text()));
            }
            for (int index = 0; index < futures.size(); index++) {
                assertThat(futures.get(index).get(60, TimeUnit.SECONDS))
                        .isEqualTo(index % 2 == 0 ? expectedJson : expectedFlat);
            }
        } finally {
            executor.shutdown();
            assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
    }
}
