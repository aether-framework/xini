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

package de.splatgames.aether.xini.intellij;

import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * The colours of the tokens whose meaning their kind alone decides.
 *
 * <p>An editor shows them before the language server has answered, and below the server's colours afterwards. So that
 * nothing changes its colour when the answer arrives, each kind has the word that the server uses for it, and
 * {@link XiniColors#forToken} turns the word into the colour, as it does for the server's tokens. A name has no colour
 * here, because only the server knows what it stands for; a built-in type behind a colon or an arrow is the exception.
 *
 * <p>The table is built once and never changes, so any thread may read it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniHighlighterFactory
 * @see XiniSemanticTokensSupport
 */
final class XiniLexerColors {

    /**
     * Keywords outside the script language and those that begin an item.
     */
    @NotNull
    private static final KindSet ITEM_KEYWORDS = XiniKind.KINDS.setOf(
            XiniKind.KW_FN, XiniKind.KW_CHECK, XiniKind.KW_SCRIPT, XiniKind.KW_MUT, XiniKind.KW_UNIT, XiniKind.KW_PUB);

    /**
     * Texts without quotes and the parts of a string around its interpolations.
     */
    @NotNull
    private static final KindSet TEXTS = XiniKind.KINDS.setOf(
            XiniKind.BARE_VALUE, XiniKind.TEMPLATE_START, XiniKind.TEMPLATE_TEXT, XiniKind.TEMPLATE_END);

    /**
     * Comments that document something.
     */
    @NotNull
    private static final KindSet DOC_COMMENTS = XiniKind.KINDS.setOf(
            XiniKind.DOC_COMMENT, XiniKind.DOC_LINE, XiniKind.INNER_DOC_LINE);

    /**
     * Signs that are operators; brackets, dots, commas and semicolons are none.
     */
    @NotNull
    private static final KindSet OPERATORS = XiniKind.KINDS.setOf(
            XiniKind.EQUALS, XiniKind.COLON, XiniKind.LT, XiniKind.GT, XiniKind.QUESTION,
            XiniKind.ARROW, XiniKind.COLON_COLON, XiniKind.DOT_DOT, XiniKind.DOT_DOT_EQ,
            XiniKind.FAT_ARROW, XiniKind.EQ_EQ, XiniKind.BANG_EQ, XiniKind.LT_EQ,
            XiniKind.PLUS, XiniKind.MINUS, XiniKind.STAR, XiniKind.SLASH, XiniKind.PERCENT,
            XiniKind.PLUS_PERCENT, XiniKind.MINUS_PERCENT, XiniKind.STAR_PERCENT,
            XiniKind.PLUS_PIPE, XiniKind.MINUS_PIPE, XiniKind.STAR_PIPE,
            XiniKind.AMP, XiniKind.PIPE, XiniKind.CARET, XiniKind.BANG, XiniKind.SHL,
            XiniKind.AMP_AMP, XiniKind.PIPE_PIPE, XiniKind.QUESTION_QUESTION,
            XiniKind.PLUS_EQ, XiniKind.MINUS_EQ, XiniKind.STAR_EQ, XiniKind.SLASH_EQ,
            XiniKind.PERCENT_EQ, XiniKind.AMP_EQ, XiniKind.PIPE_EQ, XiniKind.CARET_EQ,
            XiniKind.SHL_EQ, XiniKind.GT_EQ, XiniKind.SHR, XiniKind.SHR_EQ);

    /**
     * Colours of each kind, at the position of its constant in {@link XiniKind}; an empty array for a kind without one.
     */
    @NotNull
    private static final TextAttributesKey @NotNull [] @NotNull [] COLORS = colors();

    /**
     * Colour of a built-in type.
     */
    @NotNull
    private static final TextAttributesKey @NotNull [] BUILTIN_TYPE = {XiniColors.BUILTIN_TYPE};

    /**
     * Colour of a name that a documentation comment refers to.
     */
    @NotNull
    private static final TextAttributesKey @NotNull [] DOC_REFERENCE = {XiniColors.DOC_REFERENCE};

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniLexerColors() {
    }

    /**
     * Returns the colour of a kind.
     *
     * @param kind kind of a token
     * @return the colour, or {@code null} when the kind has none or only the server knows it
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Nullable
    static TextAttributesKey of(@NotNull final XiniKind kind) {
        final TextAttributesKey[] colors = COLORS[Objects.requireNonNull(kind, "kind").ordinal()];
        return colors.length == 0 ? null : colors[0];
    }

    /**
     * Returns the colours of an element type, in the form the platform asks for with every token it paints.
     *
     * @param type element type of any language
     * @return the shared array with the one colour of the type, which the caller must not change; an empty one for a
     *         type without a colour and for a type of another language
     * @throws NullPointerException if {@code type} is {@code null}
     */
    static @NotNull TextAttributesKey @NotNull [] of(@NotNull final IElementType type) {
        if (Objects.requireNonNull(type, "type") == XiniElementTypes.BUILTIN_TYPE) {
            return BUILTIN_TYPE;
        }
        if (type == XiniElementTypes.DOC_LINE_NAME || type == XiniElementTypes.INNER_DOC_LINE_NAME) {
            return DOC_REFERENCE;
        }
        final SyntaxKind kind = XiniElementTypes.kindOf(type);
        return kind == null ? TextAttributesKey.EMPTY_ARRAY : COLORS[XiniKind.KINDS.require(kind).ordinal()];
    }

    /**
     * Builds the table.
     *
     * @return the colours of each kind in the order of the constants of {@link XiniKind}
     */
    private static @NotNull TextAttributesKey @NotNull [] @NotNull [] colors() {
        final TextAttributesKey[][] colors = new TextAttributesKey[XiniKind.values().length][];
        Arrays.fill(colors, TextAttributesKey.EMPTY_ARRAY);
        put(colors, "comment", XiniKindSets.COMMENTS);
        put(colors, "comment", DOC_COMMENTS, "documentation");
        put(colors, "macro", XiniKindSets.DIRECTIVE_KEYWORDS);
        put(colors, "modifier", XiniKindSets.MODIFIERS);
        put(colors, "keyword", ITEM_KEYWORDS);
        put(colors, "keyword", XiniKindSets.SCRIPT_KEYWORDS);
        put(colors, "string", XiniKindSets.STRINGS);
        put(colors, "string", TEXTS);
        put(colors, "number", XiniKindSets.NUMBER_LITERALS);
        put(colors, "namespace", XiniKind.KINDS.setOf(XiniKind.SECTION_TEXT));
        put(colors, "property", XiniKind.KINDS.setOf(XiniKind.KEY_TEXT));
        put(colors, "decorator", XiniKind.KINDS.setOf(XiniKind.AT));
        put(colors, "operator", OPERATORS);
        return colors;
    }

    /**
     * Gives some kinds the colour of one of the server's tokens.
     *
     * @param colors table to change
     * @param word token type of the server
     * @param kinds kinds that get the colour
     * @param modifiers token modifiers of the server
     */
    private static void put(@NotNull final TextAttributesKey @NotNull [] @NotNull [] colors, @NotNull final String word,
                            @NotNull final KindSet kinds, @NotNull final String... modifiers) {
        final TextAttributesKey[] color = {
                Objects.requireNonNull(XiniColors.forToken(word, List.of(modifiers)), word)};
        for (final XiniKind kind : XiniKind.values()) {
            if (kinds.contains(kind.kind())) {
                colors[kind.ordinal()] = color;
            }
        }
    }
}
