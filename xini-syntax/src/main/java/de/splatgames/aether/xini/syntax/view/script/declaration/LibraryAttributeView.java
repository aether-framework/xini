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

package de.splatgames.aether.xini.syntax.view.script.declaration;

import de.splatgames.aether.nodes.lex.literal.EscapeSyntax;
import de.splatgames.aether.nodes.lex.literal.Escapes;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Provides typed access to one library attribute, for example {@code #[intrinsic]} or
 * {@code #[stable(version = "1.1")]}.
 *
 * <p>Which attributes exist and where they may stand are semantic concerns. This immutable, thread-safe view exposes
 * direct syntax and is total over parser recovery.
 *
 * @param syntax wrapped {@code LIBRARY_ATTRIBUTE} node
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public record LibraryAttributeView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<LibraryAttributeView> TYPE =
            ViewType.of(XiniKind.LIBRARY_ATTRIBUTE.kind(), LibraryAttributeView::new);

    /**
     * Escapes of a one-line string. The model decodes its configuration strings with the same table, kept in
     * {@code QuotedText.ESCAPES}; the two copies are changed together because this module cannot read the model.
     */
    @NotNull
    private static final EscapeSyntax ESCAPES = EscapeSyntax.none()
            .withSimple('b', '\b')
            .withSimple('t', '\t')
            .withSimple('n', '\n')
            .withSimple('f', '\f')
            .withSimple('r', '\r')
            .withSimple('s', ' ')
            .withSimple('0', '\0')
            .withSimple('"', '"')
            .withSimple('\'', '\'')
            .withSimple('\\', '\\')
            .withUnicode4()
            .withUnicodeBraced();

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LibraryAttributeView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.LIBRARY_ATTRIBUTE), "LIBRARY_ATTRIBUTE");
    }

    /**
     * Returns the attribute name token.
     *
     * @return name token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        SyntaxToken before = null;
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (!(element instanceof final SyntaxToken token) || token.kind().isTrivia()) {
                continue;
            }
            if (before != null && before.kind().equals(XiniKind.L_BRACKET.kind())) {
                return token.kind().equals(XiniKind.IDENT.kind()) ? token : null;
            }
            before = token;
        }
        return null;
    }

    /**
     * Returns the decoded text of one named argument.
     *
     * <p>The first argument with the name wins.
     *
     * @param name argument name
     * @return decoded text, or {@code null} when the argument is absent or its string is malformed
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String argument(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        boolean named = false;
        boolean assigned = false;
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof final SyntaxToken token && token.kind().isTrivia()) {
                continue;
            }
            if (!(element instanceof final SyntaxToken token)) {
                named = false;
                assigned = false;
            } else if (token.kind().equals(XiniKind.EQUALS.kind())) {
                assigned = named;
            } else if (assigned && token.kind().equals(XiniKind.STRING.kind())) {
                return decoded(token.text());
            } else {
                named = token.kind().equals(XiniKind.IDENT.kind()) && name.contentEquals(token.text())
                        && !token.equals(this.nameToken());
                assigned = false;
            }
        }
        return null;
    }

    /**
     * Decodes one complete plain string token.
     *
     * @param spelling token text including its quotation marks
     * @return decoded text, or {@code null} for an unclosed string or a malformed escape
     */
    @Nullable
    private static String decoded(@NotNull final String spelling) {
        if (spelling.length() < 2 || spelling.charAt(spelling.length() - 1) != '"') {
            return null;
        }
        if (nulBeforeDigit(spelling)) {
            return null;
        }
        final boolean[] malformed = {false};
        final String text = Escapes.decode(spelling, 1, spelling.length() - 1, ESCAPES,
                (start, end, problem) -> malformed[0] = true);
        return malformed[0] ? null : text;
    }

    /**
     * Finds a null escape that an ASCII digit follows, which the model rejects in its strings as well.
     *
     * <p>This repeats {@code QuotedText.indexOfNulBeforeDigit} of the model, which this module cannot read.
     *
     * @param spelling token text including its quotation marks
     * @return whether such an escape occurs
     */
    private static boolean nulBeforeDigit(@NotNull final String spelling) {
        int index = 1;
        final int end = spelling.length() - 1;
        while (index < end) {
            if (spelling.charAt(index) != '\\') {
                index++;
                continue;
            }
            if (index + 2 < end && spelling.charAt(index + 1) == '0'
                    && spelling.charAt(index + 2) >= '0' && spelling.charAt(index + 2) <= '9') {
                return true;
            }
            index += Math.min(2, end - index);
        }
        return false;
    }

    /**
     * Returns kind and semantic range without source text.
     *
     * @return bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return NodeAccess.describe("LibraryAttributeView", this.syntax);
    }
}
