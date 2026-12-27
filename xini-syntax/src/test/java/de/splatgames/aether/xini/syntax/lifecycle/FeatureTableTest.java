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

import de.splatgames.aether.xini.syntax.internal.FeatureNames;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the feature table, its entries and the grammar of feature names and release lines.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(30)
final class FeatureTableTest {

    /**
     * Verifies that the shipped table belongs to the running release line and holds no test entry.
     */
    @Test
    @DisplayName("the shipped table is of the running release line and holds no test feature")
    void shippedTable() {
        assertThat(FeatureTable.shipped().releaseLine()).isEqualTo(ReleaseLine.CURRENT);
        assertThat(FeatureTable.shipped().entries()).noneMatch(feature -> feature.name().startsWith("test."));
        assertThat(FeatureTable.shipped().toString()).isEqualTo("FeatureTable[0.2, 0 features]");
        assertThat(Arrays.stream(FeatureTable.class.getDeclaredConstructors())
                .noneMatch(constructor -> Modifier.isPublic(constructor.getModifiers()))).isTrue();
    }

    /**
     * Verifies the conformance table and its lookups.
     */
    @Test
    @DisplayName("the conformance table holds one test feature per stage in name order")
    void conformanceTable() {
        final FeatureTable table = FeatureTable.conformance();
        assertThat(table.releaseLine()).isEqualTo("9.9");
        assertThat(table.entries()).extracting(XiniFeature::name).containsExactly("test.deprecated",
                "test.experimental", "test.preview", "test.removed", "test.stable", "test.withdrawn");
        assertThat(table.find("test.preview").map(XiniFeature::stage)).contains(XiniFeatureStage.PREVIEW);
        assertThat(table.find("test.nothing")).isEmpty();
        assertThat(table.closest("test.stabel")).contains("test.stable");
        assertThat(table.closest("test.stable")).isEmpty();
        assertThat(table.closest("units.nautical")).isEqualTo(Optional.empty());
    }

    /**
     * Verifies that an entry rejects inconsistent values.
     */
    @Test
    @DisplayName("an entry rejects a bad name, line, version or removal major")
    void entryValidation() {
        assertThatThrownBy(() -> entry("Test.x", XiniFeatureStage.PREVIEW, "0.3", 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> entry("test.x", XiniFeatureStage.PREVIEW, "0.3.1", 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> entry("test.x", XiniFeatureStage.PREVIEW, "0.3", 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(entry("test.x", XiniFeatureStage.REMOVED, "0.3", 2).removedFrom()).isEqualTo(2);
        assertThat(XiniFeatureStage.PREVIEW.word()).isEqualTo("preview");
        assertThat(XiniFeatureStage.PREVIEW.unfinished()).isTrue();
        assertThat(XiniFeatureStage.STABLE.unfinished()).isFalse();
    }

    /**
     * Verifies the name and release-line grammar.
     */
    @Test
    @DisplayName("feature names have an area and a word, release lines have two numbers")
    void grammar() {
        assertThat(FeatureNames.isName("units.nautical")).isTrue();
        assertThat(FeatureNames.isName("a2.b_c3")).isTrue();
        assertThat(FeatureNames.isName("units")).isFalse();
        assertThat(FeatureNames.isName("units.Nautical")).isFalse();
        assertThat(FeatureNames.isName("units.nautical.miles")).isFalse();
        assertThat(FeatureNames.isName("units._x")).isFalse();
        assertThat(FeatureNames.isName("a." + "b".repeat(62))).isTrue();
        assertThat(FeatureNames.isName("a." + "b".repeat(63))).isFalse();
        assertThat(FeatureNames.isReleaseLine("0.3")).isTrue();
        assertThat(FeatureNames.isReleaseLine("10.12")).isTrue();
        assertThat(FeatureNames.isReleaseLine("01.3")).isFalse();
        assertThat(FeatureNames.isReleaseLine("0.3.1")).isFalse();
        assertThat(FeatureNames.isRelease("0.3.1")).isTrue();
        assertThat(FeatureNames.isReleaseLine("1234567890.1")).isFalse();
        assertThat(List.of(FeatureNames.compareLines("0.3", "0.10"), FeatureNames.compareLines("1.0", "0.9"),
                FeatureNames.compareLines("0.2", "0.2"))).containsExactly(-1, 1, 0);
        assertThat(FeatureNames.major("10.12")).isEqualTo(10);
        assertThat(FeatureNames.minor("10.12")).isEqualTo(12);
    }

    /**
     * Creates an entry without history.
     *
     * @param name feature name
     * @param stage stage
     * @param since release line
     * @param removedFrom removal major
     * @return the entry
     */
    @NotNull
    private static XiniFeature entry(@NotNull final String name, @NotNull final XiniFeatureStage stage,
                                     @NotNull final String since, final int removedFrom) {
        return new XiniFeature(name, stage, since, null, removedFrom, List.of(), null, null, List.of());
    }
}
