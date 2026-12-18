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

package de.splatgames.aether.xini.syntax.view.value;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides total typed access to one map entry.
 *
 * <p>A parser-accepted key is a bare name, string or raw string. A bare run without an equals token, or one that
 * fails the bare-name rule, remains in the tree for recovery but is not exposed as a key. Instances are immutable
 * and thread-safe.
 *
 * @param syntax wrapped {@code MAP_ENTRY} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record MapEntryView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<MapEntryView> TYPE = ViewType.of(XiniKind.MAP_ENTRY.kind(), MapEntryView::new);

    /**
     * Validates the wrapped map-entry node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MapEntryView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.MAP_ENTRY), "MAP_ENTRY");
    }

    /**
     * Returns the accepted key token.
     *
     * @return bare or quoted key, or {@code null} for recovered key syntax
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken keyToken() {
        return this.token(XiniKind.KINDS.setOf(XiniKind.KEY_TEXT, XiniKind.STRING, XiniKind.RAW_STRING));
    }

    /**
     * Reports whether the accepted key uses either quote form.
     *
     * @return {@code true} for a string or raw-string key
     */
    @Contract(pure = true)
    public boolean isQuotedKey() {
        final SyntaxToken token = this.keyToken();
        return token != null && (token.kind().equals(XiniKind.STRING.kind())
                || token.kind().equals(XiniKind.RAW_STRING.kind()));
    }

    /**
     * Reports whether the map entry contains an equals token.
     *
     * @return {@code true} when the delimiter is present
     */
    @Contract(pure = true)
    public boolean hasDelimiter() {
        return this.token(XiniKind.EQUALS.kind()) != null;
    }

    /**
     * Returns the parsed value child.
     *
     * @return value view, or {@code null} for missing or recovered value syntax
     */
    @Nullable
    @Contract(pure = true)
    public ValueView value() {
        return this.child(ValueView.TYPE);
    }

    /**
     * Returns kind and range without key or value text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("MapEntryView", this.syntax);
    }
}
