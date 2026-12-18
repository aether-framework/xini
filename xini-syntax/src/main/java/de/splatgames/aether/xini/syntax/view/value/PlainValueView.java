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

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides total typed access to an INI plain value.
 *
 * <p>{@link #rawText()} retains a matching quote pair. {@link #unquotedText()} removes only one enclosing matching pair
 * of single or double quotes; it performs no escape processing or inner-quote validation. Whether a model reader uses
 * the raw or unquoted spelling is determined by {@code LexicalRules.stripQuotes()} for the file's profile.
 *
 * <h2>Continuation</h2>
 * A profile with continuation can place one or more {@code VALUE_CONTINUATION} children after the first-line token.
 * {@link #rawText()} joins their trimmed semantic text with LF, preserving intervening blank lines but not comment
 * lines. A continued value can have an empty first line, in which case {@link #valueToken()} is {@code null} and the
 * joined text starts with LF. Continuation exists only under a profile that retains quote characters.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=readContinuedValue :
 * final XiniParse parse = XiniLanguage.ini(XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER))
 *         .parse(SourceUnit.standalone(SourceText.of("setup.cfg", "[options]\npackages =\n    a\n    b\n")));
 * final EntryView entry = new FileView(parse.tree().root()).sections().get(0).entries().get(0);
 * final PlainValueView value = (PlainValueView) entry.value();
 * return entry.key() + "=" + value.rawText().replace("\n", "|") + " " + value.continuationLines().size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and cost</h2>
 * The view is immutable and thread-safe. Joined text and continuation lists are rebuilt on every call in time linear in
 * the direct value contents and returned text or list size.
 *
 * @param syntax wrapped {@code PLAIN_VALUE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PlainValueView(@NotNull SyntaxNode syntax) implements ValueView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<PlainValueView> TYPE = ViewType.of(
            XiniKind.PLAIN_VALUE.kind(), PlainValueView::new);

    /**
     * Validates that the wrapped node is a plain value.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} is not a {@code PLAIN_VALUE} node
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PlainValueView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.PLAIN_VALUE), "PLAIN_VALUE");
    }

    /**
     * Returns the underlying bare-value token from the first line.
     *
     * @return the token, or {@code null} when the first line is empty or a hand-built node has no direct token
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken valueToken() {
        return this.token(XiniKind.BARE_VALUE.kind());
    }

    /**
     * Reports whether at least one continuation line follows the first line.
     *
     * @return {@code true} when a direct {@code VALUE_CONTINUATION} child exists
     */
    @Contract(pure = true)
    public boolean isContinued() {
        return this.syntax.child(XiniKind.VALUE_CONTINUATION.kind()) != null;
    }

    /**
     * Returns the continuation-line nodes in source order.
     *
     * @return a new unmodifiable list, empty when the value is not continued
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxNode> continuationLines() {
        return this.syntax.children(XiniKind.VALUE_CONTINUATION.kind());
    }

    /**
     * Returns the value spelling as read by the active profile, with enclosing quotes retained.
     *
     * <p>Each continuation contributes an LF, one additional LF for each intervening blank line, and its trimmed
     * semantic text. Comment lines do not contribute text. A continuation with no semantic text still contributes its
     * LF, including a hand-built node or one that contains only a token-limit recovery token. A value without
     * continuation returns exactly the first-line token text.
     *
     * @return the joined value text, or the empty string when no token or continuation exists
     */
    @NotNull
    @Contract(pure = true)
    public String rawText() {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxToken token && token.kind().equals(XiniKind.BARE_VALUE.kind())) {
                result.append(token.text());
            } else if (element instanceof SyntaxNode node
                    && node.kind().equals(XiniKind.VALUE_CONTINUATION.kind())) {
                result.append('\n');
                result.append("\n".repeat(blankLinesBefore(node)));
                result.append(continuationText(node));
            }
        }
        return result.toString();
    }

    /**
     * Returns the number of blank lines represented by a continuation node's leading trivia.
     *
     * @param node continuation node whose first token carries intervening trivia
     * @return non-negative count of blank lines before the continuation
     */
    private static int blankLinesBefore(@NotNull final SyntaxNode node) {
        final SyntaxToken first = node.firstToken();
        if (first == null) {
            return 0;
        }
        int newlines = 0;
        int comments = 0;
        for (final SyntaxTrivia trivia : first.leadingTrivia()) {
            if (trivia.kind().equals(XiniKind.NEWLINE.kind())) {
                newlines++;
            } else if (trivia.kind().equals(XiniKind.HASH_COMMENT.kind())
                    || trivia.kind().equals(XiniKind.SEMI_COMMENT.kind())) {
                comments++;
            }
        }
        return Math.max(0, newlines - comments);
    }

    /**
     * Returns source text before a token-limit recovery token.
     *
     * <p>An {@code ERROR_TOKEN} owns the unlexed input suffix. Its preceding whitespace becomes interior trivia only
     * because the recovery token follows it, so the text ends at the last semantic token rather than at the error.
     *
     * @param node continuation node to read
     * @return trimmed semantic continuation text before the recovery token
     */
    @NotNull
    private static String continuationText(@NotNull final SyntaxNode node) {
        int semanticEnd = node.range().start();
        boolean hasError = false;
        for (final SyntaxToken token : node.descendantTokens()) {
            if (token.kind().equals(XiniKind.ERROR_TOKEN.kind())) {
                hasError = true;
                break;
            }
            if (!token.kind().equals(XiniKind.WHITESPACE.kind())) {
                semanticEnd = token.range().end();
            }
        }
        return hasError ? node.text().substring(0, semanticEnd - node.range().start()) : node.text();
    }

    /**
     * Reports whether the raw spelling has one matching enclosing quote pair.
     *
     * @return {@code true} for at least two units enclosed by matching single or double quotes
     */
    @Contract(pure = true)
    public boolean isQuoted() {
        final String text = this.rawText();
        if (text.length() < 2) {
            return false;
        }
        final char first = text.charAt(0);
        return (first == '\'' || first == '"') && text.charAt(text.length() - 1) == first;
    }

    /**
     * Returns the raw spelling with one matching enclosing quote pair removed.
     *
     * @return the inner text when quoted, otherwise {@link #rawText()}
     */
    @NotNull
    @Contract(pure = true)
    public String unquotedText() {
        final String text = this.rawText();
        return this.isQuoted() ? text.substring(1, text.length() - 1) : text;
    }

    /**
     * Returns the kind and semantic range without value text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("PlainValueView", this.syntax);
    }
}
