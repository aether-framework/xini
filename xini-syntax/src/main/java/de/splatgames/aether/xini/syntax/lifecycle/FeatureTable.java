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
package de.splatgames.aether.xini.syntax.lifecycle;

import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.xini.syntax.internal.FeatureNames;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Holds the features of one release and the release line they belong to.
 *
 * <p>The table is compiled into XINI. No file, class-path resource, system property or public method adds, changes or
 * removes an entry, and the class has no public constructor. {@link #shipped()} is the table of this release. The
 * table is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniFeature
 */
@ApiStatus.Experimental
public final class FeatureTable {

    /**
     * Largest edit distance at which an unknown name still suggests a known one.
     */
    private static final int CLOSE_DISTANCE = 2;

    /**
     * Holds the table of this release. It has no entries yet: features join it with the language forms they bring.
     */
    @NotNull
    private static final FeatureTable SHIPPED = new FeatureTable(ReleaseLine.current(), List.of());

    /**
     * Holds the fixed table of XINI's own tests, with the reserved area {@code test} and release line {@code 9.9}.
     */
    @NotNull
    private static final FeatureTable CONFORMANCE = new FeatureTable("9.9", List.of(
            new XiniFeature("test.preview", XiniFeatureStage.PREVIEW, "9.9", "1.0", 0, List.of("XINI8999"),
                    null, null, List.of(new XiniFeature.Step(XiniFeatureStage.EXPERIMENTAL, "9.8"))),
            new XiniFeature("test.experimental", XiniFeatureStage.EXPERIMENTAL, "9.9", "1.1", 0, List.of(),
                    null, null, List.of()),
            new XiniFeature("test.stable", XiniFeatureStage.STABLE, "9.9", "1.1", 0, List.of(),
                    null, null, List.of(new XiniFeature.Step(XiniFeatureStage.PREVIEW, "9.8"))),
            new XiniFeature("test.deprecated", XiniFeatureStage.DEPRECATED, "9.9", "1.1", 0, List.of(),
                    "replaced by test.stable", "test.stable",
                    List.of(new XiniFeature.Step(XiniFeatureStage.STABLE, "9.7"))),
            new XiniFeature("test.withdrawn", XiniFeatureStage.WITHDRAWN, "9.9", null, 0, List.of(),
                    "the design did not hold", "test.preview",
                    List.of(new XiniFeature.Step(XiniFeatureStage.EXPERIMENTAL, "9.8"))),
            new XiniFeature("test.removed", XiniFeatureStage.REMOVED, "9.9", "1.1", 2, List.of(),
                    "nothing needs it any more", null,
                    List.of(new XiniFeature.Step(XiniFeatureStage.STABLE, "9.7"),
                            new XiniFeature.Step(XiniFeatureStage.DEPRECATED, "9.8")))));

    /**
     * Running release line of the table.
     */
    @NotNull
    private final String releaseLine;

    /**
     * Entries in name order.
     */
    @NotNull
    @Unmodifiable
    private final List<XiniFeature> entries;

    /**
     * Creates a table and sorts its entries by name.
     *
     * @param releaseLine running release line
     * @param entries features of the release, names unique
     * @throws IllegalArgumentException if the release line is malformed or a name repeats
     */
    private FeatureTable(@NotNull final String releaseLine, @NotNull final List<XiniFeature> entries) {
        if (!FeatureNames.isReleaseLine(releaseLine)) {
            throw new IllegalArgumentException("not a release line: " + releaseLine);
        }
        final List<XiniFeature> sorted = new ArrayList<>(entries);
        sorted.sort(Comparator.comparing(XiniFeature::name));
        for (int index = 1; index < sorted.size(); index++) {
            if (sorted.get(index).name().equals(sorted.get(index - 1).name())) {
                throw new IllegalArgumentException("feature named twice: " + sorted.get(index).name());
            }
        }
        this.releaseLine = releaseLine;
        this.entries = List.copyOf(sorted);
    }

    /**
     * Returns the feature table of this release.
     *
     * @return the compiled table; the same instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public static FeatureTable shipped() {
        return SHIPPED;
    }

    /**
     * Returns the fixed table of XINI's own conformance tests.
     *
     * <p>It holds only names of the reserved area {@code test} and the release line {@code 9.9}, so it grants nothing
     * that a file written for a release could use.
     *
     * @return the test table; the same instance on every call
     */
    @NotNull
    @ApiStatus.Internal
    @Contract(pure = true)
    public static FeatureTable conformance() {
        return CONFORMANCE;
    }

    /**
     * Returns the release line the table belongs to.
     *
     * @return the running release line, for example {@code 0.2}
     */
    @NotNull
    @Contract(pure = true)
    public String releaseLine() {
        return this.releaseLine;
    }

    /**
     * Finds the entry of a name.
     *
     * @param name feature name
     * @return the entry, or {@code null} when the table has no feature of that name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public XiniFeature find(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        for (final XiniFeature entry : this.entries) {
            if (entry.name().equals(name)) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Returns every entry.
     *
     * @return the features in name order
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<XiniFeature> entries() {
        return this.entries;
    }

    /**
     * Returns the known name closest to an unknown one.
     *
     * <p>A name is close when at most two single-character edits turn one into the other. Of several close names the
     * one with the smallest distance wins, and of equal distances the first in name order.
     *
     * @param name unknown name
     * @return the closest known name, or {@code null} when none is close or {@code name} is itself known
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String closest(@NotNull final String name) {
        if (this.find(name) != null) {
            return null;
        }
        String best = null;
        int bestDistance = CLOSE_DISTANCE + 1;
        for (final XiniFeature entry : this.entries) {
            final int distance = EditDistance.distance(name, entry.name(), CLOSE_DISTANCE);
            if (distance > 0 && distance < bestDistance) {
                best = entry.name();
                bestDistance = distance;
            }
        }
        return best;
    }

    /**
     * Returns the release line and the number of entries without the names.
     *
     * @return a bounded description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "FeatureTable[" + this.releaseLine + ", " + this.entries.size() + " features]";
    }
}
