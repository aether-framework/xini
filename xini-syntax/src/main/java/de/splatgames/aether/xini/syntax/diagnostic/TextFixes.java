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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.internal.MarkerScan;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Builds the changes that diagnostics carry for tools, with a title that says in the imperative what is changed.
 *
 * <p>Rendered diagnostics never show them, because the help of the diagnostic says the same in words. A title holds
 * names, never the text of a value.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class TextFixes {

    /**
     * Longest title, in UTF-16 units.
     */
    public static final int MAX_TITLE = 120;

    /**
     * Most changes that one report offers for a wrong name.
     */
    public static final int MAX_CHANGES = 2;
    /**
     * Largest limit that {@link EditDistance#distance} takes.
     */
    private static final int MAX_DISTANCE = 256;

    /**
     * Longest part of a string that is read on each side of a wrong escape, in UTF-16 units.
     */
    private static final int MAX_STRING = 1024;
    /**
     * Number of hexadecimal digits of a {@code \\uXXXX} escape.
     */
    private static final int ESCAPE_DIGITS = 4;

    /**
     * Prevents construction of the static helper.
     */
    private TextFixes() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds a change that is always what the author meant, so that a tool may apply it without a question.
     *
     * @param title what is changed, for example {@code Change to `None`}
     * @param edits the edits, in the units of the source files
     * @return the change
     * @throws NullPointerException if an argument or an edit is {@code null}
     * @throws IllegalArgumentException if there is no edit, one changes nothing or two overlap
     */
    @NotNull
    public static Suggestion certain(@NotNull final String title, @NotNull final TextEdit... edits) {
        return fix(title, Applicability.MACHINE_APPLICABLE, edits);
    }

    /**
     * Builds a change that is likely right, so that a person has to choose it.
     *
     * @param title what is changed, for example {@code Change to `count`}
     * @param edits the edits, in the units of the source files
     * @return the change
     * @throws NullPointerException if an argument or an edit is {@code null}
     * @throws IllegalArgumentException if there is no edit, one changes nothing or two overlap
     */
    @NotNull
    public static Suggestion likely(@NotNull final String title, @NotNull final TextEdit... edits) {
        return fix(title, Applicability.MAYBE_INCORRECT, edits);
    }

    /**
     * Builds a change for each text that can stand in place of a wrong name. Each is a guess, so a person has to
     * choose.
     *
     * @param span the span of the wrong name
     * @param texts the texts, equally likely
     * @return the changes; none for more than {@value #MAX_CHANGES} texts, because each would most likely be wrong
     * @throws NullPointerException if an argument or a text is {@code null}
     */
    @NotNull
    public static List<Suggestion> changes(@NotNull final Span span, @NotNull final List<String> texts) {
        Objects.requireNonNull(span, "span");
        return texts.size() > MAX_CHANGES ? List.of() : texts.stream().map(text ->
                likely("Change to `" + text + "`", TextEdit.replace(span, text))).toList();
    }

    /**
     * Finds the candidates that are equally close to a wrong name, none of them closer than another.
     *
     * @param name the wrong name
     * @param candidates the names that are correct there, the most likely ones first
     * @return the closest candidates in their order, the one that {@link EditDistance#bestMatch} finds first; empty
     *         when none is close
     * @throws NullPointerException if an argument or a candidate is {@code null}
     */
    @NotNull
    public static List<String> nearest(@NotNull final String name, @NotNull final Collection<String> candidates) {
        final String best = EditDistance.bestMatch(name, candidates);
        if (best == null) {
            return List.of();
        }
        final int limit = Math.min(Math.max(name.length(), 3) / 3, MAX_DISTANCE);
        final int distance = distance(name, best, limit);
        final Set<String> nearest = new LinkedHashSet<>();
        nearest.add(best);
        for (final String candidate : candidates) {
            // beyond the limit only the same words in another order are close
            if (distance(name, candidate, limit) == distance
                    && (distance <= limit || EditDistance.bestMatch(name, List.of(candidate)) != null)) {
                nearest.add(candidate);
            }
        }
        return List.copyOf(nearest);
    }

    /**
     * Measures how far a candidate is from a name.
     *
     * @param name the wrong name
     * @param candidate the candidate
     * @param limit the largest distance of a typing mistake
     * @return zero for a name that differs in its case only, otherwise the distance, at most one more than the limit
     */
    private static int distance(@NotNull final String name, @NotNull final String candidate, final int limit) {
        return candidate.equalsIgnoreCase(name) ? 0 : EditDistance.distance(name, candidate, limit);
    }

    /**
     * Builds the edit that takes a word and the blanks behind it out of a line.
     *
     * @param word the span of the word
     * @param behind the text behind the word, at least to the next word
     * @return the edit, or {@code null} if no blank follows, because the word may then have an argument
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static TextEdit without(@NotNull final Span word, @NotNull final CharSequence behind) {
        Objects.requireNonNull(word, "word");
        int blanks = 0;
        while (blanks < behind.length() && (behind.charAt(blanks) == ' ' || behind.charAt(blanks) == '\t')) {
            blanks++;
        }
        return blanks == 0 ? null : TextEdit.delete(Span.of(word.unit(), word.start(), word.end() + blanks));
    }

    /**
     * Builds the edit that takes a word and the blanks behind it out of a line.
     *
     * @param word the word
     * @return the edit, or {@code null} if no blank follows, because the word may then have an argument
     * @throws NullPointerException if {@code word} is {@code null}
     */
    @Nullable
    public static TextEdit without(@NotNull final SyntaxToken word) {
        final StringBuilder behind = new StringBuilder();
        for (final SyntaxTrivia trivia : Objects.requireNonNull(word, "word").trailingTrivia()) {
            behind.append(trivia.text());
        }
        final SyntaxToken next = word.nextToken();
        for (final SyntaxTrivia trivia : next == null ? List.<SyntaxTrivia>of() : next.leadingTrivia()) {
            behind.append(trivia.text());
        }
        return without(word.span(), behind);
    }

    /**
     * Builds the change that adds the version marker to a file without one.
     *
     * @param unit the unit of the file
     * @param text its text
     * @return the change, which writes the first line, or the second one behind a {@code #!} line, or {@code null} if
     *         a marker stands on another line, which has to move instead
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static Suggestion marker(@NotNull final SourceId unit, @NotNull final String text) {
        Objects.requireNonNull(unit, "unit");
        for (int start = 0; start < Objects.requireNonNull(text, "text").length(); start++) {
            final int end = lineEnd(text, start);
            while (start < end && (text.charAt(start) == ' ' || text.charAt(start) == '\t')) {
                start++;
            }
            if (MarkerScan.isMarkerLine(text, start, end)) {
                return null;
            }
            start = end;
        }
        final int start = MarkerScan.position(text, true);
        final String line = "#xini 1";
        return likely("Add `" + line + "` as first line", start < 0
                ? TextEdit.insert(unit, text.length(), terminatorAt(text, 0) + line)
                : TextEdit.insert(unit, start, line + terminatorAt(text, start)));
    }

    /**
     * Builds the change that writes a string as a raw string, in which a backslash is only a backslash.
     *
     * @param unit the unit of the file
     * @param text the text of the file, or a part that holds the whole string
     * @param base the offset of {@code text} in the file
     * @param at the offset of the wrong escape in {@code text}
     * @return the change, or {@code null} if a raw string cannot hold the text or if another part of the string is an
     *         escape or an interpolation on purpose
     * @throws NullPointerException if {@code unit} or {@code text} is {@code null}
     */
    @Nullable
    public static Suggestion rawString(@NotNull final SourceId unit, @NotNull final String text, final int base,
                                       final int at) {
        Objects.requireNonNull(unit, "unit");
        if (at <= 0 || at >= Objects.requireNonNull(text, "text").length() || text.charAt(at) != '\\') {
            return null;
        }
        int open = at - 1;
        while (open >= 0 && at - open <= MAX_STRING && !isQuote(text, open)) {
            open--;
        }
        int close = at + 2;
        while (close < text.length() && close - at <= MAX_STRING && !isQuote(text, close)) {
            close++;
        }
        if (open < 0 || !isQuote(text, open) || close >= text.length() || !isQuote(text, close)) {
            return null;
        }
        final char before = open == 0 ? ' ' : text.charAt(open - 1);
        final char behind = close + 1 == text.length() ? ' ' : text.charAt(close + 1);
        if (before == '"' || before == '$' || Character.isJavaIdentifierPart(before) || behind == '"'
                || !isPlain(text.substring(open + 1, close))) {
            return null;
        }
        return likely("Write as raw string", TextEdit.replace(Span.of(unit, base + open, base + open + 1), "'"),
                TextEdit.replace(Span.of(unit, base + close, base + close + 1), "'"));
    }

    /**
     * Builds the change for a backslash that starts no escape: a raw string, or two backslashes where another part of
     * the string is an escape on purpose.
     *
     * @param unit the unit of the file
     * @param text the text of the file, or a part that holds the whole string
     * @param base the offset of {@code text} in the file
     * @param at the offset of the wrong escape in {@code text}
     * @return the change, or {@code null} if neither is surely what the author meant
     * @throws NullPointerException if {@code unit} or {@code text} is {@code null}
     */
    @Nullable
    public static Suggestion backslash(@NotNull final SourceId unit, @NotNull final String text, final int base,
                                       final int at) {
        final Suggestion raw = rawString(unit, text, base, at);
        if (raw != null || at <= 0 || at >= text.length() || text.charAt(at) != '\\') {
            return raw;
        }
        int open = at - 1;
        while (open >= 0 && at - open <= MAX_STRING && !isQuote(text, open)) {
            open--;
        }
        if (open < 0 || !isQuote(text, open) || open > 0 && text.charAt(open - 1) == '"') {
            return null;
        }
        boolean escape = false;
        for (int index = open + 1; index < text.length() && index - at <= MAX_STRING; index++) {
            final char unitAt = text.charAt(index);
            if (unitAt == '\n' || unitAt == '\r') {
                return null;
            }
            if (unitAt == '"') {
                return !escape ? null : likely("Write backslash as `\\\\`",
                        TextEdit.insert(unit, base + at, "\\"));
            }
            if (unitAt == '\\' && index + 1 < text.length()) {
                index++;
                escape |= isEscape(text.charAt(index), text, index + 1);
            }
        }
        return null;
    }

    /**
     * Reports whether a place holds a quotation mark that no backslash escapes.
     *
     * @param text the text
     * @param offset the place
     * @return {@code true} for the start or the end of a string
     */
    private static boolean isQuote(@NotNull final String text, final int offset) {
        if (text.charAt(offset) != '"') {
            return false;
        }
        int slash = offset;
        while (slash > 0 && offset - slash < MAX_STRING && text.charAt(slash - 1) == '\\') {
            slash--;
        }
        return (offset - slash) % 2 == 0;
    }

    /**
     * Reports whether a raw string can hold the source of a string and means what the author sees.
     *
     * @param body the source between the quotation marks
     * @return {@code true} if every backslash in it can stand for itself
     */
    private static boolean isPlain(@NotNull final String body) {
        // two backslashes at the start are the name of a server
        for (int index = body.startsWith("\\\\") ? 2 : 0; index < body.length(); index++) {
            final char unit = body.charAt(index);
            if (unit == '\'' || unit == '\n' || unit == '\r' || unit == '$' || unit == '{') {
                return false;
            }
            if (unit != '\\') {
                continue;
            }
            index++;
            final char escaped = index < body.length() ? body.charAt(index) : '"';
            if (isEscape(escaped, body, index + 1)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a character behind a backslash makes an escape.
     *
     * @param escaped the character
     * @param body the text
     * @param next the place behind the character
     * @return {@code true} for an escape with a meaning
     */
    private static boolean isEscape(final char escaped, @NotNull final String body, final int next) {
        return "\"\\ntr0".indexOf(escaped) >= 0 || escaped == 'u' && isCodePoint(body, next);
    }

    /**
     * Reports whether four hexadecimal digits stand at a place.
     *
     * @param body the text
     * @param start the place
     * @return {@code true} for the digits of an escape
     */
    private static boolean isCodePoint(@NotNull final String body, final int start) {
        final int end = start + ESCAPE_DIGITS;
        return end <= body.length()
                && body.substring(start, end).chars().allMatch(unit -> Character.digit(unit, 16) >= 0);
    }

    /**
     * Finds the characters that end a line, so that a new line ends like the lines around it.
     *
     * @param text the text of the file
     * @param offset a place in the text
     * @return the end of the line that holds the place, that of the line before if it is the last line without an end,
     *         and a line feed for a text of one line
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} is outside of the text
     */
    @NotNull
    public static String terminatorAt(@NotNull final String text, final int offset) {
        Objects.checkIndex(offset, Objects.requireNonNull(text, "text").length() + 1);
        int end = lineEnd(text, offset);
        if (end == text.length()) {
            end = Math.max(text.lastIndexOf('\n'), text.lastIndexOf('\r'));
            if (end < 0) {
                return "\n";
            }
            if (end > 0 && text.charAt(end) == '\n' && text.charAt(end - 1) == '\r') {
                end--;
            }
        }
        return text.startsWith("\r\n", end) ? "\r\n" : text.substring(end, end + 1);
    }

    /**
     * Finds the end of a line.
     *
     * @param text the text of the file
     * @param offset a place in the text
     * @return the offset of the line break behind the place, or the length of the text
     * @throws NullPointerException if {@code text} is {@code null}
     */
    public static int lineEnd(@NotNull final String text, final int offset) {
        int end = offset;
        while (end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r') {
            end++;
        }
        return end;
    }

    /**
     * Builds a change that no renderer prints.
     *
     * @param title what is changed
     * @param applicability how sure the change is
     * @param edits the edits
     * @return the change
     */
    @NotNull
    private static Suggestion fix(@NotNull final String title, @NotNull final Applicability applicability,
                                  @NotNull final TextEdit... edits) {
        return Suggestion.of(Message.text(bounded(title)), applicability, List.of(edits))
                .withStyle(SuggestionStyle.TOOL_ONLY);
    }

    /**
     * Shortens a title without splitting a character.
     *
     * @param title the title
     * @return the title, or its start and an ellipsis
     * @throws NullPointerException if {@code title} is {@code null}
     */
    @NotNull
    private static String bounded(@NotNull final String title) {
        if (Objects.requireNonNull(title, "title").length() <= MAX_TITLE) {
            return title;
        }
        final int cut = MAX_TITLE - "...".length();
        return title.substring(0, Character.isHighSurrogate(title.charAt(cut - 1)) ? cut - 1 : cut) + "...";
    }
}
