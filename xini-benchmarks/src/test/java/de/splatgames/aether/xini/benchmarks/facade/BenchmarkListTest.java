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

package de.splatgames.aether.xini.benchmarks.facade;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves that the JMH annotation processor ran over the benchmark classes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class BenchmarkListTest {

    @Test
    @DisplayName("lists every benchmark method in the generated benchmark list")
    void processorListsEveryBenchmark() throws IOException {
        final String list;
        try (InputStream stream = BenchmarkListTest.class.getResourceAsStream("/META-INF/BenchmarkList")) {
            assertThat(stream).isNotNull();
            list = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        final java.util.Map<String, java.util.List<String>> expected = new java.util.LinkedHashMap<>();
        expected.put("facade.IniLoadBenchmark", java.util.List.of("loadBytes", "loadFile"));
        expected.put("facade.TypedReadBenchmark",
                java.util.List.of("readInt", "readString", "readBoolean", "readDuration"));
        expected.put("include.IncludeGraphBenchmark", java.util.List.of("snapshot"));
        expected.put("script.ComputedValueBenchmark",
                java.util.List.of("load", "loadAndFirstRead", "memoisedRead"));
        expected.put("script.ExecutorBenchmark", java.util.List.of("firstRead", "memoisedRead"));
        expected.put("script.ParallelReadBenchmark", java.util.List.of("firstReads"));
        expected.put("store.EditSaveBenchmark", java.util.List.of("editAndSaveMemory", "editAndSaveFile"));
        expected.put("format.FormatBenchmark", java.util.List.of("formatChanged", "formatUnchanged"));
        expected.put("lsp.ReanalysisBenchmark", java.util.List.of("editLeaf", "editRoot"));
        expected.put("isolation.IsolationBenchmark",
                java.util.List.of("coldRead", "secondRead", "warmRead", "readSixteen", "readOne"));
        final java.util.List<String> missing = new java.util.ArrayList<>();
        expected.forEach((type, methods) -> methods.forEach(method -> {
            final String fullType = "de.splatgames.aether.xini.benchmarks." + type;
            final boolean listed = list.lines().anyMatch(line -> line.contains(" " + fullType + " ")
                    && line.contains(" " + method + " "));
            if (!listed) {
                missing.add(fullType + "#" + method);
            }
        }));
        assertThat(missing).isEmpty();
    }
}
