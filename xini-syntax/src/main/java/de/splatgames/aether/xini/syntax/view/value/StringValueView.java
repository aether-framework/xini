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
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides total typed access to one quoted string value.
 *
 * <p>The raw spelling includes delimiters and is not decoded. A token the lexer reported as unclosed has no closing
 * delimiter. Instances are immutable and thread-safe.
 *
 * @param syntax wrapped {@code STRING_VALUE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StringValueView(@NotNull SyntaxNode syntax) implements ValueView {

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<StringValueView> TYPE = ViewType.of(
            XiniKind.STRING_VALUE.kind(), StringValueView::new);

    /**
     * Distinguishes the four quoted token forms without decoding them.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Form {
        /**
         * A double-quoted one-line string.
         */
        STRING,
        /**
         * A single-quoted one-line raw string.
         */
        RAW_STRING,
        /**
         * A triple-double-quoted text block.
         */
        TEXT_BLOCK,
        /**
         * A triple-single-quoted raw text block.
         */
        RAW_TEXT_BLOCK
    }

    /**
     * Validates the wrapped string-value node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StringValueView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.STRING_VALUE), "STRING_VALUE");
    }

    /**
     * Returns the underlying string token.
     *
     * @return one of the four string tokens, or {@code null} only for a hand-built recovered node
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken token() {
        return this.token(XiniKindSets.STRINGS);
    }

    /**
     * Returns the syntactic string form selected by the token kind.
     *
     * @return string form, or {@code null} when no token exists
     */
    @Nullable
    @Contract(pure = true)
    public Form form() {
        final SyntaxToken token = this.token();
        if (token == null) {
            return null;
        }
        return switch (XiniKind.of(token.kind())) {
            case STRING -> Form.STRING;
            case RAW_STRING -> Form.RAW_STRING;
            case TEXT_BLOCK -> Form.TEXT_BLOCK;
            case RAW_TEXT_BLOCK -> Form.RAW_TEXT_BLOCK;
            default -> null;
        };
    }

    /**
     * Returns the exact token spelling with delimiters retained.
     *
     * @return raw token text, or the empty string when no token exists
     */
    @NotNull
    @Contract(pure = true)
    public String rawText() {
        final SyntaxToken token = this.token();
        return token == null ? "" : token.text();
    }

    /**
     * Returns kind and range without value text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("StringValueView", this.syntax);
    }
}
