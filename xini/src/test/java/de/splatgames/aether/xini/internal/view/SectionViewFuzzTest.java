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

package de.splatgames.aether.xini.internal.view;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.read.XiniEntry;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes consistency among section listings and their flat and tree projections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionViewFuzzTest {

    /**
     * Maximum input bytes admitted by this test.
     */
    private static final int MAX_BYTES = 65_536;

    /**
     * Maximum reachable views exercised for one input.
     */
    private static final int MAX_VIEWS = 256;

    @FuzzTest
    @DisplayName("Section listings remain mutually consistent")
    void listingsAreConsistent(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final int selector = bounded.length == 0 ? 0 : bounded[0];
        final byte[] content = bounded.length == 0 ? bounded : Arrays.copyOfRange(bounded, 1, bounded.length);
        final String name = (selector & 1) == 0 ? "a.ini" : "a.xini";
        final XiniConfig config;
        try {
            config = Xini.load(XiniSource.bytes(name, content));
        } catch (final XiniLoadException expected) {
            assertThat(expected.code()).startsWith("XINI");
            return;
        }
        final ArrayDeque<XiniSection> pending = new ArrayDeque<>();
        pending.add(config);
        int checked = 0;
        while (!pending.isEmpty() && checked < MAX_VIEWS) {
            final XiniSection view = pending.removeFirst();
            check(view);
            for (final XiniSection child : view.sections()) {
                if (pending.size() + checked < MAX_VIEWS) {
                    pending.addLast(child);
                }
            }
            checked++;
        }
    }

    /**
     * Checks one section view and its listing decomposition.
     *
     * @param view section view to check
     */
    private static void check(@NotNull final XiniSection view) {
        final List<String> keys = view.keys();
        final List<XiniEntry> entries = view.entries();
        assertThat(entries).hasSameSizeAs(keys);
        for (int index = 0; index < keys.size(); index++) {
            final int position = index;
            final String key = keys.get(index);
            assertAll(
                    () -> assertThat(key).doesNotContain("\n").doesNotContain("\r"),
                    () -> assertThat(view.has(key)).isTrue(),
                    () -> assertThat(view.entry(key).path()).isEqualTo(view.path().resolve(key)),
                    () -> assertThat(entries.get(position).path()).isEqualTo(view.path().resolve(key)));
        }
        assertThat(view.isEmpty()).isEqualTo(keys.isEmpty());
        assertDecomposition(view, keys);
        final Map<String, Object> flat;
        try {
            flat = view.toMap();
        } catch (final XiniScriptDeniedException expected) {
            assertThat(expected.code()).isEqualTo("XINI5004");
            assertThat(entries).anyMatch(XiniEntry::isComputed);
            return;
        }
        assertThat(new ArrayList<>(flat.keySet())).containsExactlyElementsOf(keys);
        final Map<String, Object> flattened = flatten(view.toTree());
        assertAll(
                () -> assertThat(flattened).hasSameSizeAs(flat),
                () -> assertThat(flattened).containsExactlyInAnyOrderEntriesOf(flat));
    }

    /**
     * Checks that direct keys and child listings form the deep key multiset.
     *
     * @param view section view
     * @param keys deep keys of the view
     */
    private static void assertDecomposition(@NotNull final XiniSection view,
                                            @NotNull final List<String> keys) {
        final List<String> expected = new ArrayList<>(view.ownKeys());
        for (final XiniSection child : view.sections()) {
            final String prefix = XiniPath.of(child.name()).toString() + '.';
            for (final String childKey : child.keys()) {
                expected.add(prefix + childKey);
            }
        }
        final List<String> actualSorted = new ArrayList<>(keys);
        final List<String> expectedSorted = new ArrayList<>(expected);
        Collections.sort(actualSorted);
        Collections.sort(expectedSorted);
        assertThat(actualSorted).containsExactlyElementsOf(expectedSorted);
    }

    /**
     * Iteratively flattens a tree from its own nodes and reserved markers.
     *
     * <p>The walk has no dependency on the view's listed keys, so an extra leaf, a misplaced marker or a duplicate
     * subtree changes the result. An inline-table wrapper is a leaf; every other nested map is structural.
     *
     * @param tree nested section tree
     * @return flat canonical-path map discovered from the tree
     */
    @NotNull
    private static Map<String, Object> flatten(@NotNull final Map<String, Object> tree) {
        final Map<String, Object> result = new LinkedHashMap<>();
        final ArrayDeque<Map.Entry<XiniPath, Map<String, Object>>> pending = new ArrayDeque<>();
        pending.addLast(Map.entry(XiniPath.root(), tree));
        while (!pending.isEmpty()) {
            final Map.Entry<XiniPath, Map<String, Object>> current = pending.removeFirst();
            for (final Map.Entry<String, Object> entry : current.getValue().entrySet()) {
                if (entry.getKey().equals("$value")) {
                    result.put(current.getKey().toString(), unwrapInlineTable(entry.getValue()));
                    continue;
                }
                final XiniPath path = current.getKey().resolve(XiniPath.parse(entry.getKey()));
                if (entry.getValue() instanceof Map<?, ?>) {
                    final Map<String, Object> nested = cast((Map<?, ?>) entry.getValue());
                    if (isInlineTable(nested)) {
                        result.put(path.toString(), nested.get("$map"));
                    } else {
                        pending.addLast(Map.entry(path, nested));
                    }
                } else {
                    result.put(path.toString(), entry.getValue());
                }
            }
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Unwraps an inline table used as the value marker of a structural section.
     *
     * @param value marker value
     * @return plain inline-table value, or the original non-map value
     */
    @NotNull
    private static Object unwrapInlineTable(@NotNull final Object value) {
        if (value instanceof Map<?, ?>) {
            final Map<String, Object> map = cast((Map<?, ?>) value);
            if (isInlineTable(map)) {
                return Objects.requireNonNull(map.get("$map"), "inline table value");
            }
        }
        return value;
    }

    /**
     * Reports whether a map is the unambiguous inline-table leaf wrapper.
     *
     * @param map nested tree map
     * @return whether the map contains exactly the inline-table marker
     */
    private static boolean isInlineTable(@NotNull final Map<String, Object> map) {
        return map.size() == 1 && map.containsKey("$map");
    }

    /**
     * Narrows a tree node after the production contract established its key and value types.
     *
     * @param map raw nested map
     * @return the same typed map
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(@NotNull final Map<?, ?> map) {
        return (Map<String, Object>) map;
    }
}
