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

package de.splatgames.aether.xini.model.doc;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.library.FileDocs;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Finds the secret values of a load in the text of doc comments, in one pass over each comment.
 *
 * <p>Texts and values are compared in their letters and digits in lower case, so blanks, separators and emphasis change
 * nothing. A value is found only where it begins and ends at a boundary of the text's words, which are its runs of
 * letters and digits: {@code test} is not found in {@code latest}. All values are held in one Aho-Corasick
 * automaton, so the time for a comment grows with its length and not with the number of secrets.
 *
 * <p>An instance is immutable after it is built.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SecretMatcher {

    /**
     * The nodes of the automaton; the first is the root.
     */
    @NotNull
    private final List<Node> nodes = new ArrayList<>(List.of(new Node()));

    /**
     * The key paths in the order given.
     */
    @NotNull
    private final List<String> paths = new ArrayList<>();

    /**
     * Prevents instances other than those of {@link #of(Map)}.
     */
    private SecretMatcher() {
    }

    /**
     * Builds the automaton of the values of secret keys.
     *
     * @param secrets per key path, its values as {@link #normalized(String)} gives them, none empty
     * @return the matcher
     */
    @NotNull
    static SecretMatcher of(@NotNull final Map<String, Set<String>> secrets) {
        final SecretMatcher matcher = new SecretMatcher();
        for (final Map.Entry<String, Set<String>> secret : secrets.entrySet()) {
            final int key = matcher.paths.size();
            matcher.paths.add(secret.getKey());
            for (final String value : secret.getValue()) {
                matcher.add(value, key);
            }
        }
        matcher.link();
        return matcher;
    }

    /**
     * Keeps the letters and digits of a text, in lower case.
     *
     * @param text the text
     * @return the letters and digits
     */
    @NotNull
    static String normalized(@NotNull final String text) {
        final StringBuilder result = new StringBuilder(text.length());
        text.codePoints().filter(Character::isLetterOrDigit)
                .forEach(point -> result.appendCodePoint(Character.toLowerCase(point)));
        return result.toString();
    }

    /**
     * Tells whether there is nothing to find.
     *
     * @return whether no key has a value
     */
    boolean isEmpty() {
        return this.paths.isEmpty();
    }

    /**
     * Finds the keys whose value the lines of a comment repeat. A value may run over line ends.
     *
     * @param lines lines of the comment
     * @param cancellation token observed once per line
     * @return per key path found, in the order of the keys, the line where the first occurrence begins
     */
    @NotNull
    Map<String, FileDocs.Line> find(@NotNull final List<FileDocs.Line> lines,
                                    @NotNull final Cancellation cancellation) {
        final StringBuilder text = new StringBuilder();
        final BitSet boundaries = new BitSet();
        final TreeMap<Integer, FileDocs.Line> starts = new TreeMap<>();
        for (final FileDocs.Line line : lines) {
            cancellation.checkCancelled();
            boundaries.set(text.length());
            starts.put(text.length(), line);
            line.text().codePoints().forEach(point -> {
                if (Character.isLetterOrDigit(point)) {
                    text.appendCodePoint(Character.toLowerCase(point));
                } else {
                    boundaries.set(text.length());
                }
            });
        }
        boundaries.set(text.length());
        final Map<Integer, Integer> found = new TreeMap<>();
        int state = 0;
        for (int index = 0; index < text.length(); index++) {
            state = this.step(state, text.charAt(index));
            if (!boundaries.get(index + 1)) {
                continue;
            }
            for (int node = state; node > 0; node = this.nodes.get(node).shorter) {
                final Node current = this.nodes.get(node);
                final int start = index + 1 - current.depth;
                if (current.keys != null && boundaries.get(start)) {
                    for (final int key : current.keys) {
                        found.putIfAbsent(key, start);
                    }
                }
            }
        }
        final Map<String, FileDocs.Line> result = new LinkedHashMap<>();
        found.forEach((key, start) -> result.put(this.paths.get(key), starts.floorEntry(start).getValue()));
        return result;
    }

    /**
     * Adds one value to the tree.
     *
     * @param value the value
     * @param key index of its key path
     */
    private void add(@NotNull final String value, final int key) {
        int state = 0;
        for (int index = 0; index < value.length(); index++) {
            final Node node = this.nodes.get(state);
            Integer next = node.next.get(value.charAt(index));
            if (next == null) {
                next = this.nodes.size();
                final Node child = new Node();
                child.depth = node.depth + 1;
                this.nodes.add(child);
                node.next.put(value.charAt(index), next);
            }
            state = next;
        }
        final Node end = this.nodes.get(state);
        if (end.keys == null) {
            end.keys = new ArrayList<>(1);
        }
        end.keys.add(key);
    }

    /**
     * Sets the failure links of the automaton, breadth first.
     */
    private void link() {
        final Deque<Integer> open = new ArrayDeque<>(this.nodes.getFirst().next.values());
        while (!open.isEmpty()) {
            final Node node = this.nodes.get(open.pop());
            node.next.forEach((unit, index) -> {
                final Node child = this.nodes.get(index);
                child.failure = this.step(node.failure, unit);
                final Node failure = this.nodes.get(child.failure);
                child.shorter = failure.keys != null ? child.failure : failure.shorter;
                open.add(index);
            });
        }
    }

    /**
     * Follows one character from a state.
     *
     * @param state the state
     * @param unit the character
     * @return the state of the longest suffix that begins a value
     */
    private int step(final int state, final char unit) {
        int current = state;
        while (true) {
            final Integer next = this.nodes.get(current).next.get(unit);
            if (next != null) {
                return next;
            }
            if (current == 0) {
                return 0;
            }
            current = this.nodes.get(current).failure;
        }
    }

    /**
     * One state of the automaton.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Node {

        /**
         * The next state per character.
         */
        @NotNull
        private final Map<Character, Integer> next = new HashMap<>(2);

        /**
         * Length of the text that leads here.
         */
        private int depth;

        /**
         * State of the longest proper suffix.
         */
        private int failure;

        /**
         * Nearest state along the failure links where a value ends, or zero.
         */
        private int shorter;

        /**
         * Keys whose value ends here, or {@code null}.
         */
        @Nullable
        private List<Integer> keys;

        /**
         * Creates a state without transitions.
         */
        private Node() {
        }
    }
}
