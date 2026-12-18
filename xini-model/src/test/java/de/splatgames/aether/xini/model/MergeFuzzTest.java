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

package de.splatgames.aether.xini.model;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.entry.KeyProvenance;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes three-file merges for secrecy, provenance rank, and diagnostic masking invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MergeFuzzTest {

    @FuzzTest
    void merge(@NotNull final FuzzedDataProvider data) {
        final String source = new String(data.consumeRemainingAsBytes(), StandardCharsets.UTF_8);
        final String[] parts = source.split("\u0000", 3);
        final String input = parts[0];
        final String includedFirst = parts.length > 1 ? parts[1] : "";
        final String includedSecond = parts.length > 2 ? parts[2] : "";
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("input.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n" + input);
        files.put("a.xini", "#xini 1\n" + includedFirst);
        files.put("b.xini", "#xini 1\n" + includedSecond);
        final ModelLoads.Load load = ModelLoads.files(files, "input.xini", options -> options);
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final List<Span> masks = new ArrayList<>();

        for (final XiniDocument document : graph.documents()) {
            final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(load.key(), document.image().resource()));
            assertThat(entries.maskedRangesComplete()).isTrue();
            masks.addAll(entries.maskedRanges());
        }
        for (final ResolvedEntry entry : snapshot.entries()) {
            if (entry.modifiers().contains(XiniModifier.SECRET)) {
                for (final KeyProvenance provenance : entry.provenance()) {
                    if (provenance.value() != null) {
                        assertThat(provenance.value()).isInstanceOf(XiniValue.Secret.class);
                    }
                }
            }
            final int maximumRank = entry.provenance().stream()
                    .mapToInt(provenance -> graph.rank(provenance.declaration().resource())).max().orElseThrow();
            assertThat(graph.rank(entry.winner().declaration().resource())).isEqualTo(maximumRank);
        }

        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        diagnostics.forEach(diagnostic -> diagnostic.labels().forEach(label -> {
            for (final Span mask : masks) {
                if (mask.unit().equals(label.span().unit())) {
                    assertThat(label.span().end() <= mask.start() || label.span().start() >= mask.end()).isTrue();
                }
            }
        }));
    }
}
