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
 * Finds the names that one line of a documentation comment refers to, by its text alone.
 *
 * <p>A line {@code /// …} or {@code //! …} refers to a declaration with a name in square brackets, as {@code [port]}
 * or {@code [List::push]}, and with the name behind {@code @see} or {@code @param} at the start of its text. Code
 * spans, escaped brackets, addresses in angle brackets, links as {@code [text](https://…)}, task boxes and names
 * followed by a bracket, a parenthesis or a colon refer to nothing. Generic arguments and parentheses behind a name are
 * no part of it. A line indented as code and the fence of a code block hold no name.
 *
 * <p>The line is read on its own. A name on a line inside a fenced code block is found all the same, because only the
 * lines before tell that it is code. Editors colour the names found here before anything else knows the file, and
 * a language server leaves the same places to them.
 *
 * <h2>Performance</h2>
 * Finding takes linear time in the length of the line, as every pattern is anchored and possessive.
 *
 * <p>The class has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class DocLineNames {

    /**
     * Length of the mark of a documentation line, {@code ///} or {@code //!}.
     */
    private static final int MARK_LENGTH = 3;

    /**
     * Characters of an address behind the scheme.
     */
    @NotNull
    private static final String ADDRESS = "(?i:https?://|mailto:)(?:[^\\s()<>\\\\\"'`|\\p{Cntrl}]++"
            + "|\\([^\\s()<>\\\\\"'`|\\p{Cntrl}]*+\\)){1,32}+";

    /**
     * A link with its text and address.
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
     * The name of a declaration in square brackets, with generic arguments or parentheses behind it.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("\\[([A-Za-z_][A-Za-z0-9_]*+"
            + "(?:::[A-Za-z_][A-Za-z0-9_]*+){0,8}+(?:<[A-Za-z0-9_:,<>? ]*>)?(?:\\(\\))?)](?![\\[(:])");

    /**
     * Any name in square brackets: parts of letters, digits, {@code _} and {@code -} with {@code ::} or a dot between
     * them.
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
    private static final Pattern BOX = Pattern.compile("(?<=^[ \\t>]{0,20}(?:[-*+]|[0-9]{1,9}[.)])[ \\t]{1,4})"
            + "\\[[ xX]](?=[ \\t])");

    /**
     * The fence of a code block.
     */
    @NotNull
    private static final Pattern FENCE = Pattern.compile(" {0,3}(?:`{3,}+|~{3,}+).*+");

    /**
     * A line indented as code.
     */
    @NotNull
    private static final Pattern INDENTED = Pattern.compile("(?: {4}|\t).*+");

    /**
     * Prevents instances of a class with static members only.
     */
    private DocLineNames() {
    }

    /**
     * Finds the names in one documentation line.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=docLineNames :
     * final List<DocLineNames.Name> names = DocLineNames.of("/// Joins [a] and `[b]`.");
     * // one name, "a", from offset 11 to 12
     * return names;
     * }
     * <!-- @formatter:on -->
     *
     * @param line the line from its mark {@code ///} or {@code //!} up to its end, without the line break
     * @return the names in written order, with offsets in {@code line}
     * @throws NullPointerException if {@code line} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<Name> of(@NotNull final CharSequence line) {
        final String text = Objects.requireNonNull(line, "line").toString();
        if (text.length() < MARK_LENGTH) {
            return List.of();
        }
        final int content = text.length() > MARK_LENGTH
                && (text.charAt(MARK_LENGTH) == ' ' || text.charAt(MARK_LENGTH) == '\t') ? MARK_LENGTH + 1
                : MARK_LENGTH;
        final String body = text.substring(content);
        if (FENCE.matcher(body).matches() || INDENTED.matcher(body).matches()) {
            return List.of();
        }
        final List<Name> found = new ArrayList<>();
        if (body.startsWith("@")) {
            final Matcher tag = TAG.matcher(body);
            if (tag.matches()) {
                final int group = tag.group(1) != null ? 1 : 2;
                found.add(new Name(content + tag.start(group), content + tag.end(group)));
            }
        }
        brackets(body, content, found);
        return List.copyOf(found);
    }

    /**
     * Finds the names in square brackets.
     *
     * @param body the text of the line behind its mark
     * @param content offset of the text in the line
     * @param found receives the names
     */
    private static void brackets(@NotNull final String body, final int content, @NotNull final List<Name> found) {
        final Set<Integer> lonely = new HashSet<>();
        int index = 0;
        while (index < body.length()) {
            final char unit = body.charAt(index);
            if (unit == '\\' && index + 1 < body.length() && isMark(body.charAt(index + 1))) {
                index += 2;
            } else if (unit == '`') {
                index = behindCode(body, index, lonely);
            } else if (unit == '<') {
                final Matcher address = BRACKETED.matcher(body).region(index, body.length());
                index = address.lookingAt() ? address.end() : index + 1;
            } else if (unit == '[' || unit == '!' && body.startsWith("[", index + 1)) {
                index = bracket(body, index, content, found);
            } else {
                index++;
            }
        }
    }

    /**
     * Reads what an opening square bracket begins.
     *
     * @param body the text of the line behind its mark
     * @param start offset of the bracket, or of the {@code !} in front of it
     * @param content offset of the text in the line
     * @param found receives the name, if there is one
     * @return offset behind what was read
     */
    private static int bracket(@NotNull final String body, final int start, final int content,
                               @NotNull final List<Name> found) {
        for (final Pattern pattern : List.of(LINK, BOX, REFERENCE, NAME)) {
            final Matcher matcher = pattern.matcher(body).region(start, body.length()).useTransparentBounds(true)
                    .useAnchoringBounds(false);
            if (!matcher.lookingAt()) {
                continue;
            }
            if (pattern == REFERENCE || pattern == NAME) {
                int end = matcher.start(1);
                while (end < matcher.end(1) && body.charAt(end) != '<' && body.charAt(end) != '(') {
                    end++;
                }
                found.add(new Name(content + matcher.start(1), content + end));
            }
            return matcher.end();
        }
        return start + 1;
    }

    /**
     * Passes the code span that begins at a run of backticks, or the run when no run of the same length follows.
     *
     * @param body the text of the line behind its mark
     * @param start offset of the run
     * @param lonely lengths of runs that have no partner in the rest of the line
     * @return offset behind the span or the run
     */
    private static int behindCode(@NotNull final String body, final int start, @NotNull final Set<Integer> lonely) {
        final int open = runEnd(body, start);
        final int length = open - start;
        if (lonely.contains(length)) {
            return open;
        }
        int at = body.indexOf('`', open);
        while (at >= 0) {
            final int end = runEnd(body, at);
            if (end - at == length) {
                return end;
            }
            at = body.indexOf('`', end);
        }
        lonely.add(length);
        return open;
    }

    /**
     * Finds the end of a run of backticks.
     *
     * @param body the text
     * @param start offset of its first backtick
     * @return offset behind its last backtick
     */
    private static int runEnd(@NotNull final String body, final int start) {
        int end = start;
        while (end < body.length() && body.charAt(end) == '`') {
            end++;
        }
        return end;
    }

    /**
     * Tells whether a backslash in front of a character escapes it.
     *
     * @param unit the character
     * @return whether it is a printable ASCII sign that is no letter and no digit
     */
    private static boolean isMark(final char unit) {
        return unit > ' ' && unit < 0x7F && (unit < 'a' || unit > 'z') && (unit < 'A' || unit > 'Z')
                && (unit < '0' || unit > '9');
    }

    /**
     * A name in a documentation line.
     *
     * @param start offset of its first character in the line
     * @param end offset behind its last character
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Name(int start, int end) {
    }
}
