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

package de.splatgames.aether.xini.model.path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies section-prefix navigation, containment and depth checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionPathTest {

    @Test
    @DisplayName("the root section and root factory share one value")
    void rootAndFactory() {
        final SectionPath root = SectionPath.root();

        assertAll(
                () -> assertThat(root.path()).isSameAs(XiniPath.root()),
                () -> assertThat(root.isRoot()).isTrue(),
                () -> assertThat(root.depth()).isZero(),
                () -> assertThat(SectionPath.of(XiniPath.root())).isSameAs(root),
                () -> assertThatThrownBy(() -> SectionPath.of(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("path"));
    }

    @Test
    @DisplayName("parents and ancestors are proper section prefixes shortest first")
    void parentAndAncestors() {
        final SectionPath section = SectionPath.of(XiniPath.parse("a.b.c"));

        assertAll(
                () -> assertThat(section.parent()).isEqualTo(SectionPath.of(XiniPath.parse("a.b"))),
                () -> assertThat(section.ancestors()).containsExactly(
                        SectionPath.of(XiniPath.of("a")), SectionPath.of(XiniPath.of("a", "b"))),
                () -> assertThat(SectionPath.of(XiniPath.of("a")).parent()).isSameAs(SectionPath.root()),
                () -> assertThat(SectionPath.of(XiniPath.of("a")).ancestors()).isEmpty(),
                () -> assertThat(SectionPath.root().parent()).isNull(),
                () -> assertThat(SectionPath.root().ancestors()).isEmpty());
    }

    @Test
    @DisplayName("ancestors materialize every prefix of the maximum-depth section")
    void ancestorsMaterializeMaximumDepth() {
        final String[] names = new String[XiniPath.MAX_LENGTH];
        for (int index = 0; index < names.length; index++) {
            names[index] = "ä".repeat(4_000) + index;
        }
        final List<SectionPath> ancestors = SectionPath.of(XiniPath.of(names)).ancestors();

        assertAll(
                () -> assertThat(ancestors).hasSize(1_023),
                () -> assertThat(ancestors.getFirst().depth()).isEqualTo(1),
                () -> assertThat(ancestors.getLast().depth()).isEqualTo(1_023),
                () -> assertThat(ancestors.getLast().path().last()).isEqualTo(names[1_022]));
    }

    @Test
    @DisplayName("containment is deep and excludes the section path itself")
    void containsIsDeepAndExcludesItsOwnPath() {
        final SectionPath section = SectionPath.of(XiniPath.of("a"));

        assertAll(
                () -> assertThat(section.contains(XiniPath.parse("a.b"))).isTrue(),
                () -> assertThat(section.contains(XiniPath.parse("a.b.c"))).isTrue(),
                () -> assertThat(section.contains(XiniPath.of("a"))).isFalse(),
                () -> assertThat(section.contains(XiniPath.parse("ab.c"))).isFalse(),
                () -> assertThat(section.contains(XiniPath.of("b"))).isFalse(),
                () -> assertThat(SectionPath.root().contains(XiniPath.of("a"))).isTrue(),
                () -> assertThat(SectionPath.root().contains(XiniPath.root())).isFalse(),
                () -> assertThatThrownBy(() -> section.contains(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("key"));
    }

    @Test
    @DisplayName("relativize returns only non-root contained suffixes")
    void relativizes() {
        final SectionPath section = SectionPath.of(XiniPath.parse("a.b"));

        assertAll(
                () -> assertThat(section.relativize(XiniPath.parse("a.b.c.d")))
                        .isEqualTo(XiniPath.parse("c.d")),
                () -> assertThat(section.relativize(XiniPath.parse("a.b"))).isNull(),
                () -> assertThat(section.relativize(XiniPath.parse("a.c"))).isNull(),
                () -> assertThatThrownBy(() -> section.relativize(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("key"));
    }

    @Test
    @DisplayName("admission accepts the depth limit and rejects one over without allocation")
    void admitsAtTheLimitAndOneOver() {
        final SectionPath section = SectionPath.of(XiniPath.parse("a.b"));
        final String[] thirty = new String[30];
        final String[] thirtyOne = new String[31];
        Arrays.fill(thirty, "x");
        Arrays.fill(thirtyOne, "x");
        final XiniPath accepted = XiniPath.of(thirty);

        assertAll(
                () -> assertThat(section.admits(accepted, 32)).isTrue(),
                () -> assertThat(section.admits(XiniPath.of(thirtyOne), 32)).isFalse(),
                () -> assertThat(section.admits(XiniPath.root(), 32)).isFalse(),
                () -> assertThat(section.key(accepted).length()).isEqualTo(32),
                () -> assertThatThrownBy(() -> section.admits(accepted, 0))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxDepth must be between 1 and 1024, got 0"),
                () -> assertThatThrownBy(() -> section.admits(accepted, 1_025))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxDepth must be between 1 and 1024, got 1025"),
                () -> assertThatThrownBy(() -> section.admits(null, 32))
                        .isInstanceOf(NullPointerException.class).hasMessage("key"));
    }

    @Test
    @DisplayName("relative keys resolve below the current prefix")
    void keyResolvesBelowThePrefix() {
        final XiniPath expected = XiniPath.parse("server.http.port");

        assertAll(
                () -> assertThat(SectionPath.of(XiniPath.of("server")).key(XiniPath.parse("http.port")))
                        .isEqualTo(expected),
                () -> assertThat(SectionPath.of(XiniPath.parse("server.http")).key(XiniPath.of("port")))
                        .isEqualTo(expected),
                () -> assertThat(SectionPath.root().key(expected)).isEqualTo(expected),
                () -> assertThatThrownBy(() -> SectionPath.root().key(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("key"));
    }

    @Test
    @DisplayName("a root relative key is rejected")
    void keyRejectsTheRootKey() {
        final String[] names = new String[XiniPath.MAX_LENGTH];
        Arrays.fill(names, "a");

        assertAll(
                () -> assertThatThrownBy(() -> SectionPath.root().key(XiniPath.root()))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("a key path has at least one segment"),
                () -> assertThatThrownBy(() -> SectionPath.of(XiniPath.of(names)).key(XiniPath.of("a")))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("a path has at most 1024 segments, got 1025"));
    }

    @Test
    @DisplayName("section equality hash order and text delegate to their path")
    void equalsHashOrderAndText() {
        final SectionPath server = SectionPath.of(XiniPath.parse("server.http"));
        final SectionPath same = SectionPath.of(XiniPath.of("server", "http"));
        final SectionPath later = SectionPath.of(XiniPath.of("server", "tls"));
        final String[] names = new String[XiniPath.MAX_LENGTH];
        final Set<Integer> chain = new HashSet<>();
        Arrays.fill(names, "a");
        chain.add(SectionPath.root().hashCode());
        for (int length = 1; length <= names.length; length++) {
            chain.add(SectionPath.of(XiniPath.of(Arrays.copyOf(names, length))).hashCode());
        }

        assertAll(
                () -> assertThat(server).isEqualTo(same).hasSameHashCodeAs(same),
                () -> assertThat(server.compareTo(same)).isZero(),
                () -> assertThat(server.compareTo(later)).isNegative(),
                () -> assertThat(server).hasToString("[server.http]"),
                () -> assertThat(SectionPath.root()).hasToString("[]"),
                () -> assertThat(chain).hasSize(1_025),
                () -> assertThat(server).isNotEqualTo(server.path()).isNotEqualTo(null),
                () -> assertThatThrownBy(() -> server.compareTo(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("other"));
    }
}
