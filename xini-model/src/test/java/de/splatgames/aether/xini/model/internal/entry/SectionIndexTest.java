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
package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies sorted implicit-section lookup and appearance ordering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionIndexTest {

    @Test
    @DisplayName("an empty index contains only the implicit root")
    void emptyIndex() {
        final SectionIndex index = SectionIndex.builder(0, 0).build();

        assertAll(
                () -> assertThat(index.isSection(XiniPath.root())).isTrue(),
                () -> assertThat(index.isSection(XiniPath.of("a"))).isFalse(),
                () -> assertThat(index.children(XiniPath.root())).isEmpty(),
                () -> assertThat(index.witness(XiniPath.of("a"))).isEqualTo(SectionIndex.WITNESS_NONE));
    }

    @Test
    @DisplayName("headers create themselves and every implicit parent")
    void headersCreateImplicitParents() {
        final SectionIndex index = SectionIndex.builder(0, 1)
                .header(XiniPath.of("a", "b", "c"), 7, 3)
                .build();

        assertAll(
                () -> assertThat(index.isSection(XiniPath.of("a"))).isTrue(),
                () -> assertThat(index.isSection(XiniPath.of("a", "b"))).isTrue(),
                () -> assertThat(index.isSection(XiniPath.of("a", "b", "c"))).isTrue(),
                () -> assertThat(index.children(XiniPath.root())).containsExactly(XiniPath.of("a")),
                () -> assertThat(index.children(XiniPath.of("a"))).containsExactly(XiniPath.of("a", "b")),
                () -> assertThat(index.witness(XiniPath.of("a")))
                        .isEqualTo(SectionIndex.HEADER_BIT | 3L));
    }

    @Test
    @DisplayName("a key creates only its proper section prefixes")
    void keysCreateProperPrefixes() {
        final SectionIndex index = SectionIndex.builder(4, 0)
                .key(XiniPath.of("a"), 1, 0)
                .key(XiniPath.of("a-b"), 2, 1)
                .key(XiniPath.of("a.b"), 3, 2)
                .key(XiniPath.of("a", "b"), 4, 3)
                .build();

        assertAll(
                () -> assertThat(index.isSection(XiniPath.of("a"))).isTrue(),
                () -> assertThat(index.isSection(XiniPath.of("a-b"))).isFalse(),
                () -> assertThat(index.isSection(XiniPath.of("a.b"))).isFalse(),
                () -> assertThat(index.isSection(XiniPath.of("a", "b"))).isFalse(),
                () -> assertThat(index.witness(XiniPath.of("a"))).isEqualTo(3L));
    }

    @Test
    @DisplayName("children follow first source appearance rather than path order")
    void childrenFollowAppearanceOrder() {
        final SectionIndex index = SectionIndex.builder(2, 2)
                .header(XiniPath.of("b"), 1, 0)
                .header(XiniPath.of("a", "deep"), 4, 1)
                .key(XiniPath.of("c", "k"), 2, 0)
                .key(XiniPath.of("a", "k"), 3, 1)
                .build();

        assertThat(index.children(XiniPath.root())).containsExactly(
                XiniPath.of("b"), XiniPath.of("c"), XiniPath.of("a"));
    }

    @Test
    @DisplayName("sorted prefix runs agree with brute-force section and child lookup")
    void prefixRunsAreContiguous() {
        final String[] names = {"a", "b", "a-b", "a.b", "A", "", "😀", "ab", "0"};
        final Random random = new Random(6_174_321L);
        final Map<XiniPath, Long> headers = new LinkedHashMap<>();
        final Map<XiniPath, Long> keys = new LinkedHashMap<>();
        final List<XiniPath> probes = new ArrayList<>();
        long order = 0;
        for (int index = 0; index < 2_000; index++) {
            final XiniPath path = randomPath(random, names);
            if (random.nextBoolean()) {
                headers.putIfAbsent(path, order);
            } else {
                keys.putIfAbsent(path, order);
            }
            probes.addAll(prefixes(path));
            order++;
        }
        for (int index = 0; index < 200; index++) {
            probes.add(XiniPath.of("absent", "path" + index));
        }
        final SectionIndex.Builder builder = SectionIndex.builder(keys.size(), headers.size());
        for (final Map.Entry<XiniPath, Long> entry : keys.entrySet()) {
            builder.key(entry.getKey(), entry.getValue(), 0);
        }
        for (final Map.Entry<XiniPath, Long> entry : headers.entrySet()) {
            builder.header(entry.getKey(), entry.getValue(), 0);
        }
        final SectionIndex index = builder.build();

        for (final XiniPath probe : probes) {
            assertThat(index.isSection(probe)).isEqualTo(bruteForceIsSection(probe, headers, keys));
            assertThat(index.children(probe)).containsExactlyElementsOf(bruteForceChildren(probe, headers, keys));
        }
    }

    @Test
    @DisplayName("a header wins as the source witness when a key also proves the section")
    void headerWitnessWins() {
        final SectionIndex index = SectionIndex.builder(1, 1)
                .key(XiniPath.of("a"), 1, 7)
                .header(XiniPath.of("a"), 2, 5)
                .build();

        assertThat(index.witness(XiniPath.of("a"))).isEqualTo(SectionIndex.HEADER_BIT | 5L);
    }

    /**
     * Generates one bounded path from the fixed segment vocabulary.
     *
     * @param random deterministic source of path shape
     * @param names segment vocabulary
     * @return a non-root generated path
     */
    @NotNull
    private static XiniPath randomPath(@NotNull final Random random, @NotNull final String[] names) {
        final String[] segments = new String[random.nextInt(4) + 1];
        for (int index = 0; index < segments.length; index++) {
            segments[index] = names[random.nextInt(names.length)];
        }
        return XiniPath.of(segments);
    }

    /**
     * Lists every prefix that the index can be asked to resolve for one path.
     *
     * @param path generated path
     * @return path prefixes in shallow-to-deep order
     */
    @NotNull
    private static List<XiniPath> prefixes(@NotNull final XiniPath path) {
        final List<XiniPath> prefixes = new ArrayList<>();
        for (int length = 0; length <= path.length(); length++) {
            prefixes.add(length == 0 ? XiniPath.root()
                    : XiniPath.of(path.segments().subList(0, length).toArray(String[]::new)));
        }
        return prefixes;
    }

    /**
     * Applies the section definition directly to the explicit header and key collections.
     *
     * @param path path to inspect
     * @param headers header paths with appearance order
     * @param keys key paths with appearance order
     * @return whether the path is a section
     */
    private static boolean bruteForceIsSection(@NotNull final XiniPath path,
                                               @NotNull final Map<XiniPath, Long> headers,
                                               @NotNull final Map<XiniPath, Long> keys) {
        return path.isRoot() || headers.keySet().stream().anyMatch(candidate -> candidate.startsWith(path))
                || keys.keySet().stream().anyMatch(candidate -> candidate.startsWith(path)
                && candidate.length() > path.length());
    }

    /**
     * Derives immediate children directly and orders them by their first witness.
     *
     * @param parent parent path
     * @param headers header paths with appearance order
     * @param keys key paths with appearance order
     * @return immediate existing children in appearance order
     */
    @NotNull
    private static List<XiniPath> bruteForceChildren(@NotNull final XiniPath parent,
                                                      @NotNull final Map<XiniPath, Long> headers,
                                                      @NotNull final Map<XiniPath, Long> keys) {
        final Map<XiniPath, Long> children = new LinkedHashMap<>();
        collectChildren(parent, headers, parent.length() + 1, children);
        collectChildren(parent, keys, parent.length() + 2, children);
        return children.entrySet().stream()
                .sorted(Map.Entry.<XiniPath, Long>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey)
                .toList();
    }

    /**
     * Adds each path that proves one immediate child to a minimum-order lookup.
     *
     * @param parent requested parent
     * @param paths explicit paths with appearance order
     * @param minimumLength shortest contributing path length
     * @param children child paths with their earliest order
     */
    private static void collectChildren(@NotNull final XiniPath parent, @NotNull final Map<XiniPath, Long> paths,
                                        final int minimumLength, @NotNull final Map<XiniPath, Long> children) {
        for (final Map.Entry<XiniPath, Long> entry : paths.entrySet()) {
            if (entry.getKey().startsWith(parent) && entry.getKey().length() >= minimumLength) {
                final XiniPath child = parent.child(entry.getKey().segments().get(parent.length()));
                children.merge(child, entry.getValue(), Math::min);
            }
        }
    }
}
