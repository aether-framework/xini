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

import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Indexes resolved entries by path while retaining their snapshot-order positions.
 *
 * <p>Segment-wise path order places all strict descendants of a path in one contiguous run. The index therefore locates
 * a subsection with one binary search instead of scanning the complete snapshot for every section. Instances are
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class KeyIndex {

    /**
     * Entries in first-definition order.
     */
    @NotNull
    private final @Unmodifiable List<ResolvedEntry> entries;

    /**
     * Snapshot indexes ordered by the path of their entry.
     */
    @NotNull
    private final int[] byPath;

    /**
     * Stores one path-order index over a snapshot-order list.
     *
     * @param entries immutable snapshot entries
     * @param byPath snapshot indexes in path order
     */
    private KeyIndex(@NotNull final List<ResolvedEntry> entries, @NotNull final int[] byPath) {
        this.entries = entries;
        this.byPath = byPath;
    }

    /**
     * Builds an index over all resolved entries of a snapshot.
     *
     * <p>Construction takes {@code O(n log n)} time and {@code O(n)} memory, where {@code n} is bounded by the load's
     * configured key limit.
     *
     * @param snapshot resolved snapshot to index
     * @return a new immutable index
     * @throws NullPointerException if {@code snapshot} is {@code null}
     */
    @NotNull
    public static KeyIndex of(@NotNull final XiniResolvedSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        final List<ResolvedEntry> entries = snapshot.entries();
        final Integer[] sorted = new Integer[entries.size()];
        for (int index = 0; index < sorted.length; index++) {
            sorted[index] = index;
        }
        Arrays.sort(sorted, Comparator.comparing(index -> entries.get(index).path()));
        final int[] byPath = new int[sorted.length];
        for (int index = 0; index < sorted.length; index++) {
            byPath[index] = sorted[index];
        }
        return new KeyIndex(entries, byPath);
    }

    /**
     * Returns entries strictly below a section in first-definition order.
     *
     * <p>The root returns the snapshot's own entry list. A non-root lookup takes
     * {@code O(log n * depth + k log k)} time for {@code k} descendants and allocates only for those descendants.
     *
     * @param base absolute section path
     * @return immutable descendants in snapshot order
     * @throws NullPointerException if {@code base} is {@code null}
     */
    @NotNull
    public @Unmodifiable List<ResolvedEntry> below(@NotNull final XiniPath base) {
        Objects.requireNonNull(base, "base");
        if (base.isRoot()) {
            return this.entries;
        }
        int cursor = this.lowerBound(base);
        if (cursor < this.byPath.length && this.pathAt(cursor).equals(base)) {
            cursor++;
        }
        final List<Integer> indexes = new ArrayList<>();
        while (cursor < this.byPath.length) {
            final XiniPath path = this.pathAt(cursor);
            if (!path.startsWith(base)) {
                break;
            }
            indexes.add(this.byPath[cursor]);
            cursor++;
        }
        indexes.sort(Integer::compareTo);
        final List<ResolvedEntry> result = new ArrayList<>(indexes.size());
        for (final int index : indexes) {
            result.add(this.entries.get(index));
        }
        return List.copyOf(result);
    }

    /**
     * Locates the first path not less than the requested base.
     *
     * @param base search key
     * @return path-order index in the closed range from zero through the entry count
     */
    private int lowerBound(@NotNull final XiniPath base) {
        int low = 0;
        int high = this.byPath.length;
        while (low < high) {
            final int middle = low + (high - low) / 2;
            if (this.pathAt(middle).compareTo(base) < 0) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /**
     * Returns the path at one path-order position.
     *
     * @param pathIndex position in the sorted index
     * @return resolved path
     */
    @NotNull
    private XiniPath pathAt(final int pathIndex) {
        return this.entries.get(this.byPath[pathIndex]).path();
    }

    /**
     * Returns a bounded count-only description.
     *
     * @return key count without paths or values
     */
    @NotNull
    @Override
    public String toString() {
        return "KeyIndex[" + this.entries.size() + " keys]";
    }
}
