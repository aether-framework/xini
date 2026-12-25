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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders Markdown that a stranger wrote so that nothing in it acts on its own.
 *
 * <p>The documentation of a configuration file may come from anywhere, and an editor shows it as soon as the pointer
 * rests on a name. Emphasis, headings, lists, quotes, tables and code stay. HTML is shown as text, an image becomes a
 * link, and only {@code http}, {@code https} and {@code mailto} addresses are links. The name of a declaration in
 * square brackets leads to the declaration. Its address comes from {@link DocLinks} and never from the text.
 *
 * <p>The safety does not depend on reading Markdown exactly as the editor does. Code is written anew, with marks that
 * its text does not contain, a code block always at the start of a line and a code span always on one line. Every other
 * backtick, {@code <} and {@code [} gets a backslash. What is written as code therefore is code for every viewer.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryMarkdown#documentation
 * @see DocLinks
 */
@ApiStatus.Internal
public final class StrangerMarkdown {

    /**
     * An address behind the parenthesis of a link: one of the three schemes, without characters that end it early.
     * Pairs of parentheses may stand in it, and the number of its parts is bounded as a pattern recurses for each.
     */
    @NotNull
    private static final String ADDRESS = "(?i:https?://|mailto:)(?:[^\\s()<>\\\\\"'`|\\p{Cntrl}]++"
            + "|\\([^\\s()<>\\\\\"'`|\\p{Cntrl}]*+\\)){1,32}+";

    /**
     * A link with its text and address, and the title that is left out. The text holds no other link and may be
     * wrapped.
     */
    @NotNull
    private static final Pattern LINK = Pattern.compile("!?\\[([^\\[\\]<>\\\\`|]++)]\\(<?(" + ADDRESS
            + ")>?(?:[ \\t]++\"[^\"\\n\\\\]*+\")?\\)");

    /**
     * An address in angle brackets.
     */
    @NotNull
    private static final Pattern BRACKETED = Pattern.compile("<(" + ADDRESS + ")>");

    /**
     * The name of a declaration in square brackets that is no part of a link.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("\\[([A-Za-z_][A-Za-z0-9_]*+"
            + "(?:::[A-Za-z_][A-Za-z0-9_]*+){0,8}+(?:<[A-Za-z0-9_:,<>? ]*>)?(?:\\(\\))?)](?![\\[(:])");

    /**
     * Any name that a comment can refer to: parts of letters, digits, {@code _} and {@code -} with {@code ::} or a dot
     * between them.
     */
    @NotNull
    private static final Pattern REFERENCE = Pattern.compile("\\[([\\p{L}_][\\p{L}\\p{N}_-]*+"
            + "(?:(?:::|\\.)[\\p{L}_][\\p{L}\\p{N}_-]*+){0,16}+)](?![\\[(:])");

    /**
     * A line with the name that a {@code @see} or a {@code @param} gives.
     */
    @NotNull
    private static final Pattern TAG = Pattern.compile("@(?:see[ \\t]++([\\p{L}_][\\p{L}\\p{N}_-]*+"
            + "(?:(?:::|\\.)[\\p{L}_][\\p{L}\\p{N}_-]*+){0,16}+)(?:<[A-Za-z0-9_:,<>? ]*>)?(?:\\(\\))?[ \\t]*+"
            + "|param[ \\t]++([\\p{L}_][\\p{L}\\p{N}_]*+)(?:[ \\t].*+)?)");

    /**
     * The box of a task, directly behind the mark of its list item.
     */
    @NotNull
    private static final Pattern BOX = Pattern.compile("(?m)(?<=^[ \\t>]{0,20}(?:[-*+]|[0-9]{1,9}[.)])[ \\t]{1,4})"
            + "\\[[ xX]](?=[ \\t])");

    /**
     * A scheme that a viewer could turn into a link, up to its colon.
     */
    @NotNull
    private static final Pattern SCHEME = Pattern.compile("[A-Za-z][A-Za-z0-9+.-]{0,30}+:");

    /**
     * A line that may be indented code.
     */
    @NotNull
    private static final Pattern INDENTED = Pattern.compile("(?: {4}|\t).*+");

    /**
     * Characters of the info string of a fenced block that stay.
     */
    @NotNull
    private static final Pattern LANGUAGE = Pattern.compile("[A-Za-z0-9_+-]++");

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private StrangerMarkdown() {
        throw new AssertionError("no instances");
    }

    /**
     * Renders a description with all its blocks.
     *
     * @param markdown the text as written
     * @param links finds what the text refers to
     * @return Markdown without blank lines at its end
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String description(@NotNull final String markdown, @NotNull final DocLinks links) {
        Objects.requireNonNull(markdown, "markdown");
        Objects.requireNonNull(links, "links");
        final List<String> result = new ArrayList<>();
        final List<String> prose = new ArrayList<>();
        final List<String> code = new ArrayList<>();
        String open = "";
        String language = "";
        boolean blank = true;
        for (final String line : markdown.split("\r\n|\r|\n", -1)) {
            final Matcher fence = LibraryMarkdown.FENCE.matcher(line);
            final boolean marks = fence.matches();
            if (!open.isEmpty()) {
                if (marks && fence.group(2).isBlank() && fence.group(1).startsWith(open)) {
                    addCode(result, code, language);
                    open = "";
                    language = "";
                    blank = true;
                } else {
                    code.add(line);
                }
                continue;
            }
            if (marks && (fence.group(1).startsWith("~") || fence.group(2).indexOf('`') < 0)) {
                addProse(result, prose, links);
                addCode(result, code, "");
                open = fence.group(1);
                final Matcher word = LANGUAGE.matcher(fence.group(2).strip());
                language = word.lookingAt() ? word.group() : "xini";
                continue;
            }
            if (line.isBlank()) {
                if (code.isEmpty()) {
                    prose.add("");
                } else {
                    code.add("");
                }
                blank = true;
            } else if (blank && INDENTED.matcher(line).matches()) {
                addProse(result, prose, links);
                code.add(line.substring(line.startsWith("\t") ? 1 : 4));
            } else {
                addCode(result, code, "");
                prose.add(line);
                blank = false;
            }
        }
        addProse(result, prose, links);
        addCode(result, code, language);
        return String.join("\n", result).stripTrailing();
    }

    /**
     * Writes the lines of a code block with a fence that they cannot end, and clears them.
     *
     * @param result lines to add to
     * @param code lines of the block; nothing is written without one
     * @param language language of the block, or an empty text
     */
    private static void addCode(@NotNull final List<String> result, @NotNull final List<String> code,
                                @NotNull final String language) {
        if (!code.isEmpty()) {
            final String text = String.join("\n", code).stripTrailing();
            final String fence = "`".repeat(Math.max(3, LibraryMarkdown.longestRun(text) + 1));
            result.add(fence + language);
            result.add(text);
            result.add(fence);
            code.clear();
        }
    }

    /**
     * Writes the lines outside code blocks and clears them.
     *
     * @param result lines to add to
     * @param prose the lines
     * @param links finds what the text refers to
     */
    private static void addProse(@NotNull final List<String> result, @NotNull final List<String> prose,
                                 @NotNull final DocLinks links) {
        if (!prose.isEmpty()) {
            result.add(inline(String.join("\n", prose), links));
            prose.clear();
        }
    }

    /**
     * Renders a text that belongs into one line, such as the text of a tag or a summary.
     *
     * @param text the text as written
     * @param links finds what the text refers to
     * @return Markdown without a line end
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String line(@NotNull final String text, @NotNull final DocLinks links) {
        return inline(Objects.requireNonNull(text, "text").replaceAll("[\r\n]++", " "),
                Objects.requireNonNull(links, "links"));
    }

    /**
     * Finds the names of a comment that refer to declarations: a name in square brackets, the name of a
     * {@code @see} and the name of a {@code @param}.
     *
     * <p>Code spans, code blocks, links, task boxes and escaped brackets hold no such name, just as the page shows none
     * there as a reference.
     *
     * @param comment the text of a whole comment without its marks, its tags included
     * @return the names in written order
     * @throws NullPointerException if {@code comment} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<Mention> mentions(@NotNull final String comment) {
        final List<Mention> found = new ArrayList<>();
        for (final LibraryMarkdown.Block block : LibraryMarkdown.blocks(Objects.requireNonNull(comment, "comment"))) {
            if (block.form() != LibraryMarkdown.Form.PARAGRAPH) {
                continue;
            }
            int start = block.start();
            boolean code = true;
            int part = start;
            while (start < block.end()) {
                final int newline = comment.indexOf('\n', start);
                final int end = newline < 0 || newline > block.end() ? block.end() : newline;
                final String line = comment.substring(start, end);
                if (code && INDENTED.matcher(line).matches()) {
                    // an indented line directly behind a fenced block is shown as code
                    part = end;
                } else {
                    code = false;
                    if (line.startsWith("@")) {
                        // a code span cannot begin in one tag and end in the next
                        mentions(comment, part, start, found);
                        part = start;
                        final Matcher tag = TAG.matcher(line);
                        if (tag.matches()) {
                            final boolean see = tag.group(1) != null;
                            final int group = see ? 1 : 2;
                            found.add(new Mention(TextRange.of(start + tag.start(group), start + tag.end(group)),
                                    see ? Mention.Form.SEE : Mention.Form.PARAMETER));
                        }
                    }
                }
                start = end + 1;
            }
            mentions(comment, part, block.end(), found);
        }
        return List.copyOf(found);
    }

    /**
     * Finds the names in square brackets in a part of a paragraph.
     *
     * @param comment the comment
     * @param from offset of the part
     * @param to offset behind the part
     * @param found receives the names
     */
    private static void mentions(@NotNull final String comment, final int from, final int to,
                                 @NotNull final List<Mention> found) {
        if (from >= to) {
            return;
        }
        final String text = comment.substring(from, to);
        final CodeSpans spans = new CodeSpans(text);
        int index = 0;
        while (index < text.length()) {
            final char unit = text.charAt(index);
            if (unit == '\\' && index + 1 < text.length() && isMark(text.charAt(index + 1))) {
                index += 2;
            } else if (unit == '`') {
                index = spans.behind(index);
            } else if (unit == '<') {
                final Matcher address = BRACKETED.matcher(text).region(index, text.length());
                index = address.lookingAt() ? address.end() : index + 1;
            } else if (unit == '[' || unit == '!' && text.startsWith("[", index + 1)) {
                index = mention(text, index, from, found);
            } else {
                index++;
            }
        }
    }

    /**
     * Reads what an opening square bracket begins.
     *
     * @param text the part of the comment
     * @param start offset of the bracket, or of the {@code !} in front of it
     * @param from offset of the part in the comment
     * @param found receives the name, if there is one
     * @return offset behind what was read
     */
    private static int mention(@NotNull final String text, final int start, final int from,
                               @NotNull final List<Mention> found) {
        for (final Pattern pattern : List.of(LINK, BOX, REFERENCE, NAME)) {
            final Matcher matcher = pattern.matcher(text).region(start, text.length()).useTransparentBounds(true)
                    .useAnchoringBounds(false);
            if (!matcher.lookingAt()) {
                continue;
            }
            if (pattern == REFERENCE || pattern == NAME) {
                found.add(new Mention(TextRange.of(from + matcher.start(1), from + matcher.end(1)),
                        Mention.Form.BRACKETS));
            }
            return matcher.end();
        }
        return start + 1;
    }

    /**
     * Renders text outside code blocks.
     *
     * @param text one or more lines
     * @param links finds what the text refers to
     * @return the text with its code spans written anew, its links checked and everything else that could act escaped
     */
    @NotNull
    private static String inline(@NotNull final String text, @NotNull final DocLinks links) {
        final StringBuilder result = new StringBuilder(text.length() + 16);
        final CodeSpans spans = new CodeSpans(text);
        int index = 0;
        while (index < text.length()) {
            final char unit = text.charAt(index);
            if (unit == '\\' && index + 1 < text.length() && isMark(text.charAt(index + 1))) {
                result.append(unit).append(text.charAt(index + 1));
                index += 2;
            } else if (unit == '`') {
                index = spans.write(index, result);
            } else if (unit == '<') {
                index = angle(text, index, result);
            } else if (unit == '!' && text.startsWith("[", index + 1) || unit == '[') {
                index = bracket(text, index, result, links);
            } else if (unit == '!' && text.startsWith("!", index + 1)) {
                // The bang of an image may stand behind another one, which a viewer reads as the mark of the image.
                result.append("\\!");
                index++;
            } else if (isLetter(unit) && (index == 0 || !isLetter(text.charAt(index - 1)))) {
                index = word(text, index, result);
            } else {
                result.append(unit);
                index++;
            }
        }
        return result.toString();
    }

    /**
     * Writes a link, the name of a declaration, a task box or an escaped bracket.
     *
     * @param text the text
     * @param start offset of the bracket, or of the {@code !} in front of it
     * @param result text to add to
     * @param links finds what the text refers to
     * @return offset behind what was written
     */
    private static int bracket(@NotNull final String text, final int start, @NotNull final StringBuilder result,
                               @NotNull final DocLinks links) {
        final Matcher link = LINK.matcher(text).region(start, text.length());
        if (link.lookingAt()) {
            result.append('[').append(line(link.group(1), DocLinks.NONE)).append("](<").append(link.group(2))
                    .append(">)");
            return link.end();
        }
        if (text.charAt(start) == '!') {
            result.append("\\!");
            return start + 1;
        }
        final Matcher box = BOX.matcher(text).region(start, text.length()).useTransparentBounds(true)
                .useAnchoringBounds(false);
        if (box.lookingAt()) {
            result.append(box.group());
            return box.end();
        }
        final Matcher reference = REFERENCE.matcher(text).region(start, text.length()).useTransparentBounds(true);
        if (reference.lookingAt()) {
            final String shown = links.markdown(reference.group(1));
            if (shown.startsWith("[")) {
                result.append(shown);
                return reference.end();
            }
        }
        final Matcher name = NAME.matcher(text).region(start, text.length()).useTransparentBounds(true);
        if (name.lookingAt()) {
            final String shown = links.markdown(name.group(1));
            if (shown.startsWith("[")) {
                result.append(shown);
            } else {
                addSpan(result, name.group(1));
            }
            return name.end();
        }
        result.append("\\[");
        return start + 1;
    }

    /**
     * Writes a code span. A blank keeps it apart from a backtick in front of it, which would otherwise be read as a
     * part of its mark.
     *
     * @param result text to add to
     * @param code text of the span
     */
    private static void addSpan(@NotNull final StringBuilder result, @NotNull final String code) {
        if (!result.isEmpty() && result.charAt(result.length() - 1) == '`') {
            result.append(' ');
        }
        result.append(LibraryMarkdown.span(code));
    }

    /**
     * Writes an address in angle brackets as it is, and any other opening angle bracket with a backslash.
     *
     * @param text the text
     * @param start offset of the angle bracket
     * @param result text to add to
     * @return offset behind what was written
     */
    private static int angle(@NotNull final String text, final int start, @NotNull final StringBuilder result) {
        final Matcher address = BRACKETED.matcher(text).region(start, text.length());
        if (address.lookingAt()) {
            result.append(address.group());
            return address.end();
        }
        result.append("\\<");
        return start + 1;
    }

    /**
     * Writes one word, and the colon behind it with a backslash when the word is a scheme that must not lead out.
     *
     * @param text the text
     * @param start offset of the first letter
     * @param result text to add to
     * @return offset behind what was written
     */
    private static int word(@NotNull final String text, final int start, @NotNull final StringBuilder result) {
        final Matcher scheme = SCHEME.matcher(text).region(start, text.length());
        if (scheme.lookingAt() && scheme.end() < text.length() && text.charAt(scheme.end()) != ':'
                && !Character.isWhitespace(text.charAt(scheme.end()))) {
            final String name = scheme.group();
            final boolean leads = name.equalsIgnoreCase("http:") || name.equalsIgnoreCase("https:")
                    || name.equalsIgnoreCase("mailto:");
            result.append(name, 0, name.length() - 1).append(leads ? ":" : "\\:");
            return scheme.end();
        }
        int end = start;
        while (end < text.length() && isLetter(text.charAt(end))) {
            end++;
        }
        result.append(text, start, end);
        return end;
    }

    /**
     * Reports whether a character is an ASCII letter.
     *
     * @param unit the character
     * @return whether it is one
     */
    private static boolean isLetter(final char unit) {
        return unit >= 'a' && unit <= 'z' || unit >= 'A' && unit <= 'Z';
    }

    /**
     * Reports whether a backslash takes the meaning of a character.
     *
     * @param unit the character behind the backslash
     * @return whether it is ASCII punctuation
     */
    private static boolean isMark(final char unit) {
        return unit > ' ' && unit < 0x7F && !isLetter(unit) && (unit < '0' || unit > '9');
    }

    /**
     * A name in a comment that can refer to a declaration.
     *
     * @param range place of the name in the comment, without brackets
     * @param form how the name is written
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Mention(@NotNull TextRange range, @NotNull Form form) {

        /**
         * How a comment writes a name.
         *
         * @author Erik Pförtner
         * @since 0.2.0
         */
        public enum Form {

            /**
             * In square brackets.
             */
            BRACKETS,

            /**
             * Behind {@code @see}.
             */
            SEE,

            /**
             * Behind {@code @param}, where only a parameter can stand.
             */
            PARAMETER
        }
    }

    /**
     * Finds the code spans of a text from left to right.
     *
     * <p>A run without a partner is remembered by its length, so that a text of many single runs stays linear.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class CodeSpans {

        /**
         * The text.
         */
        @NotNull
        private final String text;

        /**
         * Run lengths that have no further run in the rest of the text.
         */
        @NotNull
        private final Set<Integer> lonely = new HashSet<>();

        /**
         * Creates a finder at the start of a text.
         *
         * @param text the text
         */
        private CodeSpans(@NotNull final String text) {
            this.text = text;
        }

        /**
         * Writes the code span that begins at a run of backticks, or the run with backslashes.
         *
         * @param start offset of the run
         * @param result text to add to
         * @return offset behind what was written
         */
        private int write(final int start, @NotNull final StringBuilder result) {
            final int body = this.runEnd(start);
            final int length = body - start;
            final int close = this.lonely.contains(length) ? -1 : this.partner(body, length);
            if (close < 0) {
                this.lonely.add(length);
                result.repeat("\\`", length);
                return body;
            }
            final String code = this.text.substring(body, close).replaceAll("[\r\n]++", " ").strip();
            if (code.isEmpty() || code.indexOf('|') >= 0 && code.chars().anyMatch(unit -> "<[`:".indexOf(unit) >= 0)) {
                // a table cell ends at the bar, also inside a code span, and what follows would be no code
                escape(code, result);
            } else {
                addSpan(result, code);
            }
            return close + length;
        }

        /**
         * Passes the code span that begins at a run of backticks, or the run when it begins none.
         *
         * @param start offset of the run
         * @return offset behind the span or the run
         */
        private int behind(final int start) {
            final int body = this.runEnd(start);
            final int length = body - start;
            final int close = this.lonely.contains(length) ? -1 : this.partner(body, length);
            if (close < 0) {
                this.lonely.add(length);
                return body;
            }
            return close + length;
        }

        /**
         * Finds the next run of exactly the same length.
         *
         * @param from offset behind the opening run
         * @param length length of the opening run
         * @return offset of the closing run, or {@code -1}
         */
        private int partner(final int from, final int length) {
            int at = this.text.indexOf('`', from);
            while (at >= 0) {
                final int end = this.runEnd(at);
                if (end - at == length) {
                    return at;
                }
                at = this.text.indexOf('`', end);
            }
            return -1;
        }

        /**
         * Finds the end of a run of backticks.
         *
         * @param start offset of its first backtick
         * @return offset behind its last backtick
         */
        private int runEnd(final int start) {
            int end = start;
            while (end < this.text.length() && this.text.charAt(end) == '`') {
                end++;
            }
            return end;
        }

        /**
         * Writes a text with a backslash in front of every mark.
         *
         * @param code the text
         * @param result text to add to
         */
        private static void escape(@NotNull final String code, @NotNull final StringBuilder result) {
            for (int index = 0; index < code.length(); index++) {
                final char unit = code.charAt(index);
                result.append(isMark(unit) ? "\\" : "").append(unit);
            }
        }
    }
}
