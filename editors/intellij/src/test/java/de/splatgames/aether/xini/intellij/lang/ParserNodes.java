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

package de.splatgames.aether.xini.intellij.lang;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The nodes of a parsed text, written down so that a copy of the tree can be compared with them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ParserNodes {

    /**
     * Prevents instances of a class with static members only.
     */
    private ParserNodes() {
    }

    /**
     * Lists the nodes of a tree, each before the nodes below it.
     *
     * @param root root of the tree
     * @return the nodes as the parser made them
     */
    @NotNull
    static List<Node> of(@NotNull final SyntaxNode root) {
        final List<Node> nodes = new ArrayList<>();
        collect(root, -1, nodes);
        return nodes;
    }

    /**
     * Compares the nodes of a copy with those of the parser.
     *
     * <p>A node with text must have the range of the parser. A node without text has no character either, and stands
     * between the end of the token before it and the start of the token after it.
     *
     * @param root root of the parser's tree
     * @param actual nodes of the copy
     * @param text text of the tree
     * @param path name of the text for a failure
     */
    static void assertSame(@NotNull final SyntaxNode root, @NotNull final List<Node> actual,
                           @NotNull final String text, @NotNull final String path) {
        final List<Node> expected = of(root);
        final List<int[]> tokens = new ArrayList<>();
        for (final SyntaxToken token : root.descendantTokens()) {
            if (!token.range().isEmpty()) {
                tokens.add(new int[]{token.range().start(), token.range().end()});
            }
        }
        assertEquals(expected.size(), actual.size(), () -> "number of nodes in " + path);
        for (int position = 0; position < expected.size(); position++) {
            final Node wanted = expected.get(position);
            final Node found = actual.get(position);
            if (wanted.start() < wanted.end()) {
                assertEquals(wanted, found, path);
                continue;
            }
            final String message = path + ": " + wanted + " became " + found;
            assertEquals(wanted.kind(), found.kind(), message);
            assertEquals(wanted.parent(), found.parent(), message);
            assertEquals(found.start(), found.end(), message);
            int before = 0;
            int after = text.length();
            for (final int[] token : tokens) {
                if (token[1] <= wanted.start()) {
                    before = token[1];
                } else {
                    after = token[0];
                    break;
                }
            }
            assertTrue(before <= found.start() && found.start() <= after, message);
        }
    }

    /**
     * Adds a node and the nodes below it.
     *
     * @param node node to add
     * @param parent position of the surrounding node, or {@code -1}
     * @param nodes receives the nodes
     */
    private static void collect(@NotNull final SyntaxNode node, final int parent, @NotNull final List<Node> nodes) {
        final int position = nodes.size();
        nodes.add(new Node(node.kind().name(), parent, node.range().start(), node.range().end()));
        for (final SyntaxNode child : node.children()) {
            collect(child, position, nodes);
        }
    }

    /**
     * One node.
     *
     * @param kind name of its kind
     * @param parent position of the surrounding node, or {@code -1} for the root
     * @param start offset of its first character
     * @param end offset after its last character
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Node(@NotNull String kind, int parent, int start, int end) {
    }
}
