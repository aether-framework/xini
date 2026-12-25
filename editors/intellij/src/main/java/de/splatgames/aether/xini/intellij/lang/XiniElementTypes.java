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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.function.Predicate;

/**
 * The element types of the XINI language, one for each kind of the parser.
 *
 * <p>Blanks and line ends share the platform's own type for white space. All types exist once this class is loaded; the
 * platform has a limited supply of them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniKind
 */
public final class XiniElementTypes {

    /**
     * Type of each kind, at the position of its constant in {@link XiniKind}.
     */
    @NotNull
    private static final IElementType @NotNull [] TYPES = types();

    /**
     * Type of a name that is a built-in type at its place. Its kind is {@link XiniKind#IDENT}, like that of every name;
     * only {@link XiniColorLexer} uses it.
     */
    @NotNull
    public static final IElementType BUILTIN_TYPE = new XiniElementType(XiniKind.IDENT.kind());

    /**
     * Type of a name that a line {@code ///} refers to, as {@code [port]}. Its kind is {@link XiniKind#DOC_LINE}, like
     * that of the rest of the line; only {@link XiniColorLexer} uses it.
     */
    @NotNull
    public static final IElementType DOC_LINE_NAME = new XiniElementType(XiniKind.DOC_LINE.kind());

    /**
     * Type of a name that a line {@code //!} refers to. Its kind is {@link XiniKind#INNER_DOC_LINE}, like that of the
     * rest of the line; only {@link XiniColorLexer} uses it.
     */
    @NotNull
    public static final IElementType INNER_DOC_LINE_NAME = new XiniElementType(XiniKind.INNER_DOC_LINE.kind());

    /**
     * Types of all comments, those with documentation and the names in it among them.
     */
    @NotNull
    public static final TokenSet COMMENTS = TokenSet.orSet(matching((@NotNull final SyntaxKind kind) ->
            kind.isComment() || kind.isDocComment()), TokenSet.create(DOC_LINE_NAME, INNER_DOC_LINE_NAME));

    /**
     * Types of all characters that mean nothing: blanks, line ends, a byte order mark and an end-of-file character.
     */
    @NotNull
    public static final TokenSet WHITE_SPACE = matching((@NotNull final SyntaxKind kind) ->
            kind.isTrivia() && !kind.isComment() && !kind.isDocComment());

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniElementTypes() {
    }

    /**
     * Returns the type of a kind.
     *
     * @param kind kind of the XINI parser
     * @return the type, always the same one
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another language
     */
    @NotNull
    public static IElementType of(@NotNull final SyntaxKind kind) {
        return TYPES[XiniKind.KINDS.require(kind).ordinal()];
    }

    /**
     * Returns the kind of a type.
     *
     * @param type type of any language
     * @return the kind, or {@code null} for the platform's white space and for a type of another language
     */
    @Nullable
    public static SyntaxKind kindOf(@NotNull final IElementType type) {
        return type instanceof final XiniElementType xini ? xini.kind() : null;
    }

    /**
     * Reports whether the platform treats a type as white space or as a comment, which may stand anywhere.
     *
     * @param type type of a token
     * @return {@code true} for a member of {@link #WHITE_SPACE} or {@link #COMMENTS}
     */
    static boolean isBetweenTokens(@NotNull final IElementType type) {
        return WHITE_SPACE.contains(type) || COMMENTS.contains(type);
    }

    /**
     * Creates the types.
     *
     * @return the types in the order of the constants of {@link XiniKind}
     */
    private static @NotNull IElementType @NotNull [] types() {
        final XiniKind[] constants = XiniKind.values();
        final IElementType[] types = new IElementType[constants.length];
        for (final XiniKind constant : constants) {
            types[constant.ordinal()] = constant == XiniKind.WHITESPACE || constant == XiniKind.NEWLINE
                    ? TokenType.WHITE_SPACE : new XiniElementType(XiniKind.KINDS.kind(constant));
        }
        return types;
    }

    /**
     * Collects the types of some kinds.
     *
     * @param condition condition on a kind
     * @return the set of their types
     */
    @NotNull
    private static TokenSet matching(@NotNull final Predicate<SyntaxKind> condition) {
        return TokenSet.create(Arrays.stream(XiniKind.values())
                .map(XiniKind.KINDS::kind)
                .filter(condition)
                .map(XiniElementTypes::of)
                .distinct()
                .toArray(IElementType[]::new));
    }
}
