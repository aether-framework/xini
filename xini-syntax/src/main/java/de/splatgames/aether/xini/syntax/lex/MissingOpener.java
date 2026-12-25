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

import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexMode;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Finds out whether a script region goes on behind a brace that would end it.
 *
 * <p>When a block inside a region lacks its opening brace, its closing brace has no partner and would end the region
 * too early. The region goes on when a later closing brace stands alone at the start of its line, no deeper than the
 * line that opens the region, and nothing in the file opens it. Such a brace is an error in every file, so a file
 * without a mistake is never read in another way.
 *
 * <p>The region never takes a line that can only be a line of the file, such as a section header, a key or a
 * conditional directive, and none that stands as far left as the region without beginning with a closing brace. A
 * region that begins in a conditional group keeps its first end.
 *
 * <p>One decision reads at most {@value #MAX_UNITS} UTF-16 units. A region that goes on remembers it and ends at the
 * first brace that begins its line no deeper than the region, so it is searched once. The lexer context learns how far
 * each decision read.
 *
 * <h2>Thread safety</h2>
 * The class has no state.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MissingOpener {

    /**
     * Largest number of UTF-16 units that one decision reads.
     */
    private static final int MAX_UNITS = 65_536;

    /**
     * Depth at which the search starts, so that every brace without a partner lowers it and none ends the region.
     */
    private static final int SEARCH_DEPTH = 1 << 20;

    /**
     * Prevents instances of a class that holds functions only.
     */
    private MissingOpener() {
    }

    /**
     * Decides whether a region goes on behind the closing brace that would end it, and remembers a positive answer.
     *
     * @param cx lexer context behind the brace
     * @param frame state of the region
     * @param unrecovered lexer without recovery, or {@code null} when no mistake is repaired
     * @return whether the brace belongs to a block without an opening brace
     */
    static boolean goesOn(@NotNull final LexContext cx, @NotNull final XiniMode.Script frame,
                          @Nullable final Lexer unrecovered) {
        return enters(cx, resumed(frame.region(), frame.indent()), unrecovered);
    }

    /**
     * Reports whether a closing brace is the one that ends a region that goes on behind others.
     *
     * @param cx lexer context behind the brace
     * @param frame state of the region
     * @return whether the brace is first on its line and stands no deeper than the region
     */
    static boolean ends(@NotNull final LexContext cx, @NotNull final XiniMode.Script frame) {
        return endsRegion(cx.text(), cx.tokenStart(), frame.indent());
    }

    /**
     * Decides whether a body without its opening brace follows, and enters its region when it does.
     *
     * @param cx lexer context behind the head of the item
     * @param region region of the body
     * @param frame state of the head
     * @param unrecovered lexer without recovery, or {@code null} when no mistake is repaired
     * @return whether the region was entered
     */
    static boolean opens(@NotNull final LexContext cx, @NotNull final XiniMode.Script.Region region,
                         @NotNull final XiniMode.Script frame, @Nullable final Lexer unrecovered) {
        return enters(cx, resumed(region, frame.indent()), unrecovered);
    }

    /**
     * Enters a region when its closing brace stands further down and belongs to nothing else.
     *
     * @param cx lexer context
     * @param body state of the region
     * @param unrecovered lexer without recovery, or {@code null} when no mistake is repaired
     * @return whether the region was entered
     */
    private static boolean enters(@NotNull final LexContext cx, @NotNull final XiniMode.Script body,
                                  @Nullable final Lexer unrecovered) {
        if (unrecovered == null || MissingCloser.isLeftAlone(cx) || !mayGoOn(cx, body.indent())
                || !closesLater(cx, body, unrecovered)) {
            return false;
        }
        cx.replace(body);
        return true;
    }

    /**
     * Creates the state of a region whose closing brace is known.
     *
     * @param region kind of the region
     * @param indent number of blanks before the line that opens it
     * @return state with one open brace
     */
    @NotNull
    private static XiniMode.Script resumed(@NotNull final XiniMode.Script.Region region, final int indent) {
        return new XiniMode.Script(region, 1, indent, XiniMode.Form.UNREAD, true, true);
    }

    /**
     * Tells by the next text whether a search is worth its cost.
     *
     * @param cx lexer context
     * @param indent number of blanks before the line that opens the region
     * @return whether the line goes on, or the next line stands deeper than the region or begins with a brace
     */
    private static boolean mayGoOn(@NotNull final LexContext cx, final int indent) {
        final String text = cx.text();
        final int limit = (int) Math.min(cx.rangeEnd(), (long) cx.offset() + MAX_UNITS);
        int index = cx.offset();
        int start = startsLine(text, index) ? index : -1;
        boolean found = false;
        while (index < limit) {
            final char current = text.charAt(index);
            if (current == '\n' || current == '\r') {
                start = index + 1;
            } else if (text.startsWith("//", index) || start < 0 && (current == ';' || current == '#')) {
                index = lineEnd(text, index, limit);
                continue;
            } else if (!XiniRules.isBlank(current)) {
                found = start < 0 || current == '}' || index - start > indent;
                break;
            }
            index++;
        }
        final int _ = cx.peek(index - cx.offset());
        return found;
    }

    /**
     * Searches the brace that ends the region and proves that the lines of a file do not open it.
     *
     * @param cx lexer context
     * @param frame state of the region
     * @param unrecovered lexer without recovery
     * @return whether the brace exists
     */
    private static boolean closesLater(@NotNull final LexContext cx, @NotNull final XiniMode.Script frame,
                                       @NotNull final Lexer unrecovered) {
        final LexMode before = cx.mode();
        cx.replace(new XiniMode.Script(frame.region(), SEARCH_DEPTH, frame.indent()));
        final ModeStack modes = cx.modes();
        cx.replace(before);
        final TokenStream rest = Tokenizer.stream(cx.unit(), cx.vocabulary(), unrecovered, LexOptions.defaults()
                .withRange(cx.offset(), cx.rangeEnd()).withInitialModes(modes).withoutStates());
        int closer = -1;
        int read = cx.offset();
        while (closer < 0 && read - cx.offset() <= MAX_UNITS && rest.advance()) {
            read = rest.end();
            final XiniKind kind = XiniKind.of(rest.kind());
            if (kind == XiniKind.NEWLINE) {
                if (leavesRegion(cx, read, frame.indent())) {
                    break;
                }
            } else if (kind == XiniKind.R_BRACE && rest.modes().depth() == modes.depth()
                    && rest.modes().top() instanceof final XiniMode.Script now && now.depth() <= SEARCH_DEPTH
                    && endsRegion(cx.text(), rest.start(), frame.indent())) {
                closer = rest.start();
            }
        }
        final int _ = cx.peek(read - cx.offset());
        return closer >= 0 && isStray(cx, closer, unrecovered) && !MissingCloser.meetsFile(cx, frame, closer);
    }

    /**
     * Reports whether a line stands outside the region.
     *
     * @param cx lexer context
     * @param start start of the line
     * @param indent number of blanks before the line that opens the region
     * @return whether the line has text that stands no deeper than the region and begins with no closing brace
     */
    private static boolean leavesRegion(@NotNull final LexContext cx, final int start, final int indent) {
        final String text = cx.text();
        int index = start;
        while (index < cx.rangeEnd() && XiniRules.isBlank(text.charAt(index))) {
            index++;
        }
        return index < cx.rangeEnd() && index - start <= indent && "\r\n}".indexOf(text.charAt(index)) < 0
                && !text.startsWith("//", index);
    }

    /**
     * Reports whether a closing brace has no opener when the lines before it are read as lines of the file.
     *
     * @param cx lexer context
     * @param closer offset of the brace
     * @param unrecovered lexer without recovery
     * @return whether the brace is an error where the region has ended
     */
    private static boolean isStray(@NotNull final LexContext cx, final int closer, @NotNull final Lexer unrecovered) {
        final String text = cx.text();
        int start = cx.offset();
        if (!startsLine(text, start)) {
            start = lineEnd(text, start, closer);
            start = Math.min(closer, start + (text.startsWith("\r\n", start) ? 2 : 1));
        }
        final TokenStream lines = Tokenizer.stream(cx.unit(), cx.vocabulary(), unrecovered, LexOptions.defaults()
                .withRange(start, cx.rangeEnd()).withInitialModes(ModeStack.of(new XiniMode.Line(false)))
                .withoutStates());
        while (lines.advance()) {
            if (lines.end() > closer) {
                final int _ = cx.peek(lines.end() - cx.offset());
                final XiniKind kind = XiniKind.of(lines.kind());
                return lines.start() == closer && kind != XiniKind.R_BRACE && kind != XiniKind.SCRIPT_CLOSE
                        && kind != XiniKind.INTERPOLATION_CLOSE;
            }
        }
        return false;
    }

    /**
     * Reports whether a closing brace stands where the one of the region stands.
     *
     * @param text complete source text
     * @param closer offset of the brace
     * @param indent number of blanks before the line that opens the region
     * @return whether the brace is first on its line and stands no deeper than the region
     */
    private static boolean endsRegion(@NotNull final String text, final int closer, final int indent) {
        int start = closer;
        while (start > 0 && closer - start <= indent && XiniRules.isBlank(text.charAt(start - 1))) {
            start--;
        }
        return closer - start <= indent && startsLine(text, start);
    }

    /**
     * Reports whether an offset is the start of a line.
     *
     * @param text complete source text
     * @param offset offset to test
     * @return whether nothing stands before it on its line
     */
    private static boolean startsLine(@NotNull final String text, final int offset) {
        return offset == 0 || text.charAt(offset - 1) == '\n' || text.charAt(offset - 1) == '\r';
    }

    /**
     * Finds the end of a line.
     *
     * @param text complete source text
     * @param start offset in the line
     * @param limit offset at which the search ends
     * @return offset of the line terminator, or {@code limit}
     */
    private static int lineEnd(@NotNull final String text, final int start, final int limit) {
        int index = start;
        while (index < limit && text.charAt(index) != '\n' && text.charAt(index) != '\r') {
            index++;
        }
        return index;
    }
}
