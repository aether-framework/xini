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
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that deep values and long paths are exported without recursion, on a thread with a small stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportDepthTest {

    private static final int STACK_BYTES = 256 * 1024;

    @NotNull
    private static ExportResult onSmallStack(@NotNull final XiniResolvedSnapshot snapshot,
                                             @NotNull final ExportValues values, @NotNull final XiniExport options)
            throws InterruptedException {
        final AtomicReference<ExportResult> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                result.set(XiniExporter.export(snapshot, values, options, Cancellation.NONE));
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "export-small-stack", STACK_BYTES);
        thread.start();
        thread.join(Duration.ofSeconds(30));
        assertThat(thread.isAlive()).as("the export must end within 30 seconds").isFalse();
        assertThat(failure.get()).as("no throwable on the small stack").isNull();
        return result.get();
    }

    @NotNull
    private static XiniValue nested(final int depth) {
        XiniValue value = XiniValue.of(1);
        for (int level = 1; level < depth; level++) {
            value = XiniValue.of(java.util.List.of(value));
        }
        return value;
    }

    @Test
    @Timeout(120)
    @DisplayName("a list nested 511 deep is exported as JSON that reads back with a raised depth limit")
    void deepList() throws InterruptedException {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load("#xini 1\n#scripts allow\nc = ${ 1 }\n",
                ScriptMode.ALLOW);
        final XiniValue deep = nested(511);
        final ExportValues values = new ExportValues() {
            @Nullable
            @Override
            public XiniValue evaluate(@NotNull final ResolvedEntry entry) {
                return deep;
            }
        };
        final ExportResult result = onSmallStack(snapshot, values, XiniExport.json().withIndent(0));
        final String expected = "{\"c\":" + "[".repeat(510) + "1" + "]".repeat(510) + "}\n";
        final JsonParseResult read = Json.read(result.text(), JsonLimits.defaults().withMaxDepth(2_000));
        assertThat(result.text()).isEqualTo(expected);
        assertThat(read.isSuccess()).isTrue();
    }

    @Test
    @Timeout(120)
    @DisplayName("a path of 1,024 segments is exported in both formats")
    void longPath() throws InterruptedException {
        final String path = "s.".repeat(1_023) + "k";
        final XiniResolvedSnapshot snapshot = ExportFixtures.loadDeep("#xini 1\n" + path + " = 1\n");
        assertThat(snapshot.entries().getFirst().path().length()).isEqualTo(1_024);
        final ExportResult json = onSmallStack(snapshot, ExportValues.NONE, XiniExport.json().withIndent(0));
        final ExportResult flat = onSmallStack(snapshot, ExportValues.NONE, XiniExport.flatXini());
        final JsonParseResult read = Json.read(json.text(), JsonLimits.defaults().withMaxDepth(2_000));
        assertThat(json.text()).isEqualTo("{" + "\"s\":{".repeat(1_023) + "\"k\":1" + "}".repeat(1_024) + "\n");
        assertThat(read.isSuccess()).isTrue();
        assertThat(flat.text()).startsWith("#xini 1\n\n[" + "s.".repeat(1_022) + "s]\nk: int = 1\n");
    }
}
