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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Place of a new {@code use} for a name that the file does not import yet.
 *
 * <p>The place always lies before the caret, because an editor may ignore a change behind the text that it completes.
 * It is behind the last {@code use} there, else at the start of a script block, else in a block of its own behind the
 * header and the includes. A block in a conditional branch counts only for a caret in the same branch.
 *
 * @param offset where the text goes
 * @param before the text before the {@code use}
 * @param after the text behind it
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
record ImportPlace(int offset, @NotNull String before, @NotNull String after) {

    /**
     * Indentation of an item in a block that has none yet.
     */
    @NotNull
    private static final String INDENT = "    ";

    /**
     * Finds the place in the file of a caret.
     *
     * @param at the caret
     * @param part the part of the file that holds the script of the caret
     * @param start the start of the word under the caret
     * @return the place
     */
    @NotNull
    static ImportPlace of(@NotNull final LoadedCaret at, @NotNull final SyntaxNode part, final int start) {
        final String text = at.document().text();
        final String line = text.contains("\r\n") ? "\r\n" : "\n";
        int last = -1;
        final ScriptItems items = at.own(XiniScriptQueries.SCRIPT_ITEMS);
        for (final ScriptItems.UseItem use : items.uses()) {
            last = Math.max(last, end(at, use.span(), start));
        }
        for (final ScriptItems.PreludeUse use : items.preludeUses()) {
            last = Math.max(last, end(at, use.span(), start));
        }
        if (last >= 0) {
            final int first = lineStart(text, last);
            final String indent = blanks(text, first);
            return text.startsWith("use", first + indent.length())
                    ? new ImportPlace(commentEnd(text, last, start), line + indent, "")
                    : new ImportPlace(last, " ", "");
        }
        final SyntaxNode block = is(part, XiniKind.SCRIPT_BLOCK) ? part : firstBlock(at, start);
        final SyntaxToken open = block == null ? null : open(block);
        if (open != null && open.range().end() <= start) {
            final int offset = open.range().end();
            int next = offset;
            while (next < text.length() && Character.isWhitespace(text.charAt(next))) {
                next++;
            }
            final int content = lineStart(text, next);
            if (content <= offset) {
                return new ImportPlace(offset, " ", "");
            }
            final String indent = text.startsWith("}", next)
                    ? blanks(text, lineStart(text, block.range().start())) + INDENT : blanks(text, content);
            return new ImportPlace(offset, line + indent, "");
        }
        final int offset = headerEnd(at, part.range().start());
        final boolean ended = offset == 0 || text.charAt(offset - 1) == '\n';
        return new ImportPlace(offset, (ended ? "" : line) + line + "script {" + line + INDENT, line + "}" + line);
    }

    /**
     * Writes the change that imports a name.
     *
     * @param module the module
     * @param name the name of the item
     * @return the change
     */
    @NotNull
    TextReplacement edit(@NotNull final String module, @NotNull final String name) {
        return new TextReplacement(TextRange.empty(this.offset),
                this.before + "use " + module + DeclaredItems.SEPARATOR + name + ";" + this.after);
    }

    /**
     * Returns the end of a {@code use} that the new one can follow.
     *
     * @param at the caret
     * @param use the span of the {@code use}
     * @param start the start of the word under the caret
     * @return the offset behind its semicolon, or -1 when it ends behind the caret or in another branch
     */
    private static int end(@NotNull final LoadedCaret at, @NotNull final Span use, final int start) {
        final String text = at.document().text();
        int end = use.end();
        if (end > start || !isShared(at, use.start())) {
            return -1;
        }
        if (text.charAt(end - 1) != ';') {
            while (end < start && Character.isWhitespace(text.charAt(end))) {
                end++;
            }
            end = end < start && text.charAt(end) == ';' ? end + 1 : -1;
        }
        return end;
    }

    /**
     * Moves an offset behind a comment on the rest of its line.
     *
     * @param text the text of the file
     * @param offset the offset behind a {@code use}
     * @param limit the start of the word under the caret
     * @return the end of the line when only a comment follows, else the offset
     */
    private static int commentEnd(@NotNull final String text, final int offset, final int limit) {
        int comment = offset;
        while (comment < limit && (text.charAt(comment) == ' ' || text.charAt(comment) == '\t')) {
            comment++;
        }
        int end = comment;
        while (end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r') {
            end++;
        }
        return text.startsWith("//", comment) && end <= limit ? end : offset;
    }

    /**
     * Reports whether the branch that holds an offset also holds the caret.
     *
     * @param at the caret
     * @param offset the offset
     * @return whether no conditional group lies around the offset that does not lie around the caret
     */
    private static boolean isShared(@NotNull final LoadedCaret at, final int offset) {
        final SyntaxToken token = at.document().syntax().root().tokenAtOffset(offset).right();
        for (SyntaxNode node = token == null ? null : token.parent(); node != null; node = node.parent()) {
            if (is(node, XiniKind.CONDITIONAL_GROUP) && !node.range().contains(at.offset())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Finds the first script block before the caret that is in force together with it.
     *
     * @param at the caret
     * @param start the start of the word under the caret
     * @return the block, or {@code null} when there is none
     */
    @Nullable
    private static SyntaxNode firstBlock(@NotNull final LoadedCaret at, final int start) {
        final Deque<SyntaxNode> open = new ArrayDeque<>();
        open.push(at.document().syntax().root());
        while (!open.isEmpty()) {
            at.context().cancellation().checkCancelled();
            final SyntaxNode node = open.pop();
            if (is(node, XiniKind.SCRIPT_BLOCK)) {
                if (at.isInForce(node.range().start())) {
                    return node;
                }
                continue;
            }
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                if (node.element(index) instanceof final SyntaxNode child && child.range().start() < start
                        && !is(child, XiniKind.ENTRY) && !is(child, XiniKind.FN_ITEM)
                        && (!is(child, XiniKind.CONDITIONAL_GROUP) || child.range().contains(at.offset()))) {
                    open.push(child);
                }
            }
        }
        return null;
    }

    /**
     * Finds the brace that opens a script block.
     *
     * @param block the block
     * @return the brace, or {@code null} while it is missing
     */
    @Nullable
    private static SyntaxToken open(@NotNull final SyntaxNode block) {
        SyntaxToken token = block.firstToken();
        while (token != null && token.range().start() < block.range().end()) {
            if (is(token, XiniKind.SCRIPT_OPEN) || is(token, XiniKind.L_BRACE)) {
                return token;
            }
            token = token.nextToken();
        }
        return null;
    }

    /**
     * Finds the line behind the header and the last {@code #include}.
     *
     * @param at the caret
     * @param limit the start of the part that holds the caret
     * @return the start of that line
     */
    private static int headerEnd(@NotNull final LoadedCaret at, final int limit) {
        int end = 0;
        final Deque<SyntaxNode> open = new ArrayDeque<>();
        open.push(at.document().syntax().root());
        while (!open.isEmpty()) {
            at.context().cancellation().checkCancelled();
            final SyntaxNode node = open.pop();
            for (int index = 0; index < node.elementCount(); index++) {
                if (!(node.element(index) instanceof final SyntaxNode child) || child.range().start() >= limit
                        || is(child, XiniKind.ENTRY) || is(child, XiniKind.SCRIPT_BLOCK)
                        || is(child, XiniKind.FN_ITEM)) {
                    continue;
                }
                if (is(child, XiniKind.HEADER) || is(child, XiniKind.INCLUDE_DIRECTIVE)) {
                    end = Math.max(end, groupEnd(child));
                } else {
                    open.push(child);
                }
            }
        }
        final String text = at.document().text();
        while (end > 0 && end < text.length() && text.charAt(end - 1) != '\n') {
            end++;
        }
        return Math.min(end, lineStart(text, limit));
    }

    /**
     * Returns the end of a directive, or of the outermost conditional group around it.
     *
     * @param directive the directive
     * @return the end
     */
    private static int groupEnd(@NotNull final SyntaxNode directive) {
        int end = directive.range().end();
        for (SyntaxNode node = directive.parent(); node != null; node = node.parent()) {
            if (is(node, XiniKind.CONDITIONAL_GROUP)) {
                end = node.range().end();
            }
        }
        return end;
    }

    /**
     * Finds the start of a line.
     *
     * @param text the text of the file
     * @param offset an offset in the line
     * @return the offset of its first character
     */
    private static int lineStart(@NotNull final String text, final int offset) {
        return text.lastIndexOf('\n', offset - 1) + 1;
    }

    /**
     * Reads the indentation of a line.
     *
     * @param text the text of the file
     * @param start the start of the line
     * @return its blanks and tabs
     */
    @NotNull
    private static String blanks(@NotNull final String text, final int start) {
        int end = start;
        while (end < text.length() && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
            end++;
        }
        return text.substring(start, end);
    }

    /**
     * Reports whether a part of the tree has a kind.
     *
     * @param element the part
     * @param kind the kind
     * @return whether it has the kind
     */
    private static boolean is(@NotNull final SyntaxElement element, @NotNull final XiniKind kind) {
        return XiniKind.of(element.kind()) == kind;
    }
}
