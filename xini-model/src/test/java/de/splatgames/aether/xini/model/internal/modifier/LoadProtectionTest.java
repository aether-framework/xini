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

package de.splatgames.aether.xini.model.internal.modifier;

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.support.ProcessorTime;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable load-protection ordering and path coverage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoadProtectionTest {

    @Test
    @DisplayName("empty protection has neutral queries and a value-free summary")
    void emptyProtectionIsNeutral() {
        final LoadProtection empty = LoadProtection.empty();

        assertAll(
                () -> assertThat(empty.isEmpty()).isTrue(),
                () -> assertThat(empty.mentionsSecret()).isFalse(),
                () -> assertThat(empty.at(XiniPath.of("a"))).isEqualTo(ModifierSet.empty()),
                () -> assertThat(empty.coveringSection(XiniPath.of("a"))).isEqualTo(ModifierSet.empty()),
                () -> assertThat(empty.singleFileHolds(XiniPath.of("a"), XiniModifier.READ_ONLY,
                        XiniModifier.VOLATILE)).isFalse(),
                () -> assertThat(empty).hasToString("LoadProtection[0 contributions]"),
                () -> assertThatThrownBy(() -> empty.at(null)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> empty.coveringSection(null))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("rank then header depth and definition order select retained sites")
    void canonicalContributionOrderSelectsSites() {
        final XiniPath key = XiniPath.of("a", "b");
        final LoadProtection.Builder builder = new LoadProtection.Builder();
        builder.definition(1, key, set(XiniModifier.SECRET, 40));
        builder.header(1, XiniPath.root(), set(XiniModifier.SECRET, 20));
        builder.header(1, XiniPath.of("a"), set(XiniModifier.READ_ONLY, 30));
        builder.definition(0, key, set(XiniModifier.SECRET, 10));
        final LoadProtection protection = builder.build();

        assertAll(
                () -> assertThat(protection.at(key).site(XiniModifier.SECRET)).isEqualTo(span(10)),
                () -> assertThat(protection.at(key).site(XiniModifier.READ_ONLY)).isEqualTo(span(30)),
                () -> assertThat(protection.coveringSection(XiniPath.of("a"))
                        .contains(XiniModifier.READ_ONLY)).isTrue(),
                () -> assertThat(protection.coveringSection(XiniPath.root())
                        .site(XiniModifier.SECRET)).isEqualTo(span(20)),
                () -> assertThat(protection.mentionsSecret()).isTrue(),
                () -> assertThat(protection).hasToString("LoadProtection[4 contributions]"));
    }

    @Test
    @DisplayName("repeated same-rank headers stay constant per protection lookup")
    void repeatedHeadersDoNotMultiplyLookupCost() {
        ProcessorTime.within(Duration.ofSeconds(5), () -> {
            final LoadProtection.Builder builder = new LoadProtection.Builder();
            for (int index = 0; index < 16_000; index++) {
                builder.header(0, XiniPath.root(), set(XiniModifier.READ_ONLY, index));
            }
            final LoadProtection protection = builder.build();
            ModifierSet result = ModifierSet.empty();
            final XiniPath path = XiniPath.of("service", "port");

            for (int index = 0; index < 16_000; index++) {
                result = protection.at(path);
            }

            assertThat(result.contains(XiniModifier.READ_ONLY)).isTrue();
            assertThat(result.site(XiniModifier.READ_ONLY)).isEqualTo(span(0));
        });
    }

    @Test
    @DisplayName("exclusive modifiers are grouped by rank rather than by the whole load")
    void singleFilePairDetectionUsesRanks() {
        final XiniPath path = XiniPath.of("service", "hits");
        final LoadProtection.Builder together = new LoadProtection.Builder();
        together.header(2, XiniPath.of("service"), set(XiniModifier.READ_ONLY, 1));
        together.definition(2, path, set(XiniModifier.VOLATILE, 2));
        final LoadProtection.Builder apart = new LoadProtection.Builder();
        apart.header(1, XiniPath.of("service"), set(XiniModifier.READ_ONLY, 3));
        apart.definition(2, path, set(XiniModifier.VOLATILE, 4));

        assertAll(
                () -> assertThat(together.build().singleFileHolds(
                        path, XiniModifier.READ_ONLY, XiniModifier.VOLATILE)).isTrue(),
                () -> assertThat(apart.build().singleFileHolds(
                        path, XiniModifier.READ_ONLY, XiniModifier.VOLATILE)).isFalse());
    }

    @Test
    @DisplayName("equal builds are structural and ranks contribute to the hash")
    void equalityAndHashIncludeRank() {
        final LoadProtection.Builder first = new LoadProtection.Builder();
        final LoadProtection.Builder equal = new LoadProtection.Builder();
        final LoadProtection.Builder changed = new LoadProtection.Builder();
        for (int index = 0; index < 1_000; index++) {
            final XiniPath path = XiniPath.of("k" + index);
            final ModifierSet set = set(XiniModifier.DEPRECATED, index);
            first.definition(7, path, set);
            equal.definition(7, path, set);
            changed.definition(index == 999 ? 8 : 7, path, set);
        }
        final LoadProtection left = first.build();
        final LoadProtection same = equal.build();
        final LoadProtection other = changed.build();

        assertAll(
                () -> assertThat(left).isEqualTo(same),
                () -> assertThat(left.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(left).isNotEqualTo(other),
                () -> assertThat(left.hashCode()).isNotEqualTo(other.hashCode()));
    }

    /**
     * Creates one modifier set at a deterministic source position.
     *
     * @param modifier modifier to add
     * @param start source start
     * @return one-modifier set
     */
    @NotNull
    private static ModifierSet set(@NotNull final XiniModifier modifier, final int start) {
        return ModifierSet.empty().with(modifier, span(start));
    }

    /**
     * Creates one one-character span.
     *
     * @param start source start
     * @return source span
     */
    @NotNull
    private static Span span(final int start) {
        return Span.of(SourceId.of(0), start, start + 1);
    }
}
