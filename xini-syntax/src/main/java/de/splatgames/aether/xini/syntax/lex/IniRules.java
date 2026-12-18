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

package de.splatgames.aether.xini.syntax.lex;

import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexMode;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.LexicalRules;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Applies the INI-level token rules for one loader profile.
 *
 * <p>The rule object retains precomputed character classes so a token scan performs no profile-dependent allocation.
 * It has no mutable run state; modes and cursor position remain in the supplied context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IniRules implements LevelRules {

    /**
     * Contains every code point except LF and CR, including lone surrogate values.
     */
    @NotNull
    private static final CharClass LINE_BODY = CharClass.range(0, Character.MAX_CODE_POINT)
            .minus(CharClass.LINE_TERMINATOR);

    /**
     * Line-body class excluding the closing bracket, the content of a section name that ends at the first bracket.
     */
    @NotNull
    private static final CharClass SECTION_BODY = LINE_BODY.minus(CharClass.of("]"));

    /**
     * Profile settings queried for delimiters, comment starters and blank membership.
     */
    @NotNull
    private final LexicalRules rules;

    /**
     * Precomputed profile blank class used by bulk scans.
     */
    @NotNull
    private final CharClass blanks;

    /**
     * Line-body class excluding the profile's entry delimiters.
     */
    @NotNull
    private final CharClass keyBody;

    /**
     * Whether a final U+001A has its dedicated end-of-file meaning under the profile.
     */
    private final boolean eofCharacter;

    /**
     * Creates the allocation-free scanner rules for one validated profile.
     *
     * @param rules lexical settings supplied by the profile
     * @throws NullPointerException if {@code rules} is {@code null}
     * @throws IllegalArgumentException if a delimiter is not {@code =} or {@code :}, or a comment starter is not
     *         {@code #} or {@code ;}
     */
    IniRules(@NotNull final LexicalRules rules) {
        this.rules = Objects.requireNonNull(rules, "rules");
        requireSupported("delimiter", rules.delimiters(), "=:");
        requireSupported("comment starter", rules.commentStarters(), "#;");
        this.blanks = CharClass.of(rules.blankCharacters());
        this.keyBody = LINE_BODY.minus(CharClass.of(rules.delimiters()));
        this.eofCharacter = !rules.isBlank(0x1A);
    }

    /**
     * Scans one INI-level token according to the cursor's active mode.
     *
     * @param cx active lexer context
     * @return the declaration of the consumed token
     * @throws NullPointerException if {@code cx} is {@code null}
     */
    @NotNull
    @Override
    public XiniKind next(@NotNull final LexContext cx) {
        Objects.requireNonNull(cx, "cx");
        final int current = cx.peek();
        if (current == 0xFEFF && cx.tokenStart() == 0 && cx.unit().text().bomLength() == 0) {
            cx.advance();
            return XiniKind.BYTE_ORDER_MARK;
        }
        if (current == '\n') {
            cx.advance();
            this.leaveLineMode(cx);
            return XiniKind.NEWLINE;
        }
        if (current == '\r') {
            cx.advance();
            cx.eat('\n');
            this.leaveLineMode(cx);
            return XiniKind.NEWLINE;
        }
        if (current == 0x1A && this.eofCharacter && this.isLastTextUnit(cx)) {
            cx.advance();
            cx.warning(XiniSyntaxCodes.EOF_CHARACTER, XiniSyntaxCodes.EOF_CHARACTER.message(),
                    cx.tokenStart(), cx.offset());
            return XiniKind.EOF_CHARACTER;
        }
        if (this.rules.isBlank(current)) {
            cx.eatWhile(this.blanks);
            return XiniKind.WHITESPACE;
        }

        final LexMode mode = cx.mode();
        if (mode instanceof XiniMode.SectionHeader(final boolean closed)) {
            return closed ? this.restOfLine(cx, XiniKind.STRAY_TEXT) : this.sectionHeader(cx);
        }
        if (mode instanceof XiniMode.Value) {
            return this.restOfLine(cx, XiniKind.BARE_VALUE);
        }
        return this.line(cx, current);
    }

    /**
     * Tests whether the current one-unit candidate is the final unit of the complete source text.
     *
     * <p>Both the range boundary and complete-text boundary are required so a partial relex cannot manufacture an
     * end-of-file character.
     *
     * @param cx active lexer context
     * @return {@code true} when exactly the final complete-text unit remains in the selected range
     */
    private boolean isLastTextUnit(@NotNull final LexContext cx) {
        return cx.peek(1) == -1 && cx.offset() + 1 == cx.text().length();
    }

    /**
     * Leaves a section or value frame after its line terminator without ever popping a base frame.
     *
     * @param cx active lexer context positioned behind a terminator
     */
    private void leaveLineMode(@NotNull final LexContext cx) {
        final LexMode mode = cx.mode();
        if (!(mode instanceof XiniMode.SectionHeader) && !(mode instanceof XiniMode.Value)) {
            return;
        }
        if (cx.modes().isBase()) {
            cx.replace(new XiniMode.Line(false));
        } else {
            cx.pop();
        }
    }

    /**
     * Scans a token in ordinary line context.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit of the token
     * @return a delimiter, comment, section opener or key-text declaration
     */
    @NotNull
    private XiniKind line(@NotNull final LexContext cx, final int current) {
        if (this.rules.isDelimiter(current)) {
            cx.advance();
            cx.push(new XiniMode.Value());
            return current == '=' ? XiniKind.EQUALS : XiniKind.COLON;
        }
        if (this.rules.isCommentStart(current)) {
            cx.eatWhile(LINE_BODY);
            this.backOffEofCharacter(cx);
            return current == '#' ? XiniKind.HASH_COMMENT : XiniKind.SEMI_COMMENT;
        }
        if (current == '[') {
            cx.advance();
            cx.push(new XiniMode.SectionHeader(false));
            return XiniKind.L_BRACKET;
        }
        cx.eatWhile(this.keyBody);
        this.backOffEofCharacter(cx);
        this.trimTrailingBlanks(cx);
        return XiniKind.KEY_TEXT;
    }

    /**
     * Scans section text or the closing bracket that the profile selects on the line.
     *
     * @param cx active lexer context in an open section-header frame
     * @return section text when it precedes the selected bracket, otherwise the closing bracket
     */
    @NotNull
    private XiniKind sectionHeader(@NotNull final LexContext cx) {
        if (this.rules.sectionEndsAtFirstBracket()) {
            if (cx.eat(']')) {
                cx.replace(new XiniMode.SectionHeader(true));
                return XiniKind.R_BRACKET;
            }
            cx.eatWhile(SECTION_BODY);
            this.backOffEofCharacter(cx);
            this.trimTrailingBlanks(cx);
            return XiniKind.SECTION_TEXT;
        }
        cx.eatWhile(LINE_BODY);
        this.backOffEofCharacter(cx);
        int lastBracket = cx.offset() - 1;
        while (lastBracket >= cx.tokenStart() && cx.text().charAt(lastBracket) != ']') {
            lastBracket--;
        }
        if (lastBracket < cx.tokenStart()) {
            this.trimTrailingBlanks(cx);
            return XiniKind.SECTION_TEXT;
        }
        if (lastBracket == cx.tokenStart()) {
            cx.reset(lastBracket + 1);
            cx.replace(new XiniMode.SectionHeader(true));
            return XiniKind.R_BRACKET;
        }
        cx.reset(lastBracket);
        this.trimTrailingBlanks(cx);
        return XiniKind.SECTION_TEXT;
    }

    /**
     * Scans and trims one value or stray-text token through the physical line end.
     *
     * @param cx active lexer context
     * @param kind declaration assigned to the resulting token
     * @return {@code kind}
     */
    @NotNull
    private XiniKind restOfLine(@NotNull final LexContext cx, @NotNull final XiniKind kind) {
        cx.eatWhile(LINE_BODY);
        this.backOffEofCharacter(cx);
        this.trimTrailingBlanks(cx);
        return kind;
    }

    /**
     * Leaves a trailing U+001A for its dedicated token when the current scan reached the complete text end.
     *
     * <p>A one-unit token is never backed off because lexer tokens must consume input; the dedicated rule receives that
     * unit on the next callback only after a preceding unit remains in the current token.
     *
     * @param cx active lexer context after a line-body scan
     */
    private void backOffEofCharacter(@NotNull final LexContext cx) {
        if (this.eofCharacter && cx.offset() == cx.text().length() && cx.tokenLength() > 1
                && cx.text().charAt(cx.offset() - 1) == 0x1A) {
            cx.reset(cx.offset() - 1);
        }
    }

    /**
     * Moves the token end behind the last non-blank unit while preserving recorded lookahead.
     *
     * <p>The first unit is never blank because the blank rule has precedence, so the walk cannot create an empty token.
     *
     * @param cx active lexer context after a bounded forward scan
     */
    private void trimTrailingBlanks(@NotNull final LexContext cx) {
        int end = cx.offset();
        while (end - 1 > cx.tokenStart() && this.rules.isBlank(cx.text().charAt(end - 1))) {
            end--;
        }
        cx.reset(end);
    }

    /**
     * Rejects profile characters for which the shared vocabulary has no token declaration.
     *
     * @param name character-set role used in the failure message
     * @param actual profile character set
     * @param supported complete supported character set
     * @throws IllegalArgumentException if {@code actual} contains an unsupported character
     */
    private static void requireSupported(@NotNull final String name,
                                         @NotNull final String actual,
                                         @NotNull final String supported) {
        for (int index = 0; index < actual.length(); index++) {
            final char candidate = actual.charAt(index);
            if (supported.indexOf(candidate) < 0) {
                throw new IllegalArgumentException("unsupported " + name + " U+"
                        + String.format(java.util.Locale.ROOT, "%04X", (int) candidate));
            }
        }
    }
}
