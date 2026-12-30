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
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

/**
 * Finds the end of the name behind a caret.
 *
 * <p>What belongs to a name depends on its place: a key may have a hyphen, the name of a section may have blanks, and
 * in a script a hyphen is an operator. The language server follows the same rules for the text its items replace.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniWordEnd {

    /**
     * Characters that end a key.
     */
    @NotNull
    private static final String KEY_ENDS = " \t=:.'\"[](){},;#";

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniWordEnd() {
    }

    /**
     * Finds the end of the name that an accepted item continues.
     *
     * @param editor editor with XINI
     * @param start start of the item
     * @param tail offset behind the item
     * @param item text of the item
     * @return the offset behind the name, at least {@code tail}
     */
    static int of(@NotNull final Editor editor, final int start, final int tail, @NotNull final String item) {
        final Document document = editor.getDocument();
        final CharSequence text = document.getCharsSequence();
        final int end = document.getLineEndOffset(document.getLineNumber(tail));
        if (isInScript(editor, start)) {
            // Only a modifier has a hyphen there.
            return identifierEnd(text, tail, end, item.indexOf('-') >= 0 ? "-" : "");
        }
        final int line = document.getLineStartOffset(document.getLineNumber(start));
        final int first = CharArrayUtil.shiftForward(text, line, start, XiniTypingContext.BLANKS);
        if (text.charAt(first) == '#') {
            return first == start ? directiveEnd(text, tail, end) : argumentEnd(text, first, start, tail, end);
        }
        return switch (partAt(text, first, start)) {
            case SECTION -> sectionEnd(text, line, tail, end);
            case KEY -> {
                int last = tail;
                while (last < end && KEY_ENDS.indexOf(text.charAt(last)) < 0) {
                    last++;
                }
                yield last;
            }
            case TYPE -> {
                final int last = identifierEnd(text, tail, end, ".");
                yield last > tail && item.indexOf(':') < 0 && CharArrayUtil.regionMatches(text, last, "::")
                        ? identifierEnd(text, last + 2, end, ".") : last;
            }
            case VALUE -> letterEnd(text, tail, end);
        };
    }

    /**
     * Reports whether an offset lies in a script.
     *
     * @param editor editor with XINI
     * @param offset offset in the text
     * @return {@code true} behind a curly bracket that is open there
     */
    static boolean isInScript(@NotNull final Editor editor, final int offset) {
        return XiniTypingContext.outermostOpener(editor, offset, XiniKind.R_BRACE) >= 0;
    }

    /**
     * Tells the part of a line without a directive in which an item starts.
     *
     * @param text the text
     * @param first first character of the line that is no blank
     * @param start start of the item
     * @return the part
     */
    @NotNull
    private static Part partAt(@NotNull final CharSequence text, final int first, final int start) {
        Part part = Part.KEY;
        char quote = 0;
        int depth = 0;
        for (int index = first; index < start; index++) {
            final char current = text.charAt(index);
            if (quote != 0) {
                quote = current == quote ? 0 : quote;
            } else if (current == '\'' || current == '"') {
                quote = current;
            } else if (current == '(') {
                depth++;
            } else if (current == ')') {
                depth--;
            } else if (depth > 0) {
                // The message of a modifier says nothing about the line.
                continue;
            } else if (current == '[' && part == Part.KEY) {
                return Part.SECTION;
            } else if (current == '=') {
                return Part.VALUE;
            } else if (current == ':') {
                part = Part.TYPE;
            }
        }
        return part;
    }

    /**
     * Finds the end of a part of a section's name.
     *
     * @param text the text
     * @param line start of the line
     * @param from offset to start at
     * @param end end of the line
     * @return the offset behind the name, without the blanks that follow it
     */
    private static int sectionEnd(@NotNull final CharSequence text, final int line, final int from, final int end) {
        int last = from;
        while (last < end && ".]'\"".indexOf(text.charAt(last)) < 0 && !isComment(text, line, last)) {
            last++;
        }
        return withoutBlanks(text, from, last);
    }

    /**
     * Finds the end of the name of a directive.
     *
     * @param text the text
     * @param from offset to start at
     * @param end end of the line
     * @return the offset behind its letters and the question mark
     */
    private static int directiveEnd(@NotNull final CharSequence text, final int from, final int end) {
        final int last = letterEnd(text, from, end);
        return last < end && text.charAt(last) == '?' ? last + 1 : last;
    }

    /**
     * Finds the end of a word behind the name of a directive.
     *
     * @param text the text
     * @param hash start of the directive
     * @param start start of the item
     * @param from offset to start at
     * @param end end of the line
     * @return the offset behind the part of a path, the symbol or the word
     */
    private static int argumentEnd(@NotNull final CharSequence text, final int hash, final int start, final int from,
                                   final int end) {
        final int nameEnd = directiveEnd(text, hash + 1, start);
        final String name = text.subSequence(hash, nameEnd).toString();
        if (name.equals("#if") || name.equals("#elif")) {
            return identifierEnd(text, from, end, ".");
        }
        int last = from;
        if (!name.startsWith("#include")) {
            while (last < end && " \t;".indexOf(text.charAt(last)) < 0) {
                last++;
            }
            return last;
        }
        final int open = CharArrayUtil.shiftForward(text, nameEnd, start, XiniTypingContext.BLANKS);
        final char quote = text.charAt(open);
        final int close = CharArrayUtil.indexOf(text, String.valueOf(quote), from, end);
        while (last < end && text.charAt(last) != '/' && last != close
                && (close >= 0 || !isComment(text, hash, last))) {
            last++;
        }
        return close >= 0 || last < end && text.charAt(last) == '/' ? last : withoutBlanks(text, from, last);
    }

    /**
     * Finds the end of a word of letters.
     *
     * @param text the text
     * @param from offset to start at
     * @param end end of the line
     * @return the offset behind the letters
     */
    private static int letterEnd(@NotNull final CharSequence text, final int from, final int end) {
        int last = from;
        while (last < end && (text.charAt(last) >= 'a' && text.charAt(last) <= 'z'
                || text.charAt(last) >= 'A' && text.charAt(last) <= 'Z')) {
            last++;
        }
        return last;
    }

    /**
     * Finds the end of an identifier.
     *
     * @param text the text
     * @param from offset to start at
     * @param end end of the line
     * @param more characters that belong to it as well
     * @return the offset behind it
     */
    private static int identifierEnd(@NotNull final CharSequence text, final int from, final int end,
                                     @NotNull final String more) {
        int last = from;
        while (last < end) {
            final int point = Character.codePointAt(text, last);
            if (!Character.isUnicodeIdentifierPart(point) && more.indexOf(point) < 0) {
                break;
            }
            last += Character.charCount(point);
        }
        return last;
    }

    /**
     * Reports whether a comment starts at an offset.
     *
     * @param text the text
     * @param line start of the line
     * @param offset offset in the line
     * @return {@code true} for a comment sign behind a blank
     */
    private static boolean isComment(@NotNull final CharSequence text, final int line, final int offset) {
        return offset > line && (text.charAt(offset) == ';' || text.charAt(offset) == '#')
                && XiniTypingContext.BLANKS.indexOf(text.charAt(offset - 1)) >= 0;
    }

    /**
     * Leaves out the blanks at the end of a name.
     *
     * @param text the text
     * @param from lowest possible result
     * @param to offset behind the name and its blanks
     * @return the offset behind the name
     */
    private static int withoutBlanks(@NotNull final CharSequence text, final int from, final int to) {
        return Math.max(from, CharArrayUtil.shiftBackward(text, from, to - 1, XiniTypingContext.BLANKS) + 1);
    }

    /**
     * Parts of a line that is no directive.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Part {

        /**
         * The header of a section.
         */
        SECTION,

        /**
         * The modifiers and the key.
         */
        KEY,

        /**
         * The type of a key.
         */
        TYPE,

        /**
         * The value.
         */
        VALUE
    }
}
