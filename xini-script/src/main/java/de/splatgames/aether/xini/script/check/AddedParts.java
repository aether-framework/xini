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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Writes further parts into a list in braces, such as the fields of a struct literal or the arms of a {@code match},
 * and keeps the layout that the author chose.
 *
 * <p>Parts on lines of their own get lines of their own with the same indentation. The last part ends with a comma
 * if the last one did before.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class AddedParts {

    /**
     * Indentation of the first part of a list whose braces stand on different lines.
     */
    private static final String INDENTATION = "    ";

    /**
     * Prevents construction of the static helper.
     */
    private AddedParts() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the edits that add parts behind the last one.
     *
     * @param list the node that holds the braces
     * @param last the last part, or {@code null} for an empty list
     * @param parts the source of the new parts, at least one
     * @return the edits, or {@code null} without both braces
     * @throws NullPointerException if {@code list} or {@code parts} is {@code null}
     */
    static TextEdit @Nullable [] edits(@NotNull final SyntaxNode list, @Nullable final SyntaxNode last,
                                       @NotNull final List<String> parts) {
        final SyntaxToken open = list.token(XiniKind.L_BRACE.kind());
        final SyntaxToken close = list.token(XiniKind.R_BRACE.kind());
        if (open == null || close == null) {
            return null;
        }
        final String text = list.tree().text();
        return last == null ? into(text, open.span(), close.span(), parts)
                : behind(text, last, comma(list, last), close.span().start(), parts);
    }

    /**
     * Fills an empty list.
     *
     * @param text the text of the file
     * @param open the opening brace
     * @param close the closing brace
     * @param parts the new parts
     * @return the edits
     */
    @NotNull
    private static TextEdit[] into(@NotNull final String text, @NotNull final Span open, @NotNull final Span close,
                                   @NotNull final List<String> parts) {
        final String inner = text.substring(open.end(), close.start());
        final boolean lines = inner.indexOf('\n') >= 0 || inner.indexOf('\r') >= 0;
        final String row = String.join(", ", parts);
        if (!inner.isBlank()) {
            // a comment stands there
            final String space = Character.isWhitespace(inner.charAt(inner.length() - 1)) ? "" : " ";
            return new TextEdit[] {TextEdit.insert(close.unit(), close.start(), space + row + " ")};
        }
        if (!lines) {
            return new TextEdit[] {TextEdit.replace(Span.of(open.unit(), open.end(), close.start()), " " + row + " ")};
        }
        final String end = TextFixes.terminatorAt(text, open.end());
        final String outer = blanksBefore(text, close.start());
        final String indentation = end + (outer == null ? "" : outer) + INDENTATION;
        return new TextEdit[] {TextEdit.replace(Span.of(open.unit(), open.end(), close.start()),
                indentation + String.join("," + indentation, parts) + "," + end + (outer == null ? "" : outer))};
    }

    /**
     * Adds parts behind the last one.
     *
     * @param text the text of the file
     * @param last the last part
     * @param comma the end of the comma behind it, or {@code -1}
     * @param close the start of the closing brace
     * @param parts the new parts
     * @return the edits
     */
    @NotNull
    private static TextEdit[] behind(@NotNull final String text, @NotNull final SyntaxNode last, final int comma,
                                     final int close, @NotNull final List<String> parts) {
        final Span span = last.span();
        final int end = comma < 0 ? span.end() : comma;
        final String blanks = blanksBefore(text, span.start());
        int place = end;
        int next = end;
        boolean isLine = false;
        while (next < close) {
            // a comment behind the last part belongs to it
            if (text.charAt(next) == ' ' || text.charAt(next) == '\t') {
                next++;
            } else if (text.startsWith("//", next) || text.startsWith("/*", next)) {
                isLine = text.startsWith("//", next);
                next = isLine ? TextFixes.lineEnd(text, next) : commentEnd(text, next);
                place = next;
            } else {
                break;
            }
        }
        if (blanks != null && next < close && (text.charAt(next) == '\n' || text.charAt(next) == '\r')) {
            place = next;
        }
        final String indentation = blanks == null && isLine ? lineBlanks(text, span.start()) + INDENTATION : blanks;
        final String between = indentation == null ? " " : TextFixes.terminatorAt(text, span.start()) + indentation;
        final String added = between + String.join("," + between, parts) + (comma < 0 ? "" : ",");
        if (comma >= 0) {
            return new TextEdit[] {TextEdit.insert(span.unit(), place, added)};
        }
        return place == end ? new TextEdit[] {TextEdit.insert(span.unit(), end, "," + added)}
                : new TextEdit[] {TextEdit.insert(span.unit(), end, ","), TextEdit.insert(span.unit(), place, added)};
    }

    /**
     * Finds the end of a comment between slashes and stars, which can hold others.
     *
     * @param text the text of the file
     * @param start the start of the comment
     * @return the offset behind it, or the end of the text when it has none
     */
    private static int commentEnd(@NotNull final String text, final int start) {
        int depth = 1;
        int next = start + 2;
        while (next < text.length() && depth > 0) {
            final boolean isOpen = text.startsWith("/*", next);
            final boolean isEnd = text.startsWith("*/", next);
            depth += isOpen ? 1 : isEnd ? -1 : 0;
            next += isOpen || isEnd ? 2 : 1;
        }
        return next;
    }

    /**
     * Finds the blanks that begin the line of a place.
     *
     * @param text the text of the file
     * @param offset the place
     * @return the blanks
     */
    @NotNull
    private static String lineBlanks(@NotNull final String text, final int offset) {
        int start = offset;
        while (start > 0 && text.charAt(start - 1) != '\n' && text.charAt(start - 1) != '\r') {
            start--;
        }
        int end = start;
        while (end < offset && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
            end++;
        }
        return text.substring(start, end);
    }

    /**
     * Finds the comma behind the last part, which belongs to the part or to the list.
     *
     * @param list the node that holds the braces
     * @param last the last part
     * @return the end of the comma, or {@code -1}
     */
    private static int comma(@NotNull final SyntaxNode list, @NotNull final SyntaxNode last) {
        final SyntaxToken own = last.lastToken();
        if (own != null && own.kind().equals(XiniKind.COMMA.kind())) {
            return own.span().end();
        }
        for (final SyntaxToken token : list.tokens()) {
            if (token.kind().equals(XiniKind.COMMA.kind()) && token.span().start() >= last.span().end()) {
                return token.span().end();
            }
        }
        return -1;
    }

    /**
     * Finds the blanks between the start of a line and a place.
     *
     * @param text the text of the file
     * @param offset the place
     * @return the blanks, or {@code null} if something else stands before the place in its line
     */
    @Nullable
    private static String blanksBefore(@NotNull final String text, final int offset) {
        int start = offset;
        while (start > 0 && (text.charAt(start - 1) == ' ' || text.charAt(start - 1) == '\t')) {
            start--;
        }
        return start == 0 || text.charAt(start - 1) == '\n' || text.charAt(start - 1) == '\r'
                ? text.substring(start, offset) : null;
    }
}
