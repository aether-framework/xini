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

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves that the next state of a run derives its cells with the paths that really changed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptRunTest {

    /**
     * Path of the computed key.
     */
    private static final XiniPath X = XiniPath.parse("a.x");

    /**
     * Builds a file whose computed key reads one data key.
     *
     * @param data value of the data key
     * @return the file text
     */
    @NotNull
    private static String file(final int data) {
        return "#xini 1\n#scripts allow\n[a]\nd: int = " + data + "\nx: int = ${ self.d + 1 }\n";
    }

    /**
     * An unchanged root keeps the value of the read key.
     */
    @Test
    @DisplayName("an unchanged root gives no evaluation on re-read")
    void unchangedKeepsValue() {
        try (ScriptRun first = ExecutionSnapshotsTest.run(file(5))) {
            assertThat(ExecutionSnapshots.line("a.x", first.read(X))).isEqualTo("a.x = int 6");
            try (ScriptRun next = first.next(Map.of(ScriptLoad.CORPUS_FILE, bytes(file(5))))) {
                final long before = next.log().total();
                assertThat(ExecutionSnapshots.line("a.x", next.read(X))).isEqualTo("a.x = int 6");
                assertThat(next.log().total() - before).isEqualTo(0L);
            }
        }
    }

    /**
     * A change of a read key evaluates the reader once more.
     */
    @Test
    @DisplayName("a change of a read key gives one evaluation on re-read")
    void changedEvaluatesAgain() {
        try (ScriptRun first = ExecutionSnapshotsTest.run(file(5))) {
            first.read(X);
            try (ScriptRun next = first.next(Map.of(ScriptLoad.CORPUS_FILE, bytes(file(6))))) {
                final long before = next.log().total();
                assertThat(ExecutionSnapshots.line("a.x", next.read(X))).isEqualTo("a.x = int 7");
                assertThat(next.log().total() - before).isEqualTo(1L);
            }
        }
    }

    /**
     * The changed paths are computed from the two snapshots.
     */
    @Test
    @DisplayName("changed paths are exactly the entries whose value differs")
    void changedPaths() {
        try (ScriptRun first = ExecutionSnapshotsTest.run(file(5));
             ScriptRun same = first.next(Map.of(ScriptLoad.CORPUS_FILE, bytes(file(5))));
             ScriptRun other = first.next(Map.of(ScriptLoad.CORPUS_FILE, bytes(file(6))))) {
            assertThat(ScriptRun.changed(first.snapshot(), same.snapshot())).isEmpty();
            assertThat(ScriptRun.changed(first.snapshot(), other.snapshot())).containsExactly(XiniPath.parse("a.d"));
        }
    }

    /**
     * Encodes a file text.
     *
     * @param text file text
     * @return its UTF-8 bytes
     */
    @NotNull
    private static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
