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

package de.splatgames.aether.xini.benchmarks.fixture;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared deterministic texts and their bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class BenchmarkTextsTest {

    @Test
    @DisplayName("builds the typed text with the marker, 250 sections and 19,055 bytes")
    void typedTextShape() {
        final String typed = BenchmarkTexts.typed();
        assertAll(
                () -> assertThat(typed).startsWith("#xini 1\n[service_0]\nport = 8000\nname = \"service-0\"\n"
                        + "enabled = true\ntimeout = 1s\n"),
                () -> assertThat(typed).endsWith("[service_249]\nport = 8249\nname = \"service-249\"\n"
                        + "enabled = false\ntimeout = 250s\n"),
                () -> assertThat(typed.getBytes(StandardCharsets.UTF_8)).hasSize(19_055));
    }

    @Test
    @DisplayName("builds an include graph of three files with the root first")
    void includeGraphOfThreeFiles() {
        final Map<String, String> graph = BenchmarkTexts.includeGraph(3);
        final String part = "#xini 1\n[part_2]\nkey_0 = 0\nkey_1 = 1\nkey_2 = 2\nkey_3 = 3\nkey_4 = 4\n"
                + "key_5 = 5\nkey_6 = 6\nkey_7 = 7\nkey_8 = 8\nkey_9 = 9\n";
        assertAll(
                () -> assertThat(graph.keySet()).containsExactly("root.xini", "part_1.xini", "part_2.xini"),
                () -> assertThat(graph.get("root.xini")).isEqualTo(
                        "#xini 1\n#include 'part_1.xini'\n#include 'part_2.xini'\n[root]\nname = root\n"),
                () -> assertThat(graph.get("part_2.xini")).isEqualTo(part));
    }

    @Test
    @DisplayName("builds a single root file for a graph of one file")
    void includeGraphOfOneFile() {
        assertThat(BenchmarkTexts.includeGraph(1)).containsExactly(
                Map.entry("root.xini", "#xini 1\n[root]\nname = root\n"));
    }

    @Test
    @DisplayName("builds computed keys that double their base")
    void computedOfTwoKeys() {
        assertThat(BenchmarkTexts.computed(2)).isEqualTo("#xini 1\n#scripts allow\n[calc]\n"
                + "base_0 = 0\nvalue_0 = ${ self.base_0 * 2 }\nbase_1 = 1\nvalue_1 = ${ self.base_1 * 2 }\n");
    }

    @Test
    @DisplayName("keeps the answer text literal")
    void answerText() {
        assertThat(BenchmarkTexts.ANSWER_TEXT)
                .isEqualTo("#xini 1\n#scripts allow\n[calc]\nbase = 21\nanswer = ${ self.base * 2 }\n");
    }

    @Test
    @DisplayName("rejects file and key counts outside their ranges")
    void rejectsOutOfRangeCounts() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> BenchmarkTexts.includeGraph(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> BenchmarkTexts.includeGraph(257)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> BenchmarkTexts.computed(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> BenchmarkTexts.computed(10_001)));
    }

    @Test
    @DisplayName("loads the largest include graph without errors")
    void largestGraphLoadsWithoutErrors() {
        final XiniLoadResult result = Xini.tryLoad(
                XiniSource.memory(XiniMemoryFiles.of(BenchmarkTexts.includeGraph(256)), "root.xini"));
        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.codes()).isEmpty());
    }

    @Test
    @DisplayName("one file beyond the default ceiling reports the file limit")
    void oneFileBeyondTheCeilingReportsTheLimit() {
        final Map<String, String> graph = BenchmarkTexts.includeGraph(256);
        graph.put("root.xini", graph.get("root.xini").replace("[root]", "#include 'part_256.xini'\n[root]"));
        graph.put("part_256.xini", "#xini 1\n[part_256]\nkey_0 = 0\n");

        final XiniLoadResult result = Xini.tryLoad(XiniSource.memory(XiniMemoryFiles.of(graph), "root.xini"));

        assertThat(result.codes()).isEqualTo(List.of("XINI1408"));
    }

    @Test
    @DisplayName("returns a fresh map in include order on every call")
    void graphIsFreshAndOrdered() {
        final Map<String, String> first = BenchmarkTexts.includeGraph(16);
        first.clear();
        final Map<String, String> second = BenchmarkTexts.includeGraph(16);
        assertAll(
                () -> assertThat(second).hasSize(16),
                () -> assertThat(second.keySet()).startsWith("root.xini", "part_1.xini", "part_2.xini"),
                () -> assertThat(second.keySet()).endsWith("part_15.xini"));
    }

    @Test
    @DisplayName("builds the scripted text with the marker, the grant and 250 sections")
    void scriptedTextShape() {
        final String scripted = BenchmarkTexts.scripted();
        assertAll(
                () -> assertThat(scripted).startsWith("#xini 1\n#scripts allow\n[service_0]\nport:int=8000\n"
                        + "next = ${self.port+1}\ncheck valid = self.port>0&&self.port<65536\n"
                        + "label = ${ \"s-\\{self.port}\" }\n[service_1]\nport:int=8001\n"),
                () -> assertThat(scripted).endsWith("[service_249]\nport:int=8249\nnext = ${self.port+1}\n"
                        + "check valid = self.port>0&&self.port<65536\nlabel = ${ \"s-\\{self.port}\" }\n"),
                () -> assertThat(scripted.split("\n", -1)).hasSize(1_253));
    }

    @Test
    @DisplayName("removes the spaces around the equals sign of plain key lines only")
    void compactRemovesSpacesAroundEquals() {
        assertThat(BenchmarkTexts.compact("#xini 1\n#scripts allow\n[a]\nport = 1\nport:int=2\n"
                + "check valid = self.port>0\nlabel = ${ \"a = b\" }\n"))
                .isEqualTo("#xini 1\n#scripts allow\n[a]\nport=1\nport:int=2\n"
                        + "check valid=self.port>0\nlabel=${ \"a = b\" }\n");
    }

    @Test
    @DisplayName("loads the scripted text without errors")
    void scriptedLoadsWithoutErrors() {
        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.text("scripted.xini", BenchmarkTexts.scripted()));
        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.codes()).isEmpty());
    }
}
