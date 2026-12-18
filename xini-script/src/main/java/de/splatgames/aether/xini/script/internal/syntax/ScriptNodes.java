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

package de.splatgames.aether.xini.script.internal.syntax;

import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.view.script.declaration.ScriptItemView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Finds nodes of a script tree by their position.
 *
 * <p>Each level of the tree is searched by halves. {@link SyntaxNode#coveringNode(TextRange)} looks at the children in
 * turn, so finding every item of a block with it takes time that grows with the square of their number.
 *
 * <h2>Thread safety</h2>
 * The class has no state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptNodes {

    /**
     * Prevents construction of the static helper.
     */
    private ScriptNodes() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the item with an extent.
     *
     * @param root root of the tree
     * @param range position of a whole item, which no other item has
     * @return the item, or {@code null} if none has this extent
     */
    @Nullable
    public static ScriptItemView itemAt(@NotNull final SyntaxNode root, @NotNull final TextRange range) {
        SyntaxNode node = root;
        while (node != null) {
            final ScriptItemView item = node.range().equals(range) ? ScriptItemView.TYPE.cast(node) : null;
            if (item != null) {
                return item;
            }
            node = childAt(node, range.start());
        }
        return null;
    }

    /**
     * Finds the child that contains an offset.
     *
     * @param node the parent
     * @param offset the offset
     * @return the child node, or {@code null} if a token or nothing stands there
     */
    @Nullable
    public static SyntaxNode childAt(@NotNull final SyntaxNode node, final int offset) {
        int low = 0;
        int high = node.elementCount() - 1;
        while (low <= high) {
            final int middle = (low + high) >>> 1;
            final TextRange range = node.element(middle).range();
            if (range.end() <= offset) {
                low = middle + 1;
            } else if (range.start() > offset) {
                high = middle - 1;
            } else {
                return node.element(middle) instanceof final SyntaxNode child ? child : null;
            }
        }
        return null;
    }
}
