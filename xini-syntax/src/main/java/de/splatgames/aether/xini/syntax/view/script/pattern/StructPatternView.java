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

package de.splatgames.aether.xini.syntax.view.script.pattern;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Provides typed, recovery-tolerant access to one struct pattern node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text.
 *
 * @param syntax wrapped {@code STRUCT_PATTERN} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StructPatternView(@NotNull SyntaxNode syntax) implements PatternView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<StructPatternView> TYPE =
            ViewType.of(XiniKind.STRUCT_PATTERN.kind(), StructPatternView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StructPatternView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.STRUCT_PATTERN),
                "STRUCT_PATTERN");
    }

    /**
     * Returns the constructor name.
     *
     * @return name pattern, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public NamePatternView name() {
        return NodeAccess.child(this.syntax, NamePatternView.TYPE, 0);
    }

    /**
     * Returns field patterns in document order.
     *
     * @return a fresh unmodifiable field list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<FieldPatternView> fields() {
        return NodeAccess.children(this.syntax, FieldPatternView.TYPE);
    }

    /**
     * Reports whether a rest marker is present.
     *
     * @return {@code true} when the pattern contains {@code ..}
     */
    @Contract(pure = true)
    public boolean hasRest() {
        final SyntaxToken rest = NodeAccess.firstToken(this.syntax, XiniKind.KINDS.setOf(XiniKind.DOT_DOT));
        return rest != null;
    }

    /**
     * Returns the kind and semantic range without source text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return NodeAccess.describe("StructPatternView", this.syntax);
    }
}
