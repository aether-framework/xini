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

package de.splatgames.aether.xini.format.internal;

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Selects canonical horizontal spacing between adjacent structured-script elements.
 *
 * <p>The ordered rules preserve punctuation that is conventionally joint while retaining one source blank whenever
 * removing it could join two tokens into another lexical spelling. The operation examines only the two boundary tokens
 * and is therefore constant-time apart from finding those tokens along their node boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
final class ScriptSpacing {

    /**
     * ASCII characters that can combine into script operators or punctuation.
     */
    @NotNull
    private static final String OPERATOR_CHARACTERS = "+-*/%<>=!&|^?.:@";

    /**
     * Prevents construction of the stateless spacing operation.
     *
     * @throws AssertionError always
     */
    private ScriptSpacing() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the canonical empty or one-blank gap between two direct elements.
     *
     * <p>The parent kind and {@code leftIndex} describe the direct-element position. A token-less recovered element
     * uses one blank because joining unknown boundaries would be unsafe. When a normally joint pair had source trivia
     * between its boundary tokens, the glue guard retains one blank if removing the gap could change lexing.
     *
     * @param parent kind of the direct parent node
     * @param left preceding direct element
     * @param right following direct element
     * @param leftIndex zero-based index of {@code left} in the parent
     * @return either the empty string or one blank
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    static String gap(@NotNull final XiniKind parent, @NotNull final SyntaxElement left,
                      @NotNull final SyntaxElement right, final int leftIndex) {
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        final SyntaxToken leftToken = lastToken(left);
        final SyntaxToken rightToken = firstToken(right);
        if (leftToken == null || rightToken == null) {
            return " ";
        }

        final XiniKind leftKind = XiniKind.KINDS.require(leftToken.kind());
        final XiniKind rightKind = XiniKind.KINDS.require(rightToken.kind());
        String selected;
        if (rightKind == XiniKind.COMMA || rightKind == XiniKind.SEMI
                || rightKind == XiniKind.R_PAREN || rightKind == XiniKind.R_BRACKET
                || rightKind == XiniKind.DOT || rightKind == XiniKind.COLON
                || rightKind == XiniKind.COLON_COLON || rightKind == XiniKind.QUESTION) {
            selected = "";
        } else if (leftKind == XiniKind.L_PAREN || leftKind == XiniKind.L_BRACKET
                || leftKind == XiniKind.DOT || leftKind == XiniKind.COLON_COLON
                || leftKind == XiniKind.AT || leftKind == XiniKind.INTERPOLATION_OPEN
                || leftKind == XiniKind.TEMPLATE_START || leftKind == XiniKind.TEMPLATE_TEXT) {
            selected = "";
        } else if (rightKind == XiniKind.INTERPOLATION_OPEN || rightKind == XiniKind.INTERPOLATION_CLOSE
                || rightKind == XiniKind.TEMPLATE_TEXT || rightKind == XiniKind.TEMPLATE_END) {
            selected = "";
        } else if (isJointRightNode(right)) {
            selected = "";
        } else if (rightKind == XiniKind.L_PAREN && (parent == XiniKind.VARIANT
                || parent == XiniKind.TUPLE_STRUCT_PATTERN || parent == XiniKind.ATTRIBUTE
                || parent == XiniKind.EXTERN_CAPABILITY_DECL || parent == XiniKind.FUNCTION_TYPE)) {
            selected = "";
        } else if (rightKind == XiniKind.L_BRACKET && parent == XiniKind.INDEX_EXPR) {
            selected = "";
        } else if (parent == XiniKind.TYPE_ARGUMENTS && leftKind == XiniKind.COMMA) {
            selected = " ";
        } else if (parent == XiniKind.TYPE_ARGUMENTS) {
            selected = "";
        } else if (parent == XiniKind.PREFIX_EXPR && leftIndex == 0) {
            selected = rightToken.text().startsWith("-") || rightToken.text().startsWith("|") ? " " : "";
        } else if (parent == XiniKind.CLOSURE_EXPR
                && ((leftIndex == 0 && leftKind == XiniKind.PIPE) || rightKind == XiniKind.PIPE)) {
            selected = "";
        } else if (leftKind == XiniKind.DOT_DOT || leftKind == XiniKind.DOT_DOT_EQ
                || rightKind == XiniKind.DOT_DOT || rightKind == XiniKind.DOT_DOT_EQ) {
            selected = "";
        } else {
            selected = " ";
        }

        if (selected.isEmpty() && !sourceGapEmpty(leftToken, rightToken)
                && glueRisk(leftToken.text(), rightToken.text())) {
            selected = " ";
        }
        return selected;
    }

    /**
     * Reports whether concatenating two token spellings can form a different lexical run.
     *
     * @param leftText exact preceding token text
     * @param rightText exact following token text
     * @return {@code true} when removing an existing gap would be unsafe
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean glueRisk(@NotNull final String leftText, @NotNull final String rightText) {
        Objects.requireNonNull(leftText, "leftText");
        Objects.requireNonNull(rightText, "rightText");
        if (leftText.isEmpty() || rightText.isEmpty()) {
            return false;
        }
        final int left = leftText.codePointBefore(leftText.length());
        final int right = rightText.codePointAt(0);
        return (Character.isUnicodeIdentifierPart(left) && Character.isUnicodeIdentifierPart(right))
                || (isOperatorCharacter(left) && isOperatorCharacter(right))
                || (isAsciiDigit(left) && right == '.')
                || (left == '.' && isAsciiDigit(right));
    }

    /**
     * Reports whether two adjacent token semantic ranges touch without source trivia between them.
     *
     * @param left preceding token
     * @param right following token
     * @return {@code true} when the source gap has zero UTF-16 units
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean sourceGapEmpty(@NotNull final SyntaxToken left, @NotNull final SyntaxToken right) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        return left.range().end() == right.range().start();
    }

    /**
     * Reports whether a right node is syntactically joint with the element before it.
     *
     * @param element candidate right element
     * @return {@code true} for call-like groups and the parameter-leading body of a section-level function
     */
    private static boolean isJointRightNode(@NotNull final SyntaxElement element) {
        if (!(element instanceof final SyntaxNode node)) {
            return false;
        }
        final XiniKind kind = XiniKind.KINDS.require(node.kind());
        if (kind == XiniKind.ARG_LIST || kind == XiniKind.PARAM_LIST || kind == XiniKind.TYPE_ARGUMENTS) {
            return true;
        }
        if (kind != XiniKind.SCRIPT_BODY) {
            return false;
        }
        final SyntaxNode first = node.firstChild();
        return first != null && XiniKind.of(first.kind()) == XiniKind.PARAM_LIST;
    }

    /**
     * Returns the first token represented by an element.
     *
     * @param element token or node boundary
     * @return direct token or first descendant token, possibly {@code null}
     */
    @Nullable
    private static SyntaxToken firstToken(@NotNull final SyntaxElement element) {
        return element instanceof final SyntaxToken token ? token : ((SyntaxNode) element).firstToken();
    }

    /**
     * Returns the last token represented by an element.
     *
     * @param element token or node boundary
     * @return direct token or last descendant token, possibly {@code null}
     */
    @Nullable
    private static SyntaxToken lastToken(@NotNull final SyntaxElement element) {
        return element instanceof final SyntaxToken token ? token : ((SyntaxNode) element).lastToken();
    }

    /**
     * Tests membership in the operator-character glue class.
     *
     * @param codePoint boundary code point
     * @return {@code true} for one of the ASCII operator characters
     */
    private static boolean isOperatorCharacter(final int codePoint) {
        return codePoint < 128 && OPERATOR_CHARACTERS.indexOf(codePoint) >= 0;
    }

    /**
     * Tests one code point against the ASCII decimal digit class.
     *
     * @param codePoint boundary code point
     * @return {@code true} for {@code 0} through {@code 9}
     */
    private static boolean isAsciiDigit(final int codePoint) {
        return codePoint >= '0' && codePoint <= '9';
    }
}
