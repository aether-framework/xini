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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Tests indexed strict-descendant selection and snapshot-order restoration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeyIndexTest {

    @Test
    void rootReturnsSnapshotListIdentityAndEmptySnapshotsStayEmpty() {
        final XiniResolvedSnapshot snapshot = snapshot("a.ini", "x=1\n");
        final XiniResolvedSnapshot empty = snapshot("empty.ini", "");
        assertAll(
                () -> assertSame(snapshot.entries(), KeyIndex.of(snapshot).below(XiniPath.root())),
                () -> assertSame(empty.entries(), KeyIndex.of(empty).below(XiniPath.root())),
                () -> assertThat(KeyIndex.of(empty).below(XiniPath.of("a"))).isEmpty(),
                () -> assertThat(KeyIndex.of(snapshot).toString()).isEqualTo("KeyIndex[1 keys]"));
    }

    @Test
    void belowExcludesBaseAndUnrelatedTextualPrefixes() {
        final XiniResolvedSnapshot snapshot = snapshot("a.xini",
                "#xini 1\na.x=1\na-b.y=2\nab.c=3\na.z=4\na=5\n");
        final List<ResolvedEntry> selected = KeyIndex.of(snapshot).below(XiniPath.of("a"));
        assertThat(selected).extracting(entry -> entry.path().toString()).containsExactly("a.x", "a.z");
        assertThat(selected).extracting(ResolvedEntry::path).doesNotContain(XiniPath.of("a"));
        assertThat(KeyIndex.of(snapshot).below(XiniPath.of("missing"))).isEmpty();
    }

    @Test
    void indexedSelectionMatchesBruteForceForRandomizedSnapshotOrder() {
        final Random random = new Random(42L);
        final StringBuilder source = new StringBuilder(40_000).append("#xini 1\n");
        for (int index = 0; index < 2_000; index++) {
            source.append('p').append(random.nextInt(37)).append(".q").append(index)
                    .append('=').append(index).append('\n');
        }
        final XiniResolvedSnapshot snapshot = snapshot("random.xini", source.toString());
        final KeyIndex index = KeyIndex.of(snapshot);
        for (int prefix = 0; prefix < 37; prefix++) {
            final XiniPath base = XiniPath.of("p" + prefix);
            final List<ResolvedEntry> expected = new ArrayList<>();
            for (final ResolvedEntry entry : snapshot.entries()) {
                if (!entry.path().equals(base) && entry.path().startsWith(base)) {
                    expected.add(entry);
                }
            }
            assertThat(index.below(base)).containsExactlyElementsOf(expected);
        }
    }

    /**
     * Loads one deterministic memory source and returns its complete snapshot.
     *
     * @param name memory-resource name
     * @param content source text
     * @return loaded model snapshot
     */
    @NotNull
    private static XiniResolvedSnapshot snapshot(@NotNull final String name, @NotNull final String content) {
        return LoadSession.load(LoadSettings.defaults(), LoadRoot.memory(name,
                ignored -> content.getBytes(java.nio.charset.StandardCharsets.UTF_8), null)).state().snapshot();
    }
}
