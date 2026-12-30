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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Renders caller-supplied comment text in the local style of one configuration item.
 *
 * <p>A directly attached block beginning with {@code #} selects hash comments; every other shape selects semicolon
 * comments. The item's indentation is supplied explicitly so rendering does not retain or expose value text. Returned
 * lines contain no terminators. The type has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CommentBlock {

    /**
     * Prevents construction of the stateless namespace.
     */
    private CommentBlock() {
        throw new AssertionError("no instances");
    }

    /**
     * Renders comment-only lines for an entry or section header.
     *
     * @param texts caller-supplied comment contents without comment prefixes
     * @param indentation exact horizontal indentation to place before every prefix
     * @param item entry or section header whose attached block selects the prefix
     * @return copied unmodifiable rendered lines in input order
     * @throws NullPointerException if an argument or text element is {@code null}
     * @throws IllegalArgumentException if an element contains CR or LF, or {@code item} has an unsupported kind
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<String> render(@NotNull final List<String> texts,
                                                    @NotNull final String indentation,
                                                    @NotNull final SyntaxNode item) {
        Objects.requireNonNull(texts, "texts");
        Objects.requireNonNull(indentation, "indentation");
        Objects.requireNonNull(item, "item");
        final ItemExtent extent = ItemExtent.of(item);
        final char prefix = prefix(item, extent);
        final List<String> result = new ArrayList<>(texts.size());
        for (int index = 0; index < texts.size(); index++) {
            final String text = Objects.requireNonNull(texts.get(index), "texts contains null at index " + index);
            if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
                throw new IllegalArgumentException("comment text at index " + index + " contains a line terminator");
            }
            result.add(indentation + prefix + (text.isEmpty() ? "" : " " + text));
        }
        return List.copyOf(result);
    }

    /**
     * Selects the introducer of the first directly attached comment that is no documentation.
     *
     * @param item target item
     * @param extent split source extent
     * @return {@code '#'} when the first attached comment uses it, otherwise {@code ';'}
     */
    private static char prefix(@NotNull final SyntaxNode item, @NotNull final ItemExtent extent) {
        if (!extent.hasAttachedComments()) {
            return ';';
        }
        final SyntaxToken first = item.firstToken();
        if (first == null) {
            return ';';
        }
        for (final SyntaxTrivia piece : first.leadingTrivia()) {
            if (piece.range().start() < extent.attachedStart() || piece.range().start() >= extent.lineStart()) {
                continue;
            }
            if (XiniKindSets.COMMENTS.registry().equals(piece.kind().registry())
                    && XiniKindSets.COMMENTS.contains(piece.kind())
                    && !piece.kind().equals(XiniKind.DOC_LINE.kind())) {
                return piece.text().startsWith("#") ? '#' : ';';
            }
        }
        return ';';
    }
}
