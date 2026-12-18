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

package de.splatgames.aether.xini.syntax.internal;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Provides source-text-free node operations shared by syntax view packages.
 *
 * <p>Validation failures and descriptions expose only kind names and semantic ranges. Direct-child searches never
 * descend into recovery syntax, making every operation linear in the wrapped node's immediate child count. The type is
 * stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class NodeAccess {

    /**
     * Prevents instantiation of the stateless support type.
     */
    private NodeAccess() {
    }

    /**
     * Validates a view node without including its source excerpt in a failure.
     *
     * @param node node supplied to a view constructor
     * @param kinds accepted node kinds
     * @param label stable expected-kind description
     * @return the original node
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the node has another kind
     */
    @NotNull
    @Contract(pure = true)
    public static SyntaxNode requireKind(@NotNull final SyntaxNode node,
                                         @NotNull final KindSet kinds,
                                         @NotNull final String label) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(kinds, "kinds");
        Objects.requireNonNull(label, "label");
        if (!kinds.contains(node.kind())) {
            final TextRange range = node.range();
            throw new IllegalArgumentException("expected " + label + ", got " + node.kind().name()
                    + " at " + range.start() + ".." + range.end());
        }
        return node;
    }

    /**
     * Builds a bounded view description containing no source text.
     *
     * @param view public view type name
     * @param node wrapped node
     * @return the type, kind and semantic range
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String describe(@NotNull final String view, @NotNull final SyntaxNode node) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(node, "node");
        final TextRange range = node.range();
        return view + '[' + node.kind().name() + '@' + range.start() + ".." + range.end() + ']';
    }

    /**
     * Returns the first direct token child whose kind belongs to one set.
     *
     * @param node node to inspect
     * @param kinds accepted token kinds
     * @return first matching direct token, or {@code null}
     * @throws NullPointerException if {@code node} or {@code kinds} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static SyntaxToken firstToken(@NotNull final SyntaxNode node, @NotNull final KindSet kinds) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(kinds, "kinds");
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxElement element = node.element(index);
            if (element instanceof SyntaxToken token && kinds.contains(token.kind())) {
                return token;
            }
        }
        return null;
    }

    /**
     * Collects direct token children whose kinds belong to one set.
     *
     * @param node node to inspect
     * @param kinds accepted token kinds
     * @return a fresh unmodifiable token list in document order
     * @throws NullPointerException if {@code node} or {@code kinds} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static @Unmodifiable List<SyntaxToken> tokens(@NotNull final SyntaxNode node,
                                                          @NotNull final KindSet kinds) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(kinds, "kinds");
        final List<SyntaxToken> result = new ArrayList<>();
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxElement element = node.element(index);
            if (element instanceof SyntaxToken token && kinds.contains(token.kind())) {
                result.add(token);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Collects direct node children accepted by one view descriptor.
     *
     * @param <V> requested child-view type
     * @param node node to inspect
     * @param type descriptor that selects and wraps children
     * @return a fresh unmodifiable view list in document order
     * @throws NullPointerException if {@code node} or {@code type} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static <V extends AstView> @Unmodifiable List<V> children(@NotNull final SyntaxNode node,
                                                                     @NotNull final ViewType<V> type) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(type, "type");
        final List<V> result = new ArrayList<>();
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxElement element = node.element(index);
            if (element instanceof SyntaxNode child && type.accepts(child.kind())) {
                result.add(type.cast(child));
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns the last direct token child of a node.
     *
     * @param node node to inspect
     * @return the final direct token, or {@code null} when none exists
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static SyntaxToken lastToken(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        for (int index = node.elementCount() - 1; index >= 0; index--) {
            final SyntaxElement element = node.element(index);
            if (element instanceof SyntaxToken token) {
                return token;
            }
        }
        return null;
    }

    /**
     * Returns one direct child accepted by a view descriptor.
     *
     * @param <V> requested child-view type
     * @param node node to inspect
     * @param type descriptor that selects and wraps children
     * @param ordinal zero-based ordinal among matching direct children
     * @return the requested child view, or {@code null} when fewer matching children exist
     * @throws NullPointerException if {@code node} or {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code ordinal} is negative
     */
    @Nullable
    @Contract(pure = true)
    public static <V extends AstView> V child(@NotNull final SyntaxNode node,
                                              @NotNull final ViewType<V> type,
                                              final int ordinal) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(type, "type");
        if (ordinal < 0) {
            throw new IllegalArgumentException("ordinal must be non-negative: " + ordinal);
        }
        int found = 0;
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxElement element = node.element(index);
            if (element instanceof SyntaxNode child && type.accepts(child.kind())) {
                if (found == ordinal) {
                    return type.cast(child);
                }
                found++;
            }
        }
        return null;
    }
}
