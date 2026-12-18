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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Finds active script blocks with an iterative source-order tree walk.
 *
 * <p>The parser places file-level, section-level, and conditional-branch blocks at different depths. Walking syntax
 * containers rather than assuming one depth keeps all those placements visible and lets the active-item index select
 * exactly one conditional branch.
 *
 * <h2>Thread safety</h2>
 * The helper is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ScriptBlockWalk {
    /**
     * Prevents construction of the static helper.
     */
    private ScriptBlockWalk() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns active script-block nodes in source order.
     *
     * @param root file root
     * @param active active-item index
     * @param cancellation cooperative cancellation token
     * @return immutable active block list
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static List<SyntaxNode> activeBlocks(@NotNull final SyntaxNode root, @NotNull final ActiveItems active,
                                         @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<SyntaxNode> blocks = new ArrayList<>();
        final ArrayDeque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(root));
        int visited = 0;
        while (!stack.isEmpty()) {
            if ((visited++ & 0xff) == 0) {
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
            if (XiniKind.of(child.kind()) == XiniKind.SCRIPT_BLOCK) {
                if (active.isActive(child.range().start())) {
                    blocks.add(child);
                }
            } else {
                stack.push(new Frame(child));
            }
        }
        return List.copyOf(blocks);
    }

    /**
     * Stores one iterative traversal position.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {
        /**
         * Current syntax node.
         */
        @NotNull private final SyntaxNode node;
        /**
         * Next child index.
         */
        private int next;

        /**
         * Starts a node frame.
         *
         * @param node current node
         */
        private Frame(@NotNull final SyntaxNode node) {
            this.node = node;
        }
    }
}
