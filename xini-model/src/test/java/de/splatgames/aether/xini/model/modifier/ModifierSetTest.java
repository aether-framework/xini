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
package de.splatgames.aether.xini.model.modifier;

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable modifier-set operations, arguments, ordering, and hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifierSetTest {

    @Test
    @DisplayName("empty and first-site operations preserve identity where promised")
    void preservesIdentity() {
        final Span first = span(0);
        final Span second = span(10);
        final ModifierSet set = ModifierSet.empty().with(XiniModifier.SECRET, first);

        assertAll(
                () -> assertThat(ModifierSet.empty()).isSameAs(ModifierSet.empty()),
                () -> assertThat(set.with(XiniModifier.SECRET, second)).isSameAs(set),
                () -> assertThat(set.site(XiniModifier.SECRET)).isEqualTo(first),
                () -> assertThat(set.union(ModifierSet.empty())).isSameAs(set),
                () -> assertThat(ModifierSet.empty().union(set)).isSameAs(set));
    }

    @Test
    @DisplayName("a readable deprecation repairs a malformed first occurrence")
    void repairsDeprecation() {
        final ModifierSet malformed = ModifierSet.empty().with(XiniModifier.DEPRECATED, span(0));
        final ModifierSet repaired = malformed.withDeprecation("old", span(5));

        assertAll(
                () -> assertThat(malformed.deprecation()).isNull(),
                () -> assertThat(repaired.deprecation()).isEqualTo("old"),
                () -> assertThat(repaired.site(XiniModifier.DEPRECATED)).isEqualTo(span(5)),
                () -> assertThat(repaired).hasToString("[deprecated(\"old\")]"),
                () -> assertThatThrownBy(() -> malformed.withDeprecation("", span(5)))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("open targets are copied and rendered with a finite preview")
    void copiesOpenTargets() {
        final List<OpenTarget> targets = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            targets.add(OpenTarget.module("m" + index, span(index)));
        }
        final ModifierSet set = ModifierSet.empty().withOpen(targets, span(20));
        targets.clear();

        assertAll(
                () -> assertThat(set.openTargets()).hasSize(5),
                () -> assertThat(set).hasToString(
                        "[open(module m0, module m1, module m2, module m3, ...)]"),
                () -> assertThatThrownBy(() -> set.openTargets().add(OpenTarget.module("x", span(30))))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("union gives receiver facts precedence and imports a missing deprecation message")
    void unitesWithReceiverPrecedence() {
        final ModifierSet receiver = ModifierSet.empty()
                .with(XiniModifier.SECRET, span(0))
                .with(XiniModifier.DEPRECATED, span(1));
        final ModifierSet other = ModifierSet.empty()
                .with(XiniModifier.SECRET, span(10))
                .withDeprecation("move", span(11));
        final ModifierSet union = receiver.union(other);

        assertAll(
                () -> assertThat(union.site(XiniModifier.SECRET)).isEqualTo(span(0)),
                () -> assertThat(union.deprecation()).isEqualTo("move"),
                () -> assertThat(union.site(XiniModifier.DEPRECATED)).isEqualTo(span(11)));
    }

    @Test
    @DisplayName("sets expose enum order and protective subsets")
    void exposesOrderedSubsets() {
        final ModifierSet set = ModifierSet.empty()
                .with(XiniModifier.LOCAL, span(0))
                .with(XiniModifier.READ_ONLY, span(1))
                .with(XiniModifier.SECRET, span(2));

        assertAll(
                () -> assertThat(set.asSet()).containsExactly(
                        XiniModifier.READ_ONLY, XiniModifier.SECRET, XiniModifier.LOCAL),
                () -> assertThat(set.protective().asSet()).containsExactly(
                        XiniModifier.READ_ONLY, XiniModifier.SECRET),
                () -> assertThat(set.retain(Set.of(XiniModifier.LOCAL)).asSet())
                        .containsExactly(XiniModifier.LOCAL),
                () -> assertThat(set.without(XiniModifier.LOCAL)).hasToString("[secret read-only]"),
                () -> assertThatThrownBy(() -> set.asSet().add(XiniModifier.OPEN))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("structural hashes distinguish sites and messages")
    void hashesAllFacts() {
        final ModifierSet first = ModifierSet.empty().withDeprecation("a", span(0));
        final ModifierSet otherSite = ModifierSet.empty().withDeprecation("a", span(1));
        final ModifierSet otherMessage = ModifierSet.empty().withDeprecation("b", span(0));

        assertAll(
                () -> assertThat(first.hashCode()).isNotEqualTo(otherSite.hashCode()),
                () -> assertThat(first.hashCode()).isNotEqualTo(otherMessage.hashCode()));
    }

    /**
     * Creates a small source span at one offset.
     *
     * @param start start offset
     * @return one-unit span
     */
    @NotNull
    private static Span span(final int start) {
        return Span.of(SourceId.of(0), start, start + 1);
    }
}
