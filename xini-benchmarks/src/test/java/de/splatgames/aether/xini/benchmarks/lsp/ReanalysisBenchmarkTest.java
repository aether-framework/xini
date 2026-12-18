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

package de.splatgames.aether.xini.benchmarks.lsp;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Runs the re-analysis benchmarks once outside JMH for every graph size.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class ReanalysisBenchmarkTest {

    @Test
    @DisplayName("re-analyses leaf and root edits without diagnostics at 1, 16 and 256 files, twice each")
    void everyGraphSizeHasNoDiagnostics() {
        for (final int files : new int[]{1, 16, 256}) {
            final ReanalysisBenchmark.Editor state = new ReanalysisBenchmark.Editor();
            state.files = files;
            try {
                state.setUp();
                final ReanalysisBenchmark benchmark = new ReanalysisBenchmark();
                final long start = state.host().revision();
                final int leaf = benchmark.editLeaf(state);
                final int leafAgain = benchmark.editLeaf(state);
                final int root = benchmark.editRoot(state);
                final int rootAgain = benchmark.editRoot(state);
                final long end = state.host().revision();
                assertAll(
                        () -> assertThat(leaf).isZero(),
                        () -> assertThat(leafAgain).isZero(),
                        () -> assertThat(root).isZero(),
                        () -> assertThat(rootAgain).isZero(),
                        () -> assertThat(end - start).isEqualTo(4L));
            } finally {
                state.tearDown();
            }
        }
    }

    @Test
    @DisplayName("counts the diagnostics of a broken root, so an empty list is a real result")
    void brokenRootHasDiagnostics() {
        final ReanalysisBenchmark.Editor state = new ReanalysisBenchmark.Editor();
        state.files = 16;
        try {
            state.setUp();
            state.overlay(ReanalysisBenchmark.ROOT_URI, "#xini 1\n[root\nname = = root\n");
            assertThat(state.rootDiagnostics()).isPositive();
        } finally {
            state.tearDown();
        }
    }

    @Test
    @DisplayName("the leaf edit reaches the last part on disk")
    void leafEditTargetsTheLastPart() {
        final ReanalysisBenchmark.Editor state = new ReanalysisBenchmark.Editor();
        state.files = 16;
        try {
            state.setUp();
            final LoadedFile part = state.loader().load(VfsPath.of("file:///w/part_15.xini"), Cancellation.NONE);
            assertAll(
                    () -> assertThat(ReanalysisBenchmark.leafUri(16)).isEqualTo("file:///w/part_15.xini"),
                    () -> assertThat(ReanalysisBenchmark.leafUri(1)).isEqualTo(ReanalysisBenchmark.ROOT_URI),
                    () -> assertThat(part).isNotNull(),
                    () -> assertThat(state.loader().load(VfsPath.of(ReanalysisBenchmark.ROOT_URI), Cancellation.NONE))
                            .isNull());
        } finally {
            state.tearDown();
        }
    }

    @Test
    @DisplayName("tears down harmlessly before setup and twice")
    void teardownBeforeSetupIsHarmless() {
        final ReanalysisBenchmark.Editor state = new ReanalysisBenchmark.Editor();
        assertAll(
                () -> assertThatCode(state::tearDown).doesNotThrowAnyException(),
                () -> assertThatCode(state::tearDown).doesNotThrowAnyException(),
                () -> assertThatIllegalStateException().isThrownBy(state::host));
    }
}
