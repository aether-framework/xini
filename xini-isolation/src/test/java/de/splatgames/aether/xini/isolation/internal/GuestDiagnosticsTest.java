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

package de.splatgames.aether.xini.isolation.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that a diagnostic of a worker's load is moved onto the sources of the task.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GuestDiagnosticsTest {

    /**
     * A label moves to the task unit at the same offsets; labels of unmapped or shorter files are dropped.
     */
    @Test
    void movesLabelsAndDropsWhatDoesNotMap() {
        final SourceMap worker = SourceMap.create();
        final SourceUnit loaded = worker.addRoot(SourceText.of("app.xini", "[a]\nx = 1\n"));
        final SourceUnit shortLoaded = worker.addRoot(SourceText.of("part.xini", "[b]\ny = 2\n"));
        final SourceUnit stranger = worker.addRoot(SourceText.of("other.xini", "[c]\n"));
        final SourceMap sent = SourceMap.create();
        final SourceUnit task = sent.addRoot(SourceText.of("f0", "[a]\nx = 1\n"));
        final SourceUnit shortTask = sent.addRoot(SourceText.of("f1", "[\n"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("boom"))
                .label(Label.primary(loaded.span(4, 5), "here"))
                .label(Label.secondary(stranger.span(0, 3), "elsewhere"))
                .label(Label.secondary(shortLoaded.span(4, 9), "too long"))
                .build();

        final Diagnostic moved = GuestDiagnostics.relocate(diagnostic,
                Map.of(loaded.id(), task, shortLoaded.id(), shortTask));

        assertThat(moved.severity()).isEqualTo(Severity.ERROR);
        assertThat(moved.message()).isEqualTo(Message.text("boom"));
        assertThat(moved.labels()).containsExactly(Label.primary(task.span(4, 5), "here"));
    }
}
