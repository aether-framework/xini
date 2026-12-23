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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.ScriptSyntax;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.UseSite;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Finds the place where a file takes another {@code use} line.
 *
 * <p>That is the first active script block that stands in no condition, behind the imports it begins with. A file
 * without such a block gets a new one behind its header, because an {@code #include} may not follow a script block.
 *
 * <p>The place belongs to the file as it is. Two imports that a file without a block needs both name the same place, so
 * each brings a block of its own when they are applied together; applied one after the other they share one.
 *
 * <h2>Thread safety</h2>
 * The class has no state.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class UseSites {

    /**
     * Indentation of an item whose block shows none.
     */
    private static final String INDENT = "    ";
    /**
     * Start of a line that documents the file and belongs to the header.
     */
    private static final String FILE_DOC = "//!";

    /**
     * Prevents construction of the static helper.
     */
    private UseSites() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the place in one file.
     *
     * @param context the active query context
     * @param key the file
     * @return the place, empty for a file that runs no script or has a mistake in its header
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Optional<UseSite> find(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final ScriptSyntax syntax = Objects.requireNonNull(context, "context").get(XiniScriptQueries.SCRIPT_SYNTAX,
                Objects.requireNonNull(key, "key"));
        if (syntax.tree() == null) {
            return Optional.empty();
        }
        final SyntaxNode root = syntax.tree().root();
        final SyntaxNode header = root.child(XiniKind.HEADER.kind());
        if (header == null || isBroken(header.range().end(), syntax)) {
            return Optional.empty();
        }
        final String text = syntax.document().text();
        for (final SyntaxNode block : ScriptBlockWalk.activeBlocks(root,
                context.get(XiniModelQueries.ACTIVE_ITEMS, key), context.cancellation())) {
            final SyntaxToken brace = block.token(XiniKind.L_BRACE.kind());
            if (brace != null && !isConditional(block)) {
                return Optional.of(inBlock(block, brace, text, context.cancellation()));
            }
        }
        final SyntaxNode last = lastHeaderLine(root, header, context.cancellation());
        return last == null || isBroken(last.range().end(), syntax) ? Optional.empty()
                : Optional.of(behind(last, text, context.cancellation()));
    }

    /**
     * Reports whether the start of a file has an error.
     *
     * @param end the end of the part to look at
     * @param syntax the file
     * @return {@code true} if an error stands in front of the end
     */
    private static boolean isBroken(final int end, @NotNull final ScriptSyntax syntax) {
        for (final Diagnostic diagnostic : syntax.document().diagnostics()) {
            final Span place = diagnostic.anchorSpan();
            if (diagnostic.severity().isAtLeast(Severity.ERROR) && place != null
                    && place.start() < end) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a condition decides about a node.
     *
     * @param node the node
     * @return {@code true} if a node around it is a conditional group
     */
    private static boolean isConditional(@NotNull final SyntaxNode node) {
        for (SyntaxNode around = node.parent(); around != null; around = around.parent()) {
            if (XiniKind.of(around.kind()) == XiniKind.CONDITIONAL_GROUP) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the place in a script block, on a line of its own unless the block goes on in the same line.
     *
     * @param block the block
     * @param brace its opening brace
     * @param text the text of the file
     * @param cancellation token polled for each import
     * @return the place behind the imports that the block begins with, in front of one that is not finished
     */
    @NotNull
    private static UseSite inBlock(@NotNull final SyntaxNode block, @NotNull final SyntaxToken brace,
                                   @NotNull final String text, @NotNull final Cancellation cancellation) {
        SyntaxNode last = null;
        SyntaxNode next = null;
        final SyntaxNode body = block.child(XiniKind.SCRIPT_BODY.kind());
        for (final SyntaxNode item : body == null ? List.<SyntaxNode>of() : body.children()) {
            cancellation.checkCancelled();
            if (XiniKind.of(item.kind()) != XiniKind.USE_DECL || !isWhole(item, cancellation)) {
                next = item;
                break;
            }
            last = item;
        }
        final int start = last == null ? brace.range().end() : last.range().end();
        final int end = restOfLine(text, start);
        if (end < 0) {
            return new UseSite(start, " ", Character.isWhitespace(text.charAt(start)) ? "" : " ");
        }
        String indentation = last == null ? null : indentation(text, last.range().start());
        if (indentation == null && next != null) {
            indentation = indentation(text, next.range().start());
        }
        if (indentation == null) {
            final String outer = indentation(text, block.range().start());
            indentation = (outer == null ? "" : outer) + INDENT;
        }
        return new UseSite(end, TextFixes.terminatorAt(text, end) + indentation, "");
    }

    /**
     * Reports whether an import is written to its end.
     *
     * @param item the import
     * @param cancellation token polled for each node
     * @return {@code false} without its semicolon or with a mistake in it, because it may then go on in the next line
     */
    private static boolean isWhole(@NotNull final SyntaxNode item, @NotNull final Cancellation cancellation) {
        for (final SyntaxNode node : item.descendants()) {
            cancellation.checkCancelled();
            if (XiniKind.of(node.kind()) == XiniKind.ERROR) {
                return false;
            }
        }
        return item.token(XiniKind.SEMI.kind()) != null;
    }

    /**
     * Finds the last line that no script block may stand in front of.
     *
     * <p>A condition that also holds a key or a section is no part of the header, but its header lines still are lines
     * of a header.
     *
     * @param root the file
     * @param header its header
     * @param cancellation token polled for each line of the header and each condition of the file
     * @return the line or the condition around it, or {@code null} for a header without a line of its own
     */
    @Nullable
    private static SyntaxNode lastHeaderLine(@NotNull final SyntaxNode root, @NotNull final SyntaxNode header,
                                             @NotNull final Cancellation cancellation) {
        SyntaxNode last = null;
        for (final SyntaxNode line : header.children()) {
            if (belongsToHeader(line, cancellation)) {
                last = line;
            }
        }
        final SyntaxNode body = root.child(XiniKind.ROOT_SECTION.kind());
        for (final SyntaxNode item : body == null ? List.<SyntaxNode>of() : body.children()) {
            cancellation.checkCancelled();
            if (XiniKind.of(item.kind()) == XiniKind.CONDITIONAL_GROUP && belongsToHeader(item, cancellation)) {
                last = item;
            }
        }
        return last;
    }

    /**
     * Finds the place for a new script block behind the last line of the header.
     *
     * @param last the last line that belongs to the header
     * @param text the text of the file
     * @param cancellation token polled for each line that documents the file
     * @return the place
     */
    @NotNull
    private static UseSite behind(@NotNull final SyntaxNode last, @NotNull final String text,
                                  @NotNull final Cancellation cancellation) {
        int end = TextFixes.lineEnd(text, last.range().end());
        int next = end;
        while (next < text.length()) {
            cancellation.checkCancelled();
            final int start = skipBlanks(text, text.startsWith("\r\n", next) ? next + 2 : next + 1);
            next = TextFixes.lineEnd(text, start);
            if (text.startsWith(FILE_DOC, start)) {
                end = next;
            } else if (start < next) {
                break;
            }
        }
        final String line = TextFixes.terminatorAt(text, end);
        final int behind = end == text.length() ? end : skipBlanks(text, end + line.length());
        return new UseSite(end, line + line + "script {" + line + INDENT,
                line + "}" + (behind == TextFixes.lineEnd(text, behind) ? "" : line));
    }

    /**
     * Reports whether a node is a header line, or a condition around one.
     *
     * @param line a node of the header
     * @param cancellation token polled for each node
     * @return {@code false} for a line that may also stand behind a script block
     */
    private static boolean belongsToHeader(@NotNull final SyntaxNode line, @NotNull final Cancellation cancellation) {
        if (isHeaderDirective(line)) {
            return true;
        }
        for (final SyntaxNode node : line.descendants()) {
            cancellation.checkCancelled();
            if (isHeaderDirective(node)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a node is a directive that only a header has.
     *
     * @param node the node
     * @return {@code true} for a directive that has to stand before every script block
     */
    private static boolean isHeaderDirective(@NotNull final SyntaxNode node) {
        return switch (XiniKind.of(node.kind())) {
            case XINI_DIRECTIVE, MODULE_DIRECTIVE, INCLUDE_DIRECTIVE, SCRIPTS_DIRECTIVE, DEFINE_DIRECTIVE,
                 UNDEF_DIRECTIVE -> true;
            default -> false;
        };
    }

    /**
     * Finds the end of a line behind which nothing but comments follows.
     *
     * @param text the text of the file
     * @param start where to begin
     * @return the end of the line, or {@code -1} if something else follows, such as an item or its documentation
     */
    private static int restOfLine(@NotNull final String text, final int start) {
        final int end = TextFixes.lineEnd(text, start);
        int index = skipBlanks(text, start);
        while (index < end) {
            if (text.startsWith("//", index)) {
                return text.startsWith("///", index) ? -1 : end;
            }
            final int closed = text.startsWith("/*", index) && !text.startsWith("/**", index)
                    ? text.indexOf("*/", index + 2) : -1;
            if (closed < 0 || closed > end) {
                return -1;
            }
            index = skipBlanks(text, closed + 2);
        }
        return end;
    }

    /**
     * Reads the blanks at the start of a line.
     *
     * @param text the text of the file
     * @param offset the start of the first thing in the line
     * @return the blanks, or {@code null} if something else stands before the offset
     */
    @Nullable
    private static String indentation(@NotNull final String text, final int offset) {
        int start = offset;
        while (start > 0 && isBlank(text.charAt(start - 1))) {
            start--;
        }
        return start == 0 || text.charAt(start - 1) == '\n' || text.charAt(start - 1) == '\r'
                ? text.substring(start, offset) : null;
    }

    /**
     * Skips blanks.
     *
     * @param text the text of the file
     * @param start where to begin
     * @return the offset of the first other character, or the length of the text
     */
    private static int skipBlanks(@NotNull final String text, final int start) {
        int index = start;
        while (index < text.length() && isBlank(text.charAt(index))) {
            index++;
        }
        return index;
    }

    /**
     * Reports whether a character is a blank within a line.
     *
     * @param character the character
     * @return {@code true} for a space or a tab
     */
    private static boolean isBlank(final char character) {
        return character == ' ' || character == '\t';
    }
}
