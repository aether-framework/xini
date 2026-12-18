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

package de.splatgames.aether.xini.syntax.view.internal;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Centralizes source-text-free validation and descriptions for syntax views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ViewSupport {

    /**
     * Direct token kinds accepted as directive arguments.
     */
    @NotNull
    public static final KindSet DIRECTIVE_ARGUMENTS = XiniKind.KINDS.setOf(
            XiniKind.DIRECTIVE_ARGUMENT, XiniKind.STRING, XiniKind.RAW_STRING);

    /**
     * Prevents instantiation of the stateless support type.
     */
    private ViewSupport() {
    }

    /**
     * Validates a view node without including its source excerpt in a failure.
     *
     * @param node node supplied to a view constructor
     * @param kinds accepted node kinds
     * @param expected stable expected-kind description
     * @return the original node
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the node has another kind
     */
    @NotNull
    public static SyntaxNode requireKind(@NotNull final SyntaxNode node,
                                  @NotNull final KindSet kinds,
                                  @NotNull final String expected) {
        return NodeAccess.requireKind(node, kinds, expected);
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
    public static String describe(@NotNull final String view, @NotNull final SyntaxNode node) {
        return NodeAccess.describe(view, node);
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
        return NodeAccess.firstToken(node, kinds);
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
    public static @Unmodifiable List<SyntaxToken> tokens(@NotNull final SyntaxNode node, @NotNull final KindSet kinds) {
        return NodeAccess.tokens(node, kinds);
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
        return NodeAccess.children(node, type);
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
        return NodeAccess.lastToken(node);
    }

    /**
     * Validates a direct path sequence without descending into recovery nodes.
     *
     * @param node key-path or section-path node
     * @param segments accepted segment token kinds
     * @return {@code true} for exactly {@code segment (DOT segment)*}
     * @throws NullPointerException if {@code node} or {@code segments} is {@code null}
     */
    @Contract(pure = true)
    public static boolean pathWellFormed(@NotNull final SyntaxNode node, @NotNull final KindSet segments) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(segments, "segments");
        boolean expectSegment = true;
        boolean sawSegment = false;
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxElement element = node.element(index);
            if (!(element instanceof SyntaxToken token)) {
                return false;
            }
            if (segments.contains(token.kind())) {
                if (!expectSegment) {
                    return false;
                }
                final XiniKind kind = XiniKind.of(token.kind());
                if ((kind == XiniKind.STRING || kind == XiniKind.RAW_STRING) && token.text().length() == 2) {
                    return false;
                }
                expectSegment = false;
                sawSegment = true;
            } else if (token.kind().equals(XiniKind.DOT.kind())) {
                if (expectSegment) {
                    return false;
                }
                expectSegment = true;
            } else {
                return false;
            }
        }
        return sawSegment && !expectSegment;
    }
}
