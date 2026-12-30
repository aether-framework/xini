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
import de.splatgames.aether.xini.syntax.internal.DirectiveNames;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the line before which a list, map or script region without its closing bracket ends.
 *
 * <p>One forgotten bracket must not swallow the rest of the file. At each line terminator inside an open form this
 * class reads the next lines and decides whether they can still belong to the form. A form ends early only when its
 * closing bracket is missing up to the end of the file. A form that closes is never cut, whatever its lines look like.
 *
 * <p>A line counts only when it stands as far left as the line that opens the form, or further left. Text that is
 * indented more belongs to the form. Where the next line does not decide, the lines after it do, and where nothing
 * decides, the form goes on and the next line terminator asks again.
 *
 * <p>A form that begins in a conditional group, or in which a conditional directive stands, never ends early at a line
 * of the file. The rest of such a file would otherwise move out of a group that is left out. A list or map of a group
 * that never closes ends before the next branch or the {@code #endif} of a group, so that it takes no directive of
 * the file with it.
 *
 * <p>One decision reads at most {@value #MAX_LINES} lines and {@value #MAX_UNITS} UTF-16 units. The form remembers how
 * many of them belong to it, so no line is read again for each line above it. Only when they look like lines of the
 * file, the rest of the form is scanned without recovery, once: a form that closes remembers it, and a form that does
 * not close ends. At most {@value #MAX_CUTS} forms of a file end early, so a file with many open
 * brackets takes linear time. The lexer context learns how far each decision read.
 *
 * <h2>Thread safety</h2>
 * An instance serves one decision and is confined to its thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MissingCloser {

    /**
     * Largest number of lines that one decision reads.
     */
    private static final int MAX_LINES = 64;

    /**
     * Largest number of UTF-16 units that one decision reads.
     */
    private static final int MAX_UNITS = 8_192;

    /**
     * Largest number of forms of one file that end early, because each of them is scanned to the end of the file.
     */
    private static final int MAX_CUTS = 32;

    /**
     * Largest number of frames below which a form can end early, because each frame scans the text in it again.
     */
    private static final int MAX_FRAMES = 8;

    /**
     * Section header that stands alone on its line, with its modifiers.
     */
    @NotNull
    private static final Pattern HEADER = Pattern.compile(
            "(?:[\\p{L}\\p{N}_-]++(?:\\([^()]*+\\))?[ \\t]++)*+\\[[^\\[\\],=]+][ \\t]*(?:[;#].*)?");

    /**
     * Start of a script block, with the text behind its bracket.
     */
    @NotNull
    private static final Pattern SCRIPT = Pattern.compile("script[ \\t]*\\{(.*)");

    /**
     * Start of a function of the file, with its modifiers.
     */
    @NotNull
    private static final Pattern FUNCTION = Pattern.compile(
            "(?:[\\p{L}\\p{N}_-]++(?:\\([^()]*+\\))?[ \\t]++)*?fn[ \\t]+[\\p{L}\\p{N}_]+[ \\t]*\\(.*");

    /**
     * Start of a check or of a unit declaration.
     */
    @NotNull
    private static final Pattern DECLARATION = Pattern.compile(
            "check[ \\t]+[\\p{L}\\p{N}_]+[ \\t]*=(?!=).*|(?:pub[ \\t]+)?unit[ \\t]+[\\p{L}\\p{N}_-]+[ \\t]*[:{].*");

    /**
     * Key up to its equals sign: the words before the name, and the name with its type.
     */
    @NotNull
    private static final Pattern KEY = Pattern.compile(
            "((?:[\\p{L}\\p{N}_-]++(?:\\([^()]*+\\))?[ \\t]++(?![.:=]))*+)"
                    + "(?!-)(?:[\\p{L}\\p{N}_.-]++|\"[^\"]*+\"|'[^']*+')++[ \\t]*+(?::[^=;#]*+)?=(?![=>])");

    /**
     * First word of a line.
     */
    @NotNull
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_][\\p{L}\\p{N}_-]*+");

    /**
     * Comment of the file behind a semicolon, as opposed to the end of a statement and the text after it.
     */
    @NotNull
    private static final Pattern NOTE = Pattern.compile(
            ";[ \\t]*([\\p{L}\\p{N}_-]+)(?:(?!/\\*|\"\"\"|''')[^\\r\\n])*?(?<![;{}(,=)\\[])[ \\t]*");

    /**
     * Words that begin an item of a script.
     */
    @NotNull
    private static final Set<String> ITEMS = Set.of("fn", "struct", "enum", "impl", "const", "type", "use", "extern",
            "pub");

    /**
     * Last characters of a line behind which an expression goes on in the next line.
     */
    private static final String GOES_ON = "+-*/%<>=&|^!?.,:([{~@\\";

    /**
     * What a line looks like when it is read as a line of the file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Shape {

        /**
         * Text that can stand in the open form.
         */
        OTHER,
        /**
         * Text that is an error in the open form, whatever follows.
         */
        FOREIGN,
        /**
         * Start of a script block, which only an item in it confirms.
         */
        SCRIPT,
        /**
         * Section header or key that is complete at the end of its line or value.
         */
        COMPLETE,
        /**
         * Key whose value may go on in the next line.
         */
        OPEN
    }

    /**
     * Whole text of the source.
     */
    @NotNull
    private final String text;

    /**
     * Exclusive end of the text that the decision may read.
     */
    private final int end;

    /**
     * Whether {@link #end} is the end of the file.
     */
    private final boolean complete;

    /**
     * Whether the form is a script region rather than a list, map or unit list.
     */
    private final boolean script;

    /**
     * Whether the form holds items, so that a function in it is no error.
     */
    private final boolean items;

    /**
     * Largest number of blanks before a line that can end the form.
     */
    private final int indent;

    /**
     * Offset of the next character to read.
     */
    private int position;

    /**
     * Number of lines read so far.
     */
    private int lines;

    /**
     * Number of lines read before the one that did not decide.
     */
    private int passed;

    /**
     * Offset of the last character of the value read last that is neither a blank nor in a comment, or {@code -1}.
     */
    private int last;

    /**
     * Creates the reader of one decision.
     *
     * @param cx lexer context behind the line terminator
     * @param frame state of the form
     * @param units largest number of UTF-16 units to read
     */
    private MissingCloser(@NotNull final LexContext cx, @NotNull final XiniMode.Form frame, final int units) {
        this.text = cx.text();
        this.position = cx.offset();
        this.end = (int) Math.min(cx.rangeEnd(), (long) cx.offset() + units);
        this.complete = this.end == cx.rangeEnd();
        this.script = frame instanceof XiniMode.Script;
        this.items = frame instanceof final XiniMode.Script region && region.region() == XiniMode.Script.Region.ITEMS;
        this.indent = frame.indent();
    }

    /**
     * Reports whether an open form ends before the next line.
     *
     * @param cx lexer context behind the line terminator
     * @param frame state of the form
     * @param unrecovered lexer without recovery, or {@code null} when no form ends early
     * @return whether the form never closes and the next line can only be a line of the file
     */
    static boolean before(@NotNull final LexContext cx, @NotNull final XiniMode.Form frame,
                          @Nullable final Lexer unrecovered) {
        if (unrecovered == null) {
            return false;
        }
        int blanks = 0;
        while (isBlank(cx.peek(blanks))) {
            blanks++;
        }
        final int next = cx.peek(blanks);
        if (frame instanceof XiniMode.Composite && isInGroup(cx)) {
            return next == '#' && endsBeforeDirective(cx, frame, blanks, unrecovered);
        }
        if (next == '#' && settles(cx, blanks) || frame.closes()) {
            return false;
        }
        if (frame.passed() > 0) {
            cx.replace(frame.withPassed(frame.passed() - 1));
            return false;
        }
        if (blanks > frame.indent() || next < 0 || next == '\n' || next == '\r') {
            return false;
        }
        if (frame.passed() < 0 && (isLeftAlone(cx) || closesPlainly(cx, frame))) {
            cx.replace(frame.closing());
            return false;
        }
        final MissingCloser reader = new MissingCloser(cx, frame, MAX_UNITS);
        if (!decide(cx, reader)) {
            cx.replace(frame.withPassed(Math.max(0, reader.passed - 1)));
            return false;
        }
        if (closes(cx, unrecovered)) {
            cx.replace(frame.closing());
            return false;
        }
        return true;
    }

    /**
     * Reports whether a list or map of a conditional group ends before the next line, which starts with a number sign.
     *
     * <p>It does when the line begins another branch of a group or ends a group, and the form does not close further
     * down. A form that closes is remembered, so it is scanned once.
     *
     * @param cx lexer context behind the line terminator
     * @param frame state of the form
     * @param blanks number of blanks before the number sign of the line
     * @param unrecovered lexer without recovery
     * @return whether the form ends here
     */
    private static boolean endsBeforeDirective(@NotNull final LexContext cx, @NotNull final XiniMode.Form frame,
                                               final int blanks, @NotNull final Lexer unrecovered) {
        if (frame.closes() || isExhausted(cx)
                || !DirectiveNames.isBranchOrCloser(directiveAt(cx, blanks))) {
            return false;
        }
        if (closes(cx, unrecovered)) {
            cx.replace(frame.closing());
            return false;
        }
        return true;
    }

    /**
     * Reports whether the innermost open form began in a conditional group.
     *
     * @param cx lexer context in the form
     * @return whether a group is open
     */
    private static boolean isInGroup(@NotNull final LexContext cx) {
        return cx.modes().frames().getFirst() instanceof final XiniMode.Line line && line.groups() > 0;
    }

    /**
     * Reports whether no further form may end early, so that a file with many open brackets takes linear time.
     *
     * @param cx lexer context in the form
     * @return whether the form is too deep or follows too many forms that ended early
     */
    private static boolean isExhausted(@NotNull final LexContext cx) {
        return cx.modes().depth() > MAX_FRAMES || cuts(cx) >= MAX_CUTS;
    }

    /**
     * Returns the directive that the next line starts with.
     *
     * @param cx lexer context behind the line terminator
     * @param blanks number of blanks before the number sign of the line
     * @return the index of the directive name, or {@link DirectiveNames#NONE}
     */
    private static int directiveAt(@NotNull final LexContext cx, final int blanks) {
        int length = blanks + 1;
        while (cx.peek(length) >= 0 && cx.peek(length) != '\n' && cx.peek(length) != '\r') {
            length++;
        }
        return DirectiveNames.recognize(cx.text(), cx.offset() + blanks, cx.offset() + length);
    }

    /**
     * Returns how many forms of the file ended early so far.
     *
     * @param cx lexer context
     * @return number of forms, zero for a run that does not start on a line of the file
     */
    static int cuts(@NotNull final LexContext cx) {
        return cx.modes().frames().getFirst() instanceof final XiniMode.Line line ? line.cuts() : 0;
    }

    /**
     * Reports whether a form ends only at its closing bracket, whatever its lines look like.
     *
     * @param cx lexer context in the form
     * @return whether the form begins in a conditional group, is too deep, or follows too many forms that ended early
     */
    static boolean isLeftAlone(@NotNull final LexContext cx) {
        return isInGroup(cx) || isExhausted(cx);
    }

    /**
     * Reports whether a region would take a line that can only be a line of the file.
     *
     * @param cx lexer context in the region
     * @param frame state of the region
     * @param stop offset at which the region would end
     * @return whether a later line before that offset is a section header, a key, an item of the file or a conditional
     *         directive
     */
    static boolean meetsFile(@NotNull final LexContext cx, @NotNull final XiniMode.Script frame, final int stop) {
        final MissingCloser reader = new MissingCloser(cx, frame, stop - cx.offset());
        if (cx.offset() > 0 && "\r\n".indexOf(cx.text().charAt(cx.offset() - 1)) < 0) {
            reader.nextLine(reader.lineEnd(reader.position));
        }
        while (reader.position < reader.end) {
            final int start = reader.position + reader.blanks();
            final int behind = reader.lineEnd(start);
            if (start < behind && reader.text.charAt(start) == '#' && isConditional(reader.text, start, behind)) {
                return true;
            }
            reader.lines = 0;
            final Shape shape = reader.shape();
            // the last part of a list or of named fields ends in a comma too, so such a line decides nothing
            if (shape != Shape.OTHER && shape != Shape.OPEN) {
                return true;
            }
            reader.nextLine(behind);
        }
        return false;
    }

    /**
     * Settles every open form when the next line is a conditional directive, so that no later line ends one of them.
     *
     * @param cx lexer context behind the line terminator
     * @param blanks number of blanks before the number sign of the line
     * @return whether the line is such a directive
     */
    private static boolean settles(@NotNull final LexContext cx, final int blanks) {
        if (!DirectiveNames.isConditional(directiveAt(cx, blanks))) {
            return false;
        }
        final List<LexMode> frames = List.copyOf(cx.modes().frames());
        while (!cx.modes().isBase()) {
            cx.pop();
        }
        for (final LexMode frame : frames) {
            final LexMode settled = frame instanceof final XiniMode.Form form ? form.closing() : frame;
            if (cx.modes().isBase() && frame == frames.getFirst()) {
                cx.replace(settled);
            } else {
                cx.push(settled);
            }
        }
        return true;
    }

    /**
     * Reports whether a line is a directive that begins, divides or ends a conditional group.
     *
     * @param text whole text of the source
     * @param start offset of the number sign
     * @param stop end of the line
     * @return whether the line is such a directive
     */
    private static boolean isConditional(@NotNull final String text, final int start, final int stop) {
        return DirectiveNames.isConditional(DirectiveNames.recognize(text, start, stop));
    }

    /**
     * Reports whether an open form closes, from its brackets, texts and comments alone.
     *
     * <p>That is much cheaper than the scan by the lexer, which decides when this answer is no.
     *
     * @param cx lexer context behind the line terminator
     * @param frame state of the form
     * @return whether as many closing brackets follow
     */
    private static boolean closesPlainly(@NotNull final LexContext cx, @NotNull final XiniMode.Form frame) {
        final MissingCloser reader = new MissingCloser(cx, frame, Integer.MAX_VALUE);
        final int closed = reader.script ? reader.closingBrace(cx.offset(), frame.depth())
                : reader.balanced(cx.offset(), frame.depth(), Integer.MAX_VALUE);
        if (closed < 0) {
            return false;
        }
        final int _ = cx.peek(closed - cx.offset());
        return true;
    }

    /**
     * Establishes whether the innermost open form closes before the end of the file.
     *
     * <p>The scan stops at the closing bracket, so the forms that close cost their own length.
     *
     * @param cx lexer context behind the line terminator
     * @param unrecovered lexer without recovery
     * @return whether the form closes
     */
    private static boolean closes(@NotNull final LexContext cx, @NotNull final Lexer unrecovered) {
        final ModeStack modes = cx.modes();
        final TokenStream rest = Tokenizer.stream(cx.unit(), cx.vocabulary(), unrecovered, LexOptions.defaults()
                .withRange(cx.offset(), cx.rangeEnd()).withInitialModes(modes).withoutStates());
        while (rest.advance()) {
            final ModeStack now = rest.modes();
            if (now.depth() < modes.depth()
                    || now.depth() == modes.depth() && now.top().getClass() != modes.top().getClass()) {
                final int _ = cx.peek(rest.end() - cx.offset());
                return true;
            }
        }
        final int _ = cx.peek(cx.rangeEnd() - cx.offset());
        return false;
    }

    /**
     * Takes one decision and tells the context how far it read.
     *
     * @param cx lexer context behind the line terminator
     * @param reader reader of the decision
     * @return whether the form ends here
     */
    private static boolean decide(@NotNull final LexContext cx, @NotNull final MissingCloser reader) {
        final boolean cut = reader.cuts();
        // the line at the position was read to its end
        final int _ = cx.peek(reader.lineEnd(reader.position) - cx.offset());
        return cut;
    }

    /**
     * Decides about the next line, over the comments and directives that stand above a line of the file.
     *
     * @return whether the form ends here
     */
    private boolean cuts() {
        if (!this.skipNotes()) {
            return false;
        }
        while (this.lines < MAX_LINES) {
            this.passed = this.lines;
            if (this.blanks() > this.indent) {
                return false;
            }
            final Shape shape = this.shape();
            if (shape == Shape.FOREIGN || shape == Shape.OTHER) {
                return shape == Shape.FOREIGN;
            }
            if (!this.skipNotes()) {
                return false;
            }
            this.position += shape == Shape.SCRIPT ? this.blanks() : 0;
            final int next = this.unit(this.position + this.blanks());
            if (next < 0) {
                return this.complete;
            }
            if (shape == Shape.SCRIPT) {
                return next == '@' || ITEMS.contains(this.word(this.position));
            }
            if (shape == Shape.COMPLETE) {
                if (next == '#' || this.standsBeside(next)) {
                    return true;
                }
                if (next != '[') {
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * Reports whether the next line starts with something that cannot follow a complete value or expression.
     *
     * @param next first character of the line
     * @return whether the two stand beside each other in every form of this kind
     */
    private boolean standsBeside(final int next) {
        if (!this.script) {
            return ",]}=".indexOf(next) < 0;
        }
        final int start = this.position + this.blanks();
        if (next == '"' || next == '\'') {
            return true;
        }
        final String word = this.word(start);
        if (word.isEmpty()) {
            return false;
        }
        int last = this.lineEnd(start);
        while (last > start && isBlank(this.text.charAt(last - 1))) {
            last--;
        }
        if (this.text.charAt(last - 1) == ';') {
            return false;
        }
        if (!XiniKindSets.SCRIPT_RESERVED_WORDS.contains(word)) {
            return true;
        }
        // a key may have the name of a word that begins or continues an expression
        int behind = start + word.length();
        while (behind < last && isBlank(this.text.charAt(behind))) {
            behind++;
        }
        return behind < last && "=:.".indexOf(this.text.charAt(behind)) >= 0;
    }

    /**
     * Reads the line at the position and goes behind it, or behind the last line of its value.
     *
     * @return what the line looks like
     */
    @NotNull
    private Shape shape() {
        final int start = this.position + this.blanks();
        final int stop = this.lineEnd(start);
        if (stop == this.end && !this.complete || start == stop) {
            return Shape.OTHER;
        }
        // most lines of a form have none of the signs that each pattern asks for
        final boolean header = this.text.indexOf('[', start, stop) >= 0;
        final boolean key = this.text.indexOf('=', start, stop) >= 0;
        if (!header && !key && this.text.indexOf('{', start, stop) < 0 && this.text.indexOf('(', start, stop) < 0
                && this.text.indexOf(':', start, stop) < 0) {
            return Shape.OTHER;
        }
        final Matcher matcher = HEADER.matcher(this.text).region(start, stop);
        if (header && matcher.matches()) {
            final int hint = this.text.indexOf(']', start) + 1;
            if (this.script && !this.isNote(this.afterBlanks(hint, stop), stop)) {
                return Shape.OTHER;
            }
            this.nextLine(stop);
            return Shape.COMPLETE;
        }
        if (matcher.usePattern(DECLARATION).matches()) {
            return Shape.FOREIGN;
        }
        if (matcher.usePattern(FUNCTION).matches()) {
            return this.items ? Shape.OTHER : Shape.FOREIGN;
        }
        if (matcher.usePattern(SCRIPT).matches()) {
            if (!this.script) {
                return Shape.FOREIGN;
            }
            this.position = matcher.start(1);
            if (this.afterBlanks(this.position, stop) == stop) {
                this.nextLine(stop);
            }
            return Shape.SCRIPT;
        }
        if (!key || !matcher.usePattern(KEY).lookingAt()) {
            return Shape.OTHER;
        }
        if (matcher.end(1) > matcher.start(1)) {
            return this.script && XiniKindSets.SCRIPT_RESERVED_WORDS.contains(this.word(start))
                    ? Shape.OTHER : Shape.FOREIGN;
        }
        return this.value(matcher.end());
    }

    /**
     * Reads the value of a key and goes behind the line on which it ends.
     *
     * @param start offset behind the equals sign
     * @return what the key with its value looks like
     */
    @NotNull
    private Shape value(final int start) {
        int index = this.afterBlanks(start, this.lineEnd(start));
        if (this.text.startsWith("${", index) && index + 1 < this.end) {
            return Shape.FOREIGN;
        }
        index = this.balanced(index, 0, MAX_LINES);
        if (index < 0 || index == this.end && !this.complete) {
            return Shape.OTHER;
        }
        this.nextLine(index);
        return this.last < 0 || this.goesOn(this.last) ? Shape.OPEN : Shape.COMPLETE;
    }

    /**
     * Goes to the end of the line on which every open bracket is closed.
     *
     * @param start first offset, behind another character
     * @param open number of brackets that are open there
     * @param limit number of lines at which the search ends
     * @return end of that line, or {@code -1} when a bracket stays open, one too many closes, or the text is unclear
     */
    private int balanced(final int start, final int open, final int limit) {
        int index = start;
        int depth = open;
        this.last = -1;
        while (index < this.end) {
            final char current = this.text.charAt(index);
            if (isPlain(current)) {
                this.last = index++;
                continue;
            }
            if (current == '\n' || current == '\r') {
                if (depth == 0) {
                    return index;
                }
                this.nextLine(index);
                index = this.position;
                if (this.lines >= limit) {
                    return -1;
                }
                continue;
            }
            final char before = this.text.charAt(index - 1);
            final boolean spaced = isBlank(before) || before == '\n' || before == '\r' || before == '=';
            if (spaced && (current == '#' || current == ';' && (!this.script || depth == 0
                    && this.isNote(index, this.lineEnd(index)))
                    || this.script && this.text.startsWith("//", index))) {
                index = this.lineEnd(index);
                continue;
            }
            if (this.script && (current == ';' || this.text.startsWith("/*", index))) {
                return -1;
            }
            if (current == '"' || current == '\'' && (spaced || "([{,".indexOf(before) >= 0)) {
                index = this.quoted(index, current);
                if (index < 0) {
                    return -1;
                }
                this.last = index - 1;
                continue;
            }
            // a list or map counts no parentheses, which are ordinary text in a value
            final boolean counted = this.script || current != '(' && current != ')';
            if (counted && "([{".indexOf(current) >= 0) {
                depth++;
            } else if (counted && ")]}".indexOf(current) >= 0) {
                depth--;
                if (depth < 0) {
                    return -1;
                }
            }
            if (!isBlank(current)) {
                this.last = index;
            }
            index++;
        }
        return depth == 0 ? index : -1;
    }

    /**
     * Finds the brace that closes a script region.
     *
     * @param start first offset
     * @param open number of braces that are open there
     * @return offset of that brace, or {@code -1} when it is missing or the text before it is unclear
     */
    private int closingBrace(final int start, final int open) {
        int index = start;
        int depth = open;
        while (index >= 0 && index < this.end && depth > 0) {
            final char current = this.text.charAt(index);
            if (current == '"' || current == '\'') {
                index = this.quoted(index, current);
            } else if (current == '/' && this.text.startsWith("//", index)) {
                index = this.lineEnd(index);
            } else if (current == '/' && this.text.startsWith("/*", index)) {
                final int behind = this.text.indexOf("*/", index + 2) + 2;
                index = behind < 2 ? -1 : behind;
            } else {
                if (current == '{') {
                    depth++;
                } else if (current == '}') {
                    depth--;
                }
                index++;
            }
        }
        return depth == 0 && open > 0 ? index - 1 : -1;
    }

    /**
     * Reports whether a value may go on behind its last character.
     *
     * @param last offset of the last character of the value
     * @return whether the next line can belong to it
     */
    private boolean goesOn(final int last) {
        if (!this.script) {
            return this.text.charAt(last) == ',';
        }
        if (GOES_ON.indexOf(this.text.charAt(last)) >= 0) {
            return true;
        }
        int start = last + 1;
        while (start > 0 && Character.isJavaIdentifierPart(this.text.charAt(start - 1))) {
            start--;
        }
        final String word = this.text.substring(start, last + 1);
        return XiniKindSets.SCRIPT_RESERVED_WORDS.contains(word);
    }

    /**
     * Finds the end of a quoted text.
     *
     * @param start offset of its first quote
     * @param quote quote character
     * @return offset behind its last quote, or {@code -1} when it has none or holds an expression
     */
    private int quoted(final int start, final char quote) {
        final String block = String.valueOf(quote).repeat(3);
        final boolean blockText = this.text.startsWith(block, start);
        int index = start + (blockText ? 3 : 1);
        while (index < this.end) {
            final char current = this.text.charAt(index);
            if (current == '\\' && quote == '"') {
                if (this.script && index + 1 < this.end && this.text.charAt(index + 1) == '{') {
                    return -1;
                }
                index += 2;
            } else if (blockText ? this.text.startsWith(block, index) : current == quote) {
                return index + (blockText ? 3 : 1);
            } else if (!blockText && (current == '\n' || current == '\r')) {
                return -1;
            } else {
                index++;
            }
        }
        return -1;
    }

    /**
     * Goes over blank lines, comments and directives other than conditional ones.
     *
     * @return whether nothing among them can belong to the form; the position is then a line with text, a conditional
     *         directive, or the end
     */
    private boolean skipNotes() {
        while (this.lines < MAX_LINES) {
            final int start = this.position + this.blanks();
            final int stop = this.lineEnd(start);
            if (stop == this.end && !this.complete) {
                return false;
            }
            if (start == this.end) {
                return true;
            }
            final char first = start == stop ? '\n' : this.text.charAt(start);
            if (first == ';') {
                if (this.script && !this.isNote(start, stop)) {
                    return false;
                }
            } else if (first == '#' && isConditional(this.text, start, stop)) {
                return true;
            } else if (first != '\n' && first != '#' && !(this.script && this.text.startsWith("//", start))) {
                return true;
            }
            this.nextLine(stop);
        }
        return false;
    }

    /**
     * Reports whether the rest of a line is empty or a comment of the file, which a script would read as statements.
     *
     * @param start offset of the first character that is no blank, or the end of the line
     * @param stop end of the line
     * @return whether nothing of it can belong to a script
     */
    private boolean isNote(final int start, final int stop) {
        if (start == stop || this.text.charAt(start) == '#') {
            return true;
        }
        final Matcher matcher = NOTE.matcher(this.text).region(start, stop);
        return matcher.matches() && !XiniKindSets.SCRIPT_RESERVED_WORDS.contains(matcher.group(1));
    }

    /**
     * Goes behind the terminator of a line.
     *
     * @param stop end of the line
     */
    private void nextLine(final int stop) {
        int next = stop;
        if (next < this.end) {
            next += this.text.startsWith("\r\n", next) && next + 1 < this.end ? 2 : 1;
        }
        this.position = next;
        this.lines++;
    }

    /**
     * Counts the blanks at the position.
     *
     * @return number of blanks
     */
    private int blanks() {
        return this.afterBlanks(this.position, this.end) - this.position;
    }

    /**
     * Goes over blanks.
     *
     * @param start first offset
     * @param stop offset at which the search ends
     * @return offset of the first character that is no blank, or {@code stop}
     */
    private int afterBlanks(final int start, final int stop) {
        int index = start;
        while (index < stop && isBlank(this.text.charAt(index))) {
            index++;
        }
        return index;
    }

    /**
     * Returns the word at an offset.
     *
     * @param start offset of its first character
     * @return the word, or an empty string when there is none
     */
    @NotNull
    private String word(final int start) {
        final Matcher matcher = WORD.matcher(this.text).region(start, this.end);
        return matcher.lookingAt() ? matcher.group() : "";
    }

    /**
     * Finds the end of the line that holds an offset.
     *
     * @param start offset in the line
     * @return offset of its terminator, or the end of the readable text
     */
    private int lineEnd(final int start) {
        int index = start;
        while (index < this.end && this.text.charAt(index) != '\n' && this.text.charAt(index) != '\r') {
            index++;
        }
        return index;
    }

    /**
     * Returns the character at an offset.
     *
     * @param offset offset to read
     * @return the character, or {@code -1} behind the readable text
     */
    private int unit(final int offset) {
        return offset < this.end ? this.text.charAt(offset) : -1;
    }

    /**
     * Tests a character that has no meaning of its own in a value.
     *
     * @param character character to test
     * @return whether it is a letter, a digit or an underscore of ASCII
     */
    private static boolean isPlain(final char character) {
        return character >= 'a' && character <= 'z' || character >= '0' && character <= '9'
                || character >= 'A' && character <= 'Z' || character == '_';
    }

    /**
     * Tests a blank inside a line.
     *
     * @param character character to test, or a negative number at the end of the text
     * @return whether it is a space or a tab
     */
    private static boolean isBlank(final int character) {
        return character == ' ' || character == '\t';
    }
}
