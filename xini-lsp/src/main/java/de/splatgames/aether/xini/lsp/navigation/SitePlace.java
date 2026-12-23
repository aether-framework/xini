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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * The part of a file whose sites are asked for: all of it, or what touches one caret.
 *
 * <p>A caret touches a range also at its start and at its end. The readers of the sites skip what the place does not
 * cover, so an answer for one caret needs no checked body of the rest of the file.
 *
 * <h2>Thread safety</h2>
 * Immutable.
 *
 * @param offset the caret, or a negative number for the whole file
 * @author Erik Pförtner
 * @since 0.2.0
 */
record SitePlace(int offset) {

    /**
     * The whole file.
     */
    @NotNull
    static final SitePlace EVERYWHERE = new SitePlace(-1);

    /**
     * Reports whether the place is the whole file.
     *
     * @return whether no caret narrows the place
     */
    boolean isEverywhere() {
        return this.offset < 0;
    }

    /**
     * Reports whether a range of the file belongs to the place.
     *
     * @param start start of the range
     * @param end end of the range
     * @return whether the caret touches the range
     */
    boolean covers(final int start, final int end) {
        return this.isEverywhere() || start <= this.offset && this.offset <= end;
    }

    /**
     * Reports whether a span of the file belongs to the place.
     *
     * @param span span in the file
     * @return whether the caret touches the span
     * @throws NullPointerException if {@code span} is {@code null}
     */
    boolean covers(@NotNull final Span span) {
        Objects.requireNonNull(span, "span");
        return this.covers(span.start(), span.end());
    }

    /**
     * Finds the nodes below a node that belong to the place.
     *
     * @param root the node to start at
     * @return the nodes without {@code root}, an outer one before the inner ones; for the whole file in source order
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    Iterable<SyntaxNode> nodes(@NotNull final SyntaxNode root) {
        Objects.requireNonNull(root, "root");
        if (this.isEverywhere()) {
            return root.descendants();
        }
        final List<SyntaxNode> found = new ArrayList<>();
        final Deque<SyntaxNode> open = new ArrayDeque<>();
        open.push(root);
        while (!open.isEmpty()) {
            for (final SyntaxNode child : open.pop().children()) {
                if (this.covers(child.range().start(), child.range().end())) {
                    found.add(child);
                    open.add(child);
                }
            }
        }
        return found;
    }
}
