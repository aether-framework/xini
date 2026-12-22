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

package de.splatgames.aether.xini.model.secret;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * Recognises the tokens in front of the value of an entry.
 *
 * <p>Only these can be shown in a load that may contain a secret: a value, a comment and the arguments of a modifier
 * are free text, and so is everything the parser could not place.
 *
 * <h2>Thread safety</h2>
 * Stateless.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class EntryHead {

    /**
     * Known modifiers.
     */
    @NotNull
    private static final Set<SyntaxKind> MODIFIERS = Set.of(XiniKind.READ_ONLY.kind(), XiniKind.VOLATILE.kind(),
            XiniKind.SECRET.kind(), XiniKind.FINAL.kind(), XiniKind.OPEN.kind(), XiniKind.OVERRIDE.kind(),
            XiniKind.DEPRECATED.kind(), XiniKind.REQUIRED.kind(), XiniKind.LOCAL.kind());

    /**
     * Tokens of a key, of a type name and between them.
     */
    @NotNull
    private static final Set<SyntaxKind> TOKENS = Set.of(XiniKind.KEY_TEXT.kind(), XiniKind.DOT.kind(),
            XiniKind.IDENT.kind(), XiniKind.COLON.kind(), XiniKind.COLON_COLON.kind(), XiniKind.EQUALS.kind());

    /**
     * Tokens of {@link #TOKENS} that belong to a type name.
     */
    @NotNull
    private static final Set<SyntaxKind> TYPE_TOKENS = Set.of(XiniKind.IDENT.kind(), XiniKind.COLON_COLON.kind());

    /**
     * Nodes between a token of {@link #TOKENS} and the entry it belongs to.
     */
    @NotNull
    private static final Set<SyntaxKind> NODES = Set.of(XiniKind.KEY_PATH.kind(), XiniKind.TYPE_ANNOTATION.kind(),
            XiniKind.TYPE_REFERENCE.kind(), XiniKind.TYPE_QUALIFIER.kind());

    /**
     * Prevents instances.
     */
    private EntryHead() {
    }

    /**
     * Returns whether a token is a known modifier.
     *
     * @param token token of a file
     * @return whether it is one, without its arguments
     */
    static boolean isModifier(@NotNull final SyntaxToken token) {
        return MODIFIERS.contains(token.kind());
    }

    /**
     * Returns whether a token belongs to a type name.
     *
     * @param token token for which {@link #entry} has a result
     * @return whether it is a name or the {@code ::} behind a module
     */
    static boolean isTypeName(@NotNull final SyntaxToken token) {
        return TYPE_TOKENS.contains(token.kind());
    }

    /**
     * Returns the entry in whose key, type or separators a token stands.
     *
     * @param token token of a file
     * @return the entry, or {@code null} when the token stands anywhere else
     */
    @Nullable
    static SyntaxNode entry(@NotNull final SyntaxToken token) {
        if (!TOKENS.contains(token.kind())) {
            return null;
        }
        for (final SyntaxNode node : token.ancestors()) {
            if (!NODES.contains(node.kind())) {
                return node.kind().equals(XiniKind.ENTRY.kind()) ? node : null;
            }
        }
        return null;
    }
}
