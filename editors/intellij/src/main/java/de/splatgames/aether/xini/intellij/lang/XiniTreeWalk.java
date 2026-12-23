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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Visits the nodes and tokens of a tree in the order of the text.
 *
 * <p>The walk keeps its own stack, so the depth of a tree never reaches the limit of the thread's stack. It reads the
 * nodes below the positioned ones and creates no object for a token.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniTreeWalk {

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniTreeWalk() {
    }

    /**
     * Visits a node and everything below it.
     *
     * @param root node to begin with
     * @param visitor receiver of the nodes and tokens
     * @throws NullPointerException if an argument is {@code null}
     */
    static void walk(@NotNull final GreenNode root, @NotNull final Visitor visitor) {
        final Deque<Level> levels = new ArrayDeque<>();
        visitor.enter(root.kind());
        levels.push(new Level(root));
        while (!levels.isEmpty()) {
            final Level level = levels.peek();
            if (level.next == level.node.childCount()) {
                visitor.leave();
                levels.pop();
                continue;
            }
            switch (level.node.child(level.next++)) {
                case GreenToken token -> visitor.token(token);
                case GreenNode node -> {
                    visitor.enter(node.kind());
                    levels.push(new Level(node));
                }
            }
        }
    }

    /**
     * Receives the nodes and tokens of a tree.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    interface Visitor {

        /**
         * Begins a node.
         *
         * @param kind kind of the node
         */
        void enter(@NotNull SyntaxKind kind);

        /**
         * Visits a token with the blanks and comments attached to it.
         *
         * @param token token inside the node begun last
         */
        void token(@NotNull GreenToken token);

        /**
         * Ends the node begun last.
         */
        void leave();
    }

    /**
     * A node whose children are being visited.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Level {

        /**
         * Node being visited.
         */
        @NotNull
        private final GreenNode node;

        /**
         * Position of the next child.
         */
        private int next;

        /**
         * Begins with the first child of a node.
         *
         * @param node node to visit
         */
        private Level(@NotNull final GreenNode node) {
            this.node = node;
        }
    }
}
