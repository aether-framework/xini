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

package de.splatgames.aether.xini.intellij.typing;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.TokenType;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Finds the line whose indentation another line within brackets follows.
 *
 * <p>Everything here reads the tokens of the editor, so it answers without the language server and before the file is
 * read again. A line at the level of the entries follows no other one, because a deeper line can continue a value
 * there.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniLineLayout {

    /**
     * Tokens at the end of a line behind which the statement goes on. Neither {@code <} nor {@code >} is one, because
     * both also stand around the arguments of a type.
     */
    @NotNull
    static final Set<XiniKind> UNFINISHED = EnumSet.of(XiniKind.EQUALS, XiniKind.COLON, XiniKind.FAT_ARROW,
            XiniKind.ARROW, XiniKind.DOT, XiniKind.COLON_COLON, XiniKind.EQ_EQ, XiniKind.BANG_EQ, XiniKind.LT_EQ,
            XiniKind.GT_EQ, XiniKind.PLUS, XiniKind.MINUS, XiniKind.STAR, XiniKind.SLASH, XiniKind.PERCENT,
            XiniKind.PLUS_PERCENT, XiniKind.MINUS_PERCENT, XiniKind.STAR_PERCENT, XiniKind.PLUS_PIPE,
            XiniKind.MINUS_PIPE, XiniKind.STAR_PIPE, XiniKind.AMP, XiniKind.PIPE, XiniKind.CARET, XiniKind.BANG,
            XiniKind.SHL, XiniKind.SHR, XiniKind.AMP_AMP, XiniKind.PIPE_PIPE, XiniKind.QUESTION_QUESTION,
            XiniKind.PLUS_EQ, XiniKind.MINUS_EQ, XiniKind.STAR_EQ, XiniKind.SLASH_EQ, XiniKind.PERCENT_EQ,
            XiniKind.AMP_EQ, XiniKind.PIPE_EQ, XiniKind.CARET_EQ, XiniKind.SHL_EQ, XiniKind.SHR_EQ);

    /**
     * A section header that fills its line.
     */
    @NotNull
    private static final Pattern HEADER = Pattern.compile("\\[[^\\[\\],]+]\\s*(?:[;#]|$)");

    /**
     * Beginning of a list that no section is called like: with a number, a text or a script in it.
     */
    @NotNull
    private static final Pattern VALUES = Pattern.compile("\\[\\s*[-+\\d\"'$]");

    /**
     * Beginning of an entry, or a section header that fills its line.
     */
    @NotNull
    private static final Pattern ENTRY =
            Pattern.compile("[^\\s=\\[\\](){},;'\"][^=\\[\\](){},;'\"]*=|" + HEADER.pattern());

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniLineLayout() {
    }

    /**
     * Finds the place of a line in the middle of a statement or behind its end.
     *
     * @param editor editor with XINI
     * @param last start of the last token above that is neither blank nor a comment, and no bracket that ends a block
     * @param first offset of the first text of the line, or of its end when it has none
     * @return the place, or {@code null} where the line follows the one above it
     */
    @Nullable
    static Place of(@NotNull final Editor editor, final int last, final int first) {
        final int opener = XiniTypingContext.openerBefore(editor, last);
        if (opener < 0) {
            return null;
        }
        final Document document = editor.getDocument();
        final XiniKind kind = XiniTypingContext.kindAt(editor, last);
        final int start = statement(editor, last, opener);
        final boolean besideOpener = document.getLineNumber(start) == document.getLineNumber(opener);
        if (kind == XiniKind.SEMI || kind == XiniKind.COMMA) {
            return besideOpener ? new Place(opener, true) : new Place(start, false);
        }
        final XiniKind next = XiniTypingContext.kindAt(editor, first);
        final boolean goesOn = kind != null && UNFINISHED.contains(kind)
                || next != null && XiniBracketLayout.CONTINUING.contains(next)
                && XiniTypingContext.shapeOf(kind) != XiniKind.R_BRACE;
        if (!goesOn) {
            return null;
        }
        return document.getLineNumber(start) == document.getLineNumber(last) ? new Place(start, true)
                : new Place(last, false);
    }

    /**
     * Finds the beginning of a statement that can go over several lines.
     *
     * @param editor editor with XINI
     * @param last start of its last token
     * @param opener start of the innermost open bracket around it
     * @return an offset in its first line
     */
    private static int statement(@NotNull final Editor editor, final int last, final int opener) {
        final Document document = editor.getDocument();
        final XiniOpenBrackets known = XiniOpenBrackets.of(editor);
        Integer start = null;
        for (int end = last; start == null;) {
            ProgressManager.checkCanceled();
            final int begin = XiniBracketLayout.statementOf(editor, end);
            final int line = document.getLineStartOffset(document.getLineNumber(begin));
            end = line <= opener ? -1 : lastCode(editor, line - 1);
            final XiniKind kind = XiniTypingContext.kindAt(editor, end);
            if (end <= opener || kind == null || !UNFINISHED.contains(kind)) {
                start = begin;
            } else if (known != null) {
                // The line above has the same statement, and its beginning is known.
                start = known.statements().get(end);
            }
        }
        if (known != null) {
            known.statements().put(last, start);
        }
        return start;
    }

    /**
     * Finds the last token up to an offset that is neither blank nor a comment.
     *
     * @param editor editor with XINI
     * @param offset offset of a character
     * @return the start of the token, or -1 when there is none
     */
    private static int lastCode(@NotNull final Editor editor, final int offset) {
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, offset);
        while (!tokens.atEnd() && (XiniElementTypes.WHITE_SPACE.contains(tokens.getTokenType())
                || XiniElementTypes.COMMENTS.contains(tokens.getTokenType()))) {
            tokens.retreat();
        }
        return tokens.atEnd() ? -1 : tokens.getStart();
    }

    /**
     * Returns the indentation of some lines, as if they were typed one after the other.
     *
     * <p>Lines without text, the lines of a text or comment that began above, and lines at the level of the entries
     * are missing in the answer: they keep what they have.
     *
     * @param editor editor with XINI
     * @param from first line
     * @param to last line
     * @return the blanks in front of each line, by its number
     */
    @NotNull
    public static NavigableMap<Integer, String> indents(@NotNull final Editor editor, final int from, final int to) {
        return XiniOpenBrackets.during(editor, () -> read(editor, from, to, -1, null));
    }

    /**
     * Returns the indentation of pasted lines, as {@link #indents} does for other lines.
     *
     * <p>Lines pasted into a list or a map belong to it, even while its closing bracket is missing. A section header
     * behind an empty line ends such a value, and the text keeps its indentation from there on. Lines behind a value
     * that is broken already move to the column of the caret and keep their places to each other.
     *
     * @param editor editor with XINI
     * @param from first line
     * @param to last line
     * @param start offset at which the pasted text begins
     * @return the blanks in front of each line, by its number
     */
    @NotNull
    static NavigableMap<Integer, String> indentsOfPasted(@NotNull final Editor editor, final int from, final int to,
                                                         final int start) {
        return XiniOpenBrackets.during(editor, () -> {
            final String column = columnOfCaret(editor, start);
            return read(editor, from, to, openValueAround(editor, start, column),
                    column == null ? null : new Caret(editor.getDocument().getLineNumber(start), column));
        });
    }

    /**
     * Returns the indentation of the caret in a list or a map that began above.
     *
     * @param editor editor with XINI
     * @param start offset at which the pasted text begins
     * @return the blanks in front of the text, or {@code null} on the line of the bracket and on a line that is not
     *         deeper than that
     */
    @Nullable
    private static String columnOfCaret(@NotNull final Editor editor, final int start) {
        final Document document = editor.getDocument();
        final int opener = XiniTypingContext.openerBefore(editor, start);
        if (opener < 0 || document.getLineNumber(opener) == document.getLineNumber(start)) {
            return null;
        }
        // The text may bring blanks of its own.
        final String blanks = XiniTypingContext.indentOfLine(document, start);
        final int column = Math.min(blanks.length(),
                start - document.getLineStartOffset(document.getLineNumber(start)));
        return column > XiniTypingContext.indentOfLine(document, opener).length() ? blanks.substring(0, column) : null;
    }

    /**
     * Finds the list or map that text is pasted into.
     *
     * @param editor editor with XINI
     * @param start offset at which the pasted text begins
     * @param column what {@link #columnOfCaret} returns for it
     * @return the start of its opening bracket, or -1 when the text stands at the level of the entries: on a line
     *         that is not deeper than the bracket, or in a list behind a line that looks like an entry
     */
    private static int openValueAround(@NotNull final Editor editor, final int start, @Nullable final String column) {
        final int line = editor.getDocument().getLineNumber(start);
        final int opener = XiniTypingContext.openerBefore(editor, start);
        if (opener < 0 || editor.getDocument().getLineNumber(opener) == line) {
            return opener;
        }
        final boolean list = XiniTypingContext.shapeOf(XiniTypingContext.kindAt(editor, opener))
                == XiniKind.R_BRACKET;
        return column == null || list && hasEntry(editor, opener, line) ? -1 : opener;
    }

    /**
     * Reads the indentation of some lines, as {@link #indents} returns it.
     *
     * @param editor editor with XINI
     * @param from first line
     * @param to last line
     * @param value start of the bracket of a list or a map whose lines all belong to it, or -1
     * @param caret the caret in front of text pasted deeper than its bracket, otherwise {@code null}
     * @return the blanks in front of each line, by its number
     */
    @NotNull
    private static NavigableMap<Integer, String> read(@NotNull final Editor editor, final int from, final int to,
                                                      final int value, @Nullable final Caret caret) {
        final Document document = editor.getDocument();
        final NavigableMap<Integer, String> indents = new TreeMap<>();
        final Map<Integer, Boolean> broken = new HashMap<>();
        boolean behindEmpty = false;
        for (int line = Math.max(1, from); line <= Math.min(to, document.getLineCount() - 1); line++) {
            ProgressManager.checkCanceled();
            final int start = document.getLineStartOffset(line);
            final int first = CharArrayUtil.shiftForward(document.getCharsSequence(), start,
                    document.getLineEndOffset(line), XiniTypingContext.BLANKS);
            final HighlighterIterator before = XiniTypingContext.tokensAt(editor, start - 1);
            if (first == document.getLineEndOffset(line)) {
                behindEmpty = true;
                continue;
            }
            if (before.atEnd() || before.getTokenType() != TokenType.WHITE_SPACE
                    || XiniTypingContext.openerBefore(editor, first) < 0) {
                continue;
            }
            if (behindEmpty && (value >= 0 || caret != null) && isHeaderInOpenValue(editor, first)
                    && !isInListOfLists(editor, first, to)) {
                break;
            }
            if (isBehindBrokenValue(editor, line, first, value, broken)) {
                // The line of the caret has its blanks in front of it already.
                if (caret != null && line > caret.line()) {
                    indents.put(line, caret.blanks() + document.getCharsSequence().subSequence(start, first));
                }
                continue;
            }
            Place place = XiniLineIndentProvider.placeOf(editor, first, before);
            if (place == null && caret != null && value >= 0
                    && document.getLineNumber(lastVisible(document, start)) == document.getLineNumber(value)) {
                indents.put(line, caret.blanks());
                continue;
            }
            if (place == null) {
                place = new Place(XiniTypingContext.tokensAt(editor, lastVisible(document, start)).getStart(), false);
            }
            final int anchor = document.getLineNumber(place.anchor());
            final String known = indents.get(anchor);
            indents.put(line, (known == null ? XiniTypingContext.indentOfLine(document, place.anchor()) : known)
                    + (place.deeper() ? XiniTypingContext.oneLevel(editor) : ""));
        }
        return indents;
    }

    /**
     * Reports whether a line is a section header although a bracket above it is not closed.
     *
     * @param editor editor with XINI, while {@link XiniOpenBrackets} knows its brackets
     * @param first offset of the first text of the line
     * @return {@code true} when the line holds nothing but the header and a comment
     */
    private static boolean isHeaderInOpenValue(@NotNull final Editor editor, final int first) {
        final Document document = editor.getDocument();
        final XiniOpenBrackets known = XiniOpenBrackets.of(editor);
        return known != null && known.unclosed().contains(XiniTypingContext.openerBefore(editor, first))
                && HEADER.matcher(document.getCharsSequence().subSequence(first,
                document.getLineEndOffset(document.getLineNumber(first)))).lookingAt();
    }

    /**
     * Reports whether a line that looks like a section header is an element of a list.
     *
     * <p>Such a line follows a comma or the opening bracket. It is an element when it holds what no section is called
     * like, or when the element above is a list as well, but not when an entry follows it.
     *
     * @param editor editor with XINI
     * @param first offset of the first text of the line
     * @param to last line that counts
     * @return {@code true} when the line goes on with the list
     */
    private static boolean isInListOfLists(@NotNull final Editor editor, final int first, final int to) {
        final int above = tokenBefore(editor, first);
        final XiniKind kind = above < 0 ? null : XiniTypingContext.kindAt(editor, above);
        if (kind != XiniKind.COMMA && kind != XiniKind.L_BRACKET) {
            return false;
        }
        final Document document = editor.getDocument();
        final CharSequence text = document.getCharsSequence();
        final int element = kind == XiniKind.COMMA ? tokenBefore(editor, above) : -1;
        if (!VALUES.matcher(text.subSequence(first, document.getLineEndOffset(document.getLineNumber(first))))
                .lookingAt() && (element < 0 || XiniTypingContext.kindAt(editor, element) != XiniKind.R_BRACKET)) {
            return false;
        }
        for (int line = document.getLineNumber(first) + 1; line <= to; line++) {
            final int end = document.getLineEndOffset(line);
            final int start = CharArrayUtil.shiftForward(text, document.getLineStartOffset(line), end,
                    XiniTypingContext.BLANKS);
            if (start < end && !XiniElementTypes.COMMENTS.contains(
                    XiniTypingContext.tokensAt(editor, start).getTokenType())) {
                return !looksLikeEntry(editor, start) || HEADER.matcher(text.subSequence(start, end)).lookingAt();
            }
        }
        return true;
    }

    /**
     * Finds the token before an offset that is neither blank nor a comment.
     *
     * @param editor editor with XINI
     * @param offset start of a token
     * @return the start of the token before it, or -1
     */
    private static int tokenBefore(@NotNull final Editor editor, final int offset) {
        if (offset <= 0) {
            return -1;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, offset - 1);
        while (!tokens.atEnd() && (tokens.getTokenType() == TokenType.WHITE_SPACE
                || XiniElementTypes.COMMENTS.contains(tokens.getTokenType()))) {
            tokens.retreat();
        }
        return tokens.atEnd() ? -1 : tokens.getStart();
    }

    /**
     * Reports whether a line only seems to stand in a list or a map, because the closing bracket is missing.
     *
     * <p>Nobody can tell where such a value was meant to end. The first line in it that looks like an entry or a
     * section is taken for its end, and the lines from there on belong to the entries, whose indentation has a meaning.
     *
     * @param editor editor with XINI, while {@link XiniOpenBrackets} knows its brackets
     * @param line number of the line
     * @param first offset of its first text
     * @param value start of the bracket of a list or a map whose lines all belong to it, or -1
     * @param broken whether such a line was found, by the bracket; the answer for this line is added
     * @return {@code true} when the line keeps its indentation
     */
    private static boolean isBehindBrokenValue(@NotNull final Editor editor, final int line, final int first,
                                               final int value, @NotNull final Map<Integer, Boolean> broken) {
        final XiniOpenBrackets known = XiniOpenBrackets.of(editor);
        final int opener = XiniTypingContext.openerBefore(editor, first);
        if (known == null || opener == value || !known.unclosed().contains(opener)) {
            return false;
        }
        // Lines above the first one that is asked for have not been looked at.
        broken.computeIfAbsent(opener, bracket -> hasEntry(editor, bracket, line));
        return broken.merge(opener, looksLikeEntry(editor, first), Boolean::logicalOr);
    }

    /**
     * Reports whether a line directly within a bracket looks like an entry or a section header.
     *
     * @param editor editor with XINI
     * @param opener start of the bracket
     * @param line number of the line up to which the lines count
     * @return {@code true} when there is one below the bracket
     */
    private static boolean hasEntry(@NotNull final Editor editor, final int opener, final int line) {
        final Document document = editor.getDocument();
        for (int above = document.getLineNumber(opener) + 1; above < line; above++) {
            final int start = CharArrayUtil.shiftForward(document.getCharsSequence(),
                    document.getLineStartOffset(above), XiniTypingContext.BLANKS);
            if (XiniTypingContext.openerBefore(editor, start) == opener && looksLikeEntry(editor, start)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a line looks like an entry or a section header.
     *
     * @param editor editor with XINI
     * @param first offset of its first text
     * @return {@code true} for a key with an equals sign and for a name in square brackets
     */
    private static boolean looksLikeEntry(@NotNull final Editor editor, final int first) {
        final Document document = editor.getDocument();
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, first);
        return tokens.getStart() == first && !XiniElementTypes.COMMENTS.contains(tokens.getTokenType())
                && ENTRY.matcher(document.getCharsSequence().subSequence(first,
                document.getLineEndOffset(document.getLineNumber(first)))).lookingAt();
    }

    /**
     * Returns the indentation of a line without text.
     *
     * @param editor editor with XINI
     * @param line number of the line
     * @return the blanks, or {@code null} for a line with text, in a text or comment that began above, or at the level
     *         of the entries
     */
    @Nullable
    public static String indentOfEmptyLine(@NotNull final Editor editor, final int line) {
        final Document document = editor.getDocument();
        final int start = document.getLineStartOffset(line);
        final int end = document.getLineEndOffset(line);
        if (line == 0 || CharArrayUtil.shiftForward(document.getCharsSequence(), start, end,
                XiniTypingContext.BLANKS) < end) {
            return null;
        }
        final HighlighterIterator before = XiniTypingContext.tokensAt(editor, start - 1);
        if (before.atEnd() || before.getTokenType() != TokenType.WHITE_SPACE
                || XiniTypingContext.openerBefore(editor, start) < 0) {
            return null;
        }
        final Place place = XiniLineIndentProvider.placeOf(editor, start, before);
        return place == null ? XiniTypingContext.indentOfLine(document, lastVisible(document, start))
                : place.indent(editor);
    }

    /**
     * Returns the last character above a line that is not blank.
     *
     * @param document text
     * @param start start of the line
     * @return the offset of the character, at least 0
     */
    private static int lastVisible(@NotNull final Document document, final int start) {
        return Math.max(0, CharArrayUtil.shiftBackward(document.getCharsSequence(), start - 1, " \t\n"));
    }

    /**
     * The caret in front of which text was pasted.
     *
     * @param line number of its line
     * @param blanks the blanks in front of it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Caret(int line, @NotNull String blanks) {
    }

    /**
     * Where a line stands.
     *
     * @param anchor offset in the line whose indentation counts
     * @param deeper whether the line stands one level below it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Place(int anchor, boolean deeper) {

        /**
         * Returns the indentation in the text as it is.
         *
         * @param editor editor with XINI
         * @return the blanks
         */
        @NotNull
        String indent(@NotNull final Editor editor) {
            return this.deeper ? XiniTypingContext.deeper(editor, this.anchor)
                    : XiniTypingContext.indentOfLine(editor.getDocument(), this.anchor);
        }
    }
}
