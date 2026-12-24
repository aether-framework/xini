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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Finds the places of a type parameter by the syntax of the item that declares it, which no use of it can leave.
 *
 * <p>The language keeps type parameters for a later version, so nothing resolves them. An editor still answers for one
 * that somebody has written.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class TypeParameters {

    /**
     * Tokens visited between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Kinds of nodes that can have type parameters.
     */
    private static final Set<SyntaxKind> ITEMS = Set.of(XiniKind.FN_ITEM.kind(), XiniKind.FN_DECL.kind(),
            XiniKind.STRUCT_DECL.kind(), XiniKind.ENUM_DECL.kind(), XiniKind.TYPE_ALIAS_DECL.kind(),
            XiniKind.IMPL_DECL.kind(), XiniKind.EXTERN_FN_DECL.kind());

    /**
     * Prevents construction of the static helper.
     */
    private TypeParameters() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the places of the type parameter at a caret.
     *
     * @param load the load of the requesting document
     * @param offset the caret in UTF-16 units
     * @return the declaration and then the uses, empty when no type parameter is at the caret
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<Span> at(@NotNull final NavigationLoad load, final int offset) {
        final ResourceId file = load.document();
        final XiniDocument document = PreprocessorSymbols.document(load);
        // without the bracket there is no list, and the syntax need not be taken apart
        if (document == null || document.text().indexOf('<') < 0) {
            return List.of();
        }
        for (final SyntaxToken token : tokens(load, file, document, offset)) {
            for (final SyntaxNode node : token.ancestors()) {
                if (ITEMS.contains(node.kind())) {
                    final List<Span> found = in(load, node, token);
                    if (!found.isEmpty()) {
                        return found;
                    }
                }
            }
        }
        return List.of();
    }

    /**
     * Finds the names that touch a caret.
     *
     * @param load the load
     * @param file the file
     * @param document its document
     * @param offset the caret
     * @return the name behind the caret and the one before it, those that are there
     */
    @NotNull
    @Unmodifiable
    static List<SyntaxToken> tokens(@NotNull final NavigationLoad load, @NotNull final ResourceId file,
                                    @NotNull final XiniDocument document, final int offset) {
        final List<SyntaxToken> found = new ArrayList<>();
        int count = 0;
        for (final SyntaxToken token : NameScan.syntax(load, file, document).root().descendantTokens()) {
            if (++count % POLL_INTERVAL == 0) {
                load.cancellation().checkCancelled();
            }
            final TextRange range = token.range();
            if (range.start() > offset) {
                break;
            }
            if (offset <= range.end() && token.kind().equals(XiniKind.IDENT.kind())
                    && ScriptSites.inScript(token.parent())) {
                found.addFirst(token);
            }
        }
        return List.copyOf(found);
    }

    /**
     * Finds the places of a name in an item whose list of type parameters holds it.
     *
     * @param load the load
     * @param item the item
     * @param name the name under the caret
     * @return the declaration and the uses, empty when the list does not hold the name or the caret means another thing
     */
    @NotNull
    private static List<Span> in(@NotNull final NavigationLoad load, @NotNull final SyntaxNode item,
                                 @NotNull final SyntaxToken name) {
        final List<Span> found = new ArrayList<>();
        SyntaxToken before = null;
        // -1 before the list, then how deep the brackets are, and 0 behind it
        int depth = -1;
        boolean asked = false;
        int count = 0;
        for (final SyntaxToken token : item.descendantTokens()) {
            if (++count % POLL_INTERVAL == 0) {
                load.cancellation().checkCancelled();
            }
            final SyntaxKind kind = token.kind();
            if (kind.equals(XiniKind.WHITESPACE.kind()) || kind.equals(XiniKind.NEWLINE.kind())
                    || NameScan.COMMENTS.contains(kind)) {
                continue;
            }
            final boolean same = kind.equals(XiniKind.IDENT.kind()) && token.text().equals(name.text());
            if (kind.equals(XiniKind.LT.kind()) && depth != 0) {
                depth = Math.max(depth, 0) + 1;
            } else if (depth < 0 && (kind.equals(XiniKind.L_PAREN.kind()) || kind.equals(XiniKind.L_BRACE.kind())
                    || kind.equals(XiniKind.EQUALS.kind()))) {
                return List.of();
            } else if (depth > 0 && (kind.equals(XiniKind.GT.kind()) || kind.equals(XiniKind.SHR.kind()))) {
                depth = Math.max(0, depth - token.text().length());
                if (depth == 0 && found.isEmpty()) {
                    return List.of();
                }
            } else if (same && before != null && (depth == 1 && (before.kind().equals(XiniKind.LT.kind())
                    || before.kind().equals(XiniKind.COMMA.kind())) || depth == 0 && isType(token))) {
                found.add(token.span());
                asked |= token.range().equals(name.range());
            }
            before = token;
        }
        return asked ? List.copyOf(found) : List.of();
    }

    /**
     * Reports whether a name stands where a type is written.
     *
     * @param token the name
     * @return whether it does
     */
    private static boolean isType(@NotNull final SyntaxToken token) {
        return token.parent().kind().equals(XiniKind.TYPE_REFERENCE.kind());
    }
}
