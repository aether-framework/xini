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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.structure.SelectionChain;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the framework's syntax-tree selection ranges over XINI trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SelectionRangesTest {

    /**
     * Verifies an offset inside a unit entry grows strictly through its ancestors to the file.
     */
    @Test
    @DisplayName("unit entry selection grows strictly to the complete file")
    void unitEntrySelectionGrowsStrictlyToTheCompleteFile() {
        final String text = "#xini 1\npub unit Ticks: long {\n tick = 1,\n second = 20tick\n}\n[game]\nx = 1\n";
        final int offset = text.indexOf("tick =") + 1;
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///selection.xini", text)) {
            final SelectionChain chain = fixture.analysis()
                    .selectionRanges(fixture.file(), new int[]{offset}, Cancellation.NONE)
                    .getFirst();
            final List<TextRange> ranges = chain.ranges();

            assertThat(ranges).hasSizeGreaterThan(2);
            for (int index = 1; index < ranges.size(); index++) {
                final TextRange inner = ranges.get(index - 1);
                final TextRange outer = ranges.get(index);
                assertThat(outer.contains(inner)).as("range %s contains %s", outer, inner).isTrue();
                assertThat(outer).as("selection ranges are strictly growing").isNotEqualTo(inner);
            }
            assertThat(ranges.getLast()).isEqualTo(TextRange.of(0, text.length()));
        }
    }
}
