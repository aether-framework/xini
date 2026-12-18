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

package de.splatgames.aether.xini.format.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.unit.UnitEntryView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Measures every multi-line unit list once before its entry documents are built.
 *
 * <p>The post-order formatter visits unit entries before their parent list, so an entry cannot ask its parent for
 * layout facts without repeatedly scanning that list. This immutable table records each entry's padding during one
 * iterative tree walk. Widths count Unicode code points in name token text, never trivia or UTF-16 units. Recovered
 * entries without a name contribute zero. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class UnitLayout {

    /**
     * Measured padding by value-equal unit-entry cursor.
     */
    @NotNull
    private final Map<SyntaxNode, Integer> padding;

    /**
     * Creates one immutable completed layout table.
     *
     * @param padding measured entry padding
     * @throws NullPointerException if {@code padding} is {@code null}
     */
    private UnitLayout(@NotNull final Map<SyntaxNode, Integer> padding) {
        this.padding = Map.copyOf(Objects.requireNonNull(padding, "padding"));
    }

    /**
     * Measures every multi-line unit list in one iterative tree walk.
     *
     * @param root root of the tree whose unit entries are measured
     * @param source exact source text already materialized for the formatting request
     * @param cancellation token checked during node, child and source scans
     * @return immutable padding lookup for unit-entry nodes
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public static UnitLayout measure(@NotNull final SyntaxNode root, @NotNull final String source,
                                     @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(cancellation, "cancellation");
        final Map<SyntaxNode, Integer> padding = new HashMap<>();
        final Deque<SyntaxNode> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            cancellation.checkCancelled();
            final SyntaxNode node = pending.pop();
            if (XiniKind.of(node.kind()) == XiniKind.UNIT_LIST && hasLineTerminator(node, source, cancellation)) {
                measureList(node, padding, cancellation);
            }
            final List<SyntaxNode> children = node.children();
            for (int index = children.size() - 1; index >= 0; index--) {
                cancellation.checkCancelled();
                pending.push(children.get(index));
            }
        }
        return new UnitLayout(padding);
    }

    /**
     * Returns spaces required after one entry name to reach its list's alignment column.
     *
     * @param entry unit-entry node
     * @return a non-negative padding count, or zero outside a measured multi-line list
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int padding(@NotNull final SyntaxNode entry) {
        Objects.requireNonNull(entry, "entry");
        return this.padding.getOrDefault(entry, 0);
    }

    /**
     * Measures all direct unit-entry padding values for one known multi-line list.
     *
     * @param list multi-line unit-list node
     * @param padding destination for entry padding
     * @param cancellation token checked during direct-child scans
     */
    private static void measureList(@NotNull final SyntaxNode list, @NotNull final Map<SyntaxNode, Integer> padding,
                                    @NotNull final Cancellation cancellation) {
        int widest = 0;
        final List<SyntaxNode> children = list.children();
        for (final SyntaxNode child : children) {
            cancellation.checkCancelled();
            if (XiniKind.of(child.kind()) == XiniKind.UNIT_ENTRY) {
                widest = Math.max(widest, nameWidth(child));
            }
        }
        for (final SyntaxNode child : children) {
            cancellation.checkCancelled();
            if (XiniKind.of(child.kind()) == XiniKind.UNIT_ENTRY) {
                padding.put(child, Math.max(0, widest - nameWidth(child)));
            }
        }
    }

    /**
     * Reports whether a node's source range contains a physical line terminator.
     *
     * @param node source-ranged syntax node
     * @param source exact formatting-request source text
     * @param cancellation token checked during the source scan
     * @return {@code true} when the range contains CR or LF
     */
    private static boolean hasLineTerminator(@NotNull final SyntaxNode node, @NotNull final String source,
                                             @NotNull final Cancellation cancellation) {
        for (int index = node.range().start(); index < node.range().end(); index++) {
            cancellation.checkCancelled();
            final char character = source.charAt(index);
            if (character == '\r' || character == '\n') {
                return true;
            }
        }
        return false;
    }

    /**
     * Measures the direct name token of one entry.
     *
     * @param entry unit-entry node
     * @return code-point width, or zero when no name is present
     */
    @Contract(pure = true)
    private static int nameWidth(@NotNull final SyntaxNode entry) {
        final String name = new UnitEntryView(entry).name();
        return name == null ? 0 : name.codePointCount(0, name.length());
    }
}
