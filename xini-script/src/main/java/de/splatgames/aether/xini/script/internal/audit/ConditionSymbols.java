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

package de.splatgames.aether.xini.script.internal.audit;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.condition.ConditionExpressionView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalDirectiveView;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Collects the names of the symbols that the conditions of one file read.
 *
 * <p>Every branch counts, the ones that are not taken included: the audit answers what a file can depend on, and a
 * symbol that is undefined today decides which branch is taken tomorrow. The walk is iterative because conditional
 * groups nest without a bound, and it only looks for symbols below a condition, so that a symbol reference in a value
 * is not mistaken for one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionSymbols {

    /**
     * Number of visited nodes between two looks at the cancellation token.
     */
    private static final int POLL_INTERVAL = 256;

    /**
     * Prevents construction of the helper.
     */
    private ConditionSymbols() {
        throw new AssertionError("no instances");
    }

    /**
     * Collects the symbol names of every condition below a node, and the names that {@code #ifdef} and
     * {@code #ifndef} test.
     *
     * @param root the root of the file's tree
     * @param cancellation cooperative cancellation token
     * @return the names, sorted
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static Set<String> collect(@NotNull final SyntaxNode root, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        final Set<String> names = new TreeSet<>();
        final ArrayDeque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(root, false));
        int visited = 0;
        while (!stack.isEmpty()) {
            if (visited++ % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final Frame frame = stack.peek();
            if (frame.next == frame.node.elementCount()) {
                stack.pop();
                continue;
            }
            final SyntaxElement element = frame.node.element(frame.next++);
            if (!(element instanceof final SyntaxNode child)) {
                continue;
            }
            final XiniKind kind = XiniKind.of(child.kind());
            if (kind == XiniKind.IF_DIRECTIVE || kind == XiniKind.ELIF_DIRECTIVE) {
                final SyntaxToken symbol = new ConditionalDirectiveView(child).symbol();
                if (symbol != null && XiniSymbols.isValidName(symbol.text())) {
                    names.add(symbol.text());
                }
            }
            final boolean condition = frame.condition || kind == XiniKind.CONDITION;
            if (condition && kind == XiniKind.SYMBOL_REF) {
                final String name = new ConditionExpressionView(child).symbolName();
                if (name != null) {
                    names.add(name);
                }
                continue;
            }
            stack.push(new Frame(child, condition));
        }
        return names;
    }

    /**
     * Stores one position of the walk.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {
        /**
         * The node whose children are visited.
         */
        @NotNull private final SyntaxNode node;
        /**
         * Whether the node lies below a condition.
         */
        private final boolean condition;
        /**
         * Index of the next child.
         */
        private int next;

        /**
         * Starts a frame.
         *
         * @param node the node
         * @param condition whether the node lies below a condition
         */
        private Frame(@NotNull final SyntaxNode node, final boolean condition) {
            this.node = node;
            this.condition = condition;
        }
    }
}
