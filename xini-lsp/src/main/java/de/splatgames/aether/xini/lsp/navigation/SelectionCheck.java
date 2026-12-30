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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Compares a text whose selected lines were formatted with the text before.
 *
 * <p>The formatter checks only its output for the whole file. A text that is put together from lines of both could lose
 * or double something, so it is compared again. Everything counts but blanks, line ends and what the formatter
 * rewrites: the order of modifiers, the quotes of an include, the version {@code 1.0} in the {@code #xini} line and the
 * comma behind the last unit. {@code OutputCheck} of the formatter knows the same rewrites.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SelectionCheck {

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private SelectionCheck() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether two texts differ in their layout alone.
     *
     * @param before the text before
     * @param after the text with formatted lines
     * @param cancellation token that ends the work
     * @return whether they have the same tokens and the same comments
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static boolean sameContent(@NotNull final XiniParse before, @NotNull final XiniParse after,
                               @NotNull final Cancellation cancellation) {
        return content(before, cancellation).equals(content(after, cancellation));
    }

    /**
     * Collects what counts in a text.
     *
     * @param parse the parsed text
     * @param cancellation token that ends the walk
     * @return the tokens and the comments, each in their order
     */
    @NotNull
    private static List<List<String>> content(@NotNull final XiniParse parse,
                                              @NotNull final Cancellation cancellation) {
        final List<String> tokens = new ArrayList<>();
        final List<String> comments = new ArrayList<>();
        final Deque<SyntaxElement> pending = new ArrayDeque<>();
        pending.push(parse.tree().root());
        boolean lastComma = false;
        while (!pending.isEmpty()) {
            cancellation.checkCancelled();
            final SyntaxElement element = pending.pop();
            if (element instanceof final SyntaxNode node) {
                final List<SyntaxNode> children = node.children();
                if (XiniKind.of(node.kind()) == XiniKind.MODIFIER_LIST && children.size() == node.elementCount()) {
                    children.stream().sorted(Comparator.comparing(SelectionCheck::words).reversed())
                            .forEach(pending::push);
                } else {
                    node.elements().reversed().forEach(pending::push);
                }
            } else if (element instanceof final SyntaxToken token) {
                addComments(token.leadingTrivia(), comments, cancellation);
                addComments(token.trailingTrivia(), comments, cancellation);
                final XiniKind kind = XiniKind.of(token.kind());
                final SyntaxNode parent = token.parent();
                final XiniKind owner = parent == null ? null : XiniKind.of(parent.kind());
                if (lastComma && kind == XiniKind.R_BRACE) {
                    tokens.removeLast();
                }
                lastComma = kind == XiniKind.COMMA && owner == XiniKind.UNIT_LIST;
                tokens.add(owner == null ? token.text() : text(token.text(), kind, owner));
            }
        }
        return List.of(tokens, comments);
    }

    /**
     * Returns the words of a modifier.
     *
     * @param modifier the modifier
     * @return its tokens with a blank between them
     */
    @NotNull
    private static String words(@NotNull final SyntaxNode modifier) {
        return modifier.tokens().stream().map(SyntaxToken::text).collect(Collectors.joining(" "));
    }

    /**
     * Returns the text of a token without what the formatter rewrites in it.
     *
     * @param text the text of the token
     * @param kind its kind
     * @param owner kind of the node that holds it
     * @return the text that counts
     */
    @NotNull
    private static String text(@NotNull final String text, @NotNull final XiniKind kind,
                               @NotNull final XiniKind owner) {
        if (owner == XiniKind.XINI_DIRECTIVE && kind == XiniKind.DIRECTIVE_ARGUMENT && text.endsWith(".0")) {
            return text.substring(0, text.length() - 2);
        }
        if (owner == XiniKind.INCLUDE_DIRECTIVE && text.length() > 1
                && (kind == XiniKind.STRING || kind == XiniKind.RAW_STRING)) {
            return text.substring(1, text.length() - 1);
        }
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * Collects comments.
     *
     * @param trivia what stands beside a token
     * @param comments list to add to
     * @param cancellation token that ends the walk
     */
    private static void addComments(@NotNull final List<SyntaxTrivia> trivia, @NotNull final List<String> comments,
                                    @NotNull final Cancellation cancellation) {
        for (final SyntaxTrivia piece : trivia) {
            cancellation.checkCancelled();
            if (XiniKindSets.COMMENTS.contains(piece.kind())) {
                comments.add(String.join("\n", piece.text().lines().map(String::strip).toList()));
            }
        }
    }
}
